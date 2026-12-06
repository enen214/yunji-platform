<template>
  <view class="guide-body">
    <!-- 有 StylePlan：块顺序、坐标、样式全部按服务端编译结果渲染，前端不做任何样式合并 -->
    <template v-if="planBlocks.length">
      <view v-for="row in planRows" :key="row.key" class="gl-row" :class="{ flex: row.blocks.length > 1 }" :style="rowStyle(row.blocks)">
        <template v-for="(b, bi) in row.blocks" :key="b.id">
          <!-- B1：plan 给了 imgBox 才包定比容器；没有时下面这一支保持原来的宽度自适应 -->
          <view v-if="b.img && b.imgBox" class="gl-imgbox" :style="imgBoxStyle(b, true, rowLeft(bi, row.blocks))" :data-eid="b.id">
            <image class="gl-img-fill" :src="b.img" mode="aspectFill" :style="'width:100%;height:100%;display:block'"/>
          </view>
          <image v-else-if="b.img" class="gl-img" :src="b.img" mode="widthFix" :style="boxStyle(b, true, rowLeft(bi, row.blocks))" :data-eid="b.id"/>
          <view v-else-if="b.shape" class="gl-shape" :style="Object.assign({}, boxStyle(b, true, rowLeft(bi, row.blocks)), shapeStyle(b.shape))"/>
          <view v-else class="gl-block" :style="boxStyle(b, true, rowLeft(bi, row.blocks))">
            <text v-if="b.notice" class="gl-notice" :style="noticeStyle(b)">{{ noticeLabel(b.notice.kind) }}</text>
            <text v-for="sid in (b.sids||[])" :key="sid" class="gl-s" user-select :data-sid="sid" :data-order="orderOf(sid)"
              :style="styleForSid(sid)">{{ prefixOf(sid) }}{{ textOf(sid) }}</text>
          </view>
        </template>
      </view>
    </template>
    <!-- 老文档没有 plan（本次升级前保存的）：按阅读顺序降级成纯文本，样式交给页面默认值 -->
    <template v-else>
      <view v-for="s in fallbackSentences" :key="s.id" class="gl-block">
        <text class="gl-s" user-select :data-sid="s.id" :data-order="orderOf(s.id)">{{ s.text }}</text>
      </view>
    </template>
  </view>
</template>

<script setup lang="ts">
import { computed } from 'vue'

type Row = Record<string, any>
type Doc = {
  schema?: string
  elements?: Row[]
  sentences?: Row[]
  readingOrder?: string[]
  styles?: Record<string, Row>
  plan?: Row
}

const props = defineProps<{ doc: Doc | null }>()

/** 服务端编译产物；没有就退回降级渲染 */
const plan = computed<Row | null>(() => {
  const p = props.doc?.plan
  return p && Array.isArray(p.blocks) && p.blocks.length ? p : null
})
const planBlocks = computed<Row[]>(() => (plan.value?.blocks as Row[]) || [])

const sentenceById = computed<Record<string, Row>>(() => {
  const map: Record<string, Row> = {}
  for (const s of props.doc?.sentences || []) if (s && s.id != null) map[String(s.id)] = s
  return map
})

function textOf(sid: string) {
  return String(sentenceById.value[String(sid)]?.text ?? '')
}

/**
 * 句子在阅读顺序里的序号，挂到 data-order 上。
 * 优先取 plan.order（阅读顺序的权威字段），没有才退回块的遍历顺序；
 * 没有 plan（老文档降级渲染）时再退回 doc.readingOrder。
 * 用途：读屏/跨句复制时能直接从 DOM 读出「第几句」，而不是靠视觉推断。
 */
const orderIndex = computed<Record<string, number>>(() => {
  const map: Record<string, number> = {}
  // 优先用 plan.order：它才是「阅读顺序」的权威字段。用 blocks 顺序推会在将来支持
  // 跨块交错时与之分叉，而 data-order 正是「复制顺序 = readingOrder」的运行时校验点。
  const order = plan.value?.order
  if (Array.isArray(order) && order.length) {
    order.forEach((sid, i) => (map[String(sid)] = i))
    return map
  }
  if (planBlocks.value.length) {
    let i = 0
    for (const b of planBlocks.value) for (const sid of b.sids || []) map[String(sid)] = i++
    return map
  }
  for (const sid of props.doc?.readingOrder || []) map[String(sid)] = Object.keys(map).length
  return map
})

function orderOf(sid: string) {
  const i = orderIndex.value[String(sid)]
  return i === undefined ? '' : String(i)
}

/** 块顺序由 plan.blocks 决定；B3 分栏时连续 rowId 相同的块合成一行（≥2 块才算）。 */
const planRows = computed<{ key: string; blocks: Row[] }[]>(() => {
  const list = planBlocks.value
  const out: { key: string; blocks: Row[] }[] = []
  for (let i = 0; i < list.length; ) {
    const rowId = String(list[i].rowId || '')
    if (rowId) {
      let end = i
      while (end < list.length && String(list[end].rowId || '') === rowId) end++
      if (end - i >= 2) {
        out.push({ key: 'row-' + rowId, blocks: list.slice(i, end) })
        i = end
        continue
      }
    }
    out.push({ key: String(list[i].id), blocks: [list[i]] })
    i++
  }
  return out
})

/** 行容器：多块 flex 并排，行内各块 mt 统一取首块的 mt。 */
function rowStyle(blocks: Row[]) {
  const mt = Number(blocks[0].mt) || 0
  if (blocks.length < 2) return mt > 0 ? `margin-top:${mt}%` : ''
  return `display:flex;align-items:flex-start;flex-wrap:nowrap;width:100%${mt > 0 ? `;margin-top:${mt}%` : ''}`
}

/** 行内块的有效坐标（百分比 0~100）。 */
function rectOfBlock(block: Row) {
  return {x: Number(block.ml) || 0, w: Number(block.w) || 100}
}

/**
 * flex 行里 margin-left 是「间隙」不是「绝对左边」：
 * 首块用自身 x，后面的块用「自身 x − 上一块右边界」，正常布局时就是两栏贴合的间隙。
 */
function rowLeft(index: number, blocks: Row[]) {
  const cur = rectOfBlock(blocks[index])
  if (index === 0) return cur.x
  const prev = rectOfBlock(blocks[index - 1])
  return Math.max(0, cur.x - (prev.x + prev.w))
}

/** 块外框：百分比直接落到 margin / width，高度由内容撑开 */
function boxStyle(block: Row, flat = false, left = -1) {
  const ml = left >= 0 ? left : Number(block.ml) || 0
  const w = Number(block.w) || 100
  const mt = Number(block.mt) || 0
  const parts = [`margin-left:${ml}%`, `width:${w}%`, 'box-sizing:border-box']
  // 分栏行内：上间距由行容器统一承担
  if (!flat && mt > 0) parts.push(`margin-top:${mt}%`)
  const z = Number(block.z)
  if (Number.isFinite(z) && z !== 0) parts.push(`z-index:${z}`)
  // 块级质感：plan.box 是服务端按档位翻译好的确定值，管理端画布读同一份
  const box = (block.box || {}) as Row
  if (box.bg) parts.push(`background-color:${String(box.bg)}`)
  if (box.radius) parts.push(`border-radius:${Number(box.radius)}px`, 'overflow:hidden')
  if (box.pad) parts.push(`padding:${Number(box.pad)}px`)
  if (box.shadow) parts.push(`box-shadow:${String(box.shadow)}`)
  if (box.borderWidth) parts.push(`border:${Number(box.borderWidth)}px solid ${String(box.borderColor || '#E6EEE9')}`)
  // 提示块左侧竖条：宽高和颜色都来自 plan.box，这里不按 kind 再推一遍
  if (box.bar) parts.push(`border-left:${Number(box.barWidth) || 3}px solid ${String(box.bar)}`)
  if (box.opacity != null) parts.push(`opacity:${String(box.opacity)}`)
  // 比例锁（需求书 A3）：有 aspect 就按宽高比撑开，改宽度不会变形
  const aspect = Number(block.aspect)
  if (Number.isFinite(aspect) && aspect > 0) parts.push(`aspect-ratio:${aspect}`)
  return parts.join(';')
}

/** 内置素材：形状靠 CSS 画，和编辑器画布同一套规则（不引用外部图片） */
function shapeStyle(shape: Row) {
  const fill = String(shape.fill || '#E8F1EC')
  const stroke = shape.stroke ? `${Number(shape.strokeWidth || 1)}px solid ${String(shape.stroke)}` : ''
  const kind = String(shape.kind || 'rect')
  const parts = [`background:${fill}`]
  if (stroke) parts.push(`border:${stroke}`)
  if (kind === 'circle') parts.push('border-radius:50%')
  if (kind === 'divider') parts.push('height:1px', 'width:100%')
  if (kind === 'line') parts.push('width:2px')
  if (kind === 'triangle') parts.push('background:transparent', 'border-left:9999px solid transparent', 'border-right:9999px solid transparent', `border-bottom:9999px solid ${fill}`)
  if (kind === 'arrow') parts.push('background:transparent', 'border-top:9999px solid transparent', 'border-bottom:9999px solid transparent', `border-left:9999px solid ${fill}`)
  // 兜底：旧版 WebView 不认 aspect-ratio 时，圆形/三角会塌成 0 高而「整块消失」。
  // 给一个最小高度，退化时至少还能看见一条形状，不至于让运营以为元素丢了。
  parts.push('min-height:6px')
  return parts.join(';')
}

/**
 * 句子样式：只认 plan（不读 styleRefIds / inlineStyle）。
 * plan 有两种形状，两种都要认：
 * - 新：styleTable[] + styleIndex{sid: 下标}（去重，3000 句的 plan 从 281KB 降到 88KB）
 * - 旧：styles{sid: {...}}（存量已发布攻略，不重算也能渲染）
 */
function rawOf(sid: string) {
  const p = (plan.value || {}) as Row
  const table = (p.styleTable || []) as Row[]
  const idx = Number((p.styleIndex || {})[sid])
  const picked = Number.isFinite(idx) ? table[idx] : undefined
  return picked || ((p.styles || {})[sid] as Row) || {}
}

function styleForSid(sid: string) {
  const s = rawOf(sid)
  const out: string[] = ['display:block']
  const size = Number(s.fontSize)
  if (Number.isFinite(size) && size > 0) out.push(`font-size:${size}px`)
  if (s.color) out.push(`color:${String(s.color)}`)
  const lh = Number(s.lineHeight)
  if (Number.isFinite(lh) && lh > 0) out.push(`line-height:${lh}`)
  if (s.fontWeight) out.push(`font-weight:${String(s.fontWeight)}`)
  if (s.textAlign) out.push(`text-align:${String(s.textAlign)}`)
  if (s.letterSpacing != null) out.push(`letter-spacing:${s.letterSpacing}px`)
  if (s.backgroundColor) out.push(`background-color:${String(s.backgroundColor)}`)
  if (s.textDecoration) out.push(`text-decoration:${String(s.textDecoration)}`)
  if (s.fontFamily) out.push(`font-family:${String(s.fontFamily)}`)
  if (s.textIndent) out.push(`text-indent:${String(s.textIndent)}`)
  // 描边/阴影在编译器里已合成一条 text-shadow，这里原样透传
  if (s.textShadow) out.push(`text-shadow:${String(s.textShadow)}`)
  // B2 列表缩进：plan 只存 0~2 档，像素由两端各自乘 16
  const level = Number(s.listLevel)
  if (Number.isFinite(level) && level > 0) out.push(`padding-left:${level * 16}px`)
  return out.join(';')
}

/**
 * B2 列表前缀：按块内 sids 顺序遍历，编号从 1 递增；遇到非列表句子或块边界重置。
 * 只读 plan 的 list 枚举，不参与 token/样式解析。
 */
const listPrefix = computed<Record<string, string>>(() => {
  const map: Record<string, string> = {}
  for (const b of planBlocks.value) {
    let n = 0
    for (const sid of b.sids || []) {
      const kind = String(rawOf(String(sid)).list || '')
      if (kind === 'number') map[String(sid)] = ++n + '. '
      else if (kind === 'bullet') map[String(sid)] = '• '
      else n = 0
    }
  }
  return map
})

function prefixOf(sid: string) {
  return listPrefix.value[String(sid)] || ''
}

/**
 * B1 图片定比容器：只有 plan 给了 imgBox 才走这里。
 * 比例来自 plan.imgBox.ratio，圆角吃块级 boxRadius；圆形头像用 50% 裁切。
 */
function imgBoxStyle(block: Row, flat = false, left = -1) {
  const parts = [boxStyle(block, flat, left), 'overflow:hidden']
  const ratio = String((block.imgBox || {}).ratio || '')
  if (ratio) parts.push(`aspect-ratio:${ratio.replace(':', ' / ')}`)
  if (String((block.imgBox || {}).shape || '') === 'circle') parts.push('border-radius:50%')
  else {
    const radius = Number((block.box || {}).radius)
    if (Number.isFinite(radius) && radius > 0) parts.push(`border-radius:${radius}px`)
  }
  return parts.join(';')
}

/** 提示块左上角的文字标签：只用文字，不用 emoji（小程序字体差异会出豆腐块） */
const NOTICE_LABELS: Record<string, string> = {info: '信息', warn: '注意', success: '已完成', quote: '引用'}

function noticeLabel(kind: string) {
  return NOTICE_LABELS[String(kind)] || ''
}

function noticeStyle(block: Row) {
  const bar = String((block.box || {}).bar || '#2E6B9E')
  return `display:block;font-size:11px;line-height:1.4;font-weight:600;letter-spacing:1px;margin-bottom:4px;color:${bar}`
}

/** 降级：只保证句子顺序与原文一致，读得出内容 */
const fallbackSentences = computed<Row[]>(() => {
  const list = props.doc?.sentences || []
  const byId = new Map(list.map(s => [String(s.id), s]))
  const out: Row[] = []
  for (const id of props.doc?.readingOrder || []) {
    const s = byId.get(String(id))
    if (s) { out.push(s); byId.delete(String(id)) }
  }
  return out.concat([...byId.values()].sort((a, b) => Number(a.order || 0) - Number(b.order || 0)))
})
</script>

<style lang="scss" scoped>
.guide-body { box-sizing: border-box; }
.gl-row { box-sizing: border-box; }
.gl-row.flex { display: flex; align-items: flex-start; }
.gl-row.flex > * { flex: 0 0 auto; min-width: 0; }
.gl-block { box-sizing: border-box; }
.gl-s { display: block; word-break: break-word; }
.gl-notice { display: block; }
.gl-img { display: block; width: 100%; }
.gl-imgbox { display: block; overflow: hidden; }
.gl-img-fill { display: block; width: 100%; height: 100%; }
</style>

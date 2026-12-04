<template>
  <view class="guide-body">
    <!-- 有 StylePlan：块顺序、坐标、样式全部按服务端编译结果渲染，前端不做任何样式合并 -->
    <template v-if="planBlocks.length">
      <template v-for="b in planBlocks" :key="b.id">
        <image v-if="b.img" class="gl-img" :src="b.img" mode="widthFix" :style="boxStyle(b)" :data-eid="b.id"/>
        <view v-else-if="b.shape" class="gl-shape" :style="Object.assign({}, boxStyle(b), shapeStyle(b.shape))"/>
        <view v-else class="gl-block" :style="boxStyle(b)">
          <text v-if="b.notice" class="gl-notice" :style="noticeStyle(b)">{{ noticeLabel(b.notice.kind) }}</text>
          <text v-for="sid in (b.sids||[])" :key="sid" class="gl-s" user-select :data-sid="sid" :data-order="orderOf(sid)"
            :style="styleForSid(sid)">{{ textOf(sid) }}</text>
        </view>
      </template>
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

/** 块外框：百分比直接落到 margin / width，高度由内容撑开 */
function boxStyle(block: Row) {
  const ml = Number(block.ml) || 0
  const w = Number(block.w) || 100
  const mt = Number(block.mt) || 0
  const parts = [`margin-left:${ml}%`, `width:${w}%`, 'box-sizing:border-box']
  if (mt > 0) parts.push(`margin-top:${mt}%`)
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
function styleForSid(sid: string) {
  const p = (plan.value || {}) as Row
  const table = (p.styleTable || []) as Row[]
  const idx = Number((p.styleIndex || {})[sid])
  const picked = Number.isFinite(idx) ? table[idx] : undefined
  const s: Row = picked || ((p.styles || {})[sid] as Row) || {}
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
  return out.join(';')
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
.gl-block { box-sizing: border-box; }
.gl-s { display: block; word-break: break-word; }
.gl-notice { display: block; }
.gl-img { display: block; width: 100%; }
</style>

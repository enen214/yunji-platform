<script setup lang="ts">
/**
 * 画布：只负责画和手势，不持文档。
 *
 * 坐标语义沿用数据模型：rect.x = 左缩进、rect.w = 宽度、rect.y = 与上一块的间距（都是百分比）。
 * 拖动过程只改本地 override 立即反馈，松手才调 store.applyRects() 写回并触发一次重编译，
 * 否则每个 pointermove 都会打一次预览接口，画布会明显卡。
 */
import {computed, ref, watch} from 'vue'
import {clamp, pct, round3, type GuideEditorStore} from '../../composables/useGuideEditor'

const props = defineProps<{s: GuideEditorStore}>()
const {planBlocks, sentenceText, selection, previewState, plan, elements, styleForSid, rawStyleOf, rectOf, elementById, applyRects} = props.s

const zoom = ref(1)

/**
 * 已存在的块里，没进编译产物的那些（最常见：刚新建、图片地址还空着 → 校验阻断 → 预览 422 → plan 保留上一版）。
 * 不给它们画占位的话，运营在画布上"看不见自己刚加的块"，只能去图层树里摸。占位块可选中、可拖、可改宽。
 */
const planIds = computed(() => new Set(planBlocks.value.map((b: Record<string, any>) => b.id)))
const pending = computed(() => (plan.value ? elements.value.filter((e: Record<string, any>) => !planIds.value.has(e.id)) : []))

function pendingStyle(el: Record<string, any>) {
  const x = pct(el.rect?.x)
  const y = pct(el.rect?.y)
  const w = pct(el.rect?.w, 1)
  return {marginLeft: round3(x * 100) + '%', width: round3(w * 100) + '%', marginTop: round3(y * 100) + '%'}
}

function pendingLabel(el: Record<string, any>) {
  if (el.type === 'image') return '图片块：填了地址才会显示'
  return '这块暂未通过校验，先按右侧提示改'
}

/** 提示块标签：与手机端同一份文案（文字，不用 emoji） */
const NOTICE_LABELS: Record<string, string> = {info: '信息', warn: '注意', success: '已完成', quote: '引用'}
function noticeLabel(kind: string) {
  return NOTICE_LABELS[String(kind)] || ''
}

/**
 * B2 列表前缀：按块内 sids 顺序遍历，编号从 1 递增；
 * 遇到非列表句子或块边界重置。plan 里只有 list/listLevel 枚举，前缀属于展示层。
 */
const listPrefix = computed<Record<string, string>>(() => {
  const map: Record<string, string> = {}
  for (const b of planBlocks.value as Record<string, any>[]) {
    let n = 0
    for (const sid of b.sids || []) {
      const st = rawStyleOf(String(sid))
      const kind = String(st.list || '')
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
 * B3 分栏：连续且 rowId 相同的块合成一行（≥2 块才算）。
 * 单块仍包一层行容器（display:block），把 mt 挪到容器上——版式与原来一模一样。
 */
const planRows = computed(() => {
  const list = planBlocks.value as Record<string, any>[]
  const out: {key: string; blocks: Record<string, any>[]}[] = []
  for (let i = 0; i < list.length; ) {
    const rowId = String(list[i].rowId || '')
    if (rowId) {
      let end = i
      while (end < list.length && String(list[end].rowId || '') === rowId) end++
      if (end - i >= 2) {
        out.push({key: 'row-' + rowId, blocks: list.slice(i, end)})
        i = end
        continue
      }
    }
    out.push({key: String(list[i].id), blocks: [list[i]]})
    i++
  }
  return out
})

/** 行内块的有效坐标：优先拖动 override，否则吃 plan 的百分比。 */
function rectOfBlock(block: Record<string, any>) {
  const o = dragOverride.value[block.id]
  return {x: o ? o.x : pct(block.ml) / 100, w: o ? o.w : pct(block.w, 100) / 100}
}

/**
 * flex 行里 margin-left 是「间隙」不是「绝对左边」：
 * 首块用自身 x，后面的块用「自身 x − 上一块右边界」，正常布局时就是两栏贴合的间隙。
 */
function rowLeft(index: number, blocks: Record<string, any>[]) {
  const cur = rectOfBlock(blocks[index])
  if (index === 0) return cur.x
  const prev = rectOfBlock(blocks[index - 1])
  return Math.max(0, cur.x - (prev.x + prev.w))
}

/** 行容器：多块走 flex，行内各块 mt 统一取首块的 mt；单块保持块级流。 */
function rowStyle(blocks: Record<string, any>[]): Record<string, any> {
  const o = dragOverride.value[blocks[0].id]
  const mt = o ? o.y : pct(blocks[0].mt) / 100
  if (blocks.length < 2) return {marginTop: round3(mt * 100) + '%'}
  return {display: 'flex', alignItems: 'flex-start', flexWrap: 'nowrap', width: '100%', marginTop: round3(mt * 100) + '%'}
}

/**
 * B1 图片定比容器：只有 plan 给了 imgBox 才走这里（没有 imgBox 时保持原来的宽度自适应）。
 * 比例来自 plan.imgBox.ratio，圆角吃块级 boxRadius；圆形头像用 50% 裁切。
 */
function imgBoxStyle(block: Record<string, any>, flat = false, left = -1) {
  const out: Record<string, any> = Object.assign({}, boxStyle(block, flat, left), {overflow: 'hidden'})
  const ratio = String((block.imgBox || {}).ratio || '')
  if (ratio) out.aspectRatio = ratio.replace(':', ' / ')
  if (String((block.imgBox || {}).shape || '') === 'circle') out.borderRadius = '50%'
  else {
    const radius = Number((block.box || {}).radius)
    if (Number.isFinite(radius) && radius > 0) out.borderRadius = radius + 'px'
  }
  return out
}
const dragOverride = ref<Record<string, {x: number; y: number; w: number}>>({})
const marquee = ref<{x: number; y: number; w: number; h: number} | null>(null)
let dragState:
  | {
      mode: 'move' | 'resize' | 'marquee'
      startX: number
      startY: number
      canvasW: number
      ids: string[]
      base: Record<string, {x: number; y: number; w: number}>
      /** 拖动开始时块顶边相对画布的像素（含 zoom 换算），用来画纵向参考线。 */
      startTop: number
    }
  | null = null

function zoomBy(delta: number) {
  zoom.value = clamp(Math.round((zoom.value + delta) * 10) / 10, 0.6, 1.4)
}

/** 块外框：编译产物给百分比；拖动过程中用本地 override，避免等接口回来才跟手。 */
function boxStyle(block: Record<string, any>, flat = false, left = -1) {
  const o = dragOverride.value[block.id]
  const x = left >= 0 ? left : (o ? o.x : pct(block.ml) / 100)
  const y = o ? o.y : pct(block.mt) / 100
  const w = o ? o.w : pct(block.w, 100) / 100
  // 分栏行内：上间距统一由行容器承担，成员自身 mt 归零
  const out: Record<string, any> = {marginLeft: round3(x * 100) + '%', width: round3(w * 100) + '%', marginTop: flat ? '0' : round3(y * 100) + '%'}
  const z = Number(block.z)
  if (Number.isFinite(z) && z !== 0) out.zIndex = String(z)
  // 块级质感（需求书 A1）：plan.box 是服务端翻译好的确定值，画布与手机读同一份，所见即所得
  // 比例锁（A3）：画布上也要按宽高比撑开，否则编辑器里是扁的、手机上是方的
  const aspect = Number(block.aspect)
  if (Number.isFinite(aspect) && aspect > 0) out.aspectRatio = String(aspect)
  const box = block.box as Record<string, any> | undefined
  if (box) {
    if (box.bg) out.backgroundColor = String(box.bg)
    if (box.radius) out.borderRadius = Number(box.radius) + 'px'
    if (box.pad) out.padding = Number(box.pad) + 'px'
    if (box.shadow) out.boxShadow = String(box.shadow)
    if (box.borderWidth) out.border = Number(box.borderWidth) + 'px solid ' + String(box.borderColor || '#E6EEE9')
    // 提示块竖条：颜色/宽度都来自 plan.box，跟手机端同一条规则
    if (box.bar) out.borderLeft = (Number(box.barWidth) || 3) + 'px solid ' + String(box.bar)
    if (box.opacity != null) out.opacity = String(box.opacity)
  }
  return out
}

/**
 * plan 回来后逐块比对：新坐标已经等于拖动目标就撤掉 override（视觉上零变化）。
 * 编译被拦（校验阻断）时不撤，等 5s 兜底——否则画布会显示一个文档里并不存在的坐标。
 */
function pruneOverrides() {
  const list = planBlocks.value as Record<string, any>[]
  if (!list.length) return
  const next = {...dragOverride.value}
  let changed = false
  for (const id of Object.keys(next)) {
    const b = list.find((x) => x.id === id)
    if (!b) continue
    const o = next[id]
    const same = Math.abs(pct(b.ml) / 100 - o.x) < 0.003 && Math.abs(pct(b.mt) / 100 - o.y) < 0.003 && Math.abs(pct(b.w, 100) / 100 - o.w) < 0.003
    if (same) {
      delete next[id]
      changed = true
    }
  }
  if (changed) dragOverride.value = next
}

let releaseTimer: ReturnType<typeof setTimeout> | undefined
function armRelease() {
  if (releaseTimer) clearTimeout(releaseTimer)
  if (!Object.keys(dragOverride.value).length) return
  releaseTimer = setTimeout(() => {
    dragOverride.value = {}
  }, 5000)
}

watch(plan, () => pruneOverrides())

/** 内置素材渲染：形状不依赖图片，用纯 CSS 画（与小程序端同一套规则）。 */
function shapeStyle(shape: Record<string, any>) {
  const fill = String(shape.fill || '#E8F1EC')
  const stroke = shape.stroke ? `${Number(shape.strokeWidth || 1)}px solid ${String(shape.stroke)}` : ''
  const kind = String(shape.kind || 'rect')
  const out: Record<string, any> = {background: fill}
  if (stroke) out.border = stroke
  if (kind === 'circle') out.borderRadius = '50%'
  if (kind === 'divider') out.height = '1px'
  if (kind === 'line') out.width = '2px'
  if (kind === 'triangle') out.background = 'transparent', out.borderLeft = '9999px solid transparent', out.borderRight = '9999px solid transparent', out.borderBottom = '9999px solid ' + fill, out.borderRadius = '0'
  if (kind === 'arrow') out.background = 'transparent', out.borderTop = '9999px solid transparent', out.borderBottom = '9999px solid transparent', out.borderLeft = '9999px solid ' + fill, out.borderRadius = '0'
  return out
}

/** 吸附参考线的位置（百分比 0~1），拖动时显示一条竖线。 */
const snapLine = ref<number | null>(null)
/** 纵向吸附参考线（像素，相对画布顶部），拖 y 时显示一条横线。 */
const snapLineY = ref<number | null>(null)

/** 候选吸附位：其他块的左右边缘与中线、画布两侧留白、水平居中。阈值 6px。 */
function snapX(value: number, width: number, canvasW: number): {x: number; hit: number | null} {
  const threshold = 6 / canvasW
  const candidates: number[] = [0.04, 0.5 - width / 2, 0.96 - width]
  for (const e of elements.value) {
    if (dragState && dragState.ids.includes(String(e.id))) continue
    const x = pct(e.rect?.x)
    const w = pct(e.rect?.w, 1)
    candidates.push(x, x + w / 2 - width / 2, x + w - width)
  }
  let best = value
  let hit: number | null = null
  let bestGap = threshold
  for (const c of candidates) {
    const gap = Math.abs(c - value)
    if (gap < bestGap) {
      bestGap = gap
      best = c
      hit = c
    }
  }
  return {x: clamp(best, 0, 1 - width), hit}
}

/** 纵向候选吸附位：其他块的上间距 mt（y），阈值与横向同为 6px。 */
function snapY(value: number, canvasW: number): {y: number; hit: boolean} {
  const threshold = 6 / canvasW
  let best = value
  let hit = false
  let bestGap = threshold
  for (const e of elements.value) {
    if (dragState && dragState.ids.includes(String(e.id))) continue
    const c = pct(e.rect?.y)
    const gap = Math.abs(c - value)
    if (gap < bestGap) {
      bestGap = gap
      best = c
      hit = true
    }
  }
  return {y: clamp(best, 0, 0.95), hit}
}

function onCanvasDown(ev: PointerEvent) {
  if (ev.button !== 0) return
  const canvasEl = ev.currentTarget as HTMLElement
  const box = canvasEl.getBoundingClientRect()
  const canvasW = box.width / zoom.value
  const target = ev.target as HTMLElement
  const handle = target.closest('.rs-handle') as HTMLElement | null
  const blockEl = target.closest('[data-bid]') as HTMLElement | null

  if (handle) {
    const bid = handle.dataset.bid || ''
    if (!bid) return
    dragState = {mode: 'resize', startX: ev.clientX, startY: ev.clientY, canvasW, ids: [bid], base: {[bid]: rectOf(bid)}, startTop: 0}
    canvasEl.setPointerCapture(ev.pointerId)
    ev.preventDefault()
    return
  }
  if (blockEl) {
    const bid = blockEl.dataset.bid || ''
    if (!bid) return
    if (ev.shiftKey) {
      selection.value = selection.value.includes(bid) ? selection.value.filter((x: string) => x !== bid) : [...selection.value, bid]
    } else if (!selection.value.includes(bid)) {
      selection.value = [bid]
    }
    const target = elementById(bid)
    if (target && target.locked) return
    const ids = selection.value.slice()
    const base: Record<string, {x: number; y: number; w: number}> = {}
    ids.forEach((x: string) => {
      base[x] = rectOf(x)
    })
    // 块顺序由图层（childIndex）决定，y 只是这一块的上间距，所以纵向可以自由拖、不会跳位。
    const startTop = (blockEl.getBoundingClientRect().top - box.top) / zoom.value
    dragState = {mode: 'move', startX: ev.clientX, startY: ev.clientY, canvasW, ids, base, startTop}
    canvasEl.setPointerCapture(ev.pointerId)
    ev.preventDefault()
    return
  }
  // 空白处按下：框选
  if (!ev.shiftKey) selection.value = []
  dragState = {mode: 'marquee', startX: ev.clientX, startY: ev.clientY, canvasW, ids: [], base: {}, startTop: 0}
  marquee.value = {x: ev.clientX - box.left, y: ev.clientY - box.top, w: 0, h: 0}
  canvasEl.setPointerCapture(ev.pointerId)
}

function onCanvasMove(ev: PointerEvent) {
  const st = dragState
  if (!st) return
  const dx = ev.clientX - st.startX
  const dy = ev.clientY - st.startY
  if (st.mode === 'marquee') {
    const box = (ev.currentTarget as HTMLElement).getBoundingClientRect()
    marquee.value = {
      x: Math.min(st.startX - box.left, ev.clientX - box.left),
      y: Math.min(st.startY - box.top, ev.clientY - box.top),
      w: Math.abs(dx),
      h: Math.abs(dy),
    }
    return
  }
  const next: Record<string, {x: number; y: number; w: number}> = {}
  for (const eid of st.ids) {
    const b = st.base[eid]
    if (!b) continue
    if (st.mode === 'move') {
      const rawY = clamp(b.y + dy / st.canvasW, 0, 0.95)
      let x = clamp(b.x + dx / st.canvasW, 0, 1 - b.w)
      let y = rawY
      if (ev.altKey) {
        // Alt 临时不吸附：完全不改坐标，也不画参考线
        snapLine.value = null
        snapLineY.value = null
      } else {
        const sx = snapX(x, b.w, st.canvasW)
        x = sx.x
        const sy = snapY(rawY, st.canvasW)
        y = sy.y
        if (st.ids.length === 1) {
          snapLine.value = sx.hit
          // 横线画在被拖块的顶边：拖动只改 mt，顶边位移就等于 dy
          snapLineY.value = sy.hit ? st.startTop + dy / zoom.value : null
        } else {
          snapLine.value = null
          snapLineY.value = null
        }
      }
      next[eid] = {x, y, w: b.w}
    }
    else next[eid] = {x: b.x, y: b.y, w: clamp(b.w + dx / st.canvasW, 0.05, 1 - b.x)}
  }
  dragOverride.value = next
}

function onCanvasUp(ev: PointerEvent) {
  const st = dragState
  dragState = null
  if (!st) return
  const canvasEl = ev.currentTarget as HTMLElement
  try {
    canvasEl.releasePointerCapture(ev.pointerId)
  } catch (e) {
    /* 指针已经释放，忽略 */
  }
  if (st.mode === 'marquee') {
    const m = marquee.value
    marquee.value = null
    if (!m || m.w < 4 || m.h < 4) return
    const box = canvasEl.getBoundingClientRect()
    const hit: string[] = []
    canvasEl.querySelectorAll('[data-bid]').forEach((node) => {
      const r = (node as HTMLElement).getBoundingClientRect()
      const bx = r.left - box.left
      const by = r.top - box.top
      if (bx < m.x + m.w && bx + r.width > m.x && by < m.y + m.h && by + r.height > m.y) {
        const bid = (node as HTMLElement).dataset.bid || ''
        if (bid) hit.push(bid)
      }
    })
    selection.value = [...new Set(hit)]
    return
  }
  snapLine.value = null
  snapLineY.value = null
  const next = dragOverride.value
  // 不清 override：applyRects 只是写文档，plan 要等预览接口回来（350ms 防抖 + 往返）。
  // 这一段时间如果按 plan 旧坐标渲染，就是"松手弹回原位、再闪到新位置"。
  // 交给 pruneOverrides()：等 plan 真追上新坐标再撤，另有 5s 兜底。
  armRelease()
  const changed = st.ids.some((eid) => {
    const b = st.base[eid]
    const n = next[eid]
    return !!n && (Math.abs(b.x - n.x) > 0.001 || Math.abs(b.y - n.y) > 0.001 || Math.abs(b.w - n.w) > 0.001)
  })
  if (!changed) return
  const write: Record<string, {x: number; y: number; w: number}> = {}
  for (const eid of st.ids) {
    const n = next[eid]
    if (n && elementById(eid)) write[eid] = n
  }
  applyRects(write)
}
</script>

<template>
<div class="canvas-bar">
 <h2>画布</h2>
 <span class="muted small">拖块改位置 · 右下手柄改宽度 · 空白处拖拽框选 · 方向键微调</span>
 <span class="zoom">
  <button class="quiet mini" @click="zoomBy(-0.1)">−</button><b>{{ Math.round(zoom * 100) }}%</b><button class="quiet mini" @click="zoomBy(0.1)">+</button>
 </span>
</div>
<div class="canvas-wrap">
 <div class="canvas" :style="{zoom}" @pointerdown="onCanvasDown" @pointermove="onCanvasMove" @pointerup="onCanvasUp" @pointercancel="onCanvasUp">
  <div v-for="row in planRows" :key="row.key" class="c-row" :class="{flex: row.blocks.length > 1}" :style="rowStyle(row.blocks)">
   <template v-for="(b, bi) in row.blocks" :key="b.id">
    <!-- B1：有 imgBox 才包定比容器；没有时下面这一支保持原来的宽度自适应，一行不改 -->
    <div v-if="b.img && b.imgBox" class="c-imgbox" :data-bid="b.id" :class="{on: selection.includes(b.id)}" :style="imgBoxStyle(b, true, rowLeft(bi, row.blocks))">
     <img class="c-img-fill" :src="b.img" alt=""/>
    </div>
    <img v-else-if="b.img !== undefined && b.img !== null" class="c-img" :data-bid="b.id" :src="b.img" :style="boxStyle(b, true, rowLeft(bi, row.blocks))" :class="{on: selection.includes(b.id)}" alt=""/>
    <div v-else-if="b.shape" class="c-shape" :data-bid="b.id" :class="{on: selection.includes(b.id)}" :style="Object.assign({}, boxStyle(b, true, rowLeft(bi, row.blocks)), shapeStyle(b.shape))"></div>
    <div v-else class="c-block" :data-bid="b.id" :class="{on: selection.includes(b.id)}" :style="boxStyle(b, true, rowLeft(bi, row.blocks))">
     <span v-if="b.notice" class="c-notice" :style="{color: (b.box && b.box.bar) || '#2E6B9E'}">{{ noticeLabel(b.notice.kind) }}</span>
     <span v-for="sid in (b.sids || [])" :key="sid" class="c-s" :style="styleForSid(sid)">{{ prefixOf(sid) }}{{ sentenceText[sid] }}</span>
     <span v-if="!(b.sids || []).length" class="c-ph">（空块，右侧加一句）</span>
     <span v-if="selection.includes(b.id)" class="rs-handle" :data-bid="b.id"></span>
    </div>
   </template>
  </div>
  <div v-for="el in pending" :key="'pending-' + el.id" class="c-pending" :data-bid="el.id" :class="{on: selection.includes(el.id)}" :style="pendingStyle(el)">
   <span class="c-pending-t">{{ pendingLabel(el) }}</span>
   <span v-if="selection.includes(el.id)" class="rs-handle" :data-bid="el.id"></span>
  </div>
  <div v-if="snapLine !== null" class="snap-line" :style="{left: (snapLine * 100) + '%'}"></div>
  <div v-if="snapLineY !== null" class="snap-line-h" :style="{top: snapLineY + 'px'}"></div>
  <div v-if="marquee" class="marquee" :style="{left: marquee.x + 'px', top: marquee.y + 'px', width: marquee.w + 'px', height: marquee.h + 'px'}"></div>
  <p v-if="!elements.length" class="empty">文档是空的，从左栏「+ 标题块 / + 正文块」开始。</p>
  <p v-else-if="!planBlocks.length" class="empty">{{ previewState === 'stale' ? '文档还有阻断项，先按右侧提示改完再编译' : '正在编译排版…' }}</p>
 </div>
</div>
</template>

<style scoped>
h2{font-size:16px;margin:0 0 6px}
.small{font-size:12px}
.mini{padding:2px 7px;font-size:12px;border-radius:6px}
.canvas-bar{display:flex;align-items:baseline;gap:10px;margin-bottom:10px}
.canvas-bar .zoom{margin-left:auto;display:flex;align-items:center;gap:6px;font-size:12px;color:#6a817f}
.canvas-bar .zoom b{font-weight:600;min-width:38px;text-align:center}
.canvas-wrap{display:flex;justify-content:center;background:#f5f8f6;border-radius:12px;padding:16px;overflow-x:auto}
.canvas{position:relative;flex:0 0 375px;width:375px;background:#fff;border-radius:14px;padding:18px 16px 26px;box-shadow:0 10px 30px #1f3a2e12;min-height:360px;touch-action:none;user-select:none}
.c-block{position:relative;box-sizing:border-box;border-radius:4px;cursor:grab;padding:1px 0}
.c-block:active{cursor:grabbing}
.c-block.on{outline:1px dashed #176b61;outline-offset:3px}
.c-s{display:block;word-break:break-word}
.c-notice{display:block;font-size:11px;line-height:1.4;font-weight:600;letter-spacing:1px;margin-bottom:4px}
.c-ph{color:#b3c2bd;font-size:13px}
.c-img{display:block;width:100%;border-radius:6px;cursor:pointer}
.c-img.on{outline:1px dashed #176b61;outline-offset:3px}
.c-imgbox{box-sizing:border-box;cursor:pointer}
.c-imgbox.on{outline:1px dashed #176b61;outline-offset:3px}
.c-img-fill{display:block;width:100%;height:100%;object-fit:cover}
.rs-handle{position:absolute;right:-5px;bottom:-5px;width:11px;height:11px;border-radius:3px;background:#176b61;border:2px solid #fff;box-shadow:0 0 0 1px #176b61;cursor:nwse-resize}
.c-shape{position:relative;box-sizing:border-box;cursor:grab;min-height:2px}
.c-shape.on{outline:1px dashed #176b61;outline-offset:3px}
.c-row{box-sizing:border-box}
.c-row.flex > *{flex:0 0 auto;min-width:0}
.snap-line{position:absolute;top:0;bottom:0;width:1px;background:#e0663a;pointer-events:none;z-index:98}
.snap-line-h{position:absolute;left:0;right:0;height:1px;background:#e0663a;pointer-events:none;z-index:98}
.marquee{position:absolute;border:1px dashed #176b61;background:#176b6114;pointer-events:none;z-index:99}
.c-pending{box-sizing:border-box;border:1px dashed #c9a227;border-radius:6px;background:#fffbf0;padding:8px 10px;cursor:grab}
.c-pending.on{outline:1px dashed #176b61;outline-offset:3px}
.c-pending-t{display:block;font-size:12px;line-height:1.5;color:#8a6100}
</style>

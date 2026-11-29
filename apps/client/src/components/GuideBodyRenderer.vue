<template>
  <view class="guide-body" :style="rootStyle">
    <template v-for="el in visibleElements" :key="el.id">
      <!-- 图片：宽度按百分比，高度自适应，保持原比例 -->
      <image v-if="el.type==='image'&&el.imageUrl" class="gl-img" :src="el.imageUrl" mode="widthFix"
        :style="elementBox(el)" :data-eid="el.id"/>
      <!-- 正文：每句一个原生 text 节点，长按可逐句复制，顺序恒等于 readingOrder -->
      <view v-else class="gl-block" :style="elementBox(el)">
        <text v-for="s in sentencesOf(el.id)" :key="s.id" class="gl-s" user-select :data-sid="s.id"
          :style="sentenceStyle(el)">{{ s.text }}</text>
      </view>
    </template>
  </view>
</template>

<script setup lang="ts">
import { computed } from 'vue'

type Rect = { x?: number | null; y?: number | null; w?: number | null; h?: number | null }
type El = {
  id: string; type?: string; role?: string; parentId?: string | null; zOrder?: number
  rect?: Rect; hStrategy?: string; styleRefIds?: string[]; inlineStyle?: Record<string, unknown>
  imageUrl?: string | null; visible?: boolean
}
type Sentence = { id: string; elementId: string; order?: number; text?: string }
type Doc = { schema?: string; elements?: El[]; sentences?: Sentence[]; styles?: Record<string, Record<string, unknown>>; readingOrder?: string[] }

const props = defineProps<{ doc: Doc | null }>()

/** 句子按 readingOrder 排；文档没给 readingOrder 时退回每句的 order 字段 */
const orderedSentences = computed<Sentence[]>(() => {
  const list = props.doc?.sentences || []
  const byId = new Map(list.map(s => [String(s.id), s]))
  const out: Sentence[] = []
  for (const id of props.doc?.readingOrder || []) {
    const s = byId.get(String(id))
    if (s) { out.push(s); byId.delete(String(id)) }
  }
  // readingOrder 漏掉的句子按 order 补在后面，避免丢内容
  const rest = [...byId.values()].sort((a, b) => Number(a.order || 0) - Number(b.order || 0))
  return out.concat(rest)
})

/** 可见元素：按 y 再按 x 排序，和画布上的阅读顺序一致 */
const visibleElements = computed<El[]>(() => {
  const els = (props.doc?.elements || []).filter(e => e && e.id && e.visible !== false)
  return els.slice().sort((a, b) => {
    const ay = Number(a.rect?.y ?? 0), by = Number(b.rect?.y ?? 0)
    if (ay !== by) return ay - by
    return Number(a.rect?.x ?? 0) - Number(b.rect?.x ?? 0)
  })
})

const rootStyle = computed(() => 'position:relative;width:100%;')

function sentencesOf(elementId: string) {
  return orderedSentences.value.filter(s => String(s.elementId) === String(elementId))
}

/** 元素外框：百分比坐标换算成左右缩进与宽度，正文高度由内容决定 */
function elementBox(el: El) {
  const r = el.rect || {}
  const x = clamp01(r.x), w = clamp01(r.w)
  const parts = [`margin-left:${(x * 100).toFixed(4)}%`, `width:${(w * 100).toFixed(4)}%`]
  if (Number.isFinite(Number(r.y))) parts.push(`margin-top:${Math.max(0, Number(r.y) * 100).toFixed(2)}%`)
  const z = Number(el.zOrder)
  if (Number.isFinite(z) && z !== 0) parts.push(`z-index:${z}`)
  return parts.join(';')
}

/** 句子样式：样式表 + 内联样式依次覆盖；字号按 px 处理，超大值按 750 设计稿折半 */
function sentenceStyle(el: El) {
  const merged: Record<string, unknown> = {}
  const refs = el.styleRefIds || []
  const styles = props.doc?.styles || {}
  for (const id of refs) Object.assign(merged, styles[id] || {})
  Object.assign(merged, el.inlineStyle || {})
  const out: string[] = ['display:block']
  const size = Number(merged.fontSize)
  if (Number.isFinite(size) && size > 0) out.push(`font-size:${size > 40 ? (size / 2) : size}px`)
  if (merged.color) out.push(`color:${String(merged.color)}`)
  const lh = Number(merged.lineHeight)
  if (Number.isFinite(lh) && lh > 0) out.push(`line-height:${lh}`)
  if (merged.fontWeight) out.push(`font-weight:${String(merged.fontWeight)}`)
  if (merged.textAlign) out.push(`text-align:${String(merged.textAlign)}`)
  if (merged.letterSpacing != null) out.push(`letter-spacing:${String(merged.letterSpacing)}`)
  if (merged.backgroundColor) out.push(`background-color:${String(merged.backgroundColor)}`)
  if (merged.textDecoration) out.push(`text-decoration:${String(merged.textDecoration)}`)
  return out.join(';')
}

function clamp01(value: unknown) {
  const n = Number(value)
  if (!Number.isFinite(n)) return 0
  return Math.min(1, Math.max(0, n))
}
</script>

<style lang="scss" scoped>
.guide-body { box-sizing: border-box; }
.gl-block { box-sizing: border-box; }
.gl-s { display: block; word-break: break-word; }
.gl-img { display: block; width: 100%; }
</style>

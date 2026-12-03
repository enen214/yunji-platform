<script setup lang="ts">
/**
 * 图层树：从上到下就是读者的阅读顺序，可拖动排序、可上下移、可删。
 * 顺序写回文档由 store.reorderBlock / moveBlock 负责（子元素 childIndex 与 zOrder 一起重排）。
 */
import {ref} from 'vue'
import {BLOCK_TYPES, SHAPE_PRESETS, type GuideEditorStore} from '../../composables/useGuideEditor'
import {GUIDE_TEMPLATES} from '../../composables/guideTemplates'

const props = defineProps<{s: GuideEditorStore}>()
const {elements, selection, busy, notice, guard, addBlock, addShape, removeBlock, moveBlock, reorderBlock, label, sentencesOf,
  setName, toggleVisible, toggleLocked, applyTemplate} = props.s

/** 图层命名：用 prompt 而不是内联输入框，避免在图层树里塞一个会抢焦点的 input。 */
function rename(el: Record<string, unknown>) {
  const next = prompt('图层名称（留空恢复默认）', String(el.name || ''))
  if (next !== null) setName(el as never, next)
}

/**
 * 套模板时是否保留已写好的文字。
 *
 * <p>默认 **不勾**：模板自带示例文案，勾上会把这些示例全被当前文字覆盖，
 * 看起来像「模板没生效」。真要换版式又不想重打，勾一下即可；丢文字也能撤销回来。</p>
 */
const keepText = ref(false)

function useTemplate(tpl: {name: string; doc: unknown}) {
  applyTemplate(JSON.parse(JSON.stringify(tpl.doc)) as never, tpl.name, keepText.value)
}

const movingId = ref('')

function pick(id: string) {
  selection.value = [id]
}

/**
 * 删除走同一个 guard：它是元素级动作，判断对象是「这一行」，
 * 所以先把选中切到目标行再问 guard（否则会拿到别的块的结论）。
 */
function del(el: Record<string, unknown>) {
  const prev = selection.value.slice()
  selection.value = [String(el.id)]
  const g = guard('removeBlock')
  if (!g.ok) {
    selection.value = prev
    notice.value = `${g.message} —— ${g.alternative}`
    return
  }
  removeBlock(el as never)
}

function dragStart(ev: DragEvent, id: string) {
  movingId.value = id
  ev.dataTransfer?.setData('text/plain', id)
}

function dropOn(targetId: string) {
  const from = movingId.value
  movingId.value = ''
  if (from) reorderBlock(from, targetId)
}
</script>

<template>
<h2>图层顺序</h2>
<p class="muted small">从上到下就是读者的阅读顺序，可拖动排序。</p>
<div class="layer-list">
 <div v-for="el in elements" :key="el.id" class="layer" :class="{on: selection.includes(el.id)}" draggable="true"
   @dragstart="dragStart($event, el.id)" @dragover.prevent @drop.prevent="dropOn(el.id)" @click="pick(el.id)">
  <span class="grip">⋮⋮</span>
  <span class="layer-name" :title="label(el)" @dblclick.stop="rename(el)">{{ label(el) }}</span>
  <span v-if="el.visible === false" class="tag">隐</span>
  <span v-if="el.locked" class="tag">锁</span>
  <span class="layer-type">{{ el.type }}</span>
  <button class="quiet mini" :disabled="busy" :title="el.visible === false ? '显示' : '隐藏'" @click.stop="toggleVisible(el)">{{ el.visible === false ? '◌' : '◉' }}</button>
  <button class="quiet mini" :disabled="busy" :title="el.locked ? '解锁' : '锁定'" @click.stop="toggleLocked(el)">{{ el.locked ? '🔒' : '🔓' }}</button>
  <button class="quiet mini" :disabled="busy" @click.stop="moveBlock(el, -1)">↑</button>
  <button class="quiet mini" :disabled="busy" @click.stop="moveBlock(el, 1)">↓</button>
  <button class="danger mini" :disabled="busy" @click.stop="del(el)">×</button>
 </div>
</div>
<p v-if="!elements.length" class="muted small">还没有块，先在下面加一个。</p>
<div class="actions add-row">
 <button v-for="t in BLOCK_TYPES" :key="t.v" class="quiet" :disabled="busy" @click="addBlock(t.v)">+ {{ t.n }}</button>
</div>

<h3>素材</h3>
<p class="muted small">内置形状，点一下进画布，不依赖外部图片。插进去可拖、可改色。</p>
<div class="actions add-row">
 <button v-for="p in SHAPE_PRESETS" :key="p.kind" class="quiet" :disabled="busy" @click="addShape(p)">{{ p.n }}</button>
</div>

<h3>模板</h3>
<p class="muted small">整篇替换版式，按顺序保留已写好的文字。</p>
<label class="keep"><input type="checkbox" v-model="keepText"/> 保留我写的文字（默认用模板示例文案）</label>
<div class="tpl-list">
 <button v-for="t in GUIDE_TEMPLATES" :key="t.id" class="quiet tpl" :disabled="busy" @click="useTemplate(t)">
  <b>{{ t.name }}</b><span class="muted small">{{ t.hint }}</span>
 </button>
</div>
</template>

<style scoped>
h2{font-size:16px;margin:0 0 6px}
.small{font-size:12px}
.mini{padding:2px 7px;font-size:12px;border-radius:6px}
.layer-list{display:flex;flex-direction:column;gap:6px;margin:10px 0}
.layer{display:flex;align-items:center;gap:4px;padding:7px 8px;border:1px solid #e2ece8;border-radius:9px;background:#fff;cursor:pointer}
.layer .mini{padding:1px 5px;font-size:11px;line-height:1.4}
.layer.on{border-color:#176b61;box-shadow:0 0 0 2px #176b6120}
.layer-name{flex:1 1 auto;min-width:64px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-size:13px}
.layer-type{display:none}
.grip{color:#9fb3ad;cursor:grab;letter-spacing:-2px}
.add-row{margin-top:8px;flex-wrap:wrap}
h3{font-size:14px;margin:16px 0 4px}
.tag{font-size:11px;color:#8a6100;background:#fff7e6;border-radius:4px;padding:0 4px}
.tpl-list{display:flex;flex-direction:column;gap:6px}
.keep{display:flex;align-items:center;gap:6px;font-size:12px;color:#4a6459;margin:4px 0 6px}
.tpl{display:flex;flex-direction:column;align-items:flex-start;text-align:left;line-height:1.4;padding:8px 10px}
</style>

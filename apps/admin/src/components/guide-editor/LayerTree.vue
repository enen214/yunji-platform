<script setup lang="ts">
/**
 * 图层树：从上到下就是读者的阅读顺序，可拖动排序、可上下移、可删。
 * 顺序写回文档由 store.reorderBlock / moveBlock 负责（子元素 childIndex 与 zOrder 一起重排）。
 */
import {ref} from 'vue'
import {BLOCK_TYPES, type GuideEditorStore} from '../../composables/useGuideEditor'

const props = defineProps<{s: GuideEditorStore}>()
const {elements, selection, busy, notice, guard, addBlock, removeBlock, moveBlock, reorderBlock, label, sentencesOf} = props.s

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
  <span class="layer-name" :title="label(el)">{{ label(el) }}</span>
  <span class="layer-type">{{ el.type }}</span>
  <button class="quiet mini" :disabled="busy" @click.stop="moveBlock(el, -1)">↑</button>
  <button class="quiet mini" :disabled="busy" @click.stop="moveBlock(el, 1)">↓</button>
  <button class="danger mini" :disabled="busy" @click.stop="del(el)">×</button>
 </div>
</div>
<p v-if="!elements.length" class="muted small">还没有块，先在下面加一个。</p>
<div class="actions add-row">
 <button v-for="t in BLOCK_TYPES" :key="t.v" class="quiet" :disabled="busy" @click="addBlock(t.v)">+ {{ t.n }}</button>
</div>
</template>

<style scoped>
h2{font-size:16px;margin:0 0 6px}
.small{font-size:12px}
.mini{padding:2px 7px;font-size:12px;border-radius:6px}
.layer-list{display:flex;flex-direction:column;gap:6px;margin:10px 0}
.layer{display:flex;align-items:center;gap:6px;padding:8px;border:1px solid #e2ece8;border-radius:9px;background:#fff;cursor:pointer}
.layer.on{border-color:#176b61;box-shadow:0 0 0 2px #176b6120}
.layer-name{flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-size:13px}
.layer-type{display:none}
.grip{color:#9fb3ad;cursor:grab;letter-spacing:-2px}
.add-row{margin-top:8px}
</style>

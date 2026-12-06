<script setup lang="ts">
/**
 * 编辑器骨架：标题条 + 工具栏 + 提示条 + 三栏网格。
 *
 * 约定（方案 §2）：骨架**不 import 任何面板实现**，五个面板都通过插槽注入。
 * 布局类（.ge-grid / .ge-col）留在这里，视觉样式各自带回自己的组件，
 * 这样面板既能在页面里用，也能被单独挂到别处。
 */
import {computed, nextTick, ref, watch} from 'vue'
import {guardHint, type GuardAction, type GuardResult} from '../../composables/useArticleGuard'

const props = defineProps<{
  title: string
  busy: boolean
  dirty: boolean
  draftSaved: boolean
  loaded: boolean
  canUndo: boolean
  canRedo: boolean
  error: string
  notice: string
  conflict: boolean
  splitInfo: {before: number; after: number} | null
  /** B4 主题：green/ink/warm/blue，缺省 green。切换只写文档根一个字段。 */
  themeId: string
  /** B6 导出中：下拉置灰并显示「导出中…」。 */
  exporting: boolean
  /** 七个写入口共用同一个判断（差距清单第 3 条），骨架只消费结果，不自己写条件。 */
  guard: (action: GuardAction) => GuardResult
}>()

const emit = defineEmits<{
  (e: 'back'): void
  (e: 'undo'): void
  (e: 'redo'): void
  (e: 'validate'): void
  (e: 'split'): void
  (e: 'preview'): void
  (e: 'save'): void
  (e: 'publish'): void
  (e: 'reload'): void
  (e: 'theme', value: string): void
  (e: 'export', format: 'png' | 'pdf'): void
}>()

/** 导出下拉：选完立刻回到占位项，否则同一个格式没法连点第二次。 */
function onExport(ev: Event) {
  const el = ev.target as HTMLSelectElement
  const format = el.value
  el.value = ''
  if (format === 'png' || format === 'pdf') emit('export', format)
}

const draftHint = computed(() => {
  if (!props.draftSaved) return ''
  const s = props.splitInfo
  const cut = s && s.after !== s.before ? `；发布后句子会切为 ${s.after} 句（当前 ${s.before} 句）` : ''
  return `草稿未发布：读者端仍是上一版${cut}`
})

/** 禁用态第三档「只读提示」：不只是置灰，而是把替代路径摆在明面上（409 冲突出在这儿）。 */
const blockNote = computed(() => {
  const g = props.guard('publish')
  const base = !g.ok && g.tier === 'hint' ? `现在不能发布：${g.message} —— ${g.alternative}` : ''
  // 冲突时连「继续编辑」也要提醒：改动本身不会报错，只会在保存时再撞一次 409，
  // 那种"改了半天白改"比直接拦住更伤人。
  if (props.conflict) {
    return (base ? base + ' ' : '') + '此时在编辑器里的改动不会保存（本地文档是旧版本），建议先重载。'
  }
  return base
})

/**
 * 「保存草稿」隐藏档（已存且无改动）会把按钮从 DOM 里摘掉。
 * 如果恰好是键盘点完保存、焦点还在那个按钮上，焦点会掉回 body，
 * 下一次 Tab 从页面开头重新数——所以隐藏时把焦点交给「发布」，那是此时唯一有意义的下一步动作。
 */
const publishRef = ref<HTMLButtonElement | null>(null)
const saveHidden = computed(() => props.guard('saveDraft').tier === 'hide')
watch(saveHidden, async (hidden) => {
  if (!hidden) return
  await nextTick()
  const active = document.activeElement
  if (!active || active === document.body) publishRef.value?.focus()
})
</script>

<template>
<section class="ge">
 <div class="title-row">
  <div>
   <h1>自由排版 · {{ title || '攻略' }}</h1>
   <p class="muted">正文每句是独立的原生文本节点，读者可逐句长按复制。「保存草稿」只进草稿区，读者看不到；「发布」才按标点切句固化并上线。</p>
  </div>
  <button class="quiet" :disabled="busy" @click="$emit('back')">返回列表</button>
 </div>
 <!-- 工具栏单独一行并分组：编辑动作 / 检查动作 / 提交动作，三组互不混排，1280 宽也不折行 -->
 <div class="ge-tools" role="toolbar" aria-label="编辑器工具栏">
  <div class="tool-group" role="group" aria-label="编辑">
   <button class="quiet" :disabled="busy || !canUndo" @click="$emit('undo')">撤销</button>
   <button class="quiet" :disabled="busy || !canRedo" @click="$emit('redo')">重做</button>
  </div>
  <span class="tool-sep" aria-hidden="true"></span>
  <!-- B4 主题：一次换色只改文档根 themeId，元素上的 token 由编译期解析成 hex -->
  <div class="tool-group" role="group" aria-label="主题">
   <label class="theme-pick">主题
    <select :value="themeId" :disabled="busy" @change="$emit('theme', ($event.target as HTMLSelectElement).value)">
     <option value="green">墨绿（默认）</option>
     <option value="ink">墨黑</option>
     <option value="warm">赭石</option>
     <option value="blue">靛青</option>
    </select>
   </label>
  </div>
  <span class="tool-sep" aria-hidden="true"></span>
  <div class="tool-group" role="group" aria-label="检查">
   <button class="secondary" :aria-disabled="!guard('validate').ok" :title="guardHint(guard('validate'))" @click="$emit('validate')">校验</button>
   <button class="secondary" :aria-disabled="!guard('split').ok" :title="guardHint(guard('split'))" @click="$emit('split')">按标点重切</button>
   <button class="secondary" :aria-disabled="!guard('preview').ok" :title="guardHint(guard('preview'))" @click="$emit('preview')">预览</button>
  </div>
  <div class="tool-spacer"></div>
  <div class="tool-group" role="group" aria-label="提交">
   <button v-if="guard('saveDraft').tier !== 'hide'" class="quiet" :aria-disabled="!guard('saveDraft').ok" :title="guardHint(guard('saveDraft'))" @click="$emit('save')">{{ draftSaved && !dirty ? '草稿已存' : '保存草稿' }}</button>
   <button ref="publishRef" class="primary" :aria-disabled="!guard('publish').ok" :title="guardHint(guard('publish'))" @click="$emit('publish')">{{ busy ? '处理中…' : '发布' }}</button>
  </div>
  <!-- B6 导出：放在提交组之后，自成一组，不动上面三组的结构 -->
  <div class="tool-group" role="group" aria-label="导出">
   <label class="export-pick">导出
    <select :disabled="exporting || busy" @change="onExport($event)">
     <option value="" disabled selected>{{ exporting ? '导出中…' : '选择格式' }}</option>
     <option value="png">长图 PNG</option>
     <option value="pdf">PDF</option>
    </select>
   </label>
  </div>
 </div>
 <p class="error" role="alert">{{ error }}<button v-if="conflict" class="quiet reload" @click="$emit('reload')">载入最新版本（放弃本地改动）</button></p>
 <p role="status">{{ notice }}</p>
 <p v-if="draftHint" class="draft-hint">{{ draftHint }}</p>
 <p v-if="blockNote" class="block-note">{{ blockNote }}</p>

 <div class="ge-grid">
  <div class="panel ge-col"><slot name="layers"/></div>
  <div class="panel ge-col canvas-col"><slot name="canvas"/></div>
  <div class="panel ge-col"><slot name="property"/></div>
 </div>

 <slot name="findings"/>
</section>
</template>

<style scoped>
.ge-grid{display:grid;grid-template-columns:300px minmax(340px,1fr) 330px;gap:18px;align-items:start}
.ge-col{max-height:calc(100vh - 210px);overflow:auto}
.canvas-col{overflow:visible}
.actions button[aria-disabled='true'],.ge-tools button[aria-disabled='true']{opacity:.45;cursor:not-allowed}
.ge-tools{display:flex;align-items:center;gap:10px;flex-wrap:nowrap;margin:2px 0 12px;padding:8px 10px;background:#fff;border:1px solid #e3ece7;border-radius:12px;overflow-x:auto}
.tool-group{display:flex;align-items:center;gap:6px;flex:0 0 auto}
.tool-group button{white-space:nowrap}
.theme-pick,.export-pick{display:flex;align-items:center;gap:6px;font-size:13px;color:#3d514a;white-space:nowrap}
.theme-pick select,.export-pick select{padding:4px 6px;border-radius:8px;border:1px solid #dbe6e0;background:#fff;font-size:13px}
.tool-sep{width:1px;height:20px;background:#e3ece7;flex:0 0 auto}
.tool-spacer{flex:1 1 auto}
.reload{margin-left:10px;padding:2px 8px;font-size:12px;border-radius:6px}
.block-note{margin:2px 0 10px;padding:7px 10px;border-radius:8px;background:#fdf0f0;border:1px solid #f0c9c9;color:#8a2b2b;font-size:13px}
.draft-hint{margin:2px 0 10px;padding:7px 10px;border-radius:8px;background:#fff7e6;border:1px solid #f0d9a8;color:#8a6100;font-size:13px}
@media(max-width:1200px){.ge-grid{grid-template-columns:1fr}.ge-col{max-height:none}}
</style>

<script setup lang="ts">
/**
 * 攻略自由排版编辑器（路由视图）。
 *
 * 这里只做三件事：建状态中心、把五个面板塞进 EditorShell 的插槽、绑方向键。
 * 具体面板实现分别在 components/guide-editor/ 下，互不 import。
 */
import {onBeforeUnmount, onMounted} from 'vue'
import {useRoute, useRouter} from 'vue-router'
import {useGuideEditor} from '../composables/useGuideEditor'
import type {GuardAction} from '../composables/useArticleGuard'
import EditorShell from '../components/guide-editor/EditorShell.vue'
import LayerTree from '../components/guide-editor/LayerTree.vue'
import GuideCanvas from '../components/guide-editor/GuideCanvas.vue'
import PropertyPanel from '../components/guide-editor/PropertyPanel.vue'
import PublishPanel from '../components/guide-editor/PublishPanel.vue'

const route = useRoute()
const router = useRouter()
const s = useGuideEditor(() => String(route.params.id || ''))
const {title, busy, dirty, draftSaved, loaded, canUndo, canRedo, error, notice, splitInfo, preview, conflict, exporting} = s

/**
 * 入口只消费 guard 的结论：不放行就只写一句原因 + 替代路径，绝不执行。
 * 按钮已经按同一结论置灰，这里是第二道——键盘/脚本触发也进不去。
 */
function run(action: GuardAction, fn: () => void) {
  const g = s.guard(action)
  if (!g.ok) {
    notice.value = `${g.message} —— ${g.alternative}`
    return
  }
  fn()
}

function openPreview() {
  run('preview', () => {
    preview.value = true
  })
}

/**
 * 切主题：只改文档根一个字段（元素上的「主题色」token 由编译期解析成 hex）。
 * 必须说清一句——手填的具体颜色不会跟着变，否则运营会以为主题坏了。
 */
function onTheme(v: string) {
  s.setTheme(v)
  notice.value = '主题已切换：只有选了「主题色」的颜色会跟着变，手填的具体颜色不受影响。'
}

/**
 * 方向键微调：选中块时 1% 步进，按住 shift 5%。
 *
 * 以下三种情况必须放手，否则会「悄悄改文档」：
 * 1. 焦点在表单里（INPUT/TEXTAREA/SELECT/contenteditable）——方向键是给光标用的；
 * 2. 焦点在按钮上——点完工具栏按钮焦点就留在按钮上，这时按 ←/→ 会把它自己拖着走 1%，
 *    用户看不出发生了什么，却已经置 dirty、进了撤销栈，guard 也管不到（它不是按钮动作）；
 * 3. 弹层打开时（预览 / 校验结果）——画布被盖住，改的是看不见的东西。
 * 另外 ev.defaultPrevented 说明别的处理器已经处理过，不抢。
 */
function onKey(ev: KeyboardEvent) {
  if (ev.defaultPrevented || ev.metaKey || ev.ctrlKey || ev.altKey) return
  const el = ev.target as HTMLElement | null
  const tag = el?.tagName || ''
  if (['INPUT', 'TEXTAREA', 'SELECT', 'BUTTON', 'A'].includes(tag)) return
  if (el?.isContentEditable) return
  if (el?.closest?.('[contenteditable="true"],[role="dialog"]')) return
  if (preview.value || s.check.value) return
  const step = ev.shiftKey ? 5 : 1
  if (ev.key === 'ArrowLeft') {
    s.nudge(-step / 100, 0)
    ev.preventDefault()
  } else if (ev.key === 'ArrowRight') {
    s.nudge(step / 100, 0)
    ev.preventDefault()
  } else if (ev.key === 'ArrowUp') {
    s.nudge(0, -step / 100)
    ev.preventDefault()
  } else if (ev.key === 'ArrowDown') {
    s.nudge(0, step / 100)
    ev.preventDefault()
  }
}

onMounted(() => {
  void s.load()
  window.addEventListener('keydown', onKey)
})
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))
</script>

<template>
<EditorShell
  :title="title" :busy="busy" :dirty="dirty" :draft-saved="draftSaved" :loaded="loaded"
  :can-undo="canUndo" :can-redo="canRedo" :error="error" :notice="notice" :split-info="splitInfo" :conflict="conflict"
  :theme-id="String(s.doc.value.themeId || 'green')"
  :exporting="exporting"
  :guard="s.guard"
  @back="router.push('/articles')" @undo="s.undo()" @redo="s.redo()"
  @validate="run('validate', () => s.validate())"
  @split="run('split', () => s.splitByPunctuation())" @preview="openPreview()"
  @theme="onTheme"
  @export="s.exportGuide($event)"
  @save="run('saveDraft', () => s.saveDraft())" @publish="run('publish', () => s.publish())" @reload="s.reloadAfterConflict()">
  <template #layers><LayerTree :s="s"/></template>
  <template #canvas><GuideCanvas :s="s"/></template>
  <template #property><PropertyPanel :s="s"/></template>
  <template #findings><PublishPanel :s="s"/></template>
</EditorShell>
</template>

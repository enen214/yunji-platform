<script setup lang="ts">
/**
 * 属性面板：改的都是「这一块的坐标 / 内联样式 / 句子」，写入一律经 store.withHistory，
 * 保证画布、图层、撤销三者始终同步。
 */
import {NUM_STYLE, pct, type GuideEditorStore} from '../../composables/useGuideEditor'

const props = defineProps<{s: GuideEditorStore}>()
const {
  selected, current, selection, selectedSentences, busy, withHistory, focusField,
  setStyle, setSentenceText, addSentence, removeSentence, moveSentence, styleOf,
} = props.s

function numInput(ev: Event) {
  return Number((ev.target as HTMLInputElement).value)
}

/** 校验面板点了「定位」之后，高亮对应的那个输入（focusField 形如 elements[e_3].rect.x）。 */
function hl(suffix: string) {
  return !!focusField.value && focusField.value.endsWith(suffix)
}
</script>

<template>
<h2>属性</h2>
<p v-if="!selected" class="muted">先在画布或图层里选中一个块。</p>
<template v-if="selected">
 <p class="badge">{{ selected.type }} · {{ selected.id }}</p>
 <p v-if="selection.length > 1" class="muted small">已选 {{ selection.length }} 个块：拖动会整体移动，下面属性只改第一个。</p>
 <div class="form-grid">
  <label :class="{hl: hl('rect.x')}">左缩进 %<input type="number" min="0" max="100" step="1" :value="Math.round(pct(current.rect?.x) * 100)" @change="withHistory(() => { current.rect = Object.assign({}, current.rect, {x: numInput($event) / 100}) })"/></label>
  <label :class="{hl: hl('rect.w')}">宽度 %<input type="number" min="2" max="100" step="1" :value="Math.round(pct(current.rect?.w, 1) * 100)" @change="withHistory(() => { current.rect = Object.assign({}, current.rect, {w: numInput($event) / 100}) })"/></label>
  <label :class="{hl: hl('rect.y')}">上间距 %<input type="number" min="0" max="100" step="1" :value="Math.round(pct(current.rect?.y) * 100)" @change="withHistory(() => { current.rect = Object.assign({}, current.rect, {y: numInput($event) / 100}) })"/></label>
 </div>
 <label v-if="selected.type === 'image'" :class="{hl: hl('imageUrl')}">图片地址（只允许 https）
  <input type="url" :value="selected.imageUrl || ''" placeholder="https://" @change="withHistory(() => { current.imageUrl = ($event.target as HTMLInputElement).value.trim() })"/>
 </label>
 <p class="muted small">位置/宽度/上间距按画布百分比算；字号按 375 宽填写（编辑器与手机同用 px，所见即所得）。</p>
 <div class="form-grid">
  <label v-for="f in NUM_STYLE" :key="f.k" :class="{hl: hl('inlineStyle.' + f.k)}">{{ f.n }}
   <input type="number" :min="f.min" :max="f.max" :step="f.step" :value="styleOf(current)[f.k] ?? ''" @change="setStyle(current, f.k, ($event.target as HTMLInputElement).value === '' ? '' : numInput($event))"/>
  </label>
  <label :class="{hl: hl('inlineStyle.fontWeight')}">字重<select :value="String(styleOf(current).fontWeight || '')" @change="setStyle(current, 'fontWeight', ($event.target as HTMLSelectElement).value)"><option value="">默认</option><option value="400">400</option><option value="600">600</option></select></label>
  <label :class="{hl: hl('inlineStyle.textAlign')}">对齐<select :value="String(styleOf(current).textAlign || '')" @change="setStyle(current, 'textAlign', ($event.target as HTMLSelectElement).value)"><option value="">默认</option><option value="left">左</option><option value="center">中</option><option value="right">右</option></select></label>
  <label :class="{hl: hl('inlineStyle.color')}">文字颜色<input type="color" :value="String(styleOf(current).color || '#333333')" @change="setStyle(current, 'color', ($event.target as HTMLInputElement).value)"/></label>
  <label :class="{hl: hl('inlineStyle.backgroundColor')}">背景色<input type="color" :value="String(styleOf(current).backgroundColor || '#FFFFFF')" @change="setStyle(current, 'backgroundColor', ($event.target as HTMLInputElement).value)"/></label>
 </div>
 <div v-if="styleOf(current).backgroundColor" class="actions">
  <button class="quiet" :disabled="busy" @click="setStyle(current, 'backgroundColor', '')">去掉背景色</button>
 </div>

 <template v-if="selected.type !== 'image'">
  <h3>正文句子（{{ selectedSentences.length }}）</h3>
  <p class="muted small">一句一行，顺序即阅读顺序。</p>
  <div v-for="(s, i) in selectedSentences" :key="s.id" class="s-row">
   <textarea rows="2" :value="s.text" maxlength="2000" @change="setSentenceText(s, ($event.target as HTMLTextAreaElement).value)"/>
   <div class="s-ops">
    <button class="quiet mini" :disabled="busy || i === 0" @click="moveSentence(s, -1)">↑</button>
    <button class="quiet mini" :disabled="busy || i === selectedSentences.length - 1" @click="moveSentence(s, 1)">↓</button>
    <button class="danger mini" :disabled="busy" @click="removeSentence(s)">删除</button>
   </div>
  </div>
  <button class="quiet" :disabled="busy" @click="addSentence(current)">+ 加一句</button>
 </template>
</template>
</template>

<style scoped>
h2{font-size:16px;margin:0 0 6px}
h3{font-size:14px;margin:20px 0 6px}
.small{font-size:12px}
.mini{padding:2px 7px;font-size:12px;border-radius:6px}
.s-row{display:flex;gap:6px;align-items:flex-start;margin-bottom:8px}
.s-row textarea{flex:1;font-size:13px;line-height:1.5}
.s-ops{display:flex;flex-direction:column;gap:4px}
input[type=color]{height:34px;padding:2px;border-radius:7px}
/* 校验面板点「定位」后闪一下对应输入：不用文字说明，眼睛直接看到是哪个字段 */
label.hl{background:#fff7e6;border-radius:8px;box-shadow:0 0 0 2px #f0c36d inset}
label.hl input,label.hl select{outline:2px solid #f0a500}
</style>

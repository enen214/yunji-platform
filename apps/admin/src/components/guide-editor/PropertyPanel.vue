<script setup lang="ts">
/**
 * 属性面板：改的都是「这一块的坐标 / 内联样式 / 句子」，写入一律经 store.withHistory，
 * 保证画布、图层、撤销三者始终同步。
 */
import {ref} from 'vue'
import {NUM_STYLE, pct, type GuideEditorStore} from '../../composables/useGuideEditor'

const props = defineProps<{s: GuideEditorStore}>()
const {
  selected, current, selection, selectedSentences, busy, withHistory, focusField,
  setStyle, setSentenceText, addSentence, removeSentence, moveSentence, styleOf, toggleLocked,
  elements, notice, groupWithPrev, ungroup,
} = props.s

function numInput(ev: Event) {
  return Number((ev.target as HTMLInputElement).value)
}

/** 底色预设：只给几种常用的，避免运营在调色盘里乱选导致整篇花掉。 */
const CARD_COLORS = [
  {v: '#FFFFFF', n: '纯白'},
  {v: '#F7FAF8', n: '浅灰绿'},
  {v: '#F2F7F4', n: '浅绿'},
  {v: '#FFFBF2', n: '米白'},
  {v: '#1F3A2E', n: '墨绿（深底）'},
]
const RADII = [0, 4, 8, 12, 16, 20]
const PADS = [0, 8, 12, 16, 20]

/**
 * B4 主题色 token：选了它，颜色就跟着文档主题走（编译期按 themeId 换成 hex）。
 * 这四个之外的颜色仍然是字面 hex，换主题不会动它们——这正是「自定义色」该有的行为。
 */
const THEME_TOKENS = [
  {v: 'accent', n: '主题·强调'},
  {v: 'accentSoft', n: '主题·浅底'},
  {v: 'text', n: '主题·正文'},
  {v: 'muted', n: '主题·次要'},
  {v: 'bg', n: '主题·页底'},
  {v: 'surface', n: '主题·卡片'},
]

/** 当前值若正好是某个 token，下拉回显 token；否则回显「自定义」（=字面色）。 */
function tok(el: Record<string, any> | null, key: string) {
  const v = String(docVal(el, key, ''))
  return THEME_TOKENS.some(t => t.v === v) ? v : ''
}

/** 一键套一组档位（写的是档位值，不是 CSS；CSS 由编译器单点翻译）。 */
function applyCardPreset(kind: 'card' | 'tip' | 'none') {
  const sets: Record<string, string | number> =
    kind === 'card'
      ? {boxBg: 'surface', boxRadius: 12, boxPad: 14, boxShadow: 2, boxBorder: 1, boxBorderColor: 'accentSoft', boxOpacity: ''}
      : kind === 'tip'
        ? {boxBg: 'accentSoft', boxRadius: 8, boxPad: 12, boxShadow: '', boxBorder: 1, boxBorderColor: 'accentSoft', boxOpacity: ''}
        : {boxBg: '', boxRadius: '', boxPad: '', boxShadow: '', boxBorder: '', boxBorderColor: '', boxOpacity: ''}
  const el = selected.value
  if (!el) return
  for (const [k, v] of Object.entries(sets)) setStyle(el, k, v)
}

/** 校验面板点了「定位」之后，高亮对应的那个输入（focusField 形如 elements[e_3].rect.x）。 */
function hl(suffix: string) {
  return !!focusField.value && focusField.value.endsWith(suffix)
}

/**
 * 面板回显用：档位类字段（字体 / 描边 / 阴影 / 缩进 / 提示块）只从面板写进 inlineStyle，
 * 但 plan 里它们已经被翻译成 CSS（"kai" → "Kaiti SC",KaiTi,serif；1 → "1em"），
 * 拿 plan 的值回显会让下拉永远停在「默认」。所以这几个字段直接读文档的 inlineStyle。
 */
function docVal(el: Record<string, any> | null, key: string, fallback: string | number) {
  const v = (el && el.inlineStyle ? el.inlineStyle[key] : undefined)
  return v === undefined || v === null || v === '' ? fallback : v
}

/** 一键「带描边的标题」：字号放大到 30 + 描边 2 档；存的仍是档位，CSS 由编译器翻译。 */
function applyOutlineTitle() {
  const el = selected.value
  if (!el) return
  setStyle(el, 'fontSize', 30)
  setStyle(el, 'textStroke', 2)
}

/* ---------------- B3 分栏 ---------------- */

/** 当前块是否真的在一行里（同组 ≥ 2 块才算；孤块的 colGroup 编译时会被忽略）。 */
function columnMode(): string {
  const group = String(current.value?.inlineStyle?.colGroup || '').trim()
  if (!group) return ''
  const count = elements.value.filter((e: Record<string, any>) => String(e.inlineStyle?.colGroup || '').trim() === group).length
  return count >= 2 ? 'group' : ''
}

function onColumnChange(ev: Event) {
  const value = (ev.target as HTMLSelectElement).value
  if (value === 'prev') groupWithPrev(current.value)
  else if (value === 'clear') ungroup(current.value)
}

/* ---------------- B1 上传裁切 ---------------- */

const cropBusy = ref(false)

function loadImage(url: string, cors: boolean): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image()
    if (cors) img.crossOrigin = 'anonymous'
    img.onload = () => resolve(img)
    img.onerror = () => reject(new Error('load'))
    img.src = url
  })
}

function toJpeg(canvas: HTMLCanvasElement): Promise<Blob> {
  return new Promise((resolve, reject) => {
    try {
      canvas.toBlob((blob) => (blob ? resolve(blob) : reject(new Error('tainted'))), 'image/jpeg', 0.9)
    } catch (e) {
      // 画布被跨域图片污染时 toBlob 会直接抛 SecurityError
      reject(new Error('tainted'))
    }
  })
}

/** 圆形头像固定 1:1：比例下拉直接显示 1:1 并禁用。 */
function isCircleImage(): boolean {
  return String(docVal(current.value, 'imgShape', 'none')) === 'circle'
}

/** 裁切比例：圆形头像固定 1:1，其余按 imgRatio（没选比例按 1:1 居中裁）。 */
function cropRatio(): number {
  if (isCircleImage()) return 1
  const match = /^(\d+(?:\.\d+)?):(\d+(?:\.\d+)?)$/.exec(String(docVal(current.value, 'imgRatio', '') || ''))
  return match ? Number(match[1]) / Number(match[2]) : 1
}

/**
 * 按当前比例居中裁切，裁完直接下载到本地；失败原因写进 notice，不弹 alert。
 *
 * 为什么不「上传后替换地址」：本系统 POST /api/v1/admin/files 只返回文件 id，没有公开 URL，
 * 而 imageUrl 只认 https 外链。硬做会出现「换了地址但图打不开」，所以这里只交付裁好的文件。
 */
async function cropCenter() {
  const el = selected.value
  if (!el || !el.imageUrl || cropBusy.value) return
  cropBusy.value = true
  try {
    let img: HTMLImageElement
    try {
      img = await loadImage(String(el.imageUrl), true)
    } catch (e) {
      // 带 crossOrigin 加载失败：再用普通方式探一次，能显示说明是跨域不允许读像素
      try {
        await loadImage(String(el.imageUrl), false)
      } catch (e2) {
        throw new Error('load')
      }
      throw new Error('cors')
    }
    const ratio = cropRatio()
    const iw = img.naturalWidth
    const ih = img.naturalHeight
    if (!iw || !ih) throw new Error('load')
    const sw = iw / ih > ratio ? ih * ratio : iw
    const sh = iw / ih > ratio ? ih : iw / ratio
    const canvas = document.createElement('canvas')
    canvas.width = Math.max(1, Math.round(sw))
    canvas.height = Math.max(1, Math.round(sh))
    const g = canvas.getContext('2d')
    if (!g) throw new Error('load')
    g.drawImage(img, (iw - sw) / 2, (ih - sh) / 2, sw, sh, 0, 0, canvas.width, canvas.height)
    const blob = await toJpeg(canvas)
    const name = `guide-crop-${canvas.width}x${canvas.height}.jpg`
    const href = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = href
    a.download = name
    a.click()
    setTimeout(() => URL.revokeObjectURL(href), 4000)
    notice.value = `已裁成 ${canvas.width}×${canvas.height} 并下载为 ${name}。上传到图床后，把 https 地址填到上面的「图片地址」。`
  } catch (e) {
    const code = e instanceof Error ? e.message : ''
    if (code === 'cors' || code === 'tainted') {
      notice.value = '这张图不允许跨域读取，无法在浏览器里裁切，请先另存再上传。'
    } else {
      notice.value = '图片加载失败或无法裁切，先确认地址能直接打开（只允许 https）。'
    }
  } finally {
    cropBusy.value = false
  }
}
</script>

<template>
<h2>属性</h2>
<p v-if="!selected" class="muted">先在画布或图层里选中一个块。</p>
<template v-if="selected">
 <div v-if="selected.locked" class="lock-bar">
  <span>🔒 这块已锁定：画布点得中拖不动，下面的数值也改不了。</span>
  <button class="quiet mini" :disabled="busy" @click="toggleLocked(selected)">解锁</button>
 </div>
 <!--
  inert 不只是"点不动"：它让子树的输入框不可聚焦、不可用键盘 Tab 进入。
  只用 pointer-events:none 的话，Tab 键照样能聚焦到输入框并改值，绕开文档层的锁定守卫。
  inert 是布尔属性（存在即生效），所以关闭时必须给 undefined 而不是 false。
 -->
 <div :class="{lockedBody: selected.locked}" :inert="selected.locked" :aria-disabled="selected.locked ? 'true' : undefined">
 <p class="badge">{{ selected.type }} · {{ selected.id }}</p>
 <p v-if="selection.length > 1" class="muted small">已选 {{ selection.length }} 个块：拖动会整体移动，下面属性只改第一个。</p>
 <div class="form-grid">
  <label :class="{hl: hl('rect.x')}">左缩进 %<input type="number" min="0" max="100" step="1" :value="Math.round(pct(current.rect?.x) * 100)" @change="withHistory(() => { current.rect = Object.assign({}, current.rect, {x: numInput($event) / 100}) })"/></label>
  <label :class="{hl: hl('rect.w')}">宽度 %<input type="number" min="2" max="100" step="1" :value="Math.round(pct(current.rect?.w, 1) * 100)" @change="withHistory(() => { current.rect = Object.assign({}, current.rect, {w: numInput($event) / 100}) })"/></label>
  <label :class="{hl: hl('rect.y')}">上间距 %<input type="number" min="0" max="100" step="1" :value="Math.round(pct(current.rect?.y) * 100)" @change="withHistory(() => { current.rect = Object.assign({}, current.rect, {y: numInput($event) / 100}) })"/></label>
 </div>
 <!-- B3 分栏：一行最多两栏，靠 colGroup/colOrder 表达；编译时连续同组才生效 -->
 <div class="form-grid">
  <label>分栏<select :value="columnMode()" @change="onColumnChange"><option value="">独占一行</option><option v-if="columnMode() === 'group'" value="group">已并排（一行两栏）</option><option value="prev">与上一块并排</option><option value="clear">取消本行分栏</option></select></label>
 </div>
 <label v-if="selected.type === 'image'" :class="{hl: hl('imageUrl')}">图片地址（只允许 https）
  <input type="url" :value="selected.imageUrl || ''" placeholder="https://" @change="withHistory(() => { current.imageUrl = ($event.target as HTMLInputElement).value.trim() })"/>
 </label>
 <!-- B1 图片按比例裁切：只存枚举；plan 里的 img 仍是字符串，裁切信息走 imgBox -->
 <div v-if="selected.type === 'image'" class="form-grid">
  <label :class="{hl: hl('inlineStyle.imgShape')}">形状<select :value="String(docVal(current, 'imgShape', 'none'))" @change="setStyle(current, 'imgShape', ($event.target as HTMLSelectElement).value === 'circle' ? 'circle' : '')"><option value="none">方形</option><option value="circle">圆形头像</option></select></label>
  <label :class="{hl: hl('inlineStyle.imgFit')}">填充方式<select :value="String(docVal(current, 'imgFit', 'widthFix'))" @change="setStyle(current, 'imgFit', ($event.target as HTMLSelectElement).value === 'widthFix' ? '' : ($event.target as HTMLSelectElement).value)"><option value="widthFix">宽度自适应</option><option value="aspectFill">裁切填充</option></select></label>
  <label :class="{hl: hl('inlineStyle.imgRatio')}" :title="isCircleImage() ? '圆形头像固定 1:1' : (String(docVal(current, 'imgFit', 'widthFix')) !== 'aspectFill' ? '先选「裁切填充」，比例才生效' : '')">裁切比例<select :disabled="isCircleImage() || String(docVal(current, 'imgFit', 'widthFix')) !== 'aspectFill'" :value="isCircleImage() ? '1:1' : String(docVal(current, 'imgRatio', ''))" @change="setStyle(current, 'imgRatio', ($event.target as HTMLSelectElement).value)"><option value="">不裁</option><option value="1:1">1:1</option><option value="4:3">4:3</option><option value="16:9">16:9</option><option value="3:4">3:4</option></select></label>
 </div>
 <div v-if="selected.type === 'image'" class="actions">
  <button class="quiet" :disabled="busy || cropBusy || !selected.imageUrl" @click="cropCenter">{{ cropBusy ? '裁切中…' : '按比例居中裁切并下载' }}</button>
  <span class="muted small">只下载裁好的文件，不改图片地址；裁完上传到图床再把 https 地址填进来。</span>
 </div>
 <p class="muted small">位置/宽度/上间距按画布百分比算；字号按 375 宽填写（编辑器与手机同用 px，所见即所得）。</p>
 <div class="form-grid">
  <label v-for="f in NUM_STYLE" :key="f.k" :class="{hl: hl('inlineStyle.' + f.k)}">{{ f.n }}
   <input type="number" :min="f.min" :max="f.max" :step="f.step" :value="styleOf(current)[f.k] ?? ''" @change="setStyle(current, f.k, ($event.target as HTMLInputElement).value === '' ? '' : numInput($event))"/>
  </label>
  <label :class="{hl: hl('inlineStyle.fontWeight')}">字重<select :value="String(styleOf(current).fontWeight || '')" @change="setStyle(current, 'fontWeight', ($event.target as HTMLSelectElement).value)"><option value="">默认</option><option value="400">400</option><option value="600">600</option></select></label>
  <label :class="{hl: hl('inlineStyle.textAlign')}">对齐<select :value="String(styleOf(current).textAlign || '')" @change="setStyle(current, 'textAlign', ($event.target as HTMLSelectElement).value)"><option value="">默认</option><option value="left">左</option><option value="center">中</option><option value="right">右</option></select></label>
  <label :class="{hl: hl('inlineStyle.fontFamily')}">字体<select :value="String(docVal(current, 'fontFamily', ''))" @change="setStyle(current, 'fontFamily', ($event.target as HTMLSelectElement).value)"><option value="">默认</option><option value="sans">黑体</option><option value="song">宋体</option><option value="kai">楷体</option></select></label>
  <label :class="{hl: hl('inlineStyle.textStroke')}">描边<select :value="String(docVal(current, 'textStroke', 0))" @change="setStyle(current, 'textStroke', Number(($event.target as HTMLSelectElement).value) || '')"><option v-for="n in 4" :key="n" :value="n - 1">{{ n === 1 ? '无' : (n - 1) + ' 档' }}</option></select></label>
  <label :class="{hl: hl('inlineStyle.textShadow')}">文字阴影<select :value="String(docVal(current, 'textShadow', 0))" @change="setStyle(current, 'textShadow', Number(($event.target as HTMLSelectElement).value) || '')"><option v-for="n in 4" :key="n" :value="n - 1">{{ n === 1 ? '无' : (n - 1) + ' 档' }}</option></select></label>
  <label :class="{hl: hl('inlineStyle.textIndent')}">首行缩进<select :value="String(docVal(current, 'textIndent', 0))" @change="setStyle(current, 'textIndent', Number(($event.target as HTMLSelectElement).value) || '')"><option value="0">无</option><option value="1">1 字</option><option value="2">2 字</option></select></label>
  <label :class="{hl: hl('inlineStyle.listKind')}">列表<select :value="String(docVal(current, 'listKind', 'none'))" @change="setStyle(current, 'listKind', ($event.target as HTMLSelectElement).value === 'none' ? '' : ($event.target as HTMLSelectElement).value)"><option value="none">无</option><option value="bullet">圆点</option><option value="number">编号</option></select></label>
  <label :class="{hl: hl('inlineStyle.listLevel')}">列表缩进<select :value="String(docVal(current, 'listLevel', 0))" @change="setStyle(current, 'listLevel', Number(($event.target as HTMLSelectElement).value) || '')"><option value="0">0</option><option value="1">1</option><option value="2">2</option></select></label>
  <label :class="{hl: hl('inlineStyle.color')}">文字颜色<input type="color" :value="String(styleOf(current).color || '#333333')" @change="setStyle(current, 'color', ($event.target as HTMLInputElement).value)"/><select class="tok" :value="tok(current, 'color')" @change="setStyle(current, 'color', ($event.target as HTMLSelectElement).value || String(styleOf(current).color || '#333333'))"><option value="">自定义</option><option v-for="t in THEME_TOKENS" :key="t.v" :value="t.v">{{ t.n }}</option></select></label>
  <label :class="{hl: hl('inlineStyle.backgroundColor')}">背景色<input type="color" :value="String(styleOf(current).backgroundColor || '#FFFFFF')" @change="setStyle(current, 'backgroundColor', ($event.target as HTMLInputElement).value)"/><select class="tok" :value="tok(current, 'backgroundColor')" @change="setStyle(current, 'backgroundColor', ($event.target as HTMLSelectElement).value || String(styleOf(current).backgroundColor || '#FFFFFF'))"><option value="">自定义</option><option v-for="t in THEME_TOKENS" :key="t.v" :value="t.v">{{ t.n }}</option></select></label>
 </div>
 <div v-if="styleOf(current).backgroundColor" class="actions">
  <button class="quiet" :disabled="busy" @click="setStyle(current, 'backgroundColor', '')">去掉背景色</button>
 </div>
 <div class="actions">
  <button class="quiet" :disabled="busy" @click="applyOutlineTitle">带描边的标题</button>
 </div>

 <h3>质感（卡片效果）</h3>
 <p class="muted small">只选档位，不用写 CSS。画布和手机读同一份编译结果，两边一致。</p>
 <div class="form-grid">
  <label :class="{hl: hl('inlineStyle.noticeKind')}">提示块类型<select :value="String(docVal(current, 'noticeKind', ''))" @change="setStyle(current, 'noticeKind', ($event.target as HTMLSelectElement).value)"><option value="">无</option><option value="info">信息</option><option value="warn">注意</option><option value="success">已完成</option><option value="quote">引用</option></select></label>
  <label>底色<select :value="String(docVal(current, 'boxBg', ''))" @change="setStyle(current, 'boxBg', ($event.target as HTMLSelectElement).value)"><option value="">无（透明）</option><option v-for="c in CARD_COLORS" :key="c.v" :value="c.v">{{ c.n }}</option><option v-for="t in THEME_TOKENS" :key="t.v" :value="t.v">{{ t.n }}</option></select></label>
  <label>圆角<select :value="String(styleOf(current).boxRadius ?? 0)" @change="setStyle(current, 'boxRadius', Number(($event.target as HTMLSelectElement).value) || '')"><option v-for="n in RADII" :key="n" :value="n">{{ n === 0 ? '直角' : n + ' px' }}</option></select></label>
  <label>内边距<select :value="String(styleOf(current).boxPad ?? 0)" @change="setStyle(current, 'boxPad', Number(($event.target as HTMLSelectElement).value) || '')"><option v-for="n in PADS" :key="n" :value="n">{{ n === 0 ? '无' : n + ' px' }}</option></select></label>
  <label>抬起<select :value="String(styleOf(current).boxShadow ?? 0)" @change="setStyle(current, 'boxShadow', Number(($event.target as HTMLSelectElement).value) || '')"><option v-for="n in 5" :key="n" :value="n - 1">{{ n === 1 ? '不抬起' : '第 ' + (n - 1) + ' 档' }}</option></select></label>
  <label>描边<select :value="String(styleOf(current).boxBorder ?? 0)" @change="setStyle(current, 'boxBorder', Number(($event.target as HTMLSelectElement).value) || '')"><option v-for="n in 3" :key="n" :value="n - 1">{{ n === 1 ? '无' : (n - 1) + ' px' }}</option></select></label>
  <label v-if="styleOf(current).boxBorder">描边色<input type="color" :value="String(styleOf(current).boxBorderColor || '#E6EEE9')" @change="setStyle(current, 'boxBorderColor', ($event.target as HTMLInputElement).value)"/><select class="tok" :value="tok(current, 'boxBorderColor')" @change="setStyle(current, 'boxBorderColor', ($event.target as HTMLSelectElement).value || String(styleOf(current).boxBorderColor || '#E6EEE9'))"><option value="">自定义</option><option v-for="t in THEME_TOKENS" :key="t.v" :value="t.v">{{ t.n }}</option></select></label>
  <label>透明度<select :value="String(styleOf(current).boxOpacity ?? 1)" @change="setStyle(current, 'boxOpacity', Number(($event.target as HTMLSelectElement).value) === 1 ? '' : Number(($event.target as HTMLSelectElement).value))"><option value="1">100%</option><option value="0.92">92%</option><option value="0.85">85%</option><option value="0.7">70%</option><option value="0.5">50%</option></select></label>
 </div>
 <h3 v-if="selected.type === 'frame'">装饰（形状）</h3>
<div v-if="selected.type === 'frame'" class="form-grid">
 <label>填充色<input type="color" :value="String(styleOf(current).shapeFill || '#E8F1EC')" @change="setStyle(current, 'shapeFill', ($event.target as HTMLInputElement).value)"/><select class="tok" :value="tok(current, 'shapeFill')" @change="setStyle(current, 'shapeFill', ($event.target as HTMLSelectElement).value || String(styleOf(current).shapeFill || '#E8F1EC'))"><option value="">自定义</option><option v-for="t in THEME_TOKENS" :key="t.v" :value="t.v">{{ t.n }}</option></select></label>
 <label>描边色<input type="color" :value="String(styleOf(current).shapeStroke || '#D9E7DF')" @change="setStyle(current, 'shapeStroke', ($event.target as HTMLInputElement).value)"/><select class="tok" :value="tok(current, 'shapeStroke')" @change="setStyle(current, 'shapeStroke', ($event.target as HTMLSelectElement).value)"><option value="">自定义</option><option v-for="t in THEME_TOKENS" :key="t.v" :value="t.v">{{ t.n }}</option></select></label>
 <label>描边宽<select :value="String(styleOf(current).shapeStrokeWidth ?? 1)" @change="setStyle(current, 'shapeStrokeWidth', Number(($event.target as HTMLSelectElement).value))"><option v-for="n in 7" :key="n - 1" :value="n - 1">{{ n - 1 }} px</option></select></label>
</div>

<h3>层级与比例</h3>
<div class="form-grid">
 <label>层级<select :value="String(styleOf(current).layer ?? 0)" @change="setStyle(current, 'layer', Number(($event.target as HTMLSelectElement).value) || '')"><option v-for="n in 5" :key="n - 1" :value="n - 1">第 {{ n }} 层</option></select></label>
 <label>宽高比<input type="number" min="0.2" max="5" step="0.1" :value="styleOf(current).aspectRatio ?? ''" placeholder="不定" @change="setStyle(current, 'aspectRatio', ($event.target as HTMLInputElement).value === '' ? '' : numInput($event))"/></label>
</div>
<p class="muted small">层级 0~4：数字大的盖在上面（跨层叠放）；同层仍按流式顺序排列。宽高比填 1 就是正方形，改宽度不变形。</p>

<div class="actions">
  <button class="quiet" :disabled="busy" @click="applyCardPreset('card')">套「白卡片」</button>
  <button class="quiet" :disabled="busy" @click="applyCardPreset('tip')">套「提示块」</button>
  <button class="quiet" :disabled="busy" @click="applyCardPreset('none')">清掉质感</button>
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
</div>
</template>
</template>

<style scoped>
.lock-bar{display:flex;align-items:center;gap:8px;justify-content:space-between;padding:8px 10px;margin:8px 0;background:#fff7e6;border:1px solid #f0dcb4;border-radius:9px;font-size:12px;color:#8a6100}
.lockedBody{pointer-events:none;opacity:.55}
h2{font-size:16px;margin:0 0 6px}
h3{font-size:14px;margin:20px 0 6px}
.small{font-size:12px}
.mini{padding:2px 7px;font-size:12px;border-radius:6px}
.s-row{display:flex;gap:6px;align-items:flex-start;margin-bottom:8px}
.s-row textarea{flex:1;font-size:13px;line-height:1.5}
.s-ops{display:flex;flex-direction:column;gap:4px}
input[type=color]{height:34px;padding:2px;border-radius:7px}
/* 主题色下拉：跟色块并排，一窄一宽，别把 300px 的左栏撑开 */
select.tok{margin-top:4px;width:100%;font-size:12px;padding:2px 4px;border-radius:6px;border:1px solid #dbe6e0;background:#fff;color:#3d514a}
/* 校验面板点「定位」后闪一下对应输入：不用文字说明，眼睛直接看到是哪个字段 */
label.hl{background:#fff7e6;border-radius:8px;box-shadow:0 0 0 2px #f0c36d inset}
label.hl input,label.hl select{outline:2px solid #f0a500}
</style>

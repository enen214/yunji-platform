<script setup lang="ts">
/**
 * 校验与发布结果面板 + 读者视角预览。
 *
 * 校验/发布本身是 store 的命令，「这里只负责把结果摆出来」：
 * 阻断项可点「定位」跳到对应块，预览用的是服务端编译出的同一份 StylePlan。
 *
 * 预览两种看法（同一份 plan，只换外壳，不重新编译）：
 * - 浏览态：按真机页面结构摆出来——状态栏 44 + 导航行 44 + 正文 + 底部悬浮操作栏 62。
 *   顶部结构对齐 `PageNav.vue`（paddingTop=statusBarHeight，行高 44）与 `prototype.scss` 的 `.an-bar`。
 *   高度说明：44 是 iPhone X 一代的状态栏，iPhone 12+ 是 47；这里取 44 作基准并在文案里说明。
 * - 画布态：与 `GuideCanvas` 的 `.canvas` 逐像素一致（375 宽、内边距 18/16/26、块 padding 1px 0、
 *   无边框只用阴影），用于对照改动，所以连 2px 边框都不能有。
 */
import {ref} from 'vue'
import type {Finding, GuideEditorStore} from '../../composables/useGuideEditor'

const props = defineProps<{s: GuideEditorStore}>()
const {
  check, preview, previewState, splitInfo, planBlocks, sentenceText, boxStyle, styleForSid,
  closeCheck, focusFinding, fixable, autoFix, validate, guard, selection, notice, plan,
  rawStyleOf, stylePath, previewShape, setPreviewShape,
} = props.s

/** 真值视图用的 plan 版本与规模（planVersion 跟着真实形状走，见 GuideStyleCompiler）。 */
const planVersion = () => Number(plan.value?.planVersion || 0)
const sentenceCount = () => planBlocks.value.reduce((n, b) => n + (b.sids?.length || 0), 0)

/** 真机详情页底栏的实际 5 项（apps/client/src/pages/article/index.vue 的 .an-bar）。 */
const BAR_ACTS = ['收藏', '关注', '关键词', '提醒', '分享'] as const

/**
 * 真值表里的样式列：**plan 原值**，不是 CSS。
 * 走 styleForSid 会把 16 变成 "16px"、600 变成 "600"，那就没法拿来对字段了
 * （这个视图存在的理由就是核对 plan 里到底是什么类型、什么值）。
 */
function rawOf(sid: string) {
  const raw = (rawStyleOf(sid) || {}) as Record<string, unknown>
  const keys = Object.keys(raw)
  return keys.length ? JSON.stringify(raw) : '（无）'
}

/** plan 序列化后的字节数——顺带让「切形状能省多少」在真实文档上直接看得见。 */
const planBytes = () => {
  try {
    const text = JSON.stringify(plan.value ?? {})
    return new TextEncoder().encode(text).length
  } catch {
    return 0
  }
}
const kb = (n: number) => (n >= 1024 ? `${(n / 1024).toFixed(1)} KB` : `${n} B`)

/** 只在预览弹层内生效，关闭再打开保留上次选择（不重编译、不重置滚动）。 */
const face = ref<'browse' | 'canvas' | 'values'>('browse')

function closePreview() {
  preview.value = false
}

/** 点「定位」：选中该元素，并把 fieldPath 交给属性面板高亮（后端每条失败都带路径）。 */
function locate(f: Finding) {
  if (f.elementId || f.fieldPath) focusFinding(f)
}

/**
 * 点「修一下」：先过 guard（保存/发布进行中不能改文档，否则改动会落在已发出的 payload 之外、
 * 又被标成已保存），只对白名单规则生效，改完立刻重校验让结论自己刷新。
 * 失败一律写 notice——"点了没反应"比报错更难查。
 */
function fixOne(f: Finding) {
  const g = guard('autoFix')
  if (!g.ok) {
    notice.value = `${g.message} —— ${g.alternative}`
    return
  }
  const row = f as unknown as Record<string, unknown>
  if (!fixable(row)) {
    notice.value = '这一项没有自动修：这句话是所在块唯一一句，删掉块就空了，请补内容或删块。'
    return
  }
  if (!autoFix(row)) {
    notice.value = '没改动：找不到这条失败对应的元素或句子（可能已被删除，或前后端版本不一致），请重新校验。'
    return
  }
  // 修完重校验，让结论自己刷新。但校验要联网——离线时改动照样落地，
  // 只是别在这里抛一个「Failed to fetch」，那会让人以为修改失败了。
  if (guard('validate').ok) void validate()
  else notice.value = '已修正这一处（本地已生效）。当前离线，恢复网络后再点一次「校验」刷新结论。'
}

/** 画布/图层选中某块时，校验面板里属于它的失败项加重显示（列表 ↔ 画布双向定位的反向）。 */
function hitOf(f: Finding) {
  return Boolean(f.elementId && selection.value.includes(f.elementId))
}
</script>

<template>
<div v-if="check" class="panel check-panel">
 <div class="title-row"><h2>校验结果</h2><button class="quiet" @click="closeCheck()">收起</button></div>
 <p v-if="!check.blocking.length" class="ok">阻断项 0 条，可以发布。</p>
 <div v-if="check.blocking.length">
  <h3>阻断（{{ check.blocking.length }}）</h3>
  <ul>
   <li v-for="f in check.blocking" :key="f.rule + f.message" :class="{hit: hitOf(f)}"><code>{{ f.rule }}</code> {{ f.message }}<template v-if="f.fieldPath"><code class="path">{{ f.fieldPath }}</code></template><button v-if="fixable(f)" class="quiet mini fix" :title="'把这一项改到合法范围（可撤销）'" @click="fixOne(f)">修一下</button><span v-if="f.rule === 'SENTENCE_TEXT_EMPTY' && !fixable(f)" class="muted small">这句是该块唯一一句，请补内容或删块</span><button v-if="f.elementId" class="quiet mini" @click="locate(f)">定位</button></li>
  </ul>
 </div>
 <div v-if="check.warnings.length">
  <h3>提示（{{ check.warnings.length }}）</h3>
  <ul>
   <li v-for="f in check.warnings" :key="f.rule + f.message" :class="{hit: hitOf(f)}"><code>{{ f.rule }}</code> {{ f.message }}<template v-if="f.fieldPath"><code class="path">{{ f.fieldPath }}</code></template><button v-if="fixable(f)" class="quiet mini fix" :title="'把这一项改到合法范围（可撤销）'" @click="fixOne(f)">修一下</button><span v-if="f.rule === 'SENTENCE_TEXT_EMPTY' && !fixable(f)" class="muted small">这句是该块唯一一句，请补内容或删块</span><button v-if="f.elementId" class="quiet mini" @click="locate(f)">定位</button></li>
  </ul>
 </div>
</div>

<div v-if="preview" class="overlay" @click.self="closePreview()">
 <div class="dialog phone-dialog">
  <div class="title-row"><h2>读者视角预览</h2><button class="quiet" @click="closePreview()">关闭</button></div>
  <p v-if="previewState === 'stale'" class="stale">文档还有阻断项，下面显示的是<strong>上一次</strong>编译结果，不代表当前改动。</p>
  <p v-if="splitInfo" class="muted small">发布后句子数 {{ splitInfo.before }} → {{ splitInfo.after }}（服务端按标点固化）</p>
  <div class="face-switch">
   <button :class="{on: face === 'browse'}" data-face-btn="browse" :aria-pressed="face === 'browse'" @click="face = 'browse'">浏览态</button>
   <button :class="{on: face === 'canvas'}" data-face-btn="canvas" :aria-pressed="face === 'canvas'" @click="face = 'canvas'">画布态</button>
   <button :class="{on: face === 'values'}" data-face-btn="values" :aria-pressed="face === 'values'" @click="face = 'values'">真值</button>
   <span class="muted small">{{ face === 'browse' ? '状态栏 44 + 导航行 44 + 正文 + 底栏 62（5 项，bottom = 10 + 安全区 34）+ Home 条；顶部对齐 PageNav，图标为方块占位' : face === 'canvas' ? '与编辑器画布逐像素一致（375 宽，内边距 18/16/26，块上下各 1px）' : '编译产物原值，不用开开发者工具就能核对' }}</span>
  </div>
  <div v-if="face === 'values'" class="values">
   <p class="muted small">
    planVersion {{ planVersion() }} · 块 {{ planBlocks.length }} · 句 {{ sentenceCount() }} · plan {{ kb(planBytes()) }}
    <button class="quiet mini drill" data-drill :aria-pressed="previewShape === 'dedupe'"
     :title="previewShape === 'dedupe' ? '当前用去重形状（planVersion 2）编译，点一下回到默认形状' : '用去重形状再编一次，肉眼对一遍；不影响发布'"
     @click="setPreviewShape(previewShape === 'dedupe' ? 'default' : 'dedupe')">
     {{ previewShape === 'dedupe' ? '演练中：去重形状（v2）' : '用 v2 再编一次（演练）' }}
    </button>
   </p>
   <p v-if="previewShape === 'dedupe'" class="muted small drill-note">演练只影响这个弹层：发布仍然按后端的默认形状写库。</p>
   <table>
    <thead><tr><th>块</th><th>type</th><th>左缩进</th><th>宽</th><th>上间距</th><th>z</th><th>句数</th></tr></thead>
    <tbody>
     <tr v-for="b in planBlocks" :key="'v' + b.id">
      <td><code>{{ b.id }}</code></td><td>{{ b.type || '—' }}</td>
      <td>{{ b.ml }}%</td><td>{{ b.w }}%</td><td>{{ b.mt }}%</td><td>{{ b.z }}</td><td>{{ (b.sids || []).length }}</td>
     </tr>
    </tbody>
   </table>
   <table class="sents">
    <thead><tr><th>句</th><th>命中路径</th><th>plan 原值</th></tr></thead>
    <tbody>
     <template v-for="b in planBlocks" :key="'vb' + b.id">
      <tr v-for="sid in (b.sids || [])" :key="'sv' + sid">
       <td><code>{{ sid }}</code></td><td class="mono path">{{ stylePath(sid) }}</td>
       <td class="mono">{{ rawOf(sid) }}</td>
      </tr>
     </template>
    </tbody>
   </table>
  </div>
  <div v-else class="phone">
   <div class="phone-body" :class="face" :data-face="face">
    <template v-if="face === 'browse'">
     <div class="status-bar" data-safe="44">
      <span class="clock">9:41</span>
      <span class="sys-icons" aria-hidden="true">
       <i class="sig"><b></b><b></b><b></b><b></b></i>
       <i class="wifi"><b></b><b></b><b></b><u></u></i>
       <i class="batt"><b></b></i>
      </span>
     </div>
     <div class="nav-row" data-nav="44">
      <span class="nav-back" aria-hidden="true"></span>
      <span class="nav-title">资讯详情</span>
      <span class="capsule" data-capsule><span class="dots">•••</span><span class="sep"></span><span class="ring"></span></span>
     </div>
    </template>
    <div class="phone-content">
     <template v-for="b in planBlocks" :key="b.id">
      <img v-if="b.img !== undefined && b.img !== null" class="c-img" :src="b.img" :style="boxStyle(b)" alt=""/>
      <div v-else class="p-block" :style="boxStyle(b)">
       <span v-for="sid in (b.sids || [])" :key="sid" class="c-s" :style="styleForSid(sid)">{{ sentenceText[sid] }}</span>
      </div>
     </template>
     <p v-if="!planBlocks.length" class="empty">还在编译，稍等一秒再点。</p>
    </div>
    <template v-if="face === 'browse'">
     <div class="an-bar" data-bar="62">
      <span v-for="a in BAR_ACTS" :key="a" class="an-act"><i class="ic" aria-hidden="true"></i><em>{{ a }}</em></span>
     </div>
     <div class="home-bar" aria-hidden="true"></div>
    </template>
   </div>
  </div>
 </div>
</div>
</template>

<style scoped>
h2{font-size:16px;margin:0 0 6px}
h3{font-size:14px;margin:20px 0 6px}
.small{font-size:12px}
.mini{padding:2px 7px;font-size:12px;border-radius:6px}
.check-panel{margin-top:18px}
.check-panel ul{margin:6px 0 0;padding-left:18px}
.check-panel li{margin:4px 0;line-height:1.6}
.check-panel li.hit{background:#fff7e6;border-radius:6px;outline:1px dashed #e0b95c;outline-offset:3px}
.check-panel code{background:#eef5f2;border-radius:4px;padding:1px 5px;font-size:12px;color:#176b61}
.check-panel code.path{background:#fff7e6;color:#8a6100;margin-left:6px}
.check-panel .fix{margin-left:6px;border:1px solid #176b61;color:#176b61;background:#fff}
.ok{color:#176b61;font-weight:600}
.stale{margin:6px 0;padding:7px 10px;border-radius:8px;background:#fff7e6;border:1px solid #f0d9a8;color:#8a6100;font-size:13px}
.phone-dialog{width:min(460px,100%)}
.face-switch{display:flex;align-items:center;gap:8px;flex-wrap:wrap;margin:10px 0 4px}
.face-switch button{padding:4px 13px;border-radius:999px;border:1px solid #d7e5df;background:#fff;color:#456;font-size:13px}
.face-switch button.on{background:#176b61;border-color:#176b61;color:#fff;font-weight:600}
.phone{display:flex;justify-content:center;padding:8px 0 2px}
.phone-body{position:relative;width:375px;background:#fff;border-radius:16px;min-height:420px;overflow:hidden;box-shadow:0 10px 30px #1f3a2e1f}
/* 浏览态：状态栏 44 + 导航行 44（对齐 PageNav），正文从 88 之下开始 */
.status-bar{height:44px;display:flex;align-items:center;justify-content:space-between;padding:0 18px;box-sizing:border-box}
.status-bar .clock{font-size:14px;font-weight:600;color:#1f2d2a;font-variant-numeric:tabular-nums}
/* 右侧系统图标（信号 / Wi-Fi / 电量）：只求位置与占位宽度接近真机，形状是示意 */
.sys-icons{display:flex;align-items:center;gap:5px}
.sys-icons i{display:block;position:relative;font-style:normal}
.sys-icons .sig{display:flex;align-items:flex-end;gap:1.5px;height:10px}
.sys-icons .sig b{width:2.5px;border-radius:1px;background:#1f2d2a}
.sys-icons .sig b:nth-child(1){height:3px}.sys-icons .sig b:nth-child(2){height:5px}
.sys-icons .sig b:nth-child(3){height:7px}.sys-icons .sig b:nth-child(4){height:9px}
.sys-icons .wifi{width:12px;height:10px}
.sys-icons .wifi b{position:absolute;left:50%;bottom:2px;transform:translateX(-50%);width:11px;height:11px;border:1.4px solid #1f2d2a;border-color:#1f2d2a transparent transparent transparent;border-radius:50%}
.sys-icons .wifi b:nth-child(2){width:7.5px;height:7.5px;bottom:2px}
.sys-icons .wifi b:nth-child(3){width:4px;height:4px;bottom:2px}
.sys-icons .wifi u{position:absolute;left:50%;bottom:0;transform:translateX(-50%);width:2.5px;height:2.5px;border-radius:50%;background:#1f2d2a}
.sys-icons .batt{width:20px;height:10px;border:1px solid #1f2d2a99;border-radius:2.6px;padding:1.2px;box-sizing:border-box}
.sys-icons .batt b{display:block;width:72%;height:100%;border-radius:1.4px;background:#1f2d2a}
.sys-icons .batt::after{content:'';position:absolute;right:-2.6px;top:3px;width:1.6px;height:4px;border-radius:0 1px 1px 0;background:#1f2d2a80}
.nav-row{position:relative;height:44px;display:flex;align-items:center;justify-content:center;box-sizing:border-box}
.nav-back{position:absolute;left:14px;width:10px;height:10px;border-left:1.5px solid #1f2d2a;border-bottom:1.5px solid #1f2d2a;transform:rotate(45deg)}
.nav-title{font-size:16px;font-weight:600;color:#1f2d2a}
/* 胶囊按真机尺寸 87×32，落在导航行内（页面坐标 48，即 statusBar 44 + 4） */
.capsule{position:absolute;right:7px;top:4px;width:87px;height:32px;display:flex;align-items:center;justify-content:space-evenly;box-sizing:border-box;border:1px solid #e6e6e6;border-radius:16px;background:#ffffffd9}
.capsule .dots{font-size:12px;letter-spacing:1.5px;color:#333;line-height:1}
.capsule .sep{width:1px;height:16px;background:#e6e6e6}
.capsule .ring{position:relative;width:14px;height:14px;border:1.5px solid #333;border-radius:50%;box-sizing:border-box}
.capsule .ring::after{content:'';position:absolute;inset:2px;border:1.5px solid #333;border-radius:50%;box-sizing:border-box}
.phone-body.browse .phone-content{padding:12px 18px 122px}
/* 画布态：与 GuideCanvas 的 .canvas 逐像素一致——无边框（用阴影）、同样的内边距与块 padding */
.phone-body.canvas{min-height:420px;border-radius:14px;box-shadow:0 10px 30px #1f3a2e12}
.phone-body.canvas .phone-content{padding:18px 16px 26px;min-height:360px}
.p-block{padding:1px 0}
.c-img{display:block;width:100%;border-radius:6px}
.c-s{display:block;word-break:break-word}
/* 底部悬浮操作栏占位：真机是 position:fixed 浮在正文上方，会遮住最后一段。
   真机 5 项（收藏/关注/关键词/提醒/分享），bottom 用 calc(10px + env(safe-area-inset-bottom))，
   这里按 iPhone X 的 34 折算成 44px；图标 23×23 用方块示意，不画真图。 */
.an-bar{position:absolute;left:10px;right:10px;bottom:44px;height:62px;border-radius:31px;display:flex;align-items:center;padding:0 5px;box-sizing:border-box;background:#ffffffb8;border:1px solid #ffffffb8;box-shadow:0 6px 18px #1f3a2e14}
.an-bar .an-act{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:2px;height:52px}
.an-bar .an-act .ic{display:block;width:23px;height:23px;border-radius:5px;background:#3c50451a;border:1px solid #3c50451f;box-sizing:border-box}
.an-bar .an-act em{font-style:normal;font-size:9.5px;line-height:1.2;color:#3c5045}
.home-bar{position:absolute;left:50%;bottom:9px;transform:translateX(-50%);width:134px;height:5px;border-radius:3px;background:#1f2d2a33}
.values{max-height:420px;overflow:auto;border:1px solid #e2ece8;border-radius:10px;padding:10px 12px;margin-top:8px}
.values table{width:100%;border-collapse:collapse;font-size:12px}
.values th,.values td{text-align:left;padding:4px 6px;border-bottom:1px solid #eef2f0;vertical-align:top}
.values th{color:#5b7065;font-weight:600}
.values .sents{margin-top:10px}
.values code{background:#eef5f2;border-radius:4px;padding:0 4px;color:#176b61}
.values .mono{font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:11.5px;color:#3c5045;word-break:break-all}
.values .path{color:#176b61;white-space:nowrap}
.drill{margin-left:8px}
.drill[aria-pressed='true']{background:#e6f2ec;border-color:#b9d9c8;color:#176b61}
.drill-note{margin:0 0 6px}
</style>

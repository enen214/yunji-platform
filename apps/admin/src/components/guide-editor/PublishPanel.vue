<script setup lang="ts">
/**
 * 校验与发布结果面板 + 读者视角预览。
 *
 * 校验/发布本身是 store 的命令，「这里只负责把结果摆出来」：
 * 阻断项可点「定位」跳到对应块，预览用的是服务端编译出的同一份 StylePlan。
 *
 * 预览有两种看法（同一份 plan，只换外壳，不重新编译）：
 * - 浏览态：套小程序外壳（状态栏 44px、胶囊、安全区），看的是读者真正看到的版面；
 * - 画布态：与编辑器画布 1:1（375 宽、内边距 18/16/26），用于对照改动。
 */
import {ref} from 'vue'
import type {Finding, GuideEditorStore} from '../../composables/useGuideEditor'

const props = defineProps<{s: GuideEditorStore}>()
const {check, preview, previewState, splitInfo, planBlocks, sentenceText, boxStyle, styleForSid, closeCheck, focusFinding, fixable, autoFix, validate} = props.s

/** 只在预览弹层内生效，关闭再打开保留上次选择（不重编译、不重置滚动）。 */
const face = ref<'browse' | 'canvas'>('browse')

function closePreview() {
  preview.value = false
}

/** 点「定位」：选中该元素，并把 fieldPath 交给属性面板高亮（后端每条失败都带路径）。 */
function locate(f: Finding) {
  if (f.elementId || f.fieldPath) focusFinding(f)
}

/** 点「修一下」：只对白名单里的规则生效，改完立刻重校验，让结论自己刷新。 */
function fixOne(f: Finding) {
  if (!fixable(f as unknown as Record<string, unknown>)) return
  if (autoFix(f as unknown as Record<string, unknown>)) void validate()
}
</script>

<template>
<div v-if="check" class="panel check-panel">
 <div class="title-row"><h2>校验结果</h2><button class="quiet" @click="closeCheck()">收起</button></div>
 <p v-if="!check.blocking.length" class="ok">阻断项 0 条，可以发布。</p>
 <div v-if="check.blocking.length">
  <h3>阻断（{{ check.blocking.length }}）</h3>
  <ul>
   <li v-for="f in check.blocking" :key="f.rule + f.message"><code>{{ f.rule }}</code> {{ f.message }}<template v-if="f.fieldPath"><code class="path">{{ f.fieldPath }}</code></template><button v-if="fixable(f)" class="quiet mini fix" :title="'把这一项改到合法范围（可撤销）'" @click="fixOne(f)">修一下</button><button v-if="f.elementId" class="quiet mini" @click="locate(f)">定位</button></li>
  </ul>
 </div>
 <div v-if="check.warnings.length">
  <h3>提示（{{ check.warnings.length }}）</h3>
  <ul>
   <li v-for="f in check.warnings" :key="f.rule + f.message"><code>{{ f.rule }}</code> {{ f.message }}<template v-if="f.fieldPath"><code class="path">{{ f.fieldPath }}</code></template><button v-if="fixable(f)" class="quiet mini fix" :title="'把这一项改到合法范围（可撤销）'" @click="fixOne(f)">修一下</button><button v-if="f.elementId" class="quiet mini" @click="locate(f)">定位</button></li>
  </ul>
 </div>
</div>

<div v-if="preview" class="overlay" @click.self="closePreview()">
 <div class="dialog phone-dialog">
  <div class="title-row"><h2>读者视角预览</h2><button class="quiet" @click="closePreview()">关闭</button></div>
  <p v-if="previewState === 'stale'" class="stale">文档还有阻断项，下面显示的是<strong>上一次</strong>编译结果，不代表当前改动。</p>
  <p v-if="splitInfo" class="muted small">发布后句子数 {{ splitInfo.before }} → {{ splitInfo.after }}（服务端按标点固化）</p>
  <div class="face-switch" role="tablist" aria-label="预览方式">
   <button :class="{on: face === 'browse'}" data-face-btn="browse" role="tab" :aria-selected="face === 'browse'" @click="face = 'browse'">浏览态</button>
   <button :class="{on: face === 'canvas'}" data-face-btn="canvas" role="tab" :aria-selected="face === 'canvas'" @click="face = 'canvas'">画布态</button>
   <span class="muted small">{{ face === 'browse' ? '含状态栏 44px、胶囊与安全区，与读者看到的一致' : '与编辑器画布 1:1（375 宽，内边距 18/16/26）' }}</span>
  </div>
  <div class="phone">
   <div class="phone-body" :class="face" :data-face="face">
    <div v-if="face === 'browse'" class="status-bar" data-safe="44">
     <span class="clock">9:41</span>
     <span class="capsule" data-capsule><span class="dots">•••</span><span class="sep"></span><span class="ring"></span></span>
    </div>
    <div class="phone-content">
     <template v-for="b in planBlocks" :key="b.id">
      <img v-if="b.img !== undefined && b.img !== null" class="c-img" :src="b.img" :style="boxStyle(b)" alt=""/>
      <div v-else :style="boxStyle(b)">
       <span v-for="sid in (b.sids || [])" :key="sid" class="c-s" :style="styleForSid(sid)">{{ sentenceText[sid] }}</span>
      </div>
     </template>
     <p v-if="!planBlocks.length" class="empty">还在编译，稍等一秒再点。</p>
    </div>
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
.phone-body{width:375px;background:#fff;border:1px solid #e2ece8;border-radius:16px;min-height:420px;overflow:hidden}
/* 浏览态：状态栏 44px + 胶囊，正文从安全区下方开始 */
.status-bar{position:relative;height:44px;display:flex;align-items:center;padding:0 18px;box-sizing:border-box}
.status-bar .clock{font-size:14px;font-weight:600;color:#1f2d2a;font-variant-numeric:tabular-nums}
.capsule{position:absolute;right:7px;top:6px;height:32px;display:flex;align-items:center;gap:7px;padding:0 11px;box-sizing:border-box;border:1px solid #e6e6e6;border-radius:16px;background:#ffffffd9}
.capsule .dots{font-size:12px;letter-spacing:1.5px;color:#333;line-height:1}
.capsule .sep{width:1px;height:16px;background:#e6e6e6}
.capsule .ring{position:relative;width:14px;height:14px;border:1.5px solid #333;border-radius:50%;box-sizing:border-box}
.capsule .ring::after{content:'';position:absolute;inset:2px;border:1.5px solid #333;border-radius:50%;box-sizing:border-box}
.phone-body.browse .phone-content{padding:12px 18px 34px}
/* 画布态：与 GuideCanvas 的 .canvas 内边距严格一致，便于逐像素对照 */
.phone-body.canvas .phone-content{padding:18px 16px 26px}
.c-img{display:block;width:100%;border-radius:6px}
.c-s{display:block;word-break:break-word}
</style>

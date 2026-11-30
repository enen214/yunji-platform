<script setup lang="ts">
/**
 * 校验与发布结果面板 + 读者视角预览。
 *
 * 校验/发布本身是 store 的命令，「这里只负责把结果摆出来」：
 * 阻断项可点「定位」跳到对应块，预览用的是服务端编译出的同一份 StylePlan。
 */
import type {Finding, GuideEditorStore} from '../../composables/useGuideEditor'

const props = defineProps<{s: GuideEditorStore}>()
const {check, preview, previewState, splitInfo, planBlocks, sentenceText, boxStyle, styleForSid, closeCheck, focusFinding} = props.s

function closePreview() {
  preview.value = false
}

/** 点「定位」：选中该元素，并把 fieldPath 交给属性面板高亮（后端每条失败都带路径）。 */
function locate(f: Finding) {
  if (f.elementId || f.fieldPath) focusFinding(f)
}
</script>

<template>
<div v-if="check" class="panel check-panel">
 <div class="title-row"><h2>校验结果</h2><button class="quiet" @click="closeCheck()">收起</button></div>
 <p v-if="!check.blocking.length" class="ok">阻断项 0 条，可以发布。</p>
 <div v-if="check.blocking.length">
  <h3>阻断（{{ check.blocking.length }}）</h3>
  <ul>
   <li v-for="f in check.blocking" :key="f.rule + f.message"><code>{{ f.rule }}</code> {{ f.message }}<template v-if="f.fieldPath"><code class="path">{{ f.fieldPath }}</code></template><button v-if="f.elementId" class="quiet mini" @click="locate(f)">定位</button></li>
  </ul>
 </div>
 <div v-if="check.warnings.length">
  <h3>提示（{{ check.warnings.length }}）</h3>
  <ul>
   <li v-for="f in check.warnings" :key="f.rule + f.message"><code>{{ f.rule }}</code> {{ f.message }}<template v-if="f.fieldPath"><code class="path">{{ f.fieldPath }}</code></template><button v-if="f.elementId" class="quiet mini" @click="locate(f)">定位</button></li>
  </ul>
 </div>
</div>

<div v-if="preview" class="overlay" @click.self="closePreview()">
 <div class="dialog phone-dialog">
  <div class="title-row"><h2>读者视角预览</h2><button class="quiet" @click="closePreview()">关闭</button></div>
  <p v-if="previewState === 'stale'" class="stale">文档还有阻断项，下面显示的是<strong>上一次</strong>编译结果，不代表当前改动。</p>
  <p v-if="splitInfo" class="muted small">发布后句子数 {{ splitInfo.before }} → {{ splitInfo.after }}（服务端按标点固化）</p>
  <div class="phone">
   <div class="phone-body">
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
.ok{color:#176b61;font-weight:600}
.stale{margin:6px 0;padding:7px 10px;border-radius:8px;background:#fff7e6;border:1px solid #f0d9a8;color:#8a6100;font-size:13px}
.phone-dialog{width:min(460px,100%)}
.phone{display:flex;justify-content:center;padding:6px 0 2px}
.phone-body{width:375px;padding:22px 18px 34px;background:#fff;border:1px solid #e2ece8;border-radius:16px;min-height:420px}
.c-img{display:block;width:100%;border-radius:6px}
.c-s{display:block;word-break:break-word}
</style>

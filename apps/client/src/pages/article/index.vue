<script setup lang="ts">
import { ref } from 'vue';import { onLoad,onShow,onHide,onUnload } from '@dcloudio/uni-app';import { request,navigate,event,token,type Row } from '../../api/platform'
import { content } from '../../features/content'
import type { ArticleDetail } from '../../types/api'
import type { ReplacementHintView } from '../../types/models'
import { visibleStay } from '../../features/telemetry'
const id=ref(''),detail=ref<ArticleDetail|null>(null),replacement=ref<ReplacementHintView|null>(null),error=ref(''),busy=ref(false),favorite=ref(false),following=ref(false),updated=ref(false)
let pageActive=false
const stay=visibleStay(()=>id.value)
async function load(){
 detail.value=null;replacement.value=null
 try{detail.value=await content.detail(id.value);await event('PAGE_VIEW',id.value);if(pageActive)stay.show();if(token()){
  await request('POST','/api/v1/me/history/'+id.value)
  const [follows,favorites]=await Promise.all([content.follows(),content.favorites()])
  following.value=follows.some(f=>f.targetType==='ARTICLE'&&f.targetId===id.value);favorite.value=favorites.some(f=>f.id===id.value)
 }}catch(e){if((e as any).status===404){replacement.value=await content.replacement(id.value);if(replacement.value?.status==='NONE')throw e}else throw e}
}
async function act(fn:()=>Promise<void>){if(!token()){navigate('login');return}if(busy.value)return;busy.value=true;error.value='';try{await fn()}catch(e){error.value=(e as Error).message}finally{busy.value=false}}
async function toggleFavorite(){await act(async()=>{await request('PUT','/api/v1/me/favorites/'+id.value,{enabled:!favorite.value});favorite.value=!favorite.value})}
async function toggleFollow(){await act(async()=>{await request('PUT','/api/v1/me/follows/ARTICLE/'+id.value,{enabled:!following.value});following.value=!following.value})}
async function read(){await act(async()=>{try{await request('PUT','/api/v1/me/read/'+id.value,{versionId:detail.value?.versionId});updated.value=false;uni.showToast({title:'已标记已读'})}catch(e){if((e as any).status===409){updated.value=true;error.value='内容已有新版本，请先加载并阅读新正文，再确认已读。';return}throw e}})}
async function refreshVersion(){await act(async()=>{stay.flush();await load();updated.value=false;error.value='已加载新版本，请阅读后重新标记已读。'})}
async function report(){uni.showModal({title:'举报内容',editable:true,placeholderText:'请说明问题',success:async r=>{if(r.confirm&&r.content)await act(async()=>{await request('POST','/api/v1/me/reports/'+id.value,{type:'OTHER',reason:r.content});uni.showToast({title:'已提交举报'})})}})}
onLoad(async query=>{id.value=String(query?.id||'');try{await load()}catch(e){error.value=(e as Error).message}})
onShow(()=>{pageActive=true;if(detail.value)stay.show()});onHide(()=>{pageActive=false;stay.flush()});onUnload(()=>{pageActive=false;stay.flush()})
// #ifdef H5
function visibility(){if(document.hidden)stay.hide();else if(pageActive&&detail.value)stay.show()}
document.addEventListener('visibilitychange',visibility);onUnload(()=>document.removeEventListener('visibilitychange',visibility))
// #endif
function openSource(){const source=detail.value?.sourceUrl;if(!source)return;
 // #ifdef H5
 window.open(source,'_blank','noopener,noreferrer');return
 // #endif
 // #ifdef MP-WEIXIN
 uni.setClipboardData({data:String(source)})
 // #endif
}
const platform=uni
</script>
<template><view class="page"><text class="error">{{ error }}</text><view v-if="replacement" class="card notice-card"><view class="meta-line"><text class="badge">内容已更新</text><text class="muted">原页面已归档</text></view><text class="section-title">原资讯已撤下</text><template v-if="replacement.target"><text class="muted">新的公开资讯：{{ replacement.target.title }}</text><button style="margin-top:15px" @click="navigate('article','?id='+replacement.target.id)">查看新资讯 →</button><text class="muted small" style="margin-top:12px">关注与提醒设置已自动转移，可在“我的订阅”中管理。</text></template><text v-else class="muted">替换资讯暂不可见，请稍后再查看。</text></view><template v-if="detail"><view class="hero article-hero" :class="'template-'+detail.article.contentType.toLowerCase()"><view class="meta-line"><text class="badge">{{ detail.article.contentType }}</text><text class="muted">{{ detail.article.sourceName||'云迹' }}</text><text class="small">{{ detail.article.publishedAt?.slice(0,10) }}</text></view><text class="title">{{ detail.article.title }}</text><text class="subtitle">{{ detail.article.lifecycleState==='UPCOMING'?'待生效':detail.article.lifecycleState==='EXPIRED'?'已失效 · 历史信息':'生效中' }}</text><text v-if="detail.article.abnormal" class="error">内容已被举报，正在核查。</text></view><view v-if="detail.article.contentType==='NOTICE'" class="card notice-card"><text class="card-title">通知时间</text><text>开始：{{ detail.article.effectiveFrom||'发布即生效' }}</text><text>结束：{{ detail.article.effectiveTo||'长期有效' }}</text></view><view v-if="detail.article.contentType==='GUIDE'" class="card"><text class="card-title">阅读指南</text><text class="muted">先了解正文步骤，再查看解读和原始来源。</text></view><view class="card article-content"><text v-if="detail.article.summary" class="muted" style="margin-bottom:18px">{{ detail.article.summary }}</text><rich-text class="body" :nodes="detail.richText" /><view v-if="detail.interpretation" class="field"><text class="field-label">解读说明</text><rich-text :nodes="detail.interpretation" /></view><view v-if="detail.originalText" class="field"><text class="field-label">原始信息</text><text selectable>{{ detail.originalText }}</text></view><view v-if="detail.sourceUrl" class="field"><text class="field-label">原始来源</text><text selectable class="muted">{{ detail.sourceUrl }}</text><button class="quiet" @click="openSource">查看原文 / 复制链接</button></view><text v-if="detail.article.effectiveTo" class="muted small">有效至 {{ detail.article.effectiveTo }}</text></view><view v-if="updated" class="card notice-card"><text class="section-title">内容已有更新</text><text class="muted">旧版本不会被记为新版本已读。</text><button style="margin-top:15px" :disabled="busy" @click="refreshVersion">加载最新正文</button></view><view class="article-actions"><button class="secondary" :disabled="busy" @click="toggleFavorite">{{ favorite?'取消收藏':'收藏' }}</button><button :disabled="busy" @click="toggleFollow">{{ following?'取消关注':'关注更新' }}</button><button class="quiet" :disabled="busy||updated" @click="read">标记已读</button><button class="quiet" @click="navigate('notifications','?articleId='+id)">设置提醒</button><button class="quiet" @click="event('SHARE',id);platform.setClipboardData({data:detail.article.title+' · '+id})">分享</button><button class="danger" @click="report">举报</button></view></template></view></template>

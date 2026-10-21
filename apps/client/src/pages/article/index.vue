<script setup lang="ts">
import {onHide as onPageHide} from "@dcloudio/uni-app"
import {abandonLogin as cancelPageLogin} from "../../features/auth"
onPageHide(cancelPageLogin)

import LoginSheet from "../../components/LoginSheet.vue"

import {ref,computed} from 'vue'
import {onLoad,onShow,onHide,onUnload,onShareAppMessage,onShareTimeline} from '@dcloudio/uni-app'
import {request,navigate,event,token,authenticated,type Row} from '../../api/platform'
import {content} from '../../features/content'
import {contentLabel} from '../../features/catalog'
import type {ArticleDetail} from '../../types/api'
import type {ReplacementHintView} from '../../types/models'
import {visibleStay} from '../../features/telemetry'
import PageState from '../../components/PageState.vue'
const id=ref(''),detail=ref<ArticleDetail|null>(null),replacement=ref<ReplacementHintView|null>(null)
const error=ref(''),loading=ref(false),busy=ref(false),favorite=ref(false),following=ref(false),updated=ref(false),acknowledged=ref(false)
const rail=ref(false),source=ref(false),panel=ref(''),rule=ref<Row|null>(null)
const lifecycle=computed(()=>detail.value?.article.lifecycleState==='UPCOMING'?'待生效':detail.value?.article.lifecycleState==='EXPIRED'?'已失效 · 历史信息':'生效中')
const panelNames:Row={favorite:'收藏资讯',follow:'关注资讯',keywords:'关注关键词',share:'分享资讯',reminder:'设置强提醒'}
let pageActive=false
const stay=visibleStay(()=>id.value)
async function personal(){
 if(!token()){favorite.value=false;following.value=false;rule.value=null;return}
 const [follows,favorites,rules]=await Promise.all([content.follows(),content.favorites(),request('GET','/api/v1/me/reminders/rules?size=1&targetType=ARTICLE&targetId='+id.value)])
 following.value=follows.some(f=>f.targetType==='ARTICLE'&&f.targetId===id.value);favorite.value=favorites.some(f=>f.id===id.value);rule.value=rules.items[0]||null
}
async function load(){
 loading.value=true;error.value='';stay.flush();acknowledged.value=false
 try{
  try{detail.value=await content.detail(id.value);replacement.value=null}catch(e){if((e as Row).status!==404)throw e;detail.value=null;replacement.value=await content.replacement(id.value);if(replacement.value?.status==='NONE')throw e;return}
  await event('PAGE_VIEW',id.value);if(pageActive)stay.show()
  if(token()){await request('POST','/api/v1/me/history/'+id.value);await personal()}
 }catch(e){error.value=(e as Error).message}finally{loading.value=false}
}
async function act(fn:()=>Promise<void>){await authenticated(async()=>{if(busy.value)return;busy.value=true;error.value='';try{await fn()}catch(e){error.value=(e as Error).message}finally{busy.value=false}})}
async function open(kind:string){if(kind==='share'){panel.value=kind;return}await authenticated(async()=>{try{await personal();panel.value=kind}catch(e){error.value=(e as Error).message}})}
async function toggleFavorite(){await act(async()=>{await request('PUT','/api/v1/me/favorites/'+id.value,{enabled:!favorite.value});favorite.value=!favorite.value;panel.value=''})}
async function toggleFollow(){await act(async()=>{await request('PUT','/api/v1/me/follows/ARTICLE/'+id.value,{enabled:!following.value});following.value=!following.value;panel.value=''})}
async function followTopic(kind:string,target:string){await act(async()=>{await request('PUT','/api/v1/me/follows/'+kind+'/'+target,{enabled:true});uni.showToast({title:'已关注，可在信息盒子查看'})})}
async function read(){await act(async()=>{try{await request('PUT','/api/v1/me/read/'+id.value,{versionId:detail.value?.versionId});acknowledged.value=true;updated.value=false;uni.showToast({title:'已标记已读'})}catch(e){if((e as Row).status===409){updated.value=true;error.value='内容已有新版本，请先加载并阅读新正文，再确认已读。';return}throw e}})}
async function refreshVersion(){await load();if(!error.value)updated.value=false}
async function report(){await authenticated(()=>{uni.showModal({title:'举报内容',editable:true,placeholderText:'请说明问题',success:async r=>{if(r.confirm&&r.content)await act(async()=>{await request('POST','/api/v1/me/reports/'+id.value,{type:'OTHER',reason:r.content});uni.showToast({title:'已提交举报'})})}})})}
function editReminder(){panel.value='';navigate('notification-edit',rule.value?'?id='+rule.value.id:'?targetType=ARTICLE&targetId='+id.value)}
async function pauseReminder(){await act(async()=>{if(!rule.value)return;await request('PUT','/api/v1/me/reminders/rules/'+rule.value.id,{...rule.value,enabled:false,expectedVersion:rule.value.lockVersion});await personal();panel.value=''})}
function sharePath(){return '/pages/article/index?id='+id.value}
async function copyShare(){let link=sharePath()
 // #ifdef H5
 link=window.location.origin+window.location.pathname+'#'+sharePath()
 // #endif
 uni.setClipboardData({data:link,success(){void event('SHARE',id.value);panel.value=''}})
}
function timeline(){
 // #ifdef MP-WEIXIN
 uni.showShareMenu({withShareTicket:true,menus:['shareAppMessage','shareTimeline']});uni.showToast({title:'请点右上角菜单分享到朋友圈',icon:'none'})
 // #endif
}
onShareAppMessage(()=>{void event('SHARE',id.value);return {title:detail.value?.article.title||'云迹资讯',path:sharePath()}})
onShareTimeline(()=>({title:detail.value?.article.title||'云迹资讯',query:'id='+id.value}))
let wechat=false
// #ifdef MP-WEIXIN
wechat=true
// #endif
onLoad(q=>{id.value=String(q?.id||'');void load()})
onShow(()=>{pageActive=true;if(detail.value){stay.show();void personal().catch(e=>{error.value=(e as Error).message})}})
onHide(()=>{pageActive=false;panel.value='';stay.flush()});onUnload(()=>{pageActive=false;stay.flush()})
// #ifdef H5
function visibility(){if(document.hidden)stay.hide();else if(pageActive&&detail.value)stay.show()}
document.addEventListener('visibilitychange',visibility);onUnload(()=>document.removeEventListener('visibilitychange',visibility))
// #endif
function openSource(){const url=detail.value?.sourceUrl;if(!url)return
 // #ifdef H5
 window.open(url,'_blank','noopener,noreferrer');return
 // #endif
 // #ifdef MP-WEIXIN
 uni.setClipboardData({data:String(url)})
 // #endif
}
</script>
<template><view class="page article-page" :class="{'rail-open':rail}">
<PageState :busy="loading" :error="error" @retry="load"/>
<view v-if="replacement" class="card notice-card"><text class="badge">内容已更新</text><text class="section-title">原资讯已撤下</text><template v-if="replacement.target"><text class="muted">新的公开资讯：{{ replacement.target.title }}</text><button role="button" @click="navigate('article','?id='+replacement.target.id)">查看新资讯 →</button><text class="muted small">关注与提醒设置已自动转移，可在“管理关注”中管理。</text></template><text v-else class="muted">替换资讯暂不可见，请稍后再查看。</text></view>
<template v-if="detail"><view class="article-main">
<view class="hero article-hero"><view class="meta-line"><text class="badge">{{ contentLabel(detail.article.contentType) }}</text><text class="muted">{{ detail.article.sourceName||'云迹' }}</text><text class="small">{{ detail.article.publishedAt?.slice(0,10) }}</text></view><text class="title">{{ detail.article.title }}</text><text v-if="detail.article.abnormal" class="error">内容已被举报，正在核查。</text></view>
<view class="article-status"><view class="status-dot"/><text>{{ lifecycle }}</text><text class="muted">以发布单位最新通知为准</text></view>
<view v-if="['NOTICE','ACTIVITY'].includes(detail.article.contentType)" class="card notice-card"><text class="card-title">通知时间</text><text class="muted">开始：{{ detail.article.effectiveFrom||'发布即生效' }}</text><text class="muted">结束：{{ detail.article.effectiveTo||'长期有效' }}</text></view>
<view class="card article-content"><text class="card-title">正文</text><text v-if="detail.article.summary" class="muted article-summary">{{ detail.article.summary }}</text><rich-text class="body" :nodes="detail.richText"/><text v-if="!detail.richText" class="muted">暂无正文</text></view>
<view v-if="detail.interpretation" class="card"><text class="card-title">解读说明</text><rich-text class="body" :nodes="detail.interpretation"/></view>
<view v-if="detail.labels.length||detail.keywords.length" class="card"><text class="card-title">相关标签与关键词</text><view class="article-labels"><text v-for="l in detail.labels" :key="l.id" class="badge" @click="navigate('label','?id='+l.id)">{{ l.name }}</text><text v-for="k in detail.keywords" :key="k.id" class="badge blue" @click="navigate('search','?keywordId='+k.id)">{{ k.name }}</text></view></view>
<view class="card article-source"><view class="source-row" role="button" :aria-expanded="source" @click="source=!source"><text class="card-title">查看原始来源</text><text class="section-link">{{ source?'收起 ⌃':'展开 ⌄' }}</text></view><view v-if="source"><text class="muted">{{ detail.article.sourceName||'未提供发布单位' }} · {{ detail.article.publishedAt?.slice(0,10) }} · {{ contentLabel(detail.article.contentType) }}</text><text class="field-label">原文</text><scroll-view scroll-y class="source-scroll"><text class="source-text" selectable>{{ detail.originalText||'暂无原文' }}</text></scroll-view><template v-if="detail.sourceUrl"><text selectable class="muted small">{{ detail.sourceUrl }}</text><button role="button" class="quiet" @click="openSource">查看原文 / 复制链接</button></template></view></view>
<view class="card"><text class="muted">确认仅针对当前展示的正文版本，内容更新后需重新阅读。</text><button role="button" class="acknowledge" :disabled="busy||updated||acknowledged" @click="read">{{ acknowledged?'已知悉':'已知悉 / 标记已读' }}</button><text v-if="updated" class="section-title">内容已有更新</text><button role="button" v-if="updated" class="secondary" @click="refreshVersion">加载最新正文</button><button role="button" class="quiet report-link" @click="report">举报内容</button></view>
</view><view v-if="rail" class="article-rail"><button role="button" class="rail-button" @click="open('favorite')"><text class="rail-symbol">{{ favorite?'★':'☆' }}</text><text>{{ favorite?'已收藏':'收藏' }}</text></button><button role="button" class="rail-button" @click="open('follow')"><text class="rail-symbol">♡</text><text>{{ following?'已关注':'关注信息' }}</text></button><button role="button" class="rail-button" @click="open('keywords')"><text class="rail-symbol">#</text><text>关键词</text></button><button role="button" class="rail-button" @click="open('share')"><text class="rail-symbol">↗</text><text>分享</text></button><button role="button" class="rail-button" @click="open('reminder')"><text class="rail-symbol">♧</text><text>{{ rule?.enabled?'已设提醒':'强提醒' }}</text></button></view><button role="button" class="rail-toggle" :aria-label="rail?'收起操作栏':'展开操作栏'" @click="rail=!rail">{{ rail?'‹':'›' }}</button></template>
<view v-if="panel" class="sheet-mask modal-mask" @click="!busy&&(panel='')"><view class="filter-sheet" role="dialog" :aria-label="panelNames[panel]" @click.stop><view class="row"><text class="section-title">{{ panelNames[panel] }}</text><button role="button" class="icon-button" :disabled="busy" aria-label="关闭操作弹窗" @click="panel=''">×</button></view>
<template v-if="panel==='favorite'"><text class="muted">收藏后可在“我的 → 管理收藏”找到这条资讯。</text><button role="button" :disabled="busy" @click="toggleFavorite">{{ favorite?'取消收藏':'确认收藏' }}</button></template>
<template v-if="panel==='follow'"><text class="muted">关注后在信息盒子接收版本更新。外部消息须另设强提醒。</text><button role="button" :disabled="busy" @click="toggleFollow">{{ following?'取消关注':'确认关注' }}</button></template>
<template v-if="panel==='keywords'"><text class="field-label">本条资讯关联关键词</text><view class="tag-grid"><button role="button" v-for="k in detail?.keywords" :key="k.id" class="quiet" :disabled="busy" @click="followTopic('KEYWORD',k.id)">{{ k.name }} ＋</button></view><text v-if="!detail?.keywords.length" class="muted">本条资讯暂无关联关键词</text><text class="field-label">关联标签</text><view class="tag-grid"><button role="button" v-for="l in detail?.labels" :key="l.id" class="quiet" :disabled="busy" @click="followTopic('LABEL',l.id)">{{ l.name }} ＋</button></view><button role="button" class="quiet" @click="panel='';navigate('tag-tree')">选择其他推送标签</button></template>
<template v-if="panel==='share'"><view class="share-options"><button role="button" v-if="wechat" open-type="share">分享给微信好友</button><button role="button" v-if="wechat" class="secondary" @click="timeline">分享到朋友圈</button><button role="button" class="quiet" @click="copyShare">复制链接</button></view><text v-if="!wechat" class="muted">浏览器中可复制链接，在微信内可使用原生分享。</text></template>
<template v-if="panel==='reminder'"><text class="muted">{{ rule?.enabled?'该资讯已设强提醒，可以修改方式或暂停。':'从下一次更新开始跟踪；不会把当前资讯伪造成一条待发消息。' }}</text><button role="button" @click="editReminder">{{ rule?'修改提醒':'选择提醒方式' }}</button><button role="button" v-if="rule?.enabled" class="danger" :disabled="busy" @click="pauseReminder">暂停此强提醒</button></template>
</view></view><LoginSheet/></view></template>

<script setup lang="ts">
import {onHide as onPageHide} from "@dcloudio/uni-app"
import {abandonLogin as cancelPageLogin} from "../../features/auth"
onPageHide(cancelPageLogin)

import LoginSheet from "../../components/LoginSheet.vue"

import {ref,computed} from 'vue'
import {onShow,onUnload} from '@dcloudio/uni-app'
import {request,navigate,token,type Row} from '../../api/platform'
import {content} from '../../features/content'
import type {BoxView,BoxItemView} from '../../types/models'
import PageState from '../../components/PageState.vue'
const boxes=ref<BoxView[]>([]),showHidden=ref(false),error=ref(''),signedIn=ref(false),loading=ref(false),busy=ref(false)
const tab=ref<'CATEGORY'|'FOLLOWING'|'REPLACEMENT'>('CATEGORY'),expanded=ref<string[]>([]),revealed=ref(''),summaries=ref<Record<string,{busy:boolean;error:string;text:string;version:string}>>({})
const visibleBoxes=computed(()=>boxes.value.filter(b=>b.boxKind===tab.value&&(showHidden.value||!b.hidden)))
let generation=0,alive=true
async function load(){signedIn.value=!!token();error.value='';if(!signedIn.value){boxes.value=[];return}loading.value=true;try{boxes.value=await content.boxes()}catch(e){error.value=(e as Error).message}finally{loading.value=false}}
async function act(fn:()=>Promise<void>){if(busy.value)return;busy.value=true;error.value='';try{await fn();await load()}catch(e){error.value=(e as Error).message}finally{busy.value=false}}
function push(box:BoxView){return act(async()=>{await request('PUT','/api/v1/me/subscription-boxes/'+box.id+'/push',{enabled:!box.pushEnabled})})}
function hide(box:BoxView){return act(async()=>{await request('PUT','/api/v1/me/subscription-boxes/'+box.id+'/hidden',{hidden:!box.hidden})})}
function cancel(box:BoxView){uni.showModal({title:'取消订阅',content:'将移除此关注及对应盒子，已有强提醒规则请单独管理。',success:r=>{if(r.confirm)void act(async()=>{await request('PUT','/api/v1/me/follows/'+box.targetType+'/'+box.targetId,{enabled:false})})}})}
let startX=0,startY=0
function touchStart(e:Row){startX=e.changedTouches?.[0]?.clientX||0;startY=e.changedTouches?.[0]?.clientY||0}
function touchEnd(e:Row,item:BoxItemView){const x=e.changedTouches?.[0]?.clientX??startX,y=e.changedTouches?.[0]?.clientY??startY;if(startX-x>60&&Math.abs(y-startY)<30)revealed.value=item.id;else if(x-startX>60)revealed.value=''}
async function markRead(item:BoxItemView){await act(async()=>{try{await request('PUT','/api/v1/me/read/'+item.id,{versionId:item.currentVersionId});revealed.value=''}catch(e){if((e as Row).status===409)throw new Error('资讯已有新版本，请打开阅读后重新确认。');throw e}})}
async function summary(item:BoxItemView){
 const key=item.id,old=summaries.value[key];if(old?.busy)return
 const stamp=generation;summaries.value[key]={busy:true,error:'',text:'',version:item.currentVersionId}
 try{const d=await content.detail(key);if(alive&&stamp===generation)summaries.value[key]={busy:false,error:'',text:d.article.summary||'此资讯暂无摘要，请打开查看全文。',version:d.versionId}}
 catch(e){if(alive&&stamp===generation)summaries.value[key]={busy:false,error:(e as Error).message,text:'',version:item.currentVersionId}}
}
function expand(item:BoxItemView){if(expanded.value.includes(item.id)){expanded.value=expanded.value.filter(id=>id!==item.id);return}expanded.value.push(item.id);if(summaries.value[item.id]?.version!==item.currentVersionId||summaries.value[item.id]?.error)void summary(item)}
onShow(load);onUnload(()=>{alive=false;generation++})
</script>
<template><view class="page"><view class="hero"><text class="title">信息盒子</text></view><view v-if="!signedIn" class="card guest-card"><text class="card-title">登录后查看订阅更新</text><text class="muted">也可以先浏览公开资讯，稍后再登录。</text><view class="actions"><button role="button" @click="navigate('login')">登录</button><button role="button" class="secondary" @click="navigate('index')">浏览资讯</button></view></view>
<template v-else><view class="actions box-entry-row"><button role="button" class="secondary" @click="navigate('follows')">管理关注</button><button role="button" class="quiet" @click="navigate('tag-tree')">选择推送标签</button></view>
<view class="segmented subscription-tabs"><button role="button" :class="{active:tab==='CATEGORY'}" @click="tab='CATEGORY'">推送信息</button><button role="button" :class="{active:tab==='FOLLOWING'}" @click="tab='FOLLOWING'">关注更新</button><button role="button" :class="{active:tab==='REPLACEMENT'}" @click="tab='REPLACEMENT'">关注信息更替</button></view>
<view class="section-head"><text class="muted">左滑显示操作；展开摘要不会自动标记已读。</text><button role="button" class="quiet compact-button" @click="showHidden=!showHidden">{{ showHidden?'收起隐藏盒子':'显示隐藏盒子' }}</button></view>
<PageState :busy="loading" :error="error" :empty="!visibleBoxes.length&&!loading" empty-text="当前信息盒子为空。" @retry="load"/>
<view v-for="box in visibleBoxes" :key="box.id" class="card box-card"><view class="box-header"><text class="card-title">{{ box.name }}</text><text class="badge">{{ box.unreadCount }} 未读</text></view>
<view v-for="item in box.items" :key="item.id" class="box-item" @touchstart="touchStart" @touchend="touchEnd($event,item)"><view class="row"><text class="badge" :class="{blue:!item.unread}">{{ item.unread?'有更新':'已读' }}</text><button role="button" class="quiet" @click.stop="expand(item)">{{ expanded.includes(item.id)?'收起摘要 ⌃':'展开摘要 ⌄' }}</button></view><text class="card-title" @click="navigate('article','?id='+item.id)">{{ item.title }}</text>
<view v-if="expanded.includes(item.id)" class="box-expanded"><text v-if="summaries[item.id]?.busy">正在加载摘要…</text><template v-else-if="summaries[item.id]?.error"><text class="error">{{ summaries[item.id]?.error }}</text><button role="button" class="quiet" @click="summary(item)">重试摘要</button></template><text v-else>{{ summaries[item.id]?.text }}</text><button role="button" class="quiet" @click="navigate('article','?id='+item.id)">查看完整资讯 →</button></view>
<view class="row"><text class="box-time">{{ item.unread?'尚未确认当前版本':'已确认当前版本' }}</text><button role="button" v-if="item.unread" class="quiet" :disabled="busy" @click.stop="markRead(item)">标记已读</button></view><view v-if="revealed===item.id&&item.unread" class="swipe-read"><button role="button" :disabled="busy" @click.stop="markRead(item)">确认标记已读</button></view></view>
<view v-if="box.replacement?.target" class="list-item"><text class="muted">新资讯：{{ box.replacement.target.title }}</text><button role="button" class="quiet" @click="navigate('article','?id='+box.replacement!.target!.id)">查看新资讯</button><text class="muted small">关注与提醒设置已自动迁移；历史记录和既有授权额度保留。</text></view><text v-else-if="box.replacement?.status==='UNAVAILABLE'" class="muted">原资讯已撤下，替换资讯暂不可见。</text>
<view v-if="box.boxKind!=='REPLACEMENT'" class="actions box-tools"><button role="button" class="quiet" :disabled="busy" @click="push(box)">{{ box.pushEnabled?'暂停盒子推送':'恢复盒子推送' }}</button><button role="button" class="quiet" :disabled="busy" @click="hide(box)">{{ box.hidden?'取消隐藏':'隐藏盒子' }}</button><button role="button" class="danger" :disabled="busy" @click="cancel(box)">取消订阅</button><button role="button" v-if="['ARTICLE','KEYWORD'].includes(box.targetType)" class="quiet" @click="navigate('notification-edit','?targetType='+box.targetType+'&targetId='+box.targetId)">设置提醒</button></view>
<text v-if="!box.pushEnabled" class="muted">盒子推送已暂停，关注仍保留。</text><text v-else-if="!box.items.length&&box.boxKind!=='REPLACEMENT'" class="muted">暂无可见资讯</text></view></template><LoginSheet/></view></template>

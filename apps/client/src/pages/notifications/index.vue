<script setup lang="ts">
import {onHide as onPageHide} from "@dcloudio/uni-app"
import {abandonLogin as cancelPageLogin} from "../../features/auth"
onPageHide(cancelPageLogin)

import LoginSheet from "../../components/LoginSheet.vue"

import {ref} from 'vue'
import {onLoad,onShow} from '@dcloudio/uni-app'
import {request,navigate,token,type Row} from '../../api/platform'
import PageState from '../../components/PageState.vue'
const keywords=ref<Row[]>([])
const rules=ref<Row[]>([]),changes=ref<Row[]>([]),tab=ref('daily'),error=ref(''),busy=ref(false),loading=ref(false),signedIn=ref(false),page=ref(1),total=ref(0),changePage=ref(1),changeTotal=ref(0)
const counts=ref({daily:0,instant:0,keyword:0}),settings=ref<Row|null>(null)
async function load(){
 signedIn.value=!!token();if(!signedIn.value){rules.value=[];changes.value=[];return}
 loading.value=true;error.value=''
 try{
  const filter=tab.value==='keyword'?'targetType=KEYWORD':'mode='+(tab.value==='instant'?'INSTANT':'DAILY')+(tab.value==='daily'?'&targetType=ARTICLE':'&enabledOnly=true')
  const [r,c,d,i,k,s,kw]=await Promise.all([request('GET','/api/v1/me/reminders/rules?page='+page.value+'&size=20&'+filter),request('GET','/api/v1/me/reminders/changes?page='+changePage.value+'&size=20&mode=DAILY'),request('GET','/api/v1/me/reminders/rules?size=1&mode=DAILY'),request('GET','/api/v1/me/reminders/rules?size=1&mode=INSTANT&enabledOnly=true'),request('GET','/api/v1/me/reminders/rules?size=1&targetType=KEYWORD'),request('GET','/api/v1/me/reminders/settings'),request('GET','/api/v1/me/reminders/keywords')])
  keywords.value=kw;rules.value=r.items;total.value=r.total;changes.value=c.items;changeTotal.value=c.total;counts.value={daily:c.total,instant:i.total,keyword:kw.length};settings.value=s
 }catch(e){error.value=(e as Error).message}finally{loading.value=false}
}
async function act(fn:()=>Promise<void>){if(busy.value)return;busy.value=true;error.value='';try{await fn()}catch(e){error.value=(e as Error).message}finally{busy.value=false}}
async function toggle(r:Row){await act(async()=>{await request('PUT','/api/v1/me/reminders/rules/'+r.id,{...r,enabled:!r.enabled,expectedVersion:r.lockVersion});await load()})}
async function dismiss(r:Row){await act(async()=>{await request('DELETE','/api/v1/me/reminders/changes/'+r.id);await load()})}
async function switchTab(name:string){if(loading.value||busy.value)return;tab.value=name;page.value=1;await load()}
async function cancelKeyword(r:Row){const c=await uni.showModal({title:'取消关键词关注',content:'同时关闭该关键词的强提醒，确认继续？'});if(c.confirm)await act(async()=>{await request('PUT','/api/v1/me/follows/KEYWORD/'+r.id,{enabled:false});await load()})}
async function instant(c:Row){await act(async()=>{const p=await request('GET','/api/v1/me/reminders/rules?size=1&targetType=ARTICLE&targetId='+c.articleId);if(p.items.length)navigate('notification-edit','?id='+p.items[0].id+'&mode=INSTANT');else navigate('notification-edit','?targetType=ARTICLE&targetId='+c.articleId+'&mode=INSTANT')})}
function open(r:Row){navigate(r.targetType==='KEYWORD'?'keyword-updates':'article','?id='+r.targetId)}
onLoad(q=>{if(q?.articleId||q?.targetId)uni.redirectTo({url:'/pages/notification-edit/index?targetId='+String(q.articleId||q.targetId)+'&targetType='+String(q.targetType||'ARTICLE')})})
onShow(load)
</script>
<template><view class="page"><view class="hero"><text class="title">强提醒</text></view><view v-if="!signedIn" class="card guest-card"><text>登录后管理提醒</text><button role="button" @click="navigate('login')">登录</button></view><template v-else>
<view class="reminder-help"><view class="row"><text class="card-title">强提醒怎么用</text><text class="section-link" @click="navigate('notification-status')">查看说明 ›</text></view><text>日常提醒整理更新，由工作人员在企微发送；即时提醒使用微信一次性授权。</text></view>
<view class="segmented reminder-tabs"><button role="button" :class="{active:tab==='daily'}" :disabled="loading||busy" @click="switchTab('daily')">日常提醒 {{ counts.daily }}</button><button role="button" :class="{active:tab==='instant'}" :disabled="loading||busy" @click="switchTab('instant')">即时提醒 {{ counts.instant }}</button><button role="button" :class="{active:tab==='keyword'}" :disabled="loading||busy" @click="switchTab('keyword')">关键词 {{ counts.keyword }}</button></view>
<view v-if="tab==='instant'&&settings" class="card"><text class="card-title">一次性授权状态</text><text v-for="(p,i) in settings.permissions" :key="i" class="muted">可用 {{ p.available }} · 预留 {{ p.reserved }} · 已使用 {{ p.consumed }}</text><text v-if="!settings.permissions.length" class="muted">尚无有效授权</text></view>
<PageState :busy="loading" :error="error" @retry="load"/>
<template v-if="tab==='daily'"><view class="reminder-summary">待提醒更新 · {{ changeTotal }}</view><view v-for="c in changes" :key="c.id" class="card reminder-card"><text class="card-title" @click="navigate('article','?id='+c.articleId)">{{ c.title }}</text><text class="muted">{{ c.state==='BATCHED'?'已创建企微任务，等待工作人员发送':'待触发' }}</text><view class="actions"><button role="button" v-if="c.state==='PENDING'" class="quiet" :disabled="busy" @click="dismiss(c)">移除本次</button><button role="button" v-if="c.state==='PENDING'" class="secondary" :disabled="busy" @click="instant(c)">设为即时提醒</button></view></view><view v-if="!changes.length&&!loading" class="empty">暂无待提醒更新</view><view v-if="changeTotal>20" class="actions"><button role="button" :disabled="changePage===1||busy||loading" @click="changePage--;load()">上一页</button><button role="button" :disabled="changePage*20>=changeTotal||busy||loading" @click="changePage++;load()">下一页</button></view><view class="section-head"><text class="section-title">已设置的信息</text></view></template>
<template v-if="tab==='keyword'"><view v-for="k in keywords" :key="k.id" class="card reminder-card"><view class="row"><text class="card-title">{{ k.name }}</text><text class="badge">{{ k.newCount }} 条新信息</text></view><text v-if="!k.enabled" class="muted">强提醒已暂停</text><text class="muted">{{ k.latestTitle||'关注后暂无新信息' }}</text><view class="actions"><button role="button" class="quiet" @click="navigate('keyword-updates','?id='+k.id)">查看全部</button><button role="button" class="quiet" :disabled="busy" @click="cancelKeyword(k)">取消关注强提醒</button></view></view><view v-if="!keywords.length&&!loading" class="empty">还没有关注任何关键词</view></template>
<template v-else><view v-for="r in rules.filter(r=>tab==='instant'||r.targetType==='ARTICLE')" :key="r.id" class="card reminder-card"><view class="row"><view class="rule-copy" @click="open(r)"><text class="card-title">{{ r.title||'资讯' }}</text><text class="muted">{{ r.enabled?'已开启':'已暂停' }}</text></view><view class="rule-actions"><button role="button" class="quiet" :disabled="busy||loading" @click="toggle(r)">{{ r.enabled?'移除强提醒':'恢复强提醒' }}</button><button role="button" class="secondary" @click="navigate('notification-edit','?id='+r.id+(tab==='daily'?'&mode=INSTANT':''))">{{ tab==='daily'?'设为即时提醒':'修改方式' }}</button></view></view></view><view v-if="!rules.length&&!loading" class="empty">{{ tab==='instant'?'还没有授权中的即时提醒':'还没有日常强提醒' }}</view><view v-if="total>20" class="actions"><button role="button" :disabled="page===1||busy||loading" @click="page--;load()">上一页</button><text>{{ page }} 页</text><button role="button" :disabled="page*20>=total||busy||loading" @click="page++;load()">下一页</button></view></template>
<view class="reminder-link-row"><text @click="navigate('notification-history')">发送记录 ›</text><text @click="navigate('notification-status')">通道与授权 ›</text><text @click="navigate('notification-legacy')">原有日程提醒 ›</text></view><view class="bottom-actions"><button role="button" @click="navigate('notification-add')">新增强提醒</button><button role="button" class="quiet" @click="navigate('notification-settings')">强提醒设置</button></view>
</template><LoginSheet/></view></template>

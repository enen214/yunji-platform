<script setup lang="ts">
import { ref, computed } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { request, navigate, token, type Row } from '../../api/platform'
import { content } from '../../features/content'
import type { BoxView } from '../../types/models'
import type { CatalogItem } from '../../types/api'

const boxes = ref<BoxView[]>([]), keywords = ref<Row[]>([]), categories = ref<CatalogItem[]>([])
const q = ref(''), showHidden = ref(false), error = ref(''), signedIn = ref(false), tab = ref<'CATEGORY'|'FOLLOWING'|'REPLACEMENT'>('CATEGORY')
const visibleBoxes = computed(() => boxes.value.filter(box => box.boxKind === tab.value && (showHidden.value || !box.hidden)))

async function load() {
  signedIn.value = !!token(); error.value = ''
  if (!signedIn.value) { boxes.value = []; return }
  try { [boxes.value, categories.value] = await Promise.all([content.boxes(), content.categories()]) }
  catch (e) { error.value = (e as Error).message }
}
async function search() { try { keywords.value = await request('GET', '/api/v1/catalog/keywords?q=' + encodeURIComponent(q.value)) } catch (e) { error.value = (e as Error).message } }
async function follow(type: string, id: string) { if (!token()) { navigate('login'); return }; try { await request('PUT', '/api/v1/me/follows/' + type + '/' + id, { enabled: true }); await load() } catch (e) { error.value = (e as Error).message } }
async function hide(box: Row) { try { await request('PUT', '/api/v1/me/subscription-boxes/' + box.id + '/hidden', { hidden: !box.hidden }); await load() } catch (e) { error.value = (e as Error).message } }
async function cancel(box: Row) { try { await request('PUT', `/api/v1/me/follows/${box.targetType}/${box.targetId}`, { enabled: false }); await load() } catch (e) { error.value = (e as Error).message } }
async function push(box: Row) {try {await request('PUT','/api/v1/me/subscription-boxes/'+box.id+'/push',{enabled:!box.pushEnabled});await load()}catch(e){error.value=(e as Error).message}}
async function accept(box: Row) { try { await request('POST', '/api/v1/me/follows/articles/' + box.targetId + '/replacement', { targetId: box.replacement.target.id }); await load() } catch (e) { error.value = (e as Error).message } }
onShow(load)
</script>
<template>
  <view class="page">
    <view class="hero-panel"><view class="hero"><text class="title">我的订阅</text><text class="subtitle">把板块、关键词和单条资讯分开管理，更新进入对应信息盒子。</text></view></view>
    <view v-if="!signedIn" class="card guest-card"><text class="card-title">登录后查看订阅更新</text><text class="muted">也可以先浏览公开资讯，稍后再登录。</text><view class="actions"><button @click="navigate('login')">登录</button><button class="secondary" @click="navigate('index')">浏览资讯</button></view></view>
    <template v-if="signedIn">
      <view class="segmented subscription-tabs"><button :class="{active:tab==='CATEGORY'}" @click="tab='CATEGORY'">板块推送</button><button :class="{active:tab==='FOLLOWING'}" @click="tab='FOLLOWING'">关注更新</button><button :class="{active:tab==='REPLACEMENT'}" @click="tab='REPLACEMENT'">更替推送</button></view>
      <view v-if="tab==='CATEGORY'" class="search-card"><text class="card-title">允许推送的板块</text><text class="muted">订阅后，该板块发布的资讯会进入板块信息盒子。</text><view v-for="category in categories" :key="category.id" class="list-item row"><view><text class="card-title" style="font-size:15px;margin:0">{{ category.name }}</text><text class="muted">板块订阅</text></view><button class="quiet" @click="follow('CATEGORY', category.id)">订阅</button></view></view>
      <view v-if="tab==='FOLLOWING'" class="search-card"><view class="search-row"><input v-model="q" placeholder="搜索想关注的关键词" @confirm="search" /><button class="secondary" @click="search">查找</button></view><view v-for="keyword in keywords" :key="keyword.id" class="list-item row"><view><text class="card-title" style="font-size:15px;margin:0">{{ keyword.name }}</text><text class="muted">关键词订阅</text></view><button class="quiet" @click="follow('KEYWORD', keyword.id)">订阅</button></view></view>
      <view class="section-head"><text class="section-title">{{ tab==='CATEGORY'?'板块信息盒子':tab==='FOLLOWING'?'关注信息盒子':'更替信息盒子' }}</text><button class="quiet" @click="showHidden=!showHidden">{{ showHidden?'收起隐藏盒子':'显示隐藏盒子' }}</button></view>
      <template v-for="box in visibleBoxes" :key="box.id"><view class="card"><view class="row"><view><text class="card-title">{{ box.name }}</text><text class="muted">{{ box.targetType==='CATEGORY'?'板块更新':box.targetType==='ARTICLE'?'资讯更新':'关键词更新' }}</text></view><text class="badge">{{ box.unreadCount }} 未读</text></view><view v-if="box.boxKind!=='REPLACEMENT'" class="actions"><button class="quiet" @click="push(box)">{{ box.pushEnabled?'暂停盒子推送':'恢复盒子推送' }}</button><button class="quiet" @click="hide(box)">{{ box.hidden?'取消隐藏':'隐藏盒子' }}</button><button class="danger" @click="cancel(box)">取消订阅</button><button v-if="box.targetType!=='CATEGORY'" class="quiet" @click="navigate('notifications','?targetType='+box.targetType+'&targetId='+box.targetId)">设置提醒</button></view><view v-for="item in box.items" :key="item.id" class="list-item row" @click="navigate('article','?id='+item.id)"><text class="card-title" style="font-size:14px;margin:0">{{ item.title }}</text><text v-if="item.unread" class="badge">更新</text></view><view v-if="box.replacement?.target" class="list-item"><text class="muted">新资讯：{{ box.replacement.target.title }}</text><view class="actions"><button class="quiet" @click="navigate('article','?id='+box.replacement.target.id)">查看新资讯</button></view><text class="muted small">关注与提醒设置已自动迁移；历史记录和既有授权额度保留。</text></view><text v-else-if="box.replacement?.status==='UNAVAILABLE'" class="muted">原资讯已撤下，替换资讯暂不可见。</text><text v-if="!box.pushEnabled" class="muted">盒子推送已暂停，关注仍保留。</text><text v-else-if="!box.items.length && box.boxKind!=='REPLACEMENT'" class="muted">暂无可见资讯</text></view></template>
      <view v-if="!visibleBoxes.length" class="empty">当前信息盒子为空。</view>
    </template>
    <text class="error">{{ error }}</text>
  </view>
</template>

<script setup lang="ts">
let statusBarHeight = 0
// #ifdef MP-WEIXIN
statusBarHeight = uni.getSystemInfoSync().statusBarHeight || 0
// #endif
import { ref, computed, nextTick, getCurrentInstance } from 'vue'
import { onShow, onHide, onUnload, onReachBottom } from '@dcloudio/uni-app'
import { navigate, event, request, token, type Row } from '../../api/platform'
import { content } from '../../features/content'
import { catalogOptions, contentLabel } from '../../features/catalog'
import type { ArticleCard, CatalogItem } from '../../types/api'
import type { HomeView } from '../../types/models'
import { visibleExposure, type NativeExposureScope } from '../../features/telemetry'

const summary = ref<Row|null>(null)
let pageActive = false
const pageInstance = getCurrentInstance()
const exposure = visibleExposure(() => (pageInstance?.proxy as unknown as {$scope?:NativeExposureScope}|null)?.$scope)
const items = ref<ArticleCard[]>([])
const home = ref<HomeView>({ banners: [], recommendations: [], activityColumns: [] })
const catalogReady=ref(false)
const categories = ref<CatalogItem[]>([]), organizations = ref<CatalogItem[]>([])
const q = ref(''), categoryId = ref(''), organizationId = ref('')
const snapshot = ref(''), cursor = ref(''), more = ref(true), error = ref(''), busy = ref(false)
const organizationOptions = computed(() => catalogOptions(organizations.value))
const organizationLabel = computed(() => organizationOptions.value.find(o => o.item.id === organizationId.value)?.label || '全部学校与组织')
const hasFilter = computed(() => Boolean(q.value || categoryId.value || organizationId.value))
const brokenCovers = ref<Record<string, boolean>>({})

async function load(reset = true) {
  if (busy.value) return
  busy.value = true; error.value = ''
  try {
    if (reset) { exposure.reset(); snapshot.value = ''; cursor.value = ''; items.value = [] }
    let query = 'q=' + encodeURIComponent(q.value) + '&pageSize=20&hotOnly=' + !hasFilter.value
    if (snapshot.value) query += '&snapshotAt=' + encodeURIComponent(snapshot.value)
    if (cursor.value) query += '&cursor=' + encodeURIComponent(cursor.value)
    if (categoryId.value) query += '&categoryId=' + encodeURIComponent(categoryId.value)
    if (organizationId.value) query += '&organizationId=' + encodeURIComponent(organizationId.value)
    const result = await content.page(query)
    snapshot.value = result.snapshotAt; cursor.value = result.nextCursor || ''
    items.value.push(...result.items); more.value = Boolean(result.nextCursor)
    await nextTick(); exposure.observe()
  } catch (e) { error.value = (e as Error).message }
  finally { busy.value = false }
}
async function saveBanner(id:string){if(!token()){navigate('login');return}try{await request('PUT','/api/v1/me/favorites/'+id,{enabled:true});uni.showToast({title:'已收藏'})}catch(e){error.value=(e as Error).message}}
async function open(item: Row) { await event('SEARCH_CLICK', item.id); navigate('article', '?id=' + item.id) }
async function filter() { await event('FILTER', undefined, { q: q.value, categoryId: categoryId.value || null, organizationId: organizationId.value || null }); await load() }
function selectOrganization(index: number) { organizationId.value = organizationOptions.value[index - 1]?.item.id || ''; void filter() }
function selectCategory(id: string) { categoryId.value = id; void filter() }
function clearFilters() { q.value = ''; categoryId.value = ''; organizationId.value = ''; void filter() }
onShow(async () => {
  pageActive = true; exposure.show()
  try {
    [home.value, categories.value, organizations.value] = await Promise.all([content.home(), content.categories(), content.organizations()])
    catalogReady.value=true
    if (!categories.value.some(c => c.id === categoryId.value)) categoryId.value = ''
    if (!organizations.value.some(o => o.id === organizationId.value)) organizationId.value = ''
    summary.value=token()?await request('GET','/api/v1/me/discovery-summary'):null
    await load()
  } catch (e) { error.value = (e as Error).message }
})
onReachBottom(()=>{if(more.value)void load(false)})
onHide(() => { pageActive = false; exposure.hide() })
onUnload(() => { pageActive = false; exposure.hide() })
// #ifdef H5
function visibility() { if (document.hidden) exposure.hide(); else if (pageActive) { exposure.show(); exposure.observe() } }
document.addEventListener('visibilitychange', visibility)
onUnload(() => document.removeEventListener('visibilitychange', visibility))
// #endif
</script>
<template>
  <view class="page feed-page" :style="{paddingTop: statusBarHeight + 'px'}">
    <view class="feed-toolbar">
      <text class="feed-brand" data-testid="feed-title">云迹</text>
      <view class="feed-search" @click="navigate('search')">
        <text class="search-symbol" aria-hidden="true"></text>
        <input placeholder="搜索资讯" disabled @click="navigate('search')" />
        <button class="quiet search-submit" :disabled="busy" @click="navigate('search')">搜索</button>
      </view>
      <button class="quiet toolbar-profile" aria-label="我的" @click="navigate('me')"><text class="profile-symbol" aria-hidden="true"></text></button>
    </view>
    <scroll-view scroll-x class="channel-scroll">
      <view class="channel-list">
        <button class="channel" :class="{ active: !categoryId }" :disabled="busy" @click="selectCategory('')">全部</button>
        <button v-for="c in categories" :key="c.id" class="channel" :class="{ active: categoryId === c.id }" :disabled="busy" @click="selectCategory(c.id)">{{ c.name }}</button>
      </view>
    </scroll-view>
    <view class="filter-row">
      <picker data-testid="organization-filter" :data-ready="catalogReady&&!busy" :range="['全部学校与组织', ...organizationOptions.map(o => o.label)]" :value="organizationOptions.findIndex(o => o.item.id === organizationId) + 1" :disabled="busy||!catalogReady" @change="selectOrganization(Number($event.detail.value))">
        <view class="filter-chip" :class="{ selected: organizationId }">{{ organizationLabel }}<text class="chevron">⌄</text></view>
      </picker>
      <button v-if="hasFilter" class="quiet clear-filter" :disabled="busy" @click="clearFilters">重置</button>
    </view>
    <view v-if="summary" class="card notice-card" @click="navigate('subscriptions')"><text>关注更新 {{ summary.unreadCount }} 条 · 今日已推送 {{ summary.sentToday }} 条 ›</text></view><text class="error" role="alert">{{ error }}</text>
    <template v-if="!hasFilter">
<swiper v-if="home.banners.length" class="home-carousel" indicator-dots autoplay circular>      <swiper-item v-for="banner in home.banners" :key="banner.id"><view class="feature-banner" @click="event('BANNER_CLICK', banner.id); navigate(banner.linkType === 'ARTICLE' ? 'article' : 'page', banner.linkType === 'ARTICLE' ? '?id=' + banner.linkValue : '?key=' + banner.linkValue)">
        <image :src="banner.imageUrl" mode="aspectFill" class="banner-image" />
        <view class="banner-caption"><text>{{ banner.title }}</text><text class="banner-arrow">›</text></view>
<button v-if="banner.linkType==='ARTICLE'" class="banner-save quiet" @click.stop="saveBanner(banner.linkValue)">收藏资讯</button></view></swiper-item>
</swiper>      <view v-if="home.recommendations?.length" class="section-head"><text class="section-title">为你推荐</text><text class="muted small">精选</text></view>
      <view class="feed-grid">
        <view v-for="item in home.recommendations" :key="item.id" class="feed-card" @click="navigate('article', '?id=' + item.articleId)">
          <view class="feed-cover cover-featured"><text class="cover-kicker">精选资讯</text><text class="cover-title">{{ item.title }}</text><view class="cover-lines"></view></view>
          <text class="feed-card-title">{{ item.title }}</text><text class="feed-card-meta">{{ item.summary || '查看详情' }}</text>
        </view>
      </view>
    </template>
    <view class="section-head"><text class="section-title">{{ hasFilter ? '筛选结果' : '最新资讯' }}</text><text class="muted small">{{ busy ? '加载中' : '已加载 ' + items.length + ' 条' }}</text></view>
    <view class="feed-grid">
      <view v-for="(item, index) in items" :key="item.id" class="feed-card exposure-card" :data-article-id="item.id" @click="open(item)">
        <view class="feed-cover" :class="'cover-tone-' + index % 3">
          <image v-if="item.coverUrl && !brokenCovers[item.id]" :src="item.coverUrl" mode="aspectFill" class="feed-cover-image" @error="brokenCovers[item.id] = true" />
          <template v-else><text class="cover-kicker">{{ contentLabel(item.contentType) }}</text><text class="cover-title">{{ item.title }}</text><view class="cover-lines"></view></template>
          <view class="cover-footer"><text>{{ contentLabel(item.contentType) }}</text><text>{{ item.publishedAt?.slice(5, 10) }}</text></view>
        </view>
        <text class="feed-card-title">{{ item.title }}</text>
        <view class="feed-card-meta"><text class="source-symbol" aria-hidden="true"></text><text class="feed-source">{{ item.sourceName || '云迹' }}</text></view>
      </view>
    </view>
    <view v-if="!items.length && !busy" class="empty"><text>没有符合条件的资讯</text><button v-if="hasFilter" class="quiet" @click="clearFilters">清除筛选</button></view>
    <button v-if="more" class="secondary load-more" :disabled="busy" @click="load(false)">{{ busy ? '加载中…' : '加载更多资讯' }}</button>
  </view>
</template>

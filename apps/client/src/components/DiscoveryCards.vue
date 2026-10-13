<script setup lang="ts">
import { navigate } from '../api/platform'
import { contentLabel } from '../features/catalog'
import type { ArticleCard } from '../types/api'
defineProps<{items:ArticleCard[]}>()
</script>
<template><view class="discovery-list"><view v-for="item in items" :key="item.id" class="card result-card" @click="navigate('article','?id='+item.id)"><image v-if="item.coverUrl" :src="item.coverUrl" mode="aspectFill" class="result-cover"/><view class="result-copy"><view class="meta-line"><text class="badge">{{ contentLabel(item.contentType) }}</text><text class="muted small">{{ item.lifecycleState==='EXPIRED'?'已失效':item.lifecycleState==='UPCOMING'?'待生效':'生效中' }}</text></view><text class="card-title">{{ item.title }}</text><text class="muted">{{ item.summary }}</text><text class="small muted">{{ item.sourceName||'云迹' }} · {{ item.publishedAt?.slice(0,10) }}</text><text v-if="item.effectiveFrom||item.effectiveTo" class="small muted">{{ item.effectiveFrom||'不限起始' }} — {{ item.effectiveTo||'不限结束' }}</text></view></view></view></template>

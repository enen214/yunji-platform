<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { get, logout } from './api/client'
import {staffSession,canSection} from './permissions'
const route = useRoute(), router = useRouter(), session = staffSession
const nav = [ ['articles','资讯与审核','article:read'], ['categories','分类目录','catalog:manage'], ['organizations','学校与组织','catalog:manage'], ['keywords','关键词治理','catalog:manage'], ['activities','活动与报名','activity:manage'], ['review-campaigns','评审项目','review:manage'], ['review-applications','材料评审','review:decide'], ['packages','资料包','resource:manage'], ['subjects','科目','resource:manage'], ['dimensions','年级与专业','resource:manage'], ['exams','考试日程','resource:manage'], ['artifacts','插件发布','resource:manage'], ['files','文件治理','file:manage'], ['notifications','提醒账本','notification:manage'], ['banners','首页轮播','operation:manage'], ['recommendations','推荐位','operation:manage'], ['pages','协议与关于','operation:manage'], ['columns','活动栏目','operation:manage'], ['reports','内容举报','engagement:manage'], ['feedback','用户反馈','engagement:manage'], ['analytics','效果分析','analytics:read'], ['audit','操作审计','audit:read'], ['system','系统管理','system'] ]
watch(() => route.path, async () => { if (route.path !== '/login') try { session.value = await get('/api/v1/admin/session') } catch { session.value = null; await router.replace('/login') } }, { immediate: true })
async function exit() { await logout(); session.value = null; router.push('/login') }
</script>
<template>
 <router-view v-if="route.path === '/login'" />
 <div v-else class="shell">
  <aside><div class="brand">云迹<span>运营工作台</span></div><nav><template v-for="item in nav" :key="item[0]"><router-link v-if="canSection(item[0])" :to="'/' + item[0]">{{ item[1] }}</router-link></template></nav><button class="quiet" @click="exit">退出登录</button></aside>
  <main><header><span>校园信息服务</span><span class="badge">{{ session?.superAdmin ? '管理员' : '工作人员' }} · {{ session?.userId }}</span></header><router-view v-if="session && canSection(route.path.slice(1))" :key="route.path" /><p v-else-if="session" role="alert" class="error">当前账号没有此页面的操作权限。</p></main>
 </div>
</template>

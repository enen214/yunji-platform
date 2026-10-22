<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { get, logout } from './api/client'
import {staffSession,canSection} from './permissions'
const route = useRoute(), router = useRouter(), session = staffSession, sessionError=ref('')
let sessionRequest=0
const groups = [
 {title:'内容运营',items:[['articles','资讯与审核'],['content/notices','通知管理'],['content/history','通知历史'],['content/replacements','信息更替'],['content/strategy','推荐策略'],['catalog-tree','板块标签工作区'],['categories','板块管理'],['labels','板块标签'],['keywords','关键词治理'],['organizations','学校与组织'],['recommendations','推荐位'],['pages','协议管理']]},
 {title:'活动与资料',items:[['topics','活动专题'],['activities','活动与报名'],['banners','首页轮播'],['columns','活动栏目'],['review-campaigns','评审项目'],['review-applications','材料评审'],['packages','资料包'],['subjects','科目'],['dimensions','年级与专业'],['exams','考试日程'],['artifacts','插件发布'],['files','文件治理']]},
 {title:'提醒与企微',items:[['reminders/rules','提醒规则'],['reminders/records','发送记录'],['reminders/settings','每日提醒设置'],['reminders/instant','即时提醒设置'],['reminders/templates','模板接入'],['reminders/statistics','发送统计'],['reminders/monitor','通道监控'],['notifications','提醒账本']]},
 {title:'企业微信',items:[['reminders/wecom','企微任务'],['reminders/wecom-config','企微配置'],['reminders/wecom-operations','企微任务处理'],['reminders/wecom-logs','企微执行记录'],['reminders/wecom-statistics','企微统计']]},
 {title:'客户与统计',items:[['customers','客户用户'],['reports','内容举报'],['feedback','用户反馈'],['analytics/dashboard','数据看板'],['analytics/content','内容统计'],['analytics/behavior','行为统计'],['analytics/profile','用户概况'],['analytics','效果分析']]},
 {title:'系统管理',items:[['system','账号与权限'],['foundation/post','岗位管理'],['foundation/dict','字典类型'],['foundation/dict-data','字典数据'],['foundation/config','参数配置'],['foundation/notice','通知公告'],['foundation/client','客户端'],['foundation/cache','缓存监控'],['foundation/online','在线工作人员'],['foundation/login','登录日志'],['audit','操作审计']]}
]
function currentTitle(){return groups.flatMap(g=>g.items).find(i=>('/'+i[0]===route.path||i[0]===route.meta.section))?.[1]||'页面'}
function currentGroup(){return groups.find(g=>g.items.some(i=>('/'+i[0]===route.path||i[0]===route.meta.section)))?.title||'工作台'}
async function refreshSession(){const request=++sessionRequest;sessionError.value='';if(route.path==='/login')return;try{const value=await get('/api/v1/admin/session');if(request===sessionRequest)session.value=value}catch(e){if(request!==sessionRequest)return;if((e as {status?:number}).status===401){session.value=null;await router.replace('/login')}else sessionError.value='暂时无法核验会话，请重试。'}}
watch(() => route.path, refreshSession, { immediate: true })
async function exit() { await logout(); session.value = null; router.push('/login') }
</script>
<template>
 <router-view v-if="route.path === '/login'" />
 <div v-else class="shell">
  <aside><div class="brand">云迹<span>运营工作台</span></div><nav><details v-for="group in groups.filter(g=>g.items.some(i=>canSection(i[0])))" :key="group.title" :open="currentGroup()===group.title"><summary>{{ group.title }}</summary><template v-for="item in group.items" :key="item[0]"><router-link v-if="canSection(item[0])" :to="'/' + item[0]">{{ item[1] }}</router-link></template></details></nav><button class="quiet" @click="exit">退出登录</button></aside>
  <main><header><nav class="breadcrumbs" aria-label="面包屑"><router-link to="/articles">云迹</router-link><span>/</span><span>{{ currentGroup() }}</span><span>/</span><router-link v-if="route.meta.mode" :to="'/'+String(route.meta.section)">{{ currentTitle() }}</router-link><span v-else aria-current="page">{{ currentTitle() }}</span><span v-if="route.meta.mode">/ {{ route.meta.mode==='new'?'新增':'编辑' }}</span></nav><span class="badge">{{ session?.superAdmin ? '管理员' : '工作人员' }} · {{ session?.userId }}</span></header><div v-if="sessionError" role="alert" class="error">{{ sessionError }}<button class="quiet" @click="refreshSession">重试会话核验</button></div><router-view v-if="session && canSection(String(route.meta.section||route.path.slice(1)))" :key="route.path" /><p v-else-if="session" role="alert" class="error">当前账号没有此页面的操作权限。</p></main>
 </div>
</template>

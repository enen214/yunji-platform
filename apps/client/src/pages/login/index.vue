<script setup lang="ts">
import { ref } from 'vue';import { request,setToken } from '../../api/platform'
const code=ref(''),appId=ref('local-client'),error=ref(''),busy=ref(false),isLocal=import.meta.env.DEV
let wechatAvailable=false
// #ifdef MP-WEIXIN
wechatAvailable=true
// #endif
function finish(){if(getCurrentPages().length>1)uni.navigateBack();else uni.reLaunch({url:'/pages/index/index'})}
async function submit(){busy.value=true;error.value='';try{const data=await request('POST','/api/v1/auth/customer/local',{code:code.value,appId:appId.value});setToken(data.accessToken);finish()}catch(e){error.value=(e as Error).message}finally{busy.value=false}}
async function wechat(){busy.value=true;error.value='';uni.login({provider:'weixin',success:async result=>{try{const data=await request('POST','/api/v1/auth/customer/wechat',{code:result.code,appId:import.meta.env.VITE_WECHAT_APP_ID});setToken(data.accessToken);finish()}catch(e){error.value=(e as Error).message}finally{busy.value=false}},fail(){error.value='微信登录不可用';busy.value=false}})}
</script>
<template><view class="page"><view class="hero-panel"><view class="hero"><text class="eyebrow">WELCOME TO YUNJI</text><text class="title">登录云迹</text><text class="subtitle">登录后管理订阅、报名和个人资料，让校园信息始终在手边。</text></view></view><view class="card"><view class="meta-line" style="margin-bottom:17px"><text class="badge">安全登录</text><text class="muted">你的校园身份由平台保护</text></view><button v-if="wechatAvailable" :disabled="busy" @click="wechat">微信登录</button><text v-else-if="!isLocal" class="muted">请使用微信小程序登录。</text><template v-if="isLocal"><view class="section-head"><text class="section-title">本地验收登录</text><text class="section-link">仅开发环境</text></view><text class="muted">使用验收工作台签发的单次登录码，有效期两分钟。</text><view class="field"><text class="field-label">登录码</text><input v-model="code" placeholder="粘贴单次 code" /></view><button :disabled="busy||!code" @click="submit">登录合成用户</button></template><text class="error">{{ error }}</text></view><text class="muted" style="text-align:center;margin:20px 16px">登录即表示你同意平台的使用协议和隐私政策。</text></view></template>

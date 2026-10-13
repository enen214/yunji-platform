<script setup lang="ts">
import {ref} from 'vue';import {onShow} from '@dcloudio/uni-app';import {request,navigate,token} from '../../api/platform'
const profile=ref(false),feedback=ref(''),error=ref(''),busy=ref(false),platform=uni
onShow(()=>{profile.value=!!token();if(!profile.value)feedback.value=''})
async function act(fn:()=>Promise<void>){if(busy.value)return;busy.value=true;error.value='';try{await fn()}catch(e){error.value=(e as Error).message}finally{busy.value=false}}
</script>
<template><view class="page"><text class="error">{{ error }}</text><button v-if="!profile" @click="navigate('login')">登录后反馈</button><template v-else><view class="card"><text class="card-title">平台反馈</text><text class="muted" style="margin-bottom:12px">告诉我们哪里可以做得更好。</text><textarea v-model="feedback" placeholder="描述你的建议或遇到的问题" maxlength="2000" /><button :disabled="busy||!feedback" style="margin-top:12px" @click="act(async()=>{await request('POST','/api/v1/me/feedback',{description:feedback});feedback='';platform.showToast({title:'反馈已提交'})})">提交反馈</button></view></template></view></template>

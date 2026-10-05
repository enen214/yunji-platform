<script setup lang="ts">
import { ref } from 'vue';import { onLoad } from '@dcloudio/uni-app';import { request,token,navigate,type Row } from '../../api/platform'
const page=ref<Row|null>(null),key=ref(''),error=ref('')
async function accept(){if(!token()){navigate('login');return}try{await request('POST','/api/v1/me/consents',{versionId:page.value?.versionId,type:key.value==='terms'?'TERMS':'PRIVACY'});uni.showToast({title:'同意记录已保存'})}catch(e){error.value=(e as Error).message}}
onLoad(async q=>{key.value=String(q?.key||'about');try{page.value=await request('GET','/api/v1/pages/'+key.value)}catch(e){error.value=(e as Error).message}})
</script>
<template><view class="page"><text class="error">{{ error }}</text><template v-if="page"><view class="hero"><text class="title">{{ page.title }}</text><text class="muted">版本 {{ page.versionNo }} · {{ page.publishedAt }}</text></view><view class="card body"><text style="white-space:pre-wrap">{{ page.content }}</text></view><button v-if="['terms','privacy'].includes(key)" @click="accept">同意此版本</button></template></view></template>

<script setup lang="ts">
import {onHide as onPageHide} from "@dcloudio/uni-app"
import {abandonLogin as cancelPageLogin} from "../../features/auth"
onPageHide(cancelPageLogin)

import LoginSheet from "../../components/LoginSheet.vue"

import {ref} from 'vue';import {onLoad} from '@dcloudio/uni-app';import {navigate} from '../../api/platform'
import {content} from '../../features/content'
import type {ArticleDetail} from '../../types/api'
import PageState from '../../components/PageState.vue'
const id=ref(''),title=ref('活动专栏'),detail=ref<ArticleDetail|null>(null),busy=ref(false),error=ref('')
async function load(){busy.value=true;error.value='';try{detail.value=await content.detail(id.value)}catch(e){error.value=(e as Error).message}finally{busy.value=false}}
onLoad(q=>{id.value=String(q?.articleId||'');title.value=String(q?.title||'活动专栏');void load()})
</script><template><view class="page"><view class="hero"><text class="title">{{ title }}</text><text class="subtitle">活动介绍与相关资讯</text></view><PageState :busy="busy" :error="error" @retry="load"/><view v-if="detail" class="card"><text class="card-title">{{ detail.article.title }}</text><text class="muted">{{ detail.article.summary }}</text><view class="field"><rich-text class="body" :nodes="detail.richText"/></view><button role="button" @click="navigate('article','?id='+id)">查看资讯详情</button></view><view class="secondary-services"><button role="button" class="secondary" @click="navigate('activity-overview')">活动报名</button><button role="button" class="quiet" @click="navigate('services')">学生申报</button><button role="button" class="quiet" @click="navigate('resource')">资料与工具</button></view><LoginSheet/></view></template>

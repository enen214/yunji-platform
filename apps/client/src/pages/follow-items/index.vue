<script setup lang="ts">
import {onHide as onPageHide} from "@dcloudio/uni-app"
import {abandonLogin as cancelPageLogin} from "../../features/auth"
onPageHide(cancelPageLogin)

import LoginSheet from "../../components/LoginSheet.vue"

import {ref,computed} from 'vue'
import {onLoad,onShow} from '@dcloudio/uni-app'
import {request,navigate,token,type Row} from '../../api/platform'
import {followGroups} from '../../features/follows'
import PageState from '../../components/PageState.vue'
const kind=ref('keywords'),group=ref(''),title=ref('更多关注'),q=ref(''),rows=ref<Row[]>([]),busy=ref(false),loading=ref(false),error=ref('')
const matched=computed(()=>followGroups(rows.value,kind.value).find(g=>g.key===group.value))
const visible=computed(()=>(matched.value?.items||[]).filter(r=>String(r.name||'').toLowerCase().includes(q.value.trim().toLowerCase())))
onLoad(o=>{kind.value=o?.kind==='info'?'info':'keywords';group.value=String(o?.group||'');title.value=kind.value==='keywords'?'更多关键词':'更多消息'})

async function load(){loading.value=true;error.value='';try{rows.value=token()?await request('GET','/api/v1/me/follows'):[]}catch(e){error.value=(e as Error).message}finally{loading.value=false}}
async function remove(r:Row){if(busy.value)return;const c=await uni.showModal({title:'取消关注',content:'同时关闭该对象的强提醒，确认继续？'});if(!c.confirm)return;busy.value=true;try{await request('PUT','/api/v1/me/follows/'+r.targetType+'/'+r.targetId,{enabled:false});await load()}catch(e){error.value=(e as Error).message}finally{busy.value=false}}
function open(r:Row){navigate(r.targetType==='KEYWORD'?'keyword-updates':r.targetType==='ARTICLE'?'article':r.targetType==='LABEL'?'label':'board','?id='+r.targetId)}
onShow(load)
</script><template><view class="page"><view class="hero"><text class="title">{{ matched?.name||title }}</text></view><view class="search-row"><input v-model="q" maxlength="100" placeholder="搜索已关注的名称"/><button role="button" class="quiet" @click="q=''">清空</button></view><PageState :busy="loading" :error="error" :empty="!visible.length&&!loading" empty-text="没有匹配的关注" @retry="load"/><view v-for="r in visible" :key="r.id" class="card row"><text @click="open(r)">{{ r.name||'已归档对象' }}</text><button role="button" class="quiet compact-button" :disabled="busy" @click="remove(r)">取消关注</button></view><text v-if="rows.length>=200" class="muted">当前最多显示最近 200 项关注</text><LoginSheet/></view></template>


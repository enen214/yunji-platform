<script setup lang="ts">
import {onHide as onPageHide} from "@dcloudio/uni-app"
import {abandonLogin as cancelPageLogin} from "../../features/auth"
onPageHide(cancelPageLogin)

import LoginSheet from "../../components/LoginSheet.vue"

import {ref,computed} from 'vue'
import {onShow} from '@dcloudio/uni-app'
import {request,navigate,token,type Row} from '../../api/platform'
import {followGroups} from '../../features/follows'
import PageState from '../../components/PageState.vue'
const rows=ref<Row[]>([]),error=ref(''),signedIn=ref(false),busy=ref(false),loading=ref(false),tab=ref('keywords'),expanded=ref<string[]>([])
const groups=computed(()=>followGroups(rows.value,tab.value))
async function load(){loading.value=true;error.value='';signedIn.value=!!token();try{rows.value=signedIn.value?await request('GET','/api/v1/me/follows'):[]}catch(e){error.value=(e as Error).message}finally{loading.value=false}}
function toggle(type:string){expanded.value=expanded.value.includes(type)?expanded.value.filter(t=>t!==type):[...expanded.value,type]}
async function remove(r:Row){if(busy.value)return;busy.value=true;try{await request('PUT','/api/v1/me/follows/'+r.targetType+'/'+r.targetId,{enabled:false});await load()}catch(e){error.value=(e as Error).message}finally{busy.value=false}}
function open(r:Row){navigate(r.targetType==='ARTICLE'?'article':r.targetType==='KEYWORD'?'keyword-updates':r.targetType==='LABEL'?'label':'board','?id='+r.targetId)}
onShow(load)
</script><template><view class="page"><view class="hero"><text class="title">管理关注</text></view><button role="button" v-if="!signedIn" @click="navigate('login')">登录</button><template v-else><view class="segmented"><button role="button" :class="{active:tab==='keywords'}" @click="tab='keywords'">关键词</button><button role="button" :class="{active:tab==='info'}" @click="tab='info'">信息</button></view><view class="actions"><button role="button" class="secondary" @click="navigate('tag-tree')">选择板块与标签</button><button role="button" class="quiet" @click="navigate('keywords')">搜索关键词</button></view><PageState :busy="loading" :error="error" :empty="!groups.length&&!loading" empty-text="暂无此类关注" @retry="load"/>
<view v-for="g in groups" :key="g.key" class="card following-group"><view class="group-header" role="button" :aria-expanded="expanded.includes(g.key)" @click="toggle(g.key)"><view class="group-copy"><text class="card-title">{{ g.name }}</text><text class="muted">{{ expanded.includes(g.key)?'点击收起':'点击展开预览' }}</text></view><text class="group-count">{{ g.items.length }}</text><text class="chevron">{{ expanded.includes(g.key)?'⌃':'⌄' }}</text></view><view v-if="expanded.includes(g.key)" class="group-preview"><view v-for="f in g.items.slice(0,4)" :key="f.id" class="list-item row"><text @click="open(f)">{{ f.name||'已归档对象' }}</text><button role="button" class="quiet compact-button" :disabled="busy" @click="remove(f)">取消关注</button></view><text class="group-all" @click="navigate('follow-items','?kind='+tab+'&group='+encodeURIComponent(g.key))">{{ tab==='keywords'?'更多关键词':'更多消息' }} · 查看全部 {{ g.items.length }} 条 →</text></view></view><text class="muted small">按真实标签归类；多标签对象可出现于多组，组计数不能直接相加。</text><text v-if="rows.length>=200" class="muted">当前接口最多返回最近 200 项关注；超过此规模请由接手团队扩展服务端分页。</text></template><LoginSheet/></view></template>

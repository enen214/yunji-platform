<script setup lang="ts">
import {ref} from 'vue';import {onShow} from '@dcloudio/uni-app';import {request,navigate,token,type Row} from '../../api/platform'
const rows=ref<Row[]>([]),error=ref(''),signedIn=ref(false),busy=ref(false)
async function load(){signedIn.value=!!token();rows.value=signedIn.value?await request('GET','/api/v1/me/follows'):[]}
async function remove(r:Row){if(busy.value)return;busy.value=true;try{await request('PUT','/api/v1/me/follows/'+r.targetType+'/'+r.targetId,{enabled:false});await load()}catch(e){error.value=(e as Error).message}finally{busy.value=false}}
onShow(async()=>{try{await load()}catch(e){error.value=(e as Error).message}})
</script><template><view class="page"><view class="hero"><text class="title">管理关注</text></view><text class="error">{{ error }}</text><button v-if="!signedIn" @click="navigate('login')">登录</button><view class="actions"><button class="secondary" @click="navigate('tag-tree')">选择板块与标签</button><button class="quiet" @click="navigate('keywords')">搜索关键词</button></view><view v-for="f in rows" :key="f.id" class="card"><text class="card-title">{{ f.name }}</text><text class="muted">{{ ({CATEGORY:'板块',LABEL:'标签',ARTICLE:'资讯',KEYWORD:'关键词'} as Row)[f.targetType] }}</text><button class="danger" :disabled="busy" @click="remove(f)">取消关注</button></view><view v-if="signedIn&&!rows.length" class="empty">暂无关注</view></view></template>

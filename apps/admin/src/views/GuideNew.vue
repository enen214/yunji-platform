<script setup lang="ts">
/**
 * 新建攻略：一步进编辑器（需求书 F3）。
 *
 * 原来要「资讯管理 → 新建资讯 → 填完保存 → 再点打开编辑器」四步，左侧菜单也没有入口。
 * 这里只收进编辑器必需的四项（标题 / 板块 / 标签 / 关键词），创建出的条目落 OFFLINE，
 * 建完直接 replace 到编辑器，读者端看不到半成品。
 */
import {ref, onMounted, computed} from 'vue'
import {useRouter} from 'vue-router'
import {get, request} from '../api/client'

type Row = Record<string, any>
const router = useRouter()
const categories = ref<Row[]>([])
const labels = ref<Row[]>([])
const busy = ref(false)
const error = ref('')
const form = ref({title: '', categoryId: '', labelIds: [] as string[], keywordText: ''})
const labelsOfCategory = computed(() => labels.value.filter((l) => String(l.categoryId) === String(form.value.categoryId)))

onMounted(async () => {
  try {
    ;[categories.value, labels.value] = await Promise.all([get('/api/v1/catalog/categories'), get('/api/v1/catalog/labels')])
  } catch (e) {
    error.value = (e as Error).message
  }
})

async function create() {
  if (busy.value) return
  error.value = ''
  const keywords = form.value.keywordText.split(/[,，\n]/).map((s) => s.trim()).filter(Boolean)
  if (!form.value.title.trim()) return (error.value = '请填标题')
  if (!form.value.categoryId) return (error.value = '请选板块')
  if (!form.value.labelIds.length) return (error.value = '至少选一个标签')
  if (!keywords.length) return (error.value = '关键词至少填一个（全局复用同名词）')
  busy.value = true
  try {
    const body = {
      title: form.value.title.trim(),
      contentType: 'GUIDE',
      categoryIds: [form.value.categoryId],
      labelIds: form.value.labelIds,
      keywordNames: keywords,
      contentWeight: 1,
      hotDays: 0,
      lifespan: 'LONG',
      pushEnabled: false,
      expectedVersion: 0,
    }
    const saved: Row = await request('POST', '/api/v1/admin/articles', body)
    router.replace('/articles/' + saved.id + '/guide')
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
</script>

<template>
<section>
 <div class="title-row">
  <div>
   <h1>新建攻略</h1>
   <p class="muted">填完这四项直接进编辑器。条目先落「已下线」，读者看不到，排版完点发布才上线。</p>
  </div>
  <button class="quiet" @click="router.push('/articles')">返回资讯管理</button>
 </div>
 <form class="panel" @submit.prevent="create">
  <label>标题<input v-model="form.title" required maxlength="255" placeholder="例如：新生报到流程（2026 版）"/></label>
  <div class="form-grid">
   <label>板块<select v-model="form.categoryId" required @change="form.labelIds = []"><option value="">请选择</option><option v-for="c in categories" :key="c.id" :value="String(c.id)">{{ c.name }}</option></select></label>
   <label>标签 · 至少一个<select v-model="form.labelIds" multiple required size="5"><option v-for="l in labelsOfCategory" :key="l.id" :value="String(l.id)">{{ l.name }}</option></select></label>
  </div>
  <label>关键词 · 逗号或换行分隔<textarea v-model="form.keywordText" rows="2" placeholder="报到、新生、流程（全局复用同名词，至少一个）"/></label>
  <p class="error" role="alert">{{ error }}</p>
  <button :disabled="busy">{{ busy ? '正在创建…' : '创建并进入编辑器' }}</button>
 </form>
</section>
</template>

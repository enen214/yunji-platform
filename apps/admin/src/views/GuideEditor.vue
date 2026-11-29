<script setup lang="ts">
import {ref,computed,onMounted} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {get,request} from '../api/client'

type Row=Record<string,any>
type Finding={rule:string;level:string;elementId?:string|null;message:string}
type CheckResult={blocking:Finding[];warnings:Finding[]}

const route=useRoute(),router=useRouter()
const id=computed(()=>String(route.params.id||''))
const doc=ref<Row>(blank())
const version=ref(0)
const title=ref('')
const busy=ref(false),dirty=ref(false),error=ref(''),notice=ref('')
const past=ref<string[]>([]),future=ref<string[]>([])
const selectedId=ref('')
const check=ref<CheckResult|null>(null)
const preview=ref(false)
const loaded=ref(false)
/** 服务端编译的 StylePlan：画布与预览都只吃这份产物，前端不再自己合并样式 */
const plan=ref<Row|null>(null)
const previewState=ref<'idle'|'running'|'stale'>('idle')

/* ---------------- 文档骨架 ---------------- */

function blank(){
  return {schema:'guide-layout/1',elements:[],sentences:[],styles:{},readingOrder:[],assets:[]}
}

function uid(prefix:string){
  return prefix+'_'+Math.random().toString(36).slice(2,8)
}

const elements=computed<Row[]>(()=>(doc.value.elements||[]).filter((e:Row)=>e&&e.id))
const selected=computed<Row|null>(()=>elements.value.find(e=>e.id===selectedId.value)||null)
/** 模板事件闭包里用：selected 可能为 null，这里给出非空视图，配合 v-if="selected" 使用。 */
const current=computed<Row>(()=>selected.value||({} as Row))
const selectedSentences=computed<Row[]>(()=>(doc.value.sentences||[]).filter((s:Row)=>s.elementId===selectedId.value))

function sentencesOf(elementId:string){
  const list:Row[]=(doc.value.sentences||[]).filter((s:Row)=>s.elementId===elementId)
  const ranked=doc.value.readingOrder||[]
  return list.slice().sort((a:Row,b:Row)=>{
    const ia=ranked.indexOf(a.id),ib=ranked.indexOf(b.id)
    if(ia!==ib)return (ia<0?Number.MAX_SAFE_INTEGER:ia)-(ib<0?Number.MAX_SAFE_INTEGER:ib)
    return Number(a.order||0)-Number(b.order||0)
  })
}

/** 阅读顺序恒等于「块顺序 + 块内句子顺序」，任何改动后都重算一遍，保证不会漏句。 */
function rebuild(){
  const els=elements.value
  const ordered:Row[]=[]
  els.forEach(el=>{
    const own=(doc.value.sentences||[]).filter((s:Row)=>s.elementId===el.id)
    own.sort((a:Row,b:Row)=>Number(a.order||0)-Number(b.order||0))
    own.forEach((s:Row,i:number)=>{s.order=i;ordered.push(s)})
  })
  // 没有归属元素的句子（理论上不该存在）追加在最后，避免静默丢内容
  const orphans=(doc.value.sentences||[]).filter((s:Row)=>!els.some(el=>el.id===s.elementId))
  doc.value.sentences=ordered.concat(orphans)
  doc.value.readingOrder=doc.value.sentences.map((s:Row)=>s.id)
}

function withHistory(fn:()=>void){
  past.value.push(JSON.stringify(doc.value))
  if(past.value.length>80)past.value.shift()
  future.value=[]
  fn()
  rebuild()
  dirty.value=true
  notice.value=''
  schedulePreview()
}

function undo(){
  if(!past.value.length)return
  future.value.push(JSON.stringify(doc.value))
  doc.value=JSON.parse(past.value.pop() as string)
  dirty.value=true
  ensureSelection()
  schedulePreview()
}
function redo(){
  if(!future.value.length)return
  past.value.push(JSON.stringify(doc.value))
  doc.value=JSON.parse(future.value.pop() as string)
  dirty.value=true
  ensureSelection()
  schedulePreview()
}
function ensureSelection(){
  if(!elements.value.some(e=>e.id===selectedId.value))selectedId.value=elements.value[0]?.id||''
}

/* ---------------- 载入 / 保存 ---------------- */

async function act(fn:()=>Promise<void>){
  if(busy.value)return
  busy.value=true;error.value='';notice.value=''
  try{await fn()}catch(e){error.value=(e as Error).message}finally{busy.value=false}
}

async function load(){
  await act(async()=>{
    const data:Row=await get('/api/v1/admin/articles/'+id.value)
    title.value=data.title||''
    version.value=Number(data.lockVersion||0)
    if(data.guideLayout){
      try{
        const parsed=JSON.parse(data.guideLayout)
        doc.value={schema:parsed.schema||'guide-layout/1',elements:parsed.elements||[],sentences:parsed.sentences||[],styles:parsed.styles||{},readingOrder:parsed.readingOrder||[],assets:parsed.assets||[]}
      }catch(e){error.value='库里存的排版文档不是合法 JSON，已从空白开始';doc.value=blank()}
    }else{
      doc.value=seed()
    }
    if(!elements.value.length)doc.value=seed()
    rebuild()
    ensureSelection()
    loaded.value=true
    schedulePreview(true)
  })
}

/** 空白攻略的默认三段：标题 / 正文 / 提示，直接可改，比纯空画布好用。 */
function seed():Row{
  const t=uid('e'),
        b=uid('e'),
        n=uid('e')
  return {
    schema:'guide-layout/1',assets:[],
    styles:{
      st_t:{fontSize:24,fontWeight:600,color:'#1F3A2E',lineHeight:1.4},
      st_b:{fontSize:16,color:'#333333',lineHeight:1.9},
      st_n:{fontSize:14,color:'#5B7065',lineHeight:1.7,backgroundColor:'#F2F7F4'}
    },
    elements:[
      {id:t,type:'title',role:'body',parentId:null,childIndex:0,zOrder:0,rect:{x:0.04,y:0,w:0.92,h:null},hStrategy:'CONTENT',styleRefIds:['st_t'],inlineStyle:{},imageUrl:null,locked:false,visible:true},
      {id:b,type:'text',role:'body',parentId:null,childIndex:1,zOrder:1,rect:{x:0.04,y:0.01,w:0.92,h:null},hStrategy:'CONTENT',styleRefIds:['st_b'],inlineStyle:{},imageUrl:null,locked:false,visible:true},
      {id:n,type:'text',role:'body',parentId:null,childIndex:2,zOrder:2,rect:{x:0.08,y:0.01,w:0.84,h:null},hStrategy:'CONTENT',styleRefIds:['st_n'],inlineStyle:{},imageUrl:null,locked:false,visible:true}
    ],
    sentences:[
      {id:uid('s'),elementId:t,order:0,text:'标题写在这里'},
      {id:uid('s'),elementId:b,order:1,text:'第一句正文。'},
      {id:uid('s'),elementId:n,order:2,text:'提示：这句会显示在浅色提示块里。'}
    ],
    readingOrder:[]
  }
}

async function save(){
  if(!loaded.value)return
  await act(async()=>{
    const body={layout:JSON.stringify(doc.value),expectedVersion:version.value}
    const data:Row=await request('PUT','/api/v1/admin/articles/'+id.value+'/guide-layout',body)
    version.value=Number(data.lockVersion||version.value+1)
    dirty.value=false
    notice.value='已保存。读者端刷新后即为新排版。'
  })
}

async function validate(){
  await act(async()=>{
    check.value=await request('POST','/api/v1/admin/articles/guide-layout/validate',{layout:JSON.stringify(doc.value)})
    const blocking=check.value?.blocking?.length||0,warnings=check.value?.warnings?.length||0
    notice.value=blocking?`有 ${blocking} 项阻断，必须先改`:`校验通过${warnings?`，另有 ${warnings} 条提示`:''}`
  })
}

/* ---------------- 块操作 ---------------- */

const TYPES=[{v:'title',n:'标题块'},{v:'text',n:'正文块'},{v:'image',n:'图片块'}]

function addBlock(type:string){
  withHistory(()=>{
    const styleKey=type==='title'?'st_t':'st_b'
    if(!doc.value.styles[styleKey])doc.value.styles[styleKey]=type==='title'?{fontSize:24,fontWeight:600,color:'#1F3A2E',lineHeight:1.4}:{fontSize:16,color:'#333333',lineHeight:1.9}
    const el:Row={id:uid('e'),type,role:'body',parentId:null,childIndex:elements.value.length,zOrder:elements.value.length,rect:{x:0.04,y:0.02,w:0.92,h:null},hStrategy:'CONTENT',styleRefIds:[styleKey],inlineStyle:{},imageUrl:type==='image'?'https://':null,locked:false,visible:true}
    doc.value.elements.push(el)
    if(type!=='image')doc.value.sentences.push({id:uid('s'),elementId:el.id,order:0,text:'新句子'})
    selectedId.value=el.id
  })
}

function removeBlock(el:Row){
  if(!confirm(`删除「${label(el)}」及其 ${sentencesOf(el.id).length} 句正文？`))return
  withHistory(()=>{
    doc.value.elements=doc.value.elements.filter((e:Row)=>e.id!==el.id)
    doc.value.sentences=doc.value.sentences.filter((s:Row)=>s.elementId!==el.id)
    doc.value.elements.forEach((e:Row,i:number)=>{e.childIndex=i;e.zOrder=i})
    ensureSelection()
  })
}

function moveBlock(el:Row,delta:number){
  const list=doc.value.elements as Row[]
  const from=list.findIndex(e=>e.id===el.id),to=from+delta
  if(from<0||to<0||to>=list.length)return
  withHistory(()=>{
    const [item]=list.splice(from,1)
    list.splice(to,0,item)
    list.forEach((e,i)=>{e.childIndex=i;e.zOrder=i})
  })
}

function dragStart(e:DragEvent,el:Row){(e as any).dataTransfer?.setData('text/plain',el.id)}
function dropOn(target:Row){
  const list=doc.value.elements as Row[]
  const moving=list.findIndex(e=>e.id===movingId.value)
  const to=list.findIndex(e=>e.id===target.id)
  if(moving<0||to<0||moving===to)return
  withHistory(()=>{
    const [item]=list.splice(moving,1)
    list.splice(to,0,item)
    list.forEach((e,i)=>{e.childIndex=i;e.zOrder=i})
  })
}
const movingId=ref('')

/* ---------------- 句子操作 ---------------- */

function addSentence(el:Row){
  withHistory(()=>{doc.value.sentences.push({id:uid('s'),elementId:el.id,order:selectedSentences.value.length,text:'新句子'})})
}
function removeSentence(s:Row){
  withHistory(()=>{doc.value.sentences=doc.value.sentences.filter((x:Row)=>x.id!==s.id)})
}
function moveSentence(s:Row,delta:number){
  const own=sentencesOf(s.elementId)
  const from=own.findIndex(x=>x.id===s.id),to=from+delta
  if(from<0||to<0||to>=own.length)return
  withHistory(()=>{const [item]=own.splice(from,1);own.splice(to,0,item);own.forEach((x,i)=>{x.order=i})})
}

/* ---------------- 样式写入（写进 inlineStyle，编译由服务端统一做） ---------------- */

function setSentenceText(s:Row,value:string){
  if(String(s.text||'')===value)return
  withHistory(()=>{s.text=value})
}
function setStyle(el:Row,key:string,value:unknown){
  const prev=(el.inlineStyle||{})[key]
  if(String(prev??'')===String(value??''))return
  withHistory(()=>{
    el.inlineStyle=Object.assign({},el.inlineStyle||{})
    if(value===''||value===null||value===undefined)delete el.inlineStyle[key]
    else el.inlineStyle[key]=value
  })
}
const NUM_STYLE=[{k:'fontSize',n:'字号',min:10,max:72,step:1},{k:'lineHeight',n:'行高',min:1,max:3,step:0.1}]

/* ---------------- 渲染：只吃服务端编译的 StylePlan ---------------- */

/** 编辑器改动后重新编译；350ms 防抖，避免每敲一个字都打接口。 */
let previewTimer:ReturnType<typeof setTimeout>|undefined
function schedulePreview(now=false){
  previewState.value='running'
  if(previewTimer)clearTimeout(previewTimer)
  const run=async()=>{
    try{
      const data:Row=await request('POST','/api/v1/admin/articles/guide-layout/preview',{layout:JSON.stringify(doc.value)})
      plan.value=data.plan
      previewState.value='idle'
    }catch(e){
      // 文档还不合法（422）时保留上一版画面，不打断编辑
      previewState.value='stale'
    }
  }
  if(now)void run()
  else previewTimer=setTimeout(()=>void run(),350)
}

function pct(v:unknown,fallback=0){
  const n=Number(v)
  return Number.isFinite(n)?n:fallback
}

const planBlocks=computed<Row[]>(()=>Array.isArray(plan.value?.blocks)?(plan.value as Row).blocks:[])
const sentenceText=computed<Record<string,string>>(()=>{
  const map:Record<string,string>={}
  for(const s of (doc.value.sentences||[])) map[String(s.id)]=String(s.text??'')
  return map
})

/** 块外框：直接用编译产物里的百分比，不再在前端算一遍坐标 */
function boxStyle(block:Row){
  const out:Row={marginLeft:pct(block.ml)+'%',width:pct(block.w,100)+'%',marginTop:pct(block.mt)+'%'}
  const z=Number(block.z)
  if(Number.isFinite(z)&&z!==0)out.zIndex=String(z)
  return out
}

/** 句子样式：只认 plan.styles，前端不再做 styleRefIds / inlineStyle 合并 */
function styleForSid(sid:string){
  const s:(Row)=(plan.value?.styles||{})[sid]||{}
  const out:Row={display:'block'}
  const size=Number(s.fontSize)
  if(Number.isFinite(size)&&size>0)out.fontSize=size+'px'
  if(s.color)out.color=String(s.color)
  const lh=Number(s.lineHeight)
  if(Number.isFinite(lh)&&lh>0)out.lineHeight=String(lh)
  if(s.fontWeight)out.fontWeight=String(s.fontWeight)
  if(s.textAlign)out.textAlign=String(s.textAlign)
  if(s.letterSpacing!=null)out.letterSpacing=String(s.letterSpacing)+'px'
  if(s.backgroundColor)out.backgroundColor=String(s.backgroundColor)
  if(s.textDecoration)out.textDecoration=String(s.textDecoration)
  return out
}

/** 属性面板回显：取该元素第一句已编译出来的样式 */
function styleOf(el:Row){
  const first=(doc.value.sentences||[]).find((s:Row)=>s.elementId===el.id)
  return first?((plan.value?.styles||{})[first.id]||{}):{}
}

function label(el:Row){
  if(el.type==='image')return '图片块'
  const first=sentencesOf(el.id)[0]?.text||'（空）'
  return (el.type==='title'?'标题：':'正文：')+first.slice(0,12)
}

onMounted(load)
</script>

<template>
<section class="ge">
 <div class="title-row">
  <div>
   <h1>自由排版 · {{ title||'攻略' }}</h1>
   <p class="muted">正文每句是独立的原生文本节点，读者可逐句长按复制；保存后立即生效，不改动标题与板块。</p>
  </div>
  <div class="actions">
   <button class="quiet" :disabled="busy" @click="router.push('/articles')">返回列表</button>
   <button class="quiet" :disabled="busy||!past.length" @click="undo">撤销</button>
   <button class="quiet" :disabled="busy||!future.length" @click="redo">重做</button>
   <button class="secondary" :disabled="busy" @click="validate">校验</button>
   <button class="secondary" :disabled="busy" @click="preview=true">预览</button>
   <button :disabled="busy||!loaded" @click="save">{{ busy?'处理中…':(dirty?'保存':'已保存') }}</button>
  </div>
 </div>
 <p class="error" role="alert">{{ error }}</p>
 <p role="status">{{ notice }}</p>

 <div class="ge-grid">
  <!-- 图层 -->
  <div class="panel ge-col">
   <h2>图层顺序</h2>
   <p class="muted small">从上到下就是读者的阅读顺序，可拖动排序。</p>
   <div class="layer-list">
    <div v-for="el in elements" :key="el.id" class="layer" :class="{on:el.id===selectedId}" draggable="true"
      @dragstart="dragStart($event,el);movingId=el.id" @dragover.prevent @drop.prevent="dropOn(el)" @click="selectedId=el.id">
     <span class="grip">⋮⋮</span>
     <span class="layer-name">{{ label(el) }}</span>
     <span class="layer-type">{{ el.type }}</span>
     <button class="quiet mini" :disabled="busy" @click.stop="moveBlock(el,-1)">↑</button>
     <button class="quiet mini" :disabled="busy" @click.stop="moveBlock(el,1)">↓</button>
     <button class="danger mini" :disabled="busy" @click.stop="removeBlock(el)">×</button>
    </div>
   </div>
   <div class="actions add-row">
    <button v-for="t in TYPES" :key="t.v" class="quiet" :disabled="busy" @click="addBlock(t.v)">+ {{ t.n }}</button>
   </div>
  </div>

  <!-- 画布 -->
  <div class="panel ge-col canvas-col">
   <div class="canvas-bar"><h2>画布</h2><span class="muted small">750 设计稿宽 · 按手机宽度等比缩放</span></div>
   <div class="canvas-wrap">
    <div class="canvas">
     <template v-for="b in planBlocks" :key="b.id">
      <img v-if="b.img!==undefined&&b.img!==null" class="c-img" :src="b.img" :style="boxStyle(b)" :class="{on:b.id===selectedId}" @click="selectedId=b.id" alt=""/>
      <div v-else class="c-block" :class="{on:b.id===selectedId}" :style="boxStyle(b)" @click="selectedId=b.id">
       <span v-for="sid in (b.sids||[])" :key="sid" class="c-s" :style="styleForSid(sid)">{{ sentenceText[sid] }}</span>
       <span v-if="!(b.sids||[]).length" class="c-ph">（空块，右侧加一句）</span>
      </div>
     </template>
     <p v-if="!planBlocks.length" class="empty">{{ previewState==='stale'?'文档还有阻断项，先按右侧提示改完再编译':'正在编译排版…' }}</p>
    </div>
   </div>
  </div>

  <!-- 属性 -->
  <div class="panel ge-col">
   <h2>属性</h2>
   <p v-if="!selected" class="muted">先在画布或图层里选中一个块。</p>
   <template v-if="selected">
    <p class="badge">{{ selected.type }} · {{ selected.id }}</p>
    <div class="form-grid">
     <label>左缩进 %<input type="number" min="0" max="100" step="1" :value="Math.round(pct(current.rect?.x)*100)" @change="withHistory(()=>{current.rect=Object.assign({},current.rect,{x:Number(($event.target as HTMLInputElement).value)/100})})"/></label>
     <label>宽度 %<input type="number" min="2" max="100" step="1" :value="Math.round(pct(current.rect?.w,1)*100)" @change="withHistory(()=>{current.rect=Object.assign({},current.rect,{w:Number(($event.target as HTMLInputElement).value)/100})})"/></label>
     <label>上间距 %<input type="number" min="0" max="100" step="1" :value="Math.round(pct(current.rect?.y)*100)" @change="withHistory(()=>{current.rect=Object.assign({},current.rect,{y:Number(($event.target as HTMLInputElement).value)/100})})"/></label>
    </div>
    <label v-if="selected.type==='image'">图片地址（只允许 https）
     <input type="url" :value="selected.imageUrl||''" placeholder="https://" @change="withHistory(()=>{current.imageUrl=($event.target as HTMLInputElement).value.trim()})"/>
    </label>
    <div class="form-grid">
     <label v-for="f in NUM_STYLE" :key="f.k">{{ f.n }}
      <input type="number" :min="f.min" :max="f.max" :step="f.step" :value="styleOf(current)[f.k]??''" @change="setStyle(current,f.k,($event.target as HTMLInputElement).value===''?'':Number(($event.target as HTMLInputElement).value))"/>
     </label>
     <label>字重<select :value="String(styleOf(current).fontWeight||'')" @change="setStyle(current,'fontWeight',($event.target as HTMLSelectElement).value)"><option value="">默认</option><option value="400">400</option><option value="600">600</option></select></label>
     <label>对齐<select :value="String(styleOf(current).textAlign||'')" @change="setStyle(current,'textAlign',($event.target as HTMLSelectElement).value)"><option value="">默认</option><option value="left">左</option><option value="center">中</option><option value="right">右</option></select></label>
     <label>文字颜色<input type="color" :value="String(styleOf(current).color||'#333333')" @change="setStyle(current,'color',($event.target as HTMLInputElement).value)"/></label>
     <label>背景色<input type="color" :value="String(styleOf(current).backgroundColor||'#FFFFFF')" @change="setStyle(current,'backgroundColor',($event.target as HTMLInputElement).value)"/></label>
    </div>
    <div v-if="styleOf(current).backgroundColor" class="actions">
     <button class="quiet" :disabled="busy" @click="setStyle(current,'backgroundColor','')">去掉背景色</button>
    </div>

    <template v-if="selected.type!=='image'">
     <h3>正文句子（{{ selectedSentences.length }}）</h3>
     <p class="muted small">一句一行，顺序即阅读顺序。</p>
     <div v-for="(s,i) in selectedSentences" :key="s.id" class="s-row">
      <textarea rows="2" :value="s.text" maxlength="2000" @change="setSentenceText(s,($event.target as HTMLTextAreaElement).value)"/>
      <div class="s-ops">
       <button class="quiet mini" :disabled="busy||i===0" @click="moveSentence(s,-1)">↑</button>
       <button class="quiet mini" :disabled="busy||i===selectedSentences.length-1" @click="moveSentence(s,1)">↓</button>
       <button class="danger mini" :disabled="busy" @click="removeSentence(s)">删除</button>
      </div>
     </div>
     <button class="quiet" :disabled="busy" @click="addSentence(current)">+ 加一句</button>
    </template>
   </template>
  </div>
 </div>

 <!-- 校验结果 -->
 <div v-if="check" class="panel check-panel">
  <div class="title-row"><h2>校验结果</h2><button class="quiet" @click="check=null">收起</button></div>
  <p v-if="!check.blocking.length" class="ok">阻断项 0 条，可以保存。</p>
  <div v-if="check.blocking.length">
   <h3>阻断（{{ check.blocking.length }}）</h3>
   <ul><li v-for="f in check.blocking" :key="f.rule+f.message"><code>{{ f.rule }}</code> {{ f.message }}<button v-if="f.elementId" class="quiet mini" @click="selectedId=f.elementId">定位</button></li></ul>
  </div>
  <div v-if="check.warnings.length">
   <h3>提示（{{ check.warnings.length }}）</h3>
   <ul><li v-for="f in check.warnings" :key="f.rule+f.message"><code>{{ f.rule }}</code> {{ f.message }}</li></ul>
  </div>
 </div>

 <!-- 预览 -->
 <div v-if="preview" class="overlay" @click.self="preview=false">
  <div class="dialog phone-dialog">
   <div class="title-row"><h2>读者视角预览</h2><button class="quiet" @click="preview=false">关闭</button></div>
   <div class="phone">
    <div class="phone-body">
     <template v-for="b in planBlocks" :key="b.id">
      <img v-if="b.img!==undefined&&b.img!==null" class="c-img" :src="b.img" :style="boxStyle(b)" alt=""/>
      <div v-else :style="boxStyle(b)">
       <span v-for="sid in (b.sids||[])" :key="sid" class="c-s" :style="styleForSid(sid)">{{ sentenceText[sid] }}</span>
      </div>
     </template>
     <p v-if="!planBlocks.length" class="empty">还在编译，稍等一秒再点。</p>
    </div>
   </div>
  </div>
 </div>
</section>
</template>

<style scoped>
.ge-grid{display:grid;grid-template-columns:260px minmax(320px,1fr) 330px;gap:18px;align-items:start}
.ge-col{max-height:calc(100vh - 210px);overflow:auto}
.ge h2{font-size:16px;margin:0 0 6px}
.ge h3{font-size:14px;margin:20px 0 6px}
.small{font-size:12px}
.layer-list{display:flex;flex-direction:column;gap:6px;margin:10px 0}
.layer{display:flex;align-items:center;gap:6px;padding:8px 8px;border:1px solid #e2ece8;border-radius:9px;background:#fff;cursor:pointer}
.layer.on{border-color:#176b61;box-shadow:0 0 0 2px #176b6120}
.layer-name{flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-size:13px}
.layer-type{display:none}
.grip{color:#9fb3ad;cursor:grab;letter-spacing:-2px}
.mini{padding:2px 7px;font-size:12px;border-radius:6px}
.add-row{margin-top:8px}
.canvas-col{overflow:visible}
.canvas-bar{display:flex;align-items:baseline;gap:10px;margin-bottom:10px}
.canvas-wrap{display:flex;justify-content:center;background:#f5f8f6;border-radius:12px;padding:16px}
.canvas{width:375px;background:#fff;border-radius:14px;padding:18px 16px 26px;box-shadow:0 10px 30px #1f3a2e12;min-height:360px}
.c-block{box-sizing:border-box;border-radius:4px;cursor:pointer;padding:1px 0}
.c-block.on{outline:1px dashed #176b61;outline-offset:3px}
.c-s{display:block;word-break:break-word}
.c-ph{color:#b3c2bd;font-size:13px}
.c-img{display:block;width:100%;border-radius:6px;cursor:pointer}
.c-img.on{outline:1px dashed #176b61;outline-offset:3px}
.s-row{display:flex;gap:6px;align-items:flex-start;margin-bottom:8px}
.s-row textarea{flex:1;font-size:13px;line-height:1.5}
.s-ops{display:flex;flex-direction:column;gap:4px}
.ge input[type=color]{height:34px;padding:2px;border-radius:7px}
.check-panel{margin-top:18px}
.check-panel ul{margin:6px 0 0;padding-left:18px}
.check-panel li{margin:4px 0;line-height:1.6}
.check-panel code{background:#eef5f2;border-radius:4px;padding:1px 5px;font-size:12px;color:#176b61}
.ok{color:#176b61;font-weight:600}
.phone-dialog{width:min(460px,100%)}
.phone{display:flex;justify-content:center;padding:6px 0 2px}
.phone-body{width:375px;padding:22px 18px 34px;background:#fff;border:1px solid #e2ece8;border-radius:16px;min-height:420px}
@media(max-width:1200px){.ge-grid{grid-template-columns:1fr}.ge-col{max-height:none}}
</style>

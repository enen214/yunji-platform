<script setup lang="ts">
import {ref,computed,onMounted,onBeforeUnmount} from 'vue'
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
const selection=ref<string[]>([])
/** 单选视图：旧代码里的 selectedId.value=xxx 仍然有效，多选直接改 selection。 */
const selectedId=computed<string>({get:()=>selection.value[0]||'',set(v:string){selection.value=v?[v]:[]}})
const draftSaved=ref(false)
const splitInfo=ref<{before:number;after:number}|null>(null)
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
  const alive=selection.value.filter((id:string)=>elements.value.some(e=>e.id===id))
  if(alive.length!==selection.value.length)selection.value=alive
  if(!selection.value.length)selection.value=elements.value[0]?.id?[elements.value[0].id]:[]
}

/* ---------------- 载入 / 保存 ---------------- */

async function act(fn:()=>Promise<void>){
  if(busy.value)return
  busy.value=true;error.value='';notice.value=''
  try{await fn()}catch(e){error.value=(e as Error).message}finally{busy.value=false}
}

async function load(skipGuard=false){
  const run=async()=>{
    const data:Row=await get('/api/v1/admin/articles/'+id.value)
    title.value=data.title||''
    version.value=Number(data.lockVersion||0)
    // 有未发布草稿时优先编辑草稿，避免运营以为改动丢了
    const source=data.guideLayoutDraft||data.guideLayout
    if(source){
      try{
        const parsed=JSON.parse(source)
        doc.value={schema:parsed.schema||'guide-layout/1',elements:parsed.elements||[],sentences:parsed.sentences||[],styles:parsed.styles||{},readingOrder:parsed.readingOrder||[],assets:parsed.assets||[]}
      }catch(e){error.value='库里存的排版文档不是合法 JSON，已从空白开始';doc.value=blank()}
    }else{
      doc.value=seed()
    }
    if(!elements.value.length)doc.value=seed()
    draftSaved.value=!!data.guideLayoutDraft
    if(!source&&data.carrierType==='LONG_IMAGE')notice.value='这条是存量长图攻略，还没有排版文档。现在保存草稿会新建一份排版，发布后正文改用新排版（原长图仍留在库里，读者端不再展示）。'
    dirty.value=false
    rebuild()
    ensureSelection()
    loaded.value=true
    schedulePreview(true)
  }
  if(skipGuard)await run();else await act(run)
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

/** 存草稿：只写草稿区，读者端看不到（方案 §1.4 saveDraft）。 */
async function saveDraft(){
  if(!loaded.value)return
  await act(async()=>{
    const body={layout:JSON.stringify(doc.value),expectedVersion:version.value}
    const data:Row=await request('PUT','/api/v1/admin/articles/'+id.value+'/guide-layout',body)
    version.value=Number(data.lockVersion||version.value+1)
    dirty.value=false
    draftSaved.value=true
    notice.value='草稿已保存。读者端还是上一版，点「发布」才上线。'
  })
}

/** 发布：校验 → 服务端按标点切句固化 → 编译上线（方案 §1.4 publish）。 */
async function publish(){
  if(!loaded.value)return
  await act(async()=>{
    const chk:CheckResult=await request('POST','/api/v1/admin/articles/guide-layout/validate',{layout:JSON.stringify(doc.value)})
    check.value=chk
    if(chk.blocking.length){
      error.value='有 '+chk.blocking.length+' 项阻断，按校验结果改完再发布'
      return
    }
    const data:Row=await request('POST','/api/v1/admin/articles/'+id.value+'/guide-layout/publish',{layout:JSON.stringify(doc.value),expectedVersion:version.value,changeSummary:''})
    version.value=Number(data.lockVersion||version.value+1)
    dirty.value=false
    draftSaved.value=false
    notice.value='已发布。服务端已按标点固化句子边界，读者端刷新即为新排版。'
    // 发布后文档会被切句，重新载入拿固化后的版本（句子 id 会变）
    await load(true)
  })
}

/** 按标点重切（只读接口）：把当前文档就地换成服务端切句结果。 */
async function splitByPunctuation(){
  await act(async()=>{
    const data:Row=await request('POST','/api/v1/admin/articles/guide-layout/split',{layout:JSON.stringify(doc.value)})
    const parsed=JSON.parse(data.layout)
    withHistory(()=>{
      doc.value.elements=parsed.elements||doc.value.elements
      doc.value.sentences=parsed.sentences||doc.value.sentences
      doc.value.readingOrder=parsed.readingOrder||[]
    })
    splitInfo.value={before:Number(data.before||0),after:Number(data.after||0)}
    notice.value=`已按标点重切：${data.before} 句 → ${data.after} 句`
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
    // 图片块默认留空：不要给 "https://" 这种能过校验却加载不出来的空壳地址
    const el:Row={id:uid('e'),type,role:'body',parentId:null,childIndex:elements.value.length,zOrder:elements.value.length,rect:{x:0.04,y:0.02,w:0.92,h:null},hStrategy:'CONTENT',styleRefIds:[styleKey],inlineStyle:{},imageUrl:null,locked:false,visible:true}
    doc.value.elements.push(el)
    if(type!=='image')doc.value.sentences.push({id:uid('s'),elementId:el.id,order:0,text:'新句子'})
    selectedId.value=el.id
  })
  // withHistory 内部会清 notice，所以提示必须放在它之后
  if(type==='image')notice.value='图片块建好了，请在右侧填 https 图片地址，否则校验会拦（避免发出去是裂图）。'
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

/* ---------------- 画布交互：拖动 / 缩放宽度 / 框选 / 画布缩放 ----------------
 * 坐标语义沿用数据模型：rect.x=左缩进、rect.w=宽度、rect.y=与上一块的间距（都是百分比）。
 * 拖动过程只改本地 override 立即反馈，松手才写回文档并触发一次重编译，
 * 否则每个 pointermove 都打一次预览接口，画布会明显卡。
 */
const zoom=ref(1)
const dragOverride=ref<Record<string,{x:number;y:number;w:number}>>({})
const marquee=ref<{x:number;y:number;w:number;h:number}|null>(null)
let dragState:{mode:'move'|'resize'|'marquee';startX:number;startY:number;canvasW:number;ids:string[];base:Record<string,{x:number;y:number;w:number}>}|null=null

function elementById(eid:string){return elements.value.find((e:Row)=>e.id===eid)||null}
function rectOf(eid:string){
  const el=elementById(eid)
  return {x:pct(el?.rect?.x),y:pct(el?.rect?.y),w:pct(el?.rect?.w,1)}
}
function clamp(v:number,min:number,max:number){return Math.min(Math.max(v,min),max)}
function round3(v:number){return Math.round(v*1000)/1000}

function onCanvasDown(ev:PointerEvent){
  if(ev.button!==0)return
  const canvasEl=ev.currentTarget as HTMLElement
  const box=canvasEl.getBoundingClientRect()
  const canvasW=box.width/zoom.value
  const target=ev.target as HTMLElement
  const handle=target.closest('.rs-handle') as HTMLElement|null
  const blockEl=target.closest('[data-bid]') as HTMLElement|null

  if(handle){
    const bid=handle.dataset.bid||''
    if(!bid)return
    dragState={mode:'resize',startX:ev.clientX,startY:ev.clientY,canvasW,ids:[bid],base:{[bid]:rectOf(bid)}}
    canvasEl.setPointerCapture(ev.pointerId)
    ev.preventDefault();return
  }
  if(blockEl){
    const bid=blockEl.dataset.bid||''
    if(!bid)return
    if(ev.shiftKey)selection.value=selection.value.includes(bid)?selection.value.filter((x:string)=>x!==bid):[...selection.value,bid]
    else if(!selection.value.includes(bid))selection.value=[bid]
    const ids=selection.value.slice()
    const base:Record<string,{x:number;y:number;w:number}>={}
    ids.forEach((x:string)=>{base[x]=rectOf(x)})
    // 块顺序由图层（childIndex）决定，y 只是这一块的上间距，所以纵向可以自由拖、不会跳位。
    dragState={mode:'move',startX:ev.clientX,startY:ev.clientY,canvasW,ids,base}
    canvasEl.setPointerCapture(ev.pointerId)
    ev.preventDefault();return
  }
  // 空白处按下：框选
  if(!ev.shiftKey)selection.value=[]
  dragState={mode:'marquee',startX:ev.clientX,startY:ev.clientY,canvasW,ids:[],base:{}}
  marquee.value={x:ev.clientX-box.left,y:ev.clientY-box.top,w:0,h:0}
  canvasEl.setPointerCapture(ev.pointerId)
}

function onCanvasMove(ev:PointerEvent){
  const st=dragState
  if(!st)return
  const dx=ev.clientX-st.startX,dy=ev.clientY-st.startY
  if(st.mode==='marquee'){
    const box=(ev.currentTarget as HTMLElement).getBoundingClientRect()
    marquee.value={x:Math.min(st.startX-box.left,ev.clientX-box.left),y:Math.min(st.startY-box.top,ev.clientY-box.top),w:Math.abs(dx),h:Math.abs(dy)}
    return
  }
  const next:Record<string,{x:number;y:number;w:number}>={}
  for(const eid of st.ids){
    const b=st.base[eid]
    if(!b)continue
    if(st.mode==='move')next[eid]={x:clamp(b.x+dx/st.canvasW,0,1-b.w),y:clamp(b.y+dy/st.canvasW,0,0.95),w:b.w}
    else next[eid]={x:b.x,y:b.y,w:clamp(b.w+dx/st.canvasW,0.05,1-b.x)}
  }
  dragOverride.value=next
}

function onCanvasUp(ev:PointerEvent){
  const st=dragState
  dragState=null
  if(!st)return
  const canvasEl=ev.currentTarget as HTMLElement
  try{canvasEl.releasePointerCapture(ev.pointerId)}catch(e){}
  if(st.mode==='marquee'){
    const m=marquee.value
    marquee.value=null
    if(!m||m.w<4||m.h<4)return
    const box=canvasEl.getBoundingClientRect()
    const hit:string[]=[]
    canvasEl.querySelectorAll('[data-bid]').forEach((node)=>{
      const r=(node as HTMLElement).getBoundingClientRect()
      const bx=r.left-box.left,by=r.top-box.top
      if(bx<m.x+m.w&&bx+r.width>m.x&&by<m.y+m.h&&by+r.height>m.y){
        const bid=(node as HTMLElement).dataset.bid||''
        if(bid)hit.push(bid)
      }
    })
    selection.value=[...new Set(hit)]
    return
  }
  const next=dragOverride.value
  dragOverride.value={}
  const changed=st.ids.some((eid)=>{
    const b=st.base[eid],n=next[eid]
    return !!n&&(Math.abs(b.x-n.x)>0.001||Math.abs(b.y-n.y)>0.001||Math.abs(b.w-n.w)>0.001)
  })
  if(!changed)return
  withHistory(()=>{
    for(const eid of st.ids){
      const n=next[eid],el=elementById(eid)
      if(!n||!el)continue
      el.rect=Object.assign({},el.rect,{x:round3(n.x),y:round3(n.y),w:round3(n.w)})
    }
  })
}

/** 方向键微调：选中块时 1% 步进，按住 shift 5%。 */
function nudge(dx:number,dy:number){
  if(!selection.value.length)return
  withHistory(()=>{
    for(const eid of selection.value){
      const el=elementById(eid)
      if(!el)continue
      const r=rectOf(eid)
      el.rect=Object.assign({},el.rect,{x:round3(clamp(r.x+dx,0,1-r.w)),y:round3(clamp(r.y+dy,0,1))})
    }
  })
}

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
      splitInfo.value={before:Number(data.sentenceCount||0),after:Number(data.publishedSentenceCount||0)}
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

/** 块外框：编译产物给百分比；拖动过程中用本地 override，避免等接口回来才跟手 */
function boxStyle(block:Row){
  const o=dragOverride.value[block.id]
  const x=o?o.x:pct(block.ml)/100
  const y=o?o.y:pct(block.mt)/100
  const w=o?o.w:pct(block.w,100)/100
  const out:Row={marginLeft:round3(x*100)+'%',width:round3(w*100)+'%',marginTop:round3(y*100)+'%'}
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

function onKey(ev:KeyboardEvent){
  const tag=(ev.target as HTMLElement|null)?.tagName||''
  if(['INPUT','TEXTAREA','SELECT'].includes(tag))return
  const step=ev.shiftKey?5:1
  if(ev.key==='ArrowLeft'){nudge(-step/100,0);ev.preventDefault()}
  else if(ev.key==='ArrowRight'){nudge(step/100,0);ev.preventDefault()}
  else if(ev.key==='ArrowUp'){nudge(0,-step/100);ev.preventDefault()}
  else if(ev.key==='ArrowDown'){nudge(0,step/100);ev.preventDefault()}
}
onMounted(()=>{void load();window.addEventListener('keydown',onKey)})
onBeforeUnmount(()=>window.removeEventListener('keydown',onKey))
</script>

<template>
<section class="ge">
 <div class="title-row">
  <div>
   <h1>自由排版 · {{ title||'攻略' }}</h1>
   <p class="muted">正文每句是独立的原生文本节点，读者可逐句长按复制。「保存草稿」只进草稿区，读者看不到；「发布」才按标点切句固化并上线。</p>
  </div>
  <div class="actions">
   <button class="quiet" :disabled="busy" @click="router.push('/articles')">返回列表</button>
   <button class="quiet" :disabled="busy||!past.length" @click="undo">撤销</button>
   <button class="quiet" :disabled="busy||!future.length" @click="redo">重做</button>
   <button class="secondary" :disabled="busy" @click="validate">校验</button>
   <button class="secondary" :disabled="busy" @click="splitByPunctuation">按标点重切</button>
   <button class="secondary" :disabled="busy" @click="preview=true">预览</button>
   <button class="quiet" :disabled="busy||!loaded" @click="saveDraft">{{ draftSaved&&!dirty?'草稿已存':'保存草稿' }}</button>
   <button :disabled="busy||!loaded" @click="publish">{{ busy?'处理中…':'发布' }}</button>
  </div>
 </div>
 <p class="error" role="alert">{{ error }}</p>
 <p role="status">{{ notice }}</p>
 <p v-if="draftSaved" class="draft-hint">草稿未发布：读者端仍是上一版{{ splitInfo&&splitInfo.after!==splitInfo.before?'；发布后句子会切为 '+splitInfo.after+' 句（当前 '+splitInfo.before+' 句）':'' }}</p>

 <div class="ge-grid">
  <!-- 图层 -->
  <div class="panel ge-col">
   <h2>图层顺序</h2>
   <p class="muted small">从上到下就是读者的阅读顺序，可拖动排序。</p>
   <div class="layer-list">
    <div v-for="el in elements" :key="el.id" class="layer" :class="{on:selection.includes(el.id)}" draggable="true"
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
   <div class="canvas-bar"><h2>画布</h2><span class="muted small">拖块改位置 · 右下手柄改宽度 · 空白处拖拽框选 · 方向键微调</span>
    <span class="zoom"><button class="quiet mini" @click="zoom=Math.max(0.6,Math.round((zoom-0.1)*10)/10)">−</button><b>{{ Math.round(zoom*100) }}%</b><button class="quiet mini" @click="zoom=Math.min(1.4,Math.round((zoom+0.1)*10)/10)">+</button></span>
   </div>
   <div class="canvas-wrap">
    <div class="canvas" :style="{zoom:zoom}" @pointerdown="onCanvasDown" @pointermove="onCanvasMove" @pointerup="onCanvasUp" @pointercancel="onCanvasUp">
     <template v-for="b in planBlocks" :key="b.id">
      <img v-if="b.img!==undefined&&b.img!==null" class="c-img" :data-bid="b.id" :src="b.img" :style="boxStyle(b)" :class="{on:selection.includes(b.id)}" alt=""/>
      <div v-else class="c-block" :data-bid="b.id" :class="{on:selection.includes(b.id)}" :style="boxStyle(b)">
       <span v-for="sid in (b.sids||[])" :key="sid" class="c-s" :style="styleForSid(sid)">{{ sentenceText[sid] }}</span>
       <span v-if="!(b.sids||[]).length" class="c-ph">（空块，右侧加一句）</span>
       <span v-if="selection.includes(b.id)" class="rs-handle" :data-bid="b.id"></span>
      </div>
     </template>
     <div v-if="marquee" class="marquee" :style="{left:marquee.x+'px',top:marquee.y+'px',width:marquee.w+'px',height:marquee.h+'px'}"></div>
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
    <p v-if="selection.length>1" class="muted small">已选 {{ selection.length }} 个块：拖动会整体移动，下面属性只改第一个。</p>
    <div class="form-grid">
     <label>左缩进 %<input type="number" min="0" max="100" step="1" :value="Math.round(pct(current.rect?.x)*100)" @change="withHistory(()=>{current.rect=Object.assign({},current.rect,{x:Number(($event.target as HTMLInputElement).value)/100})})"/></label>
     <label>宽度 %<input type="number" min="2" max="100" step="1" :value="Math.round(pct(current.rect?.w,1)*100)" @change="withHistory(()=>{current.rect=Object.assign({},current.rect,{w:Number(($event.target as HTMLInputElement).value)/100})})"/></label>
     <label>上间距 %<input type="number" min="0" max="100" step="1" :value="Math.round(pct(current.rect?.y)*100)" @change="withHistory(()=>{current.rect=Object.assign({},current.rect,{y:Number(($event.target as HTMLInputElement).value)/100})})"/></label>
    </div>
    <label v-if="selected.type==='image'">图片地址（只允许 https）
     <input type="url" :value="selected.imageUrl||''" placeholder="https://" @change="withHistory(()=>{current.imageUrl=($event.target as HTMLInputElement).value.trim()})"/>
    </label>
    <p class="muted small">位置/宽度/上间距按画布百分比算；字号按 375 宽填写（编辑器与手机同用 px，所见即所得）。</p>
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
  <p v-if="!check.blocking.length" class="ok">阻断项 0 条，可以发布。</p>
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
   <p v-if="splitInfo" class="muted small">发布后句子数 {{ splitInfo.before }} → {{ splitInfo.after }}（服务端按标点固化）</p>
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
.canvas{position:relative;width:375px;background:#fff;border-radius:14px;padding:18px 16px 26px;box-shadow:0 10px 30px #1f3a2e12;min-height:360px;touch-action:none;user-select:none}
.c-block{position:relative;box-sizing:border-box;border-radius:4px;cursor:grab;padding:1px 0}
.c-block:active{cursor:grabbing}
.rs-handle{position:absolute;right:-5px;bottom:-5px;width:11px;height:11px;border-radius:3px;background:#176b61;border:2px solid #fff;box-shadow:0 0 0 1px #176b61;cursor:nwse-resize}
.marquee{position:absolute;border:1px dashed #176b61;background:#176b6114;pointer-events:none;z-index:99}
.draft-hint{margin:2px 0 10px;padding:7px 10px;border-radius:8px;background:#fff7e6;border:1px solid #f0d9a8;color:#8a6100;font-size:13px}
.canvas-bar .zoom{margin-left:auto;display:flex;align-items:center;gap:6px;font-size:12px;color:#6a817f}
.canvas-bar .zoom b{font-weight:600;min-width:38px;text-align:center}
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

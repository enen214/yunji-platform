/**
 * 攻略自由排版编辑器的状态中心。
 *
 * 拆组件之前所有逻辑都堆在 GuideEditor.vue 里；现在文档状态、命令、撤销、
 * 与服务端交互集中在这里，面板组件只负责渲染和触发命令，彼此不直接通信。
 *
 * 两条不变量：
 *  1) 任何改动文档的操作都必须走 withHistory()，否则撤销会漏步；
 *  2) readingOrder 恒等于「块顺序 + 块内句子顺序」，withHistory 每次都会 rebuild()。
 */
import {computed, ref} from 'vue'
import {get, request} from '../api/client'
import {useEditorHistory} from './useEditorHistory'

export type Row = Record<string, any>
export type Finding = {rule: string; level: string; elementId?: string | null; message: string}
export type CheckResult = {blocking: Finding[]; warnings: Finding[]}
/** 部署在 375px 逻辑宽画布上；坐标一律百分比（0~1），字号直接用 px。 */
export const CANVAS_WIDTH = 375

export function clamp(v: number, min: number, max: number) {
  return Math.min(Math.max(v, min), max)
}
export function round3(v: number) {
  return Math.round(v * 1000) / 1000
}
export function pct(v: unknown, fallback = 0) {
  const n = Number(v)
  return Number.isFinite(n) ? n : fallback
}

export const BLOCK_TYPES = [
  {v: 'title', n: '标题块'},
  {v: 'text', n: '正文块'},
  {v: 'image', n: '图片块'},
]
export const NUM_STYLE = [
  {k: 'fontSize', n: '字号', min: 10, max: 72, step: 1},
  {k: 'lineHeight', n: '行高', min: 1, max: 3, step: 0.1},
]

export function useGuideEditor(articleId: () => string) {
  const id = computed(() => articleId())
  const doc = ref<Row>(blank())
  const version = ref(0)
  const title = ref('')
  const busy = ref(false)
  const dirty = ref(false)
  const error = ref('')
  const notice = ref('')
  const draftSaved = ref(false)
  /** 存量长图攻略：没有排版文档、只有一张整页长图。首次发布会用新排版替换正文，需要额外确认一次。 */
  const legacyLongImage = ref(false)
  const splitInfo = ref<{before: number; after: number} | null>(null)
  const check = ref<CheckResult | null>(null)
  const preview = ref(false)
  const loaded = ref(false)
  /** 服务端编译的 StylePlan：画布与预览都只吃这份产物，前端不再自己合并样式 */
  const plan = ref<Row | null>(null)
  const previewState = ref<'idle' | 'running' | 'stale'>('idle')
  const selection = ref<string[]>([])
  /** 单选视图：旧代码里的 selectedId.value = xxx 仍然有效，多选直接改 selection。 */
  const selectedId = computed<string>({
    get: () => selection.value[0] || '',
    set: (v: string) => {
      selection.value = v ? [v] : []
    },
  })

  const history = useEditorHistory(80)
  const {canUndo, canRedo} = history

  /* ---------------- 文档骨架 ---------------- */

  function blank(): Row {
    return {schema: 'guide-layout/1', elements: [], sentences: [], styles: {}, readingOrder: [], assets: []}
  }

  function uid(prefix: string) {
    return prefix + '_' + Math.random().toString(36).slice(2, 8)
  }

  const elements = computed<Row[]>(() => (doc.value.elements || []).filter((e: Row) => e && e.id))
  const selected = computed<Row | null>(() => elements.value.find((e) => e.id === selectedId.value) || null)
  /** 模板里用：selected 可能为 null，这里给非空视图，配合 v-if="selected" 使用。 */
  const current = computed<Row>(() => selected.value || ({} as Row))
  const selectedSentences = computed<Row[]>(() =>
    (doc.value.sentences || []).filter((s: Row) => s.elementId === selectedId.value),
  )

  function sentencesOf(elementId: string) {
    const list: Row[] = (doc.value.sentences || []).filter((s: Row) => s.elementId === elementId)
    const ranked = doc.value.readingOrder || []
    return list.slice().sort((a: Row, b: Row) => {
      const ia = ranked.indexOf(a.id)
      const ib = ranked.indexOf(b.id)
      if (ia !== ib) return (ia < 0 ? Number.MAX_SAFE_INTEGER : ia) - (ib < 0 ? Number.MAX_SAFE_INTEGER : ib)
      return Number(a.order || 0) - Number(b.order || 0)
    })
  }

  /** 阅读顺序恒等于「块顺序 + 块内句子顺序」，任何改动后都重算一遍，保证不会漏句。 */
  function rebuild() {
    const els = elements.value
    const ordered: Row[] = []
    els.forEach((el) => {
      const own = (doc.value.sentences || []).filter((s: Row) => s.elementId === el.id)
      own.sort((a: Row, b: Row) => Number(a.order || 0) - Number(b.order || 0))
      own.forEach((s: Row, i: number) => {
        s.order = i
        ordered.push(s)
      })
    })
    // 没有归属元素的句子（理论上不该存在）追加在最后，避免静默丢内容
    const orphans = (doc.value.sentences || []).filter((s: Row) => !els.some((el) => el.id === s.elementId))
    doc.value.sentences = ordered.concat(orphans)
    doc.value.readingOrder = doc.value.sentences.map((s: Row) => s.id)
  }

  function withHistory(fn: () => void) {
    history.record(JSON.stringify(doc.value))
    fn()
    rebuild()
    dirty.value = true
    notice.value = ''
    schedulePreview()
  }

  function undo() {
    const snapshot = history.takeUndo(JSON.stringify(doc.value))
    if (!snapshot) return
    doc.value = JSON.parse(snapshot)
    dirty.value = true
    ensureSelection()
    schedulePreview()
  }

  function redo() {
    const snapshot = history.takeRedo(JSON.stringify(doc.value))
    if (!snapshot) return
    doc.value = JSON.parse(snapshot)
    dirty.value = true
    ensureSelection()
    schedulePreview()
  }

  function ensureSelection() {
    const alive = selection.value.filter((sid: string) => elements.value.some((e) => e.id === sid))
    if (alive.length !== selection.value.length) selection.value = alive
    if (!selection.value.length && elements.value[0]?.id) selection.value = [elements.value[0].id]
  }

  /* ---------------- 载入 / 保存 ---------------- */

  async function act(fn: () => Promise<void>) {
    if (busy.value) return
    busy.value = true
    error.value = ''
    notice.value = ''
    try {
      await fn()
    } catch (e) {
      error.value = (e as Error).message
    } finally {
      busy.value = false
    }
  }

  async function load(skipGuard = false) {
    const run = async () => {
      const data: Row = await get('/api/v1/admin/articles/' + id.value)
      title.value = data.title || ''
      version.value = Number(data.lockVersion || 0)
      // 有未发布草稿时优先编辑草稿，避免运营以为改动丢了
      const source = data.guideLayoutDraft || data.guideLayout
      if (source) {
        try {
          const parsed = JSON.parse(source)
          doc.value = {
            schema: parsed.schema || 'guide-layout/1',
            elements: parsed.elements || [],
            sentences: parsed.sentences || [],
            styles: parsed.styles || {},
            readingOrder: parsed.readingOrder || [],
            assets: parsed.assets || [],
          }
        } catch (e) {
          error.value = '库里存的排版文档不是合法 JSON，已从空白开始'
          doc.value = blank()
        }
      } else {
        doc.value = seed()
      }
      if (!elements.value.length) doc.value = seed()
      draftSaved.value = !!data.guideLayoutDraft
      legacyLongImage.value = !source && data.carrierType === 'LONG_IMAGE'
      if (legacyLongImage.value) {
        notice.value =
          '这条是存量长图攻略，还没有排版文档。现在保存草稿会新建一份排版，发布后正文改用新排版（原长图仍留在库里，读者端不再展示）。'
      }
      dirty.value = false
      rebuild()
      ensureSelection()
      loaded.value = true
      schedulePreview(true)
    }
    if (skipGuard) await run()
    else await act(run)
  }

  /** 空白攻略的默认三段：标题 / 正文 / 提示，直接可改，比纯空画布好用。 */
  function seed(): Row {
    const t = uid('e')
    const b = uid('e')
    const n = uid('e')
    return {
      schema: 'guide-layout/1',
      assets: [],
      styles: {
        st_t: {fontSize: 24, fontWeight: 600, color: '#1F3A2E', lineHeight: 1.4},
        st_b: {fontSize: 16, color: '#333333', lineHeight: 1.9},
        st_n: {fontSize: 14, color: '#5B7065', lineHeight: 1.7, backgroundColor: '#F2F7F4'},
      },
      elements: [
        {id: t, type: 'title', role: 'body', parentId: null, childIndex: 0, zOrder: 0, rect: {x: 0.04, y: 0, w: 0.92, h: null}, hStrategy: 'CONTENT', styleRefIds: ['st_t'], inlineStyle: {}, imageUrl: null, locked: false, visible: true},
        {id: b, type: 'text', role: 'body', parentId: null, childIndex: 1, zOrder: 1, rect: {x: 0.04, y: 0.01, w: 0.92, h: null}, hStrategy: 'CONTENT', styleRefIds: ['st_b'], inlineStyle: {}, imageUrl: null, locked: false, visible: true},
        {id: n, type: 'text', role: 'body', parentId: null, childIndex: 2, zOrder: 2, rect: {x: 0.08, y: 0.01, w: 0.84, h: null}, hStrategy: 'CONTENT', styleRefIds: ['st_n'], inlineStyle: {}, imageUrl: null, locked: false, visible: true},
      ],
      sentences: [
        {id: uid('s'), elementId: t, order: 0, text: '标题写在这里'},
        {id: uid('s'), elementId: b, order: 1, text: '第一句正文。'},
        {id: uid('s'), elementId: n, order: 2, text: '提示：这句会显示在浅色提示块里。'},
      ],
      readingOrder: [],
    }
  }

  /** 存草稿：只写草稿区，读者端看不到。 */
  async function saveDraft() {
    if (!loaded.value) return
    await act(async () => {
      const body = {layout: JSON.stringify(doc.value), expectedVersion: version.value}
      const data: Row = await request('PUT', '/api/v1/admin/articles/' + id.value + '/guide-layout', body)
      version.value = Number(data.lockVersion || version.value + 1)
      dirty.value = false
      draftSaved.value = true
      notice.value = '草稿已保存。读者端还是上一版，点「发布」才上线。'
    })
  }

  /** 发布：校验 → 服务端按标点切句固化 → 编译上线。 */
  async function publish() {
    if (!loaded.value) return
    // 存量长图首次升级是一次性不可逆动作：seed() 会给三块默认文案，误点发布等于整篇长图被替换
    if (legacyLongImage.value) {
      const ok = confirm('这条是存量长图攻略，还没有排版文档。发布会用当前这份新排版替换正文，原长图仍留在库里但读者端不再展示。确定发布？')
      if (!ok) return
    }
    await act(async () => {
      const chk: CheckResult = await request('POST', '/api/v1/admin/articles/guide-layout/validate', {
        layout: JSON.stringify(doc.value),
      })
      check.value = chk
      if (chk.blocking.length) {
        error.value = '有 ' + chk.blocking.length + ' 项阻断，按校验结果改完再发布'
        return
      }
      const data: Row = await request('POST', '/api/v1/admin/articles/' + id.value + '/guide-layout/publish', {
        layout: JSON.stringify(doc.value),
        expectedVersion: version.value,
        changeSummary: '',
      })
      version.value = Number(data.lockVersion || version.value + 1)
      dirty.value = false
      draftSaved.value = false
      notice.value = '已发布。服务端已按标点固化句子边界，读者端刷新即为新排版。'
      // 发布后文档会被切句，重新载入拿固化后的版本（句子 id 会变）
      await load(true)
    })
  }

  /** 按标点重切（只读接口）：把当前文档就地换成服务端切句结果。 */
  async function splitByPunctuation() {
    await act(async () => {
      const data: Row = await request('POST', '/api/v1/admin/articles/guide-layout/split', {
        layout: JSON.stringify(doc.value),
      })
      const parsed = JSON.parse(data.layout)
      withHistory(() => {
        doc.value.elements = parsed.elements || doc.value.elements
        doc.value.sentences = parsed.sentences || doc.value.sentences
        doc.value.readingOrder = parsed.readingOrder || []
      })
      splitInfo.value = {before: Number(data.before || 0), after: Number(data.after || 0)}
      notice.value = `已按标点重切：${data.before} 句 → ${data.after} 句`
    })
  }

  async function validate() {
    await act(async () => {
      check.value = await request('POST', '/api/v1/admin/articles/guide-layout/validate', {
        layout: JSON.stringify(doc.value),
      })
      const blocking = check.value?.blocking?.length || 0
      const warnings = check.value?.warnings?.length || 0
      notice.value = blocking ? `有 ${blocking} 项阻断，必须先改` : `校验通过${warnings ? `，另有 ${warnings} 条提示` : ''}`
    })
  }

  /* ---------------- 块操作 ---------------- */

  function addBlock(type: string) {
    withHistory(() => {
      const styleKey = type === 'title' ? 'st_t' : 'st_b'
      if (!doc.value.styles[styleKey]) {
        doc.value.styles[styleKey] =
          type === 'title'
            ? {fontSize: 24, fontWeight: 600, color: '#1F3A2E', lineHeight: 1.4}
            : {fontSize: 16, color: '#333333', lineHeight: 1.9}
      }
      // 图片块默认留空：不要给 "https://" 这种能过校验却加载不出来的空壳地址
      const el: Row = {
        id: uid('e'),
        type,
        role: 'body',
        parentId: null,
        childIndex: elements.value.length,
        zOrder: elements.value.length,
        rect: {x: 0.04, y: 0.02, w: 0.92, h: null},
        hStrategy: 'CONTENT',
        styleRefIds: [styleKey],
        inlineStyle: {},
        imageUrl: null,
        locked: false,
        visible: true,
      }
      doc.value.elements.push(el)
      if (type !== 'image') doc.value.sentences.push({id: uid('s'), elementId: el.id, order: 0, text: '新句子'})
      selectedId.value = el.id
    })
    // withHistory 内部会清 notice，所以提示必须放在它之后
    if (type === 'image') notice.value = '图片块建好了，请在右侧填 https 图片地址，否则校验会拦（避免发出去是裂图）。'
  }

  function removeBlock(el: Row) {
    if (!confirm(`删除「${label(el)}」及其 ${sentencesOf(el.id).length} 句正文？`)) return
    withHistory(() => {
      doc.value.elements = doc.value.elements.filter((e: Row) => e.id !== el.id)
      doc.value.sentences = doc.value.sentences.filter((s: Row) => s.elementId !== el.id)
      doc.value.elements.forEach((e: Row, i: number) => {
        e.childIndex = i
        e.zOrder = i
      })
      ensureSelection()
    })
  }

  function moveBlock(el: Row, delta: number) {
    const list = doc.value.elements as Row[]
    const from = list.findIndex((e) => e.id === el.id)
    const to = from + delta
    if (from < 0 || to < 0 || to >= list.length) return
    withHistory(() => {
      const [item] = list.splice(from, 1)
      list.splice(to, 0, item)
      list.forEach((e, i) => {
        e.childIndex = i
        e.zOrder = i
      })
    })
  }

  /** 图层树拖放排序：把 fromId 插到 toId 的位置（图层顺序 = 阅读顺序）。 */
  function reorderBlock(fromId: string, toId: string) {
    const list = doc.value.elements as Row[]
    const from = list.findIndex((e) => e.id === fromId)
    const to = list.findIndex((e) => e.id === toId)
    if (from < 0 || to < 0 || from === to) return
    withHistory(() => {
      const [item] = list.splice(from, 1)
      list.splice(to, 0, item)
      list.forEach((e, i) => {
        e.childIndex = i
        e.zOrder = i
      })
    })
  }

  /* ---------------- 句子操作 ---------------- */

  function addSentence(el: Row) {
    withHistory(() => {
      doc.value.sentences.push({id: uid('s'), elementId: el.id, order: selectedSentences.value.length, text: '新句子'})
    })
  }

  function removeSentence(s: Row) {
    withHistory(() => {
      doc.value.sentences = doc.value.sentences.filter((x: Row) => x.id !== s.id)
    })
  }

  function moveSentence(s: Row, delta: number) {
    const own = sentencesOf(s.elementId)
    const from = own.findIndex((x) => x.id === s.id)
    const to = from + delta
    if (from < 0 || to < 0 || to >= own.length) return
    withHistory(() => {
      const [item] = own.splice(from, 1)
      own.splice(to, 0, item)
      own.forEach((x, i) => {
        x.order = i
      })
    })
  }

  /* ---------------- 样式写入（写进 inlineStyle，编译由服务端统一做） ---------------- */

  function setSentenceText(s: Row, value: string) {
    if (String(s.text || '') === value) return
    withHistory(() => {
      s.text = value
    })
  }

  function setStyle(el: Row, key: string, value: unknown) {
    const prev = (el.inlineStyle || {})[key]
    if (String(prev ?? '') === String(value ?? '')) return
    withHistory(() => {
      el.inlineStyle = Object.assign({}, el.inlineStyle || {})
      if (value === '' || value === null || value === undefined) delete el.inlineStyle[key]
      else el.inlineStyle[key] = value
    })
  }

  /* ---------------- 画布 -> 文档的坐标写回 ---------------- */

  function elementById(eid: string) {
    return elements.value.find((e: Row) => e.id === eid) || null
  }

  function rectOf(eid: string) {
    const el = elementById(eid)
    return {x: pct(el?.rect?.x), y: pct(el?.rect?.y), w: pct(el?.rect?.w, 1)}
  }

  /** 画布拖动/缩放松手时一次写回（拖动过程不写文档，避免每帧打预览接口）。 */
  function applyRects(next: Record<string, {x: number; y: number; w: number}>) {
    const ids = Object.keys(next).filter((eid) => elementById(eid))
    if (!ids.length) return
    withHistory(() => {
      for (const eid of ids) {
        const n = next[eid]
        const el = elementById(eid)
        if (!el) continue
        el.rect = Object.assign({}, el.rect, {x: round3(n.x), y: round3(n.y), w: round3(n.w)})
      }
    })
  }

  /** 方向键微调：选中块时 1% 步进，按住 shift 5%。 */
  function nudge(dx: number, dy: number) {
    if (!selection.value.length) return
    withHistory(() => {
      for (const eid of selection.value) {
        const el = elementById(eid)
        if (!el) continue
        const r = rectOf(eid)
        el.rect = Object.assign({}, el.rect, {x: round3(clamp(r.x + dx, 0, 1 - r.w)), y: round3(clamp(r.y + dy, 0, 1))})
      }
    })
  }

  /* ---------------- 渲染：只吃服务端编译的 StylePlan ---------------- */

  /** 编辑器改动后重新编译；350ms 防抖，避免每敲一个字都打接口。 */
  let previewTimer: ReturnType<typeof setTimeout> | undefined
  function schedulePreview(now = false) {
    previewState.value = 'running'
    if (previewTimer) clearTimeout(previewTimer)
    const run = async () => {
      try {
        const data: Row = await request('POST', '/api/v1/admin/articles/guide-layout/preview', {
          layout: JSON.stringify(doc.value),
        })
        plan.value = data.plan
        splitInfo.value = {before: Number(data.sentenceCount || 0), after: Number(data.publishedSentenceCount || 0)}
        previewState.value = 'idle'
      } catch (e) {
        // 文档还不合法（422）时保留上一版画面，不打断编辑
        previewState.value = 'stale'
      }
    }
    if (now) void run()
    else previewTimer = setTimeout(() => void run(), 350)
  }

  const planBlocks = computed<Row[]>(() => (Array.isArray(plan.value?.blocks) ? (plan.value as Row).blocks : []))
  const sentenceText = computed<Record<string, string>>(() => {
    const map: Record<string, string> = {}
    for (const s of doc.value.sentences || []) map[String(s.id)] = String(s.text ?? '')
    return map
  })

  /** 块外框：编译产物给百分比。画布会在拖动时叠加本地 override，预览直接用这份。 */
  function boxStyle(block: Row) {
    const x = pct(block.ml) / 100
    const y = pct(block.mt) / 100
    const w = pct(block.w, 100) / 100
    const out: Row = {marginLeft: round3(x * 100) + '%', width: round3(w * 100) + '%', marginTop: round3(y * 100) + '%'}
    const z = Number(block.z)
    if (Number.isFinite(z) && z !== 0) out.zIndex = String(z)
    return out
  }

  /** 句子样式：只认 plan.styles，前端不再做 styleRefIds / inlineStyle 合并 */
  function styleForSid(sid: string) {
    const s: Row = (plan.value?.styles || {})[sid] || {}
    const out: Row = {display: 'block'}
    const size = Number(s.fontSize)
    if (Number.isFinite(size) && size > 0) out.fontSize = size + 'px'
    if (s.color) out.color = String(s.color)
    const lh = Number(s.lineHeight)
    if (Number.isFinite(lh) && lh > 0) out.lineHeight = String(lh)
    if (s.fontWeight) out.fontWeight = String(s.fontWeight)
    if (s.textAlign) out.textAlign = String(s.textAlign)
    if (s.letterSpacing != null) out.letterSpacing = String(s.letterSpacing) + 'px'
    if (s.backgroundColor) out.backgroundColor = String(s.backgroundColor)
    if (s.textDecoration) out.textDecoration = String(s.textDecoration)
    return out
  }

  /** 属性面板回显：取该元素第一句已编译出来的样式 */
  function styleOf(el: Row) {
    const first = (doc.value.sentences || []).find((s: Row) => s.elementId === el.id)
    return first ? (plan.value?.styles || {})[first.id] || {} : {}
  }

  function label(el: Row) {
    if (el.type === 'image') return '图片块'
    const first = sentencesOf(el.id)[0]?.text || '（空）'
    return (el.type === 'title' ? '标题：' : '正文：') + first.slice(0, 12)
  }

  function closeCheck() {
    check.value = null
  }

  return {
    // 状态
    id, doc, version, title, busy, dirty, error, notice, draftSaved, legacyLongImage, splitInfo, check, preview,
    loaded, plan, previewState, selection, selectedId, selected, current, selectedSentences,
    elements, planBlocks, sentenceText, canUndo, canRedo,
    // 命令
    load, saveDraft, publish, validate, splitByPunctuation, closeCheck,
    addBlock, removeBlock, moveBlock, reorderBlock,
    addSentence, removeSentence, moveSentence, setSentenceText, setStyle,
    applyRects, nudge, undo, redo, withHistory, ensureSelection,
    // 派生/工具
    sentencesOf, elementById, rectOf, boxStyle, styleForSid, styleOf, label,
    schedulePreview, pct, clamp, round3,
  }
}

export type GuideEditorStore = ReturnType<typeof useGuideEditor>

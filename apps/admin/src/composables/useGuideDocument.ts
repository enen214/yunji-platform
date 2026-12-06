/**
 * 攻略文档的"本地编辑"部分：文档状态、选中、命令、撤销、阅读顺序重算。
 *
 * 不碰网络、不碰服务端产物：编译预览由 useGuideApi 注入 onDocumentChange 回调触发，
 * 这样文档层可以单独测，也不会和接口层互相 import 成环。
 *
 * 两条不变量：
 *  1) 任何改动文档的操作都必须走 withHistory()，否则撤销会漏步；
 *  2) readingOrder 恒等于「块顺序 + 块内句子顺序」，withHistory 每次都会 rebuild()。
 */
import {computed, ref} from 'vue'
import {useEditorHistory} from './useEditorHistory'

export type Row = Record<string, any>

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

/**
 * 内置素材（需求书 A2）：不依赖外部图片，纯 CSS 形状，点一下进画布。
 * 这些 kind 与后端 GuideStyleCompiler.SHAPES 一一对应，加一个必须两边同时加。
 */
export const SHAPE_PRESETS = [
  {kind: 'divider', n: '分隔线', w: 0.92, style: {shapeKind: 'divider', shapeFill: '#D9E7DF'}},
  {kind: 'rect', n: '色块', w: 0.92, style: {shapeKind: 'rect', shapeFill: '#E8F1EC', boxRadius: 10, aspectRatio: 0.42}},
  {kind: 'circle', n: '圆形', w: 0.3, style: {shapeKind: 'circle', shapeFill: '#DCEBE3', aspectRatio: 1}},
  {kind: 'triangle', n: '三角', w: 0.3, style: {shapeKind: 'triangle', shapeFill: '#CBE2D6', aspectRatio: 1}},
  {kind: 'arrow', n: '箭头', w: 0.26, style: {shapeKind: 'arrow', shapeFill: '#2E6B4F', aspectRatio: 1.6}},
  {kind: 'line', n: '竖线', w: 0.04, style: {shapeKind: 'line', shapeFill: '#CBE2D6', aspectRatio: 2.4}},
]

export const BLOCK_TYPES = [
  {v: 'title', n: '标题块'},
  {v: 'text', n: '正文块'},
  {v: 'image', n: '图片块'},
]
export const NUM_STYLE = [
  {k: 'fontSize', n: '字号', min: 10, max: 72, step: 1},
  {k: 'lineHeight', n: '行高', min: 1, max: 3, step: 0.1},
]

export function blankDoc(): Row {
  return {schema: 'guide-layout/1', elements: [], sentences: [], styles: {}, readingOrder: [], assets: []}
}

function uid(prefix: string) {
  return prefix + '_' + Math.random().toString(36).slice(2, 8)
}

/**
 * 空白攻略的默认三段：标题 / 正文 / 提示，直接可改，比纯空画布好用。
 *
 * 默认值就是「排过版的」：标题 26/600 墨绿、正文白卡片（圆角 12 + 内边距 14 + 第 2 档抬起）、
 * 提示块浅绿底带 1px 描边。需求书 A7 的验收是「新建后什么都不改直接发布，手机上看着也像排过版的」，
 * 所以这里不能给三行裸文字。
 */
export function seedDoc(): Row {
  const t = uid('e')
  const b = uid('e')
  const n = uid('e')
  return {
    schema: 'guide-layout/1',
    assets: [],
    styles: {
      // B4：新文档的强调色/正文色直接写主题 token，这样「换主题」从第一篇起就真的会变色。
      st_t: {fontSize: 26, fontWeight: 600, color: 'text', lineHeight: 1.35},
      st_b: {fontSize: 16, color: '#333333', lineHeight: 1.9},
      st_n: {fontSize: 14, color: '#3D5A4C', lineHeight: 1.7},
    },
    elements: [
      {id: t, type: 'title', role: 'body', parentId: null, childIndex: 0, zOrder: 0, rect: {x: 0.04, y: 0, w: 0.92, h: null}, hStrategy: 'CONTENT', styleRefIds: ['st_t'], inlineStyle: {}, imageUrl: null, locked: false, visible: true},
      {id: b, type: 'text', role: 'body', parentId: null, childIndex: 1, zOrder: 1, rect: {x: 0.04, y: 0.02, w: 0.92, h: null}, hStrategy: 'CONTENT', styleRefIds: ['st_b'], inlineStyle: {boxBg: 'surface', boxRadius: 12, boxPad: 14, boxShadow: 2, boxBorder: 1, boxBorderColor: '#EDF2EF'}, imageUrl: null, locked: false, visible: true},
      {id: n, type: 'text', role: 'body', parentId: null, childIndex: 2, zOrder: 2, rect: {x: 0.04, y: 0.015, w: 0.92, h: null}, hStrategy: 'CONTENT', styleRefIds: ['st_n'], inlineStyle: {boxBg: 'accentSoft', boxRadius: 8, boxPad: 12, boxBorder: 1, boxBorderColor: '#D9E7DF'}, imageUrl: null, locked: false, visible: true},
    ],
    sentences: [
      {id: uid('s'), elementId: t, order: 0, text: '标题写在这里'},
      {id: uid('s'), elementId: b, order: 1, text: '第一句正文。'},
      {id: uid('s'), elementId: n, order: 2, text: '提示：这句会显示在浅色提示块里。'},
    ],
    readingOrder: [],
  }
}

export function useGuideDocument() {
  const doc = ref<Row>(blankDoc())
  const dirty = ref(false)
  const notice = ref('')
  const selection = ref<string[]>([])
  const history = useEditorHistory(80)
  const {canUndo, canRedo} = history

  /** 由 useGuideApi 注入：文档改动后重新编译预览（350ms 防抖在那边做） */
  let onDocumentChange: (() => void) | null = null
  function bindChangeHandler(fn: () => void) {
    onDocumentChange = fn
  }

  /** 单选视图：旧代码里的 selectedId.value = xxx 仍然有效，多选直接改 selection。 */
  const selectedId = computed<string>({
    get: () => selection.value[0] || '',
    set: (v: string) => {
      selection.value = v ? [v] : []
    },
  })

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

  /** 分栏组 id：与后端 GuideStyleCompiler 同一口径（^[A-Za-z0-9_-]{1,16}$），非法值当没写。 */
  function colGroupOf(el: Row | null | undefined): string {
    const raw = String(el?.inlineStyle?.colGroup || '').trim()
    return /^[A-Za-z0-9_-]{1,16}$/.test(raw) ? raw : ''
  }

  function colOrderOf(el: Row): number {
    return clamp(Number(el?.inlineStyle?.colOrder) || 0, 0, 2)
  }

  /** 从 start 开始、colGroup 相同的连续块；没有分组返回 null。 */
  function rowRun(list: Row[], start: number): Row[] | null {
    const group = colGroupOf(list[start])
    if (!group) return null
    let end = start
    while (end < list.length && colGroupOf(list[end]) === group) end++
    return list.slice(start, end)
  }

  /**
   * 阅读顺序恒等于「块顺序 + 块内句子顺序」，任何改动后都重算一遍，保证不会漏句。
   * B3 分栏例外：同一行的块按 colOrder 从左到右进阅读顺序（长按复制才会「左块…右块…」），
   * 行与行之间仍保持原有相对顺序。
   */
  function rebuild() {
    const els = elements.value
    const ownOf = (el: Row): Row[] => {
      const own = (doc.value.sentences || []).filter((s: Row) => s.elementId === el.id)
      own.sort((a: Row, b: Row) => Number(a.order || 0) - Number(b.order || 0))
      return own
    }
    // 物理顺序：仍按块（图层）顺序，分栏只影响 readingOrder，不动 sentences 数组
    const physical: Row[] = []
    els.forEach((el) => {
      ownOf(el).forEach((s: Row, i: number) => {
        s.order = i
        physical.push(s)
      })
    })
    // 没有归属元素的句子（理论上不该存在）追加在最后，避免静默丢内容
    const orphans = (doc.value.sentences || []).filter((s: Row) => !els.some((el) => el.id === s.elementId))
    doc.value.sentences = physical.concat(orphans)

    // 阅读顺序：同一行内按 colOrder 从左到右，行与行之间保持原有相对顺序
    const reading: string[] = []
    for (let i = 0; i < els.length; ) {
      const run = rowRun(els, i)
      if (run && run.length >= 2) {
        run.slice().sort((a: Row, b: Row) => colOrderOf(a) - colOrderOf(b))
          .forEach((el: Row) => ownOf(el).forEach((s: Row) => reading.push(s.id)))
        i += run.length
      } else {
        ownOf(els[i]).forEach((s: Row) => reading.push(s.id))
        i++
      }
    }
    orphans.forEach((s: Row) => reading.push(s.id))
    doc.value.readingOrder = reading
  }

  function withHistory(fn: () => void) {
    history.record(JSON.stringify(doc.value))
    fn()
    rebuild()
    dirty.value = true
    notice.value = ''
    onDocumentChange?.()
  }

  function undo() {
    const snapshot = history.takeUndo(JSON.stringify(doc.value))
    if (!snapshot) return
    doc.value = JSON.parse(snapshot)
    dirty.value = true
    ensureSelection()
    onDocumentChange?.()
  }

  function redo() {
    const snapshot = history.takeRedo(JSON.stringify(doc.value))
    if (!snapshot) return
    doc.value = JSON.parse(snapshot)
    dirty.value = true
    ensureSelection()
    onDocumentChange?.()
  }

  function ensureSelection() {
    const alive = selection.value.filter((sid: string) => elements.value.some((e) => e.id === sid))
    if (alive.length !== selection.value.length) selection.value = alive
    if (!selection.value.length && elements.value[0]?.id) selection.value = [elements.value[0].id]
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

  /** 插入一个内置素材（形状）。装饰元素不进阅读顺序，也不该有句子。 */
  function addShape(preset: {kind: string; w: number; style: Row}) {
    withHistory(() => {
      const el: Row = {
        id: uid('e'),
        type: 'frame',
        role: 'decorative',
        name: SHAPE_PRESETS.find((x) => x.kind === preset.kind)?.n || '装饰',
        parentId: null,
        childIndex: elements.value.length,
        zOrder: elements.value.length,
        rect: {x: 0.04, y: 0.02, w: preset.w, h: null},
        hStrategy: 'CONTENT',
        styleRefIds: [],
        inlineStyle: {...preset.style},
        imageUrl: null,
        locked: false,
        visible: true,
      }
      doc.value.elements.push(el)
      selectedId.value = el.id
    })
  }

  function setName(el: Row, name: string) {
    withHistory(() => {
      const clean = name.trim().slice(0, 40)
      if (clean) el.name = clean
      else delete el.name
    })
  }

  /** 隐藏只是不渲染，不删数据；正文块隐藏会被校验升为阻断（BODY_HIDDEN）。 */
  function toggleVisible(el: Row) {
    withHistory(() => {
      el.visible = !(el.visible !== false)
    })
  }

  function toggleLocked(el: Row) {
    withHistory(() => {
      el.locked = !el.locked
    })
    if (el.locked) notice.value = '这块已锁定：画布拖不动、方向键不动、属性面板也改不了，点 🔒 解锁后恢复。'
  }

  /**
   * 整篇套模板：确认后整体替换（可撤销）。
   *
   * <p>{@code keepText=true} 时把当前文字按阅读顺序搬进新模板：模板的句子槽位依次填旧文字，
   * 旧文字比槽位多的，追加到第一个能装句子的正文块末尾。装饰块（形状）不参与。
   * 这样「换个版式」不用重打一遍稿。</p>
   */
  function applyTemplate(next: Row, name: string, keepText = false) {
    const tip = keepText ? '套用会替换整篇排版，文字按顺序搬过去。确定？' : `套用「${name}」会替换当前整篇排版，文字需要重填。确定？`
    if (!confirm(tip)) return
    const oldTexts = keepText
      ? [...(doc.value.sentences as Row[])].sort((a, b) => Number(a.order) - Number(b.order)).map((x) => String(x.text || ''))
      : []
    withHistory(() => {
      const fresh = JSON.parse(JSON.stringify(next)) as Row
      if (keepText && oldTexts.length) {
        const slots = (fresh.sentences as Row[]) || []
        let cursor = 0
        for (const slot of slots) {
          if (cursor >= oldTexts.length) break
          slot.text = oldTexts[cursor++]
        }
        if (cursor < oldTexts.length) {
          // 模板槽位不够：把剩余句子挂到第一个正文块
          const host = ((fresh.elements as Row[]) || []).find((e) => e.role === 'body' && e.type !== 'image')
          if (host) {
            let order = slots.filter((x) => x.elementId === host.id).length
            for (; cursor < oldTexts.length; cursor++) {
              slots.push({id: uid('s'), elementId: host.id, order: order++, text: oldTexts[cursor]})
            }
          }
        }
        fresh.sentences = slots
      }
      doc.value = fresh
      selection.value = []
      ensureSelection()
    })
    notice.value = keepText && oldTexts.length ? `已套用模板「${name}」，文字已搬过来，检查一下换行和长度。` : `已套用模板「${name}」，改文字即可发布。`
  }

  function removeBlock(el: Row) {
    if (!ensureEditable(el)) return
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
    if (!ensureEditable(el)) return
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
    if (!ensureEditable(elementById(fromId)) || !ensureEditable(elementById(toId))) return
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

  /* ---------------- 分栏（B3） ---------------- */

  /**
   * 与上一块并排（一行最多两栏）。
   * 只有当「上一块」本身不在别的行里时才允许；否则两栏变三栏，左右关系说不清。
   * 这块原先在别的行里的话，先把旧行拆掉，避免同组被隔开。
   */
  function groupWithPrev(el: Row) {
    if (!el || !ensureEditable(el)) return
    const list = elements.value
    const at = list.findIndex((x) => x.id === el.id)
    if (at <= 0) {
      notice.value = '这是第一块，没有可以并排的上一块。'
      return
    }
    const prev = list[at - 1]
    if (!ensureEditable(prev)) return
    const prevGroup = colGroupOf(prev)
    if (prevGroup && prevGroup === colGroupOf(el)) {
      notice.value = '这两块已经是并排了。'
      return
    }
    let start = at - 1
    while (prevGroup && start > 0 && colGroupOf(list[start - 1]) === prevGroup) start--
    const prevRun = prevGroup ? list.slice(start, at) : [prev]
    if (prevRun.length >= 2) {
      notice.value = '一行最多两栏：上一块已经和别的块并排了。'
      return
    }
    const group = prevGroup || uid('g')
    const old = colGroupOf(el)
    withHistory(() => {
      if (old && old !== group) {
        list.forEach((x) => {
          if (colGroupOf(x) === old) {
            delete x.inlineStyle.colGroup
            delete x.inlineStyle.colOrder
          }
        })
      }
      // 真正并排：左块 4%~50%，右块 50%~96%（canvas / 导出 / 端上同一份坐标）
      prev.rect = Object.assign({}, prev.rect || {}, {x: 0.04, w: 0.46})
      el.rect = Object.assign({}, el.rect || {}, {x: 0.5, w: 0.46})
      prev.inlineStyle = Object.assign({}, prev.inlineStyle || {}, {colGroup: group, colOrder: 0})
      el.inlineStyle = Object.assign({}, el.inlineStyle || {}, {colGroup: group, colOrder: 1})
    })
    notice.value = '已并排：左栏是上一块，右栏是这块。想取消点「取消本行分栏」。'
  }

  /** 清空本块与同组所有块的 colGroup/colOrder，恢复独占一行。 */
  function ungroup(el: Row) {
    if (!el || !ensureEditable(el)) return
    const group = colGroupOf(el)
    if (!group) {
      notice.value = '这块没有并排，不用取消。'
      return
    }
    withHistory(() => {
      elements.value.forEach((x) => {
        if (colGroupOf(x) !== group) return
        delete x.inlineStyle.colGroup
        delete x.inlineStyle.colOrder
      })
    })
    notice.value = '已取消这一行的分栏。'
  }

  /* ---------------- 句子操作 ---------------- */

  function addSentence(el: Row) {
    if (!ensureEditable(el)) return
    withHistory(() => {
      doc.value.sentences.push({id: uid('s'), elementId: el.id, order: selectedSentences.value.length, text: '新句子'})
    })
  }

  function removeSentence(s: Row) {
    if (!ensureEditable(elementById(s.elementId))) return
    withHistory(() => {
      doc.value.sentences = doc.value.sentences.filter((x: Row) => x.id !== s.id)
    })
  }

  function moveSentence(s: Row, delta: number) {
    if (!ensureEditable(elementById(s.elementId))) return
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
    if (!ensureEditable(elementById(s.elementId))) return
    if (String(s.text || '') === value) return
    withHistory(() => {
      s.text = value
    })
  }

  function setStyle(el: Row, key: string, value: unknown) {
    if (!ensureEditable(el)) return
    const prev = (el.inlineStyle || {})[key]
    if (String(prev ?? '') === String(value ?? '')) return
    withHistory(() => {
      el.inlineStyle = Object.assign({}, el.inlineStyle || {})
      if (value === '' || value === null || value === undefined) delete el.inlineStyle[key]
      else el.inlineStyle[key] = value
    })
  }

  /**
   * B4 主题：只改文档根上的 themeId 一个字段，不遍历改写元素样式。
   * 选「墨绿（默认）」时删掉该键——缺省即 green，删键能让存量文档的规范化产物与指纹完全不变。
   */
  function setTheme(themeId: string) {
    withHistory(() => {
      if (!themeId || themeId === 'green') delete doc.value.themeId
      else doc.value.themeId = themeId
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
    const ids = Object.keys(next).filter((eid) => {
      const el = elementById(eid)
      return el && ensureEditable(el)
    })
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
        if (!el || !ensureEditable(el)) continue
        const r = rectOf(eid)
        el.rect = Object.assign({}, el.rect, {x: round3(clamp(r.x + dx, 0, 1 - r.w)), y: round3(clamp(r.y + dy, 0, 1))})
      }
    })
  }

  /**
   * 锁定的元素一律不许写：拖动、微调、改样式、改文字、删、挪顺序都从这里过一遍。
   *
   * <p>之前只锁了画布拖动（GuideCanvas 里判 locked 就 return），属性面板改数值、方向键微调
   * 照样能动，锁定形同虚设。解锁本身走 {@code toggleLocked}，不经这里，所以不会锁死。</p>
   */
  function ensureEditable(el: Row | null | undefined): boolean {
    if (el && el.locked) {
      notice.value = `「${label(el)}」已锁定，先在图层面板点 🔒 解锁再改。`
      return false
    }
    return true
  }

  function label(el: Row) {
    const named = String(el.name || '').trim()
    if (named) return named
    if (el.type === 'image') return '图片块'
    const kind = String(el.inlineStyle?.shapeKind || '')
    if (kind) return '装饰：' + (SHAPE_PRESETS.find((x) => x.kind === kind)?.n || kind)
    const first = sentencesOf(el.id)[0]?.text || '（空）'
    return (el.type === 'title' ? '标题：' : '正文：') + first.slice(0, 12)
  }

  /* ---------------- 安全自动修（差距清单第 4 条③） ---------------- */

  /**
   * 只收「不需要人做判断」的五类：
   * 缺 rect、坐标越界、宽度溢出、宽度为 0、空句子。
   * 其余一律不给按钮——自动改一半、留一半，比不给还难查。
   */
  const AUTO_FIXABLE = new Set([
    'RECT_MISSING',
    'RECT_OUT_OF_RANGE',
    'RECT_OVERFLOW',
    'RECT_WIDTH_ZERO',
    'SENTENCE_TEXT_EMPTY',
  ])

  function fixable(f: Row) {
    const rule = String(f?.rule || '')
    if (!AUTO_FIXABLE.has(rule)) return false
    if (rule !== 'SENTENCE_TEXT_EMPTY') return true
    // 删掉「块里最后一句」不是修好，是把 ELEMENT_NO_TEXT 换个错法：
    // 这种块只能人来补内容，所以不给按钮
    const m = /\.sentences\[([^\]]+)\]/.exec(String(f.fieldPath || ''))
    const sid = m ? m[1] : ''
    const own = (doc.value.sentences || []).filter((s: Row) => s.elementId === String(f.elementId || ''))
    return own.length > 1 && own.some((s: Row) => String(s.id) === sid)
  }

  /**
   * 点「修一下」时执行。返回是否真的改了（没改就不该报「已修」）。
   * 一律走 withHistory，改错了可以撤销。
   */
  function autoFix(f: Row) {
    const rule = String(f?.rule || '')
    if (!AUTO_FIXABLE.has(rule)) return false

    if (rule === 'SENTENCE_TEXT_EMPTY') {
      // fieldPath 形如 elements[e_1].sentences[s_2].text
      const m = /\.sentences\[([^\]]+)\]/.exec(String(f.fieldPath || ''))
      const sid = m ? m[1] : ''
      const target = (doc.value.sentences || []).find((s: Row) => String(s.id) === sid)
      if (!target) return false
      removeSentence(target)
      notice.value = '空句子已删除（可撤销）。'
      return true
    }

    const el = elementById(String(f.elementId || ''))
    if (!el) return false
    withHistory(() => {
      const base = Object.assign({x: 0.04, y: 0, w: 0.92, h: null}, el.rect || {})
      // 上界留 0.98 而不是 1：给 1-w 留出最小宽度，避免修完反而变成「宽度为 0」
      let x = clamp(Number(base.x) || 0, 0, 0.98)
      const y = clamp(Number(base.y) || 0, 0, 1)
      const raw = Number(base.w)
      let w = Number.isFinite(raw) && raw > 0 ? raw : 0.92
      if (1 - x < 0.2) {
        // 剩余宽度不到 20%：再 clamp 就只剩一条 2% 的缝，等于把块改没了。
        // 这种情况按「越界太远」处理，回到默认版心，比留一条缝可读。
        x = 0.04
        w = 0.92
      } else {
        w = clamp(w, 0.02, 1 - x)
      }
      el.rect = Object.assign({}, base, {x: round3(x), y: round3(y), w: round3(w)})
    })
    notice.value = '坐标已收进画布范围（可撤销）。'
    return true
  }

  return {
    doc, dirty, notice, selection, selectedId, selected, current, selectedSentences, elements, canUndo, canRedo,
    rebuild, withHistory, undo, redo, ensureSelection, bindChangeHandler,
    sentencesOf, elementById, rectOf, label,
    addBlock, addShape, setName, toggleVisible, toggleLocked, applyTemplate,
    removeBlock, moveBlock, reorderBlock, groupWithPrev, ungroup,
    addSentence, removeSentence, moveSentence, setSentenceText, setStyle, setTheme,
    applyRects, nudge, fixable, autoFix,
  }
}

export type GuideDocumentStore = ReturnType<typeof useGuideDocument>

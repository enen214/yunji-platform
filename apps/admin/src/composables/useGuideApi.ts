/**
 * 攻略编辑器与服务端打交道的那一半：载入、存草稿、发布、校验、切句、编译预览。
 *
 * 文档状态在 useGuideDocument，这里只读写它，不自己维护副本；
 * 编译产物（plan）留在这一层，因为它是服务端算出来的，不是文档的一部分。
 */
import {computed, ref} from 'vue'
import {get, request, requestBinary} from '../api/client'
import {pct, round3, seedDoc, blankDoc, type GuideDocumentStore, type Row} from './useGuideDocument'

export type Finding = {rule: string; level: string; elementId?: string | null; fieldPath?: string | null; message: string}
export type CheckResult = {blocking: Finding[]; warnings: Finding[]}

export function useGuideApi(articleId: () => string, d: GuideDocumentStore) {
  const id = computed(() => articleId())
  const version = ref(0)
  const title = ref('')
  const busy = ref(false)
  const error = ref('')
  const loaded = ref(false)
  const draftSaved = ref(false)
  /** 存量长图攻略：没有排版文档、只有一张整页长图。首次发布会用新排版替换正文，需要额外确认一次。 */
  const legacyLongImage = ref(false)
  const splitInfo = ref<{before: number; after: number} | null>(null)
  const check = ref<CheckResult | null>(null)
  const preview = ref(false)
  /** 服务端编译的 StylePlan：画布与预览都只吃这份产物，前端不再自己合并样式 */
  const plan = ref<Row | null>(null)
  const previewState = ref<'idle' | 'running' | 'stale'>('idle')

  /** 409 = 别人先改了这篇。此时本地 doc 还是旧的，必须让运营自己决定"重载"还是"先复制再重载"。 */
  const conflict = ref(false)

  async function act(fn: () => Promise<void>) {
    if (busy.value) return
    busy.value = true
    error.value = ''
    d.notice.value = ''
    try {
      await fn()
    } catch (e) {
      const err = e as Error & {status?: number}
      error.value = err.message
      conflict.value = err.status === 409
    } finally {
      busy.value = false
    }
  }

  /** 冲突后由运营点按钮触发：放弃本地改动，拉最新版本。 */
  async function reloadAfterConflict() {
    // 顺序要紧：先载入、成功了再清冲突。反过来的话，载入失败（断网）会让按钮短暂解锁，
    // 而 version 还是旧值，下一次保存又撞 409。
    // load(true) 不吞异常（skipGuard 分支直接 await run），所以这里必须自己接住。
    try {
      await load(true)
    } catch (e) {
      error.value = (e as Error).message || '载入失败，请检查网络后重试'
      return // conflict 保持 true：按钮继续禁用，避免用旧 version 覆盖别人
    }
    conflict.value = false
    d.notice.value = '已载入最新版本，刚才未保存的改动已放弃。'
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
          d.doc.value = {
            schema: parsed.schema || 'guide-layout/1',
            elements: parsed.elements || [],
            sentences: parsed.sentences || [],
            styles: parsed.styles || {},
            readingOrder: parsed.readingOrder || [],
            assets: parsed.assets || [],
            // B4 主题必须原样带回，否则保存后重载会静默回落成墨绿
            ...(parsed.themeId ? {themeId: parsed.themeId} : {}),
          }
        } catch (e) {
          error.value = '库里存的排版文档不是合法 JSON，已从空白开始'
          d.doc.value = blankDoc()
        }
      } else {
        d.doc.value = seedDoc()
      }
      // 只有"压根没有排版文档"才给默认三段。草稿里 elements 为空说明运营自己删光了，
      // 这种情况保留空文档（画布给空态提示），不要把三块默认内容悄悄塞回去再覆盖他的草稿。
      draftSaved.value = !!data.guideLayoutDraft
      legacyLongImage.value = !source && data.carrierType === 'LONG_IMAGE'
      if (legacyLongImage.value) {
        d.notice.value =
          '这条是存量长图攻略，还没有排版文档。现在保存草稿会新建一份排版，发布后正文改用新排版（原长图仍留在库里，读者端不再展示）。'
      } else if (!source && data.status === 'OFFLINE') {
        // 新建攻略先落「已下线」条目，再进这里排版；不提示一句，运营会以为已经上线了
        d.notice.value = '这条攻略还没上线（新建条目为「已下线」），排完版点「发布」读者才看得到。'
      }
      d.dirty.value = false
      d.rebuild()
      d.ensureSelection()
      loaded.value = true
      schedulePreview(true)
    }
    if (skipGuard) await run()
    else await act(run)
  }

  /** 存草稿：只写草稿区，读者端看不到。 */
  async function saveDraft() {
    if (!loaded.value) return
    await act(async () => {
      const body = {layout: JSON.stringify(d.doc.value), expectedVersion: version.value}
      const data: Row = await request('PUT', '/api/v1/admin/articles/' + id.value + '/guide-layout', body)
      version.value = Number(data.lockVersion || version.value + 1)
      d.dirty.value = false
      draftSaved.value = true
      d.notice.value = '草稿已保存。读者端还是上一版，点「发布」才上线。'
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
        layout: JSON.stringify(d.doc.value),
      })
      check.value = normalizeCheck(chk)
      if (chk.blocking && chk.blocking.length) {
        error.value = '有 ' + chk.blocking.length + ' 项阻断，按校验结果改完再发布'
        return
      }
      const data: Row = await request('POST', '/api/v1/admin/articles/' + id.value + '/guide-layout/publish', {
        layout: JSON.stringify(d.doc.value),
        expectedVersion: version.value,
        changeSummary: '',
      })
      version.value = Number(data.lockVersion || version.value + 1)
      d.dirty.value = false
      draftSaved.value = false
      d.notice.value = '已发布。服务端已按标点固化句子边界，读者端刷新即为新排版。'
      // 发布后文档会被切句，重新载入拿固化后的版本（句子 id 会变）
      await load(true)
    })
  }

  /** 按标点重切（只读接口）：把当前文档就地换成服务端切句结果。 */
  async function splitByPunctuation() {
    await act(async () => {
      const data: Row = await request('POST', '/api/v1/admin/articles/guide-layout/split', {
        layout: JSON.stringify(d.doc.value),
      })
      const parsed = JSON.parse(data.layout)
      d.withHistory(() => {
        d.doc.value.elements = parsed.elements || d.doc.value.elements
        d.doc.value.sentences = parsed.sentences || d.doc.value.sentences
        d.doc.value.readingOrder = parsed.readingOrder || []
      })
      splitInfo.value = {before: Number(data.before || 0), after: Number(data.after || 0)}
      d.notice.value = `已按标点重切：${data.before} 句 → ${data.after} 句`
    })
  }

  async function validate() {
    await act(async () => {
      check.value = normalizeCheck(await request('POST', '/api/v1/admin/articles/guide-layout/validate', {
        layout: JSON.stringify(d.doc.value),
      }))
      const blocking = check.value.blocking.length
      const warnings = check.value.warnings.length
      d.notice.value = blocking ? `有 ${blocking} 项阻断，必须先改` : `校验通过${warnings ? `，另有 ${warnings} 条提示` : ''}`
    })
  }

  /* ---------------- B6 导出：长图 PNG / PDF ---------------- */

  /**
   * 导出状态单独一个，不复用 busy：busy 会把「发布」按钮文案换成「处理中…」，
   * 而导出要的是自己的「导出中…」，两者同时发生时谁也不能顶掉谁。
   */
  const exporting = ref(false)

  /** 导出当前文档：服务端 canonicalize → 校验 → 编译 → 渲染，浏览器直接下载。失败原因写进 notice，不弹 alert。 */
  async function exportGuide(format: 'png' | 'pdf') {
    if (exporting.value) return
    exporting.value = true
    try {
      const blob = await requestBinary('/api/v1/admin/articles/guide-layout/export', {
        layout: JSON.stringify(d.doc.value),
        format,
      })
      const name = `攻略-${title.value || '未命名'}.${format}`
      const a = document.createElement('a')
      a.href = URL.createObjectURL(blob)
      a.download = name
      a.click()
      URL.revokeObjectURL(a.href)
      d.notice.value = `已导出：${name}`
    } catch (e) {
      d.notice.value = `导出失败：${(e as Error).message || '未知错误'}`
    } finally {
      exporting.value = false
    }
  }

  /* ---------------- 渲染：只吃服务端编译的 StylePlan ---------------- */

  /** 编辑器改动后重新编译；350ms 防抖，避免每敲一个字都打接口。 */
  let previewTimer: ReturnType<typeof setTimeout> | undefined
  /**
   * 预览用哪种 plan 形状。'default' = 跟后端系统属性走（发布用的那种）；
   * 'dedupe' = 强制去重形状，只用于演练——不写库，发布仍按默认形状。
   */
  const previewShape = ref<'default' | 'dedupe'>('default')

  function setPreviewShape(v: 'default' | 'dedupe') {
    if (previewShape.value === v) return
    previewShape.value = v
    schedulePreview(true)
  }

  function schedulePreview(now = false) {
    previewState.value = 'running'
    if (previewTimer) clearTimeout(previewTimer)
    const run = async () => {
      try {
        const payload: Row = {layout: JSON.stringify(d.doc.value)}
        if (previewShape.value === 'dedupe') payload.shape = 'dedupe'
        const data: Row = await request('POST', '/api/v1/admin/articles/guide-layout/preview', payload)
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
    for (const s of d.doc.value.sentences || []) map[String(s.id)] = String(s.text ?? '')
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

  /**
   * 取某句在 plan 里的原始样式对象。plan 有两种形状，两种都要认：
   * - 新：styleTable[] + styleIndex{sid: 下标}（去重，3000 句的 plan 从 281KB 降到 88KB）
   * - 旧：styles{sid: {...}}（存量 plan，不重算也能读）
   * 所有读样式的地方都必须走这里——上一版只改了 styleForSid，属性面板还直接读 styles，
   * 结果新 plan 下属性面板回显空白（已修）。
   */
  function rawStyleOf(sid: string) {
    const p = (plan.value || {}) as Row
    const table = (p.styleTable || []) as Row[]
    // 注意 Number(null) === 0：styleIndex 里若是 null，会被误认成"命中第 0 条样式"。
    // 合法 plan 只写 int，但手工拼的 plan / mock 可能踩，所以先判 null/undefined。
    const raw = ((p.styleIndex || {}) as Row)[sid]
    const idx = raw == null ? NaN : Number(raw)
    const picked = Number.isFinite(idx) ? table[idx] : undefined
    return picked || ((p.styles || {})[sid] as Row) || {}
  }

  /**
   * 某句样式的「来源路径」：给真值视图用，让人一眼看出命中的是 styles[sid] 还是 table[i]。
   * 与 rawStyleOf 同一套判定，不要各写一遍。
   */
  function stylePath(sid: string) {
    const p = (plan.value || {}) as Row
    const raw = ((p.styleIndex || {}) as Row)[sid]
    const idx = raw == null ? NaN : Number(raw)
    if (Number.isFinite(idx) && ((p.styleTable || []) as Row[])[idx]) return `styleTable[${idx}]`
    if (((p.styles || {}) as Row)[sid]) return `styles[${sid}]`
    return '（无样式）'
  }

  /** 句子样式：只认 plan，前端不再做 styleRefIds / inlineStyle 合并 */
  function styleForSid(sid: string) {
    const s: Row = rawStyleOf(sid)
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
    if (s.fontFamily) out.fontFamily = String(s.fontFamily)
    if (s.textIndent) out.textIndent = String(s.textIndent)
    if (s.textShadow) out.textShadow = String(s.textShadow)
    // B2 列表缩进：plan 只存 0~2 档，像素由两端各自乘 16
    const level = Number(s.listLevel)
    if (Number.isFinite(level) && level > 0) out.paddingLeft = level * 16 + 'px'
    return out
  }

  /** 属性面板回显：取该元素第一句已编译出来的样式 */
  function styleOf(el: Row) {
    const first = (d.doc.value.sentences || []).find((s: Row) => s.elementId === el.id)
    return first ? rawStyleOf(String(first.id)) : {}
  }

  /**
   * 校验结果的形状归一。
   * 后端正常返回 {blocking:[],warnings:[]}；但网关改写、版本不一致、打桩返回 [] 时，
   * 面板会因为 `check.blocking.length` 直接白屏。这里把两种字段都兜成数组，
   * 让"接口抽风"表现为"0 条阻断"而不是整块面板崩掉。
   */
  function normalizeCheck(raw: unknown) {
    const r = (raw || {}) as Row
    return {
      blocking: Array.isArray(r.blocking) ? r.blocking : [],
      warnings: Array.isArray(r.warnings) ? r.warnings : [],
    } as CheckResult
  }

  function closeCheck() {
    check.value = null
  }

  /**
   * 校验面板 → 画布/属性面板的双向定位。
   * 后端现在每条失败都带 fieldPath（如 elements[e_3].rect.x），这里把它拆出来交给属性面板高亮，
   * 运营不用自己在 8 个输入框里猜是哪个。
   */
  const focusField = ref('')
  let focusTimer: ReturnType<typeof setTimeout> | undefined
  function focusFinding(f: Finding) {
    if (f.elementId) d.selection.value = [f.elementId]
    focusField.value = f.fieldPath || ''
    if (focusTimer) clearTimeout(focusTimer)
    focusTimer = setTimeout(() => (focusField.value = ''), 2400)
  }

  return {
    id, version, title, busy, error, loaded, draftSaved, legacyLongImage, splitInfo, check, preview,
    plan, previewState, planBlocks, sentenceText,
    load, saveDraft, publish, validate, splitByPunctuation, closeCheck, focusFinding, focusField,
    rawStyleOf, stylePath, previewShape, setPreviewShape,
    conflict, reloadAfterConflict, exporting, exportGuide,
    schedulePreview, boxStyle, styleForSid, styleOf,
  }
}

export type GuideApiStore = ReturnType<typeof useGuideApi>

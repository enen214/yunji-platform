/**
 * 攻略自由排版编辑器的状态中心（装配层）。
 *
 * 拆成两半，各管一件事：
 *   useGuideDocument —— 文档状态、选中、命令、撤销、阅读顺序重算（纯本地）
 *   useGuideApi      —— 载入 / 存草稿 / 发布 / 校验 / 切句 / 编译预览（纯网络）
 * 这里只做两件事：把两半拼成一个 store，并把"文档变了就重编译"接上。
 *
 * 面板组件通过 GuideEditorStore 类型拿这个对象，彼此不互相 import。
 */
import {onScopeDispose, ref} from 'vue'
import {useGuideDocument} from './useGuideDocument'
import {useGuideApi} from './useGuideApi'
import {guard, guardHint, type GuardAction, type GuardResult} from './useArticleGuard'

export function useGuideEditor(articleId: () => string) {
  const doc = useGuideDocument()
  const api = useGuideApi(articleId, doc)

  // 在线状态必须是响应式的：上一版 guard 直接读 navigator.onLine，断网恢复后按钮不会自己解禁
  const online = ref(typeof navigator === 'undefined' ? true : navigator.onLine !== false)
  const syncOnline = () => {
    online.value = typeof navigator === 'undefined' ? true : navigator.onLine !== false
  }
  if (typeof window !== 'undefined') {
    window.addEventListener('online', syncOnline)
    window.addEventListener('offline', syncOnline)
    onScopeDispose(() => {
      window.removeEventListener('online', syncOnline)
      window.removeEventListener('offline', syncOnline)
    })
  }
  // 文档层不 import 接口层：改动后重新编译由这里接线（避免两个 composable 互相依赖成环）
  doc.bindChangeHandler(() => api.schedulePreview())

  /**
   * 七个写入口的统一判断（差距清单第 3 条）。
   * 上下文每次现读，不缓存——缓存会让按钮停留在上一帧的禁用态。
   */
  function check(action: GuardAction): GuardResult {
    return guard(action, {
      busy: api.busy.value,
      loaded: api.loaded.value,
      dirty: doc.dirty.value,
      conflict: api.conflict.value,
      draftSaved: api.draftSaved.value,
      selection: doc.selection.value,
      online: online.value,
    })
  }

  return {...doc, ...api, guard: check, guardHint}
}

export type GuideEditorStore = ReturnType<typeof useGuideEditor>

export {BLOCK_TYPES, SHAPE_PRESETS, NUM_STYLE, CANVAS_WIDTH, clamp, round3, pct, blankDoc, seedDoc} from './useGuideDocument'
export type {Row} from './useGuideDocument'
export type {Finding, CheckResult} from './useGuideApi'

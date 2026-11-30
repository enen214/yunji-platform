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
import {useGuideDocument} from './useGuideDocument'
import {useGuideApi} from './useGuideApi'

export function useGuideEditor(articleId: () => string) {
  const doc = useGuideDocument()
  const api = useGuideApi(articleId, doc)
  // 文档层不 import 接口层：改动后重新编译由这里接线（避免两个 composable 互相依赖成环）
  doc.bindChangeHandler(() => api.schedulePreview())
  return {...doc, ...api}
}

export type GuideEditorStore = ReturnType<typeof useGuideEditor>

export {BLOCK_TYPES, NUM_STYLE, CANVAS_WIDTH, clamp, round3, pct, blankDoc, seedDoc} from './useGuideDocument'
export type {Row} from './useGuideDocument'
export type {Finding, CheckResult} from './useGuideApi'

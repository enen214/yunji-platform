/**
 * 七入口（存草稿 / 发布 / 校验 / 按标点重切 / 预览 / 删块 / 自动修）共用的单一 guard
 * （差距清单第 3 条）。
 *
 * 七个入口只向它要一个结论：能不能执行、不能执行时为什么、替代路径是什么。
 * 入口只消费结果——`ok: false` 的分支里没有任何可执行的东西，
 * 「能点但不执行」这种状态在入口处写不出来。
 *
 * 注意别把它当「全部写操作」：编辑器里真正改文档的地方不止这七个
 * （属性面板改字号、画布拖动、图层上下移都直接走文档层），那些是即时编辑，
 * 没有「执行」这个动作可拦，所以不在 guard 的职责内。
 *
 * 现状说明：本仓库单角色、无元素锁定，所以现在的判断条件都很朴素；
 * 这一层的价值是把判断收在一处，将来加「锁定元素 / 多角色 / 协作占用」时只改这里，
 * 不会出现七个入口各自漂移。
 */

/** 每个原因码都对应一条可执行替代路径，不只是「不行」。 */
export type GuardReason =
  | 'BUSY' // 上一个动作还没结束
  | 'NO_DOC' // 文档没载入
  | 'NO_SELECTION' // 元素级动作没选中块
  | 'REPLACED' // 409：别人先改了，本地是旧版本
  | 'OFFLINE' // 离线，写操作必失败
  | 'NO_CHANGES' // 没有未保存改动

export type GuardTier = 'hide' | 'disable' | 'hint'

export type GuardResult =
  | {ok: true; tier?: undefined}
  | {ok: false; reason: GuardReason; tier: GuardTier; message: string; alternative: string}

export interface GuardContext {
  busy: boolean
  loaded: boolean
  dirty: boolean
  /** 上一次写操作是否撞了 409（本地文档已过期） */
  conflict: boolean
  /** 草稿区是否已有这份草稿（决定「保存草稿」该置灰还是该消失） */
  draftSaved: boolean
  /** 当前选中元素 id 列表 */
  selection: string[]
  /** 是否在线。由装配层用 ref 维护并监听 online/offline，这里只读值 */
  online: boolean
}

export type GuardAction =
  | 'saveDraft'
  | 'publish'
  | 'validate'
  | 'split'
  | 'preview'
  | 'removeBlock'
  | 'autoFix'

const OK: GuardResult = {ok: true}

/**
 * 真正要联网的四个入口。只有它们会被 OFFLINE 拦。
 * 其余三个（预览 / 删块 / 自动修）全程在本地：预览弹层读的是已编译好的 plan，
 * 删块和自动修改的是内存里的文档——离线时把它们一起锁掉，等于「断网就不能整理草稿」，
 * 那是误判，不是保护。
 */
const NEEDS_NETWORK: ReadonlySet<GuardAction> = new Set<GuardAction>(['saveDraft', 'publish', 'validate', 'split'])

/**
 * 禁用态三档（方案 02 §1）：
 * - hide    这件事此刻没有任何意义，占着位置只会让人反复点（例：已存且无改动的「保存草稿」）
 * - disable 有意义但现在不行，置灰 + title 说明（大多数情况）
 * - hint    不只是不行，还需要把替代路径摆在明面上（例：409 冲突时的「载入最新版本」）
 */
function deny(reason: GuardReason, message: string, alternative: string, tier: GuardTier = 'disable'): GuardResult {
  return {ok: false, reason, tier, message, alternative}
}

export function guard(action: GuardAction, ctx: GuardContext): GuardResult {
  // 注意：这是"网卡在线"，不代表后端可达。它只用来提前拦住必失败的请求，
  // 真正的失败仍由请求本身报错——宁可漏判，不能误判成"能写"。
  if (!ctx.online && NEEDS_NETWORK.has(action)) {
    return deny('OFFLINE', '当前离线', '恢复网络再操作；本地改动还在，不会丢')
  }
  if (ctx.busy) return deny('BUSY', '上一个操作还没结束', '等它跑完，按钮会自己恢复')
  if (!ctx.loaded) return deny('NO_DOC', '文档还没载入', '等加载完，或点「返回列表」重新进来')

  // 409 之后本地文档是旧的：继续保存/发布会把别人的改动覆盖掉，必须先重载
  if (ctx.conflict && (action === 'saveDraft' || action === 'publish')) {
    return deny('REPLACED', '这篇已被别人改过，本地是旧版本', '先点「载入最新版本（放弃本地改动）」，再编辑、再发布', 'hint')
  }
  // 只有「删块」需要选中：它是元素级动作。自动修不用——它按 finding 的 elementId/fieldPath
  // 定位目标，跟当前选中无关（上一版误把它也算成 NO_SELECTION，会让修一下永远点不动）。
  if (action === 'removeBlock' && !ctx.selection.length) {
    return deny('NO_SELECTION', '没有选中块', '在画布或左下图层里点一块再操作')
  }
  if (action === 'saveDraft' && !ctx.dirty && ctx.draftSaved) {
    // 草稿已在库里、又没改动：这个按钮此刻什么都不做，留着只会让人反复点
    return deny('NO_CHANGES', '没有未保存的改动', '改点什么再存；已经满意就直接发布', 'hide')
  }
  // 注意这里不能要求 dirty：存量长图首次进编辑器时 dirty=false，而页面正提示
  // 「现在保存草稿会新建一份排版」——要求 dirty 会变成"提示让你点、按钮不让点"。
  return OK
}

/** 置灰按钮的 tooltip / aria-label：把原因和替代路径一起说出来。 */
export function guardHint(r: GuardResult): string {
  return r.ok ? '' : `${r.message} —— ${r.alternative}`
}

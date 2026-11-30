/**
 * 七入口共用的单一 guard（差距清单第 3 条）。
 *
 * 全部写操作入口（存草稿 / 发布 / 校验 / 重切 / 预览 / 删块 / 自动修）只向它要一个结论：
 * 能不能执行、不能执行时为什么、替代路径是什么。入口只消费结果——
 * `ok: false` 的分支里没有任何可执行的东西，「能点但不执行」这种状态写不出来。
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

export type GuardResult =
  | {ok: true}
  | {ok: false; reason: GuardReason; message: string; alternative: string}

export interface GuardContext {
  busy: boolean
  loaded: boolean
  dirty: boolean
  /** 上一次写操作是否撞了 409（本地文档已过期） */
  conflict: boolean
  /** 当前选中元素 id 列表 */
  selection: string[]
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

function deny(reason: GuardReason, message: string, alternative: string): GuardResult {
  return {ok: false, reason, message, alternative}
}

export function guard(action: GuardAction, ctx: GuardContext): GuardResult {
  if (typeof navigator !== 'undefined' && navigator.onLine === false) {
    return deny('OFFLINE', '当前离线', '恢复网络再操作；本地改动还在，不会丢')
  }
  if (ctx.busy) return deny('BUSY', '上一个操作还没结束', '等它跑完，按钮会自己恢复')
  if (!ctx.loaded) return deny('NO_DOC', '文档还没载入', '等加载完，或点「返回列表」重新进来')

  // 409 之后本地文档是旧的：继续保存/发布会把别人的改动覆盖掉，必须先重载
  if (ctx.conflict && (action === 'saveDraft' || action === 'publish')) {
    return deny('REPLACED', '这篇已被别人改过，本地是旧版本', '先点「载入最新版本（放弃本地改动）」，再编辑、再发布')
  }
  if ((action === 'removeBlock' || action === 'autoFix') && !ctx.selection.length) {
    return deny('NO_SELECTION', '没有选中块', '在画布或左下图层里点一块再操作')
  }
  if (action === 'saveDraft' && !ctx.dirty) {
    return deny('NO_CHANGES', '没有未保存的改动', '改点什么再存；已经满意就直接发布')
  }
  return OK
}

/** 置灰按钮的 tooltip / aria-label：把原因和替代路径一起说出来。 */
export function guardHint(r: GuardResult): string {
  return r.ok ? '' : `${r.message} —— ${r.alternative}`
}

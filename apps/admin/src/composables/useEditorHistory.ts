/**
 * 编辑器的命令历史（撤销 / 重做）。
 *
 * 只存 JSON 快照，不做 diff——攻略文档量级很小（几十个块、几百句），
 * 快照最简单也最不容易出错：任何一条命令只要在 withHistory 里跑，
 * 就自动获得撤销能力，不需要为每个命令单独写一个 inverse。
 *
 * 用法（见 useGuideEditor）：
 *   history.record(JSON.stringify(doc))   // 改动前记一次
 *   history.takeUndo(JSON.stringify(doc)) // 返回要恢复的快照，null 表示没得撤
 */
import {computed, ref} from 'vue'

export function useEditorHistory(max = 80) {
  const past = ref<string[]>([])
  const future = ref<string[]>([])

  const canUndo = computed(() => past.value.length > 0)
  const canRedo = computed(() => future.value.length > 0)

  /** 改动前调用：压入当前快照，并清空重做栈（新分支不保留旧的重做路径）。 */
  function record(snapshot: string) {
    past.value.push(snapshot)
    if (past.value.length > max) past.value.shift()
    future.value = []
  }

  function takeUndo(current: string): string | null {
    if (!past.value.length) return null
    future.value.push(current)
    return past.value.pop() as string
  }

  function takeRedo(current: string): string | null {
    if (!future.value.length) return null
    past.value.push(current)
    return future.value.pop() as string
  }

  function reset() {
    past.value = []
    future.value = []
  }

  return {past, future, canUndo, canRedo, record, takeUndo, takeRedo, reset}
}

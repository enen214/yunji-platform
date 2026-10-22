import type { CatalogItem } from '../types/api'

/** Keep filter labels tied to the operator-maintained directory, including child organizations. */
export function catalogOptions(items: CatalogItem[]): { item: CatalogItem; label: string }[] {
  const byId = new Map(items.map(item => [item.id, item]))
  const children = new Map<string, CatalogItem[]>()
  for (const item of items) {
    const parent = item.parentId && byId.has(item.parentId) ? item.parentId : ''
    children.set(parent, [...(children.get(parent) || []), item])
  }
  const result: { item: CatalogItem; label: string }[] = [], seen = new Set<string>()
  function visit(item: CatalogItem, ancestors: string[]) {
    if (seen.has(item.id)) return
    seen.add(item.id)
    const path = [...ancestors, item.name]
    result.push({ item, label: path.join(' / ') })
    for (const child of children.get(item.id) || []) visit(child, path)
  }
  for (const root of children.get('') || []) visit(root, [])
  for (const item of items) visit(item, [])
  return result
}

export function contentLabel(type: string): string {
  return ({ BASIC: '普通信息', GUIDE: '攻略', ACTIVITY: '通知', NOTICE: '通知', REVIEW:'普通信息', RESOURCE:'普通信息' } as Record<string, string>)[type] || '资讯'
}

export function presentationType(type:string){return ['NOTICE','ACTIVITY'].includes(type)?'NOTICE':type==='GUIDE'?'GUIDE':'BASIC'}
export const displayTypes=[{name:'普通信息',values:['BASIC','RESOURCE','REVIEW']},{name:'通知',values:['NOTICE','ACTIVITY']},{name:'攻略',values:['GUIDE']}]

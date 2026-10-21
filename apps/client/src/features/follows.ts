import type {Row} from '../api/platform'
export interface FollowGroup {key:string;name:string;items:Row[]}
// A keyword can belong to several real labels. Removing it updates all groups.
export function followGroups(rows:Row[],kind:string):FollowGroup[]{
 const groups=new Map<string,FollowGroup>()
 for(const row of rows.filter(r=>kind==='keywords'?r.targetType==='KEYWORD':r.targetType!=='KEYWORD')){
  const memberships=(row.labels||[]).map((l:Row)=>({key:'label:'+l.id,name:l.categoryName+' / '+l.name}))
  if(!memberships.length)memberships.push(row.targetType==='CATEGORY'?{key:'category:'+row.targetId,name:row.name}:{key:'unclassified:'+row.targetType,name:row.targetType==='KEYWORD'?'未归类关键词':row.targetType==='ARTICLE'?'未归类资讯':'其他目录关注'})
  for(const member of memberships){const group=groups.get(member.key)||{...member,items:[]};group.items.push(row);groups.set(member.key,group)}
 }
 return [...groups.values()]
}

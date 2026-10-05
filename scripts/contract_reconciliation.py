"""Compare the research plan with the actual running contract without pretending compatibility."""
import datetime,json,re
from pathlib import Path
from evidence import ROOT

def main():
 plan=json.loads((ROOT/'docs/spec/work-items.json').read_text(encoding='utf-8'))
 spec=json.loads((ROOT/'contracts/openapi.json').read_text(encoding='utf-8'))
 actual={m.upper()+' '+p for p,ops in spec.get('paths',{}).items() for m in ops if m in {'get','post','put','patch','delete','head','options'}}
 rows=[]
 for item in plan:
  routes=[];missing=[]
  for route in item.get('routes',[]):
   if route.startswith(('WORKER ','SCRIPT ')):routes.append({'planned':route,'status':'NON_HTTP_DELIVERY'})
   elif route in actual:routes.append({'planned':route,'status':'PRESENT'})
   else:routes.append({'planned':route,'status':'MISSING'});missing.append(route)
  rows.append({'featureId':item['featureId'],'feature':item['feature'],'scope':item['scope'],'external':item['external'],'routes':routes,'missingCount':len(missing)})
 report={'generatedAt':datetime.datetime.now(datetime.timezone.utc).isoformat(),'source':'docs/spec/work-items.json + contracts/openapi.json','actualPaths':len(spec.get('paths',{})),'actualOperations':len(actual),'rows':rows,'missingHttpRoutes':sum(r['missingCount'] for r in rows),'notes':['Planned routes are research identifiers, not compatibility obligations.','PRESENT means a route string exists in the new contract; it does not certify payload, permission or complete operation behavior.','NON_HTTP_DELIVERY requires worker or script evidence.']}
 (ROOT/'reports/contract-reconciliation.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
 lines=['# 计划接口与新契约核对','','来源是新工程实际 OpenAPI 与研究追踪表。计划路径不构成兼容承诺；PRESENT 只表示字符串存在，还需看 DTO、权限和用例。','','|功能|范围|计划路由|结果|','|---|---|---|---|']
 for row in rows:
  for route in row['routes']:lines.append(f"|{row['featureId']} {row['feature']}|{row['scope']}|`{route['planned']}`|{route['status']}|")
 (ROOT/'docs/spec/计划契约核对.md').write_text('\n'.join(lines)+'\n',encoding='utf-8')
 print(json.dumps({'actualPaths':report['actualPaths'],'actualOperations':report['actualOperations'],'missingHttpRoutes':report['missingHttpRoutes']},ensure_ascii=False))

if __name__=='__main__':main()

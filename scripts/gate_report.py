"""Reconcile executed evidence without equating a feature-linked test with complete acceptance."""
from pathlib import Path
import datetime
import json
from evidence import application_fingerprints

ROOT = Path(__file__).resolve().parents[1]


def read(path, default=None):
    return json.loads(path.read_text(encoding='utf-8')) if path.exists() else default


def main():
    report = read(ROOT / 'reports/latest.json', {})
    browser = read(ROOT / 'reports/browser.json', {})
    browser_extended = read(ROOT / 'reports/browser-extended.json', {})
    operations = read(ROOT / 'reports/operations.json', {})
    builds = read(ROOT / 'reports/build.json', {})
    execution = read(ROOT / 'reports/browser-execution.json', {})
    security = read(ROOT / 'reports/security.json', {})
    contracts = read(ROOT / 'reports/contract-reconciliation.json', {})
    current = application_fingerprints()
    def current_evidence(result,keys):return all(result.get('sourceFingerprints',{}).get(k)==current[k] for k in keys)
    items_path = ROOT / 'docs/spec/work-items.json'
    items = read(items_path)
    cases = report.get('cases', [])
    for item in items:
        related = [c for c in cases if item['featureId'] in c.get('featureIds', [])]
        item['executedCaseIds'] = [c['id'] for c in related]
        item['evidenceReport'] = 'reports/latest.json' if related else None
        if item['scope'] == 'CANDIDATE_CONFIRM':
            item['implementation'] = 'CANDIDATE_NOT_IN_BASELINE'
            item['localVerification'] = 'NOT_IN_BASELINE'
            item['acceptance'] = '候选需求保留，未计入既定重制范围。'
        elif related:
            item['implementation'] = 'LOCAL_IMPLEMENTATION_WITH_EVIDENCE'
            item['localVerification'] = 'PASS' if all(c['status'] == 'PASS' for c in related) else 'FAIL'
            item['acceptance'] = '已执行所列本地用例；用例关联不等同于该功能全部操作已验收，原计划接口与实现接口尚待逐项对齐。'
        elif item['featureId'] == 'ADM-06':
            item['implementation'] = 'REPORTING_IMPLEMENTED'
            item['localVerification'] = 'REPORT_GENERATED'
            item['evidenceReport'] = 'reports/release-gate.json'
            item['acceptance'] = 'gate_report.py 汇总真实接口与浏览器结果，并保持未满足的交付条件为阻塞。'
        else:
            item['localVerification'] = 'NO_EXECUTED_EVIDENCE'
        item['completeFeatureAcceptance'] = 'PENDING_RECONCILIATION'
    items_path.write_text(json.dumps(items, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    active = [i for i in items if i['scope'] != 'CANDIDATE_CONFIRM']
    covered = [i for i in active if i.get('localVerification') == 'PASS']
    browser_pass = bool(browser.get('cases')) and not browser.get('fatal') and all(c['status'] == 'PASS' for c in browser['cases'])
    browser_extended_pass = bool(browser_extended.get('cases')) and not browser_extended.get('fatal') and all(c['status'] == 'PASS' for c in browser_extended['cases'])
    gate = {
        'generatedAt': datetime.datetime.now(datetime.timezone.utc).isoformat(),
        'phase': 'FINAL_ACCEPTANCE_AND_DELIVERY_PREPARATION',
        'releaseEligible': False,
        'localFeatureAcceptanceComplete': False,
        'localApiSuitePassed': bool(cases) and not report.get('fatal') and report.get('failed') == 0 and current_evidence(report,['backend']),
        'localBrowserCoreFlowPassed': browser_pass and current_evidence(execution,['backend','admin','client']),
        'localBrowserExtendedFlowPassed': browser_extended_pass and current_evidence(execution,['backend','admin','client']),
        'localBrowserCasesPassed': browser.get('passed',0)+browser_extended.get('passed',0),
        'localOperationsRehearsalPassed': bool(operations.get('cases')) and operations.get('failed')==0 and current_evidence(operations,['backend']),
        'buildChecksPassed': bool(builds.get('cases')) and builds.get('failed')==0 and builds.get('sourceUnchanged',False) and current_evidence(builds,['backend','admin','client']),
        'sourceExecutionUnchanged': bool(execution.get('sourceUnchanged',False)),
        'securityScanComplete': bool(security.get('scanComplete',False)),
        'securityReleaseEligible': bool(security.get('releaseSecurityEligible',False)),
        'contractRoutesCompared': contracts.get('actualOperations',0),
        'contractMissingPlannedHttpRoutes': contracts.get('missingHttpRoutes'),
        'totalFeatures': len(items), 'baselineFeatures': len(active),
        'featuresWithPassingApiEvidence': len(covered),
        'apiEvidenceCoveragePercent': round(100 * len(covered) / len(active), 2),
        'apiCasesPassed': report.get('passed', 0), 'apiCasesFailed': report.get('failed', 0),
        'candidateFeatures': [i['featureId'] for i in items if i['scope'] == 'CANDIDATE_CONFIRM'],
        'platformPendingFeatures': [i['featureId'] for i in items if i['external'] == 'PLATFORM_PENDING'],
        'localImplementationGaps': [
            '附件回收的基础生命周期、失败恢复、越界保护、并发互斥和审计已完成本地验收；仍需在目标 Linux 文件系统和真实容量压力下复核。',
            '资讯替换后的客户跳转/确认、版本更新引导及真实可视曝光/停留事件采集。',
            '全部写操作的审计核对、角色按钮权限与跨角色完整页面验收。',
            'Map响应类型化、计划路径的逐项语义决策及全部功能子操作验收。',
        ],
        'blockers': [
            '逐项核对功能子操作、原计划接口、实际契约和全部验收条件；已有测试关联不代表功能完整。',
            '浏览器已覆盖当前关键用户和管理员闭环；仍需委托方确认产品文案、真实平台登录和非合成业务数据。',
            '部署、升级回滚、生产配置及运维交接尚未完成验证。',
            '微信/企微真实通知供应商、调度与授权回调适配尚待实现；真实登录和送达尚未完成平台验收。',
            '客户端 npm 审计存在 14 low、11 moderate、20 high；Java SBOM/OSV 依赖扫描必须完成并逐项处置。',
        ],
        'evidence': ['reports/latest.json', 'reports/browser.json', 'reports/browser-extended.json', 'reports/browser-execution.json', 'reports/operations.json', 'reports/build.json', 'reports/security.json', 'reports/contract-reconciliation.json', 'reports/provenance.json', 'docs/spec/work-items.json'],
    }
    (ROOT / 'reports/release-gate.json').write_text(json.dumps(gate, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    lines = ['# 功能证据追踪', '',
             '本表显示已执行用例的关联，不能据此宣称全部功能验收完成。实际接口契约与原计划 routes 仍需核对。', '',
             '| 编号 | 功能 | 本地证据状态 | 外部状态 | 已执行用例 |',
             '| --- | --- | --- | --- | --- |']
    for i in items:
        lines.append('| ' + ' | '.join([i['featureId'], i['feature'], i['localVerification'], i['external'], ', '.join(i['executedCaseIds']) or '—']) + ' |')
    (ROOT / 'docs/spec/功能证据追踪.md').write_text('\n'.join(lines) + '\n', encoding='utf-8')
    print(json.dumps(gate, ensure_ascii=True, indent=2))


if __name__ == '__main__':
    main()

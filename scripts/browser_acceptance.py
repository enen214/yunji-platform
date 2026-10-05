"""Run the real browser against an isolated backend and both real development apps."""
import os
import shutil
import subprocess
import time
import json,datetime
from urllib.request import urlopen
from local_runtime import LocalRuntime, ROOT, FLAGS
from workbench import Frontends
from browser_fixtures import create
from evidence import application_fingerprints


def main():
    runtime = LocalRuntime()
    frontends = Frontends(runtime.work)
    evidence={'startedAt':datetime.datetime.now(datetime.timezone.utc).isoformat(),'sourceFingerprints':application_fingerprints()}
    try:
        runtime.start_database()
        runtime.migrate()
        runtime.seed()
        runtime.start_redis()
        runtime.start_api()
        npm = shutil.which('npm.cmd') or shutil.which('npm')
        node = shutil.which('node')
        if not npm or not node:
            raise RuntimeError('Node.js/npm are required')
        frontends.start()
        core = subprocess.run([node, 'browser_suite.cjs'], cwd=ROOT / 'tests', creationflags=FLAGS)
        if core.returncode:return core.returncode
        path=create(runtime)
        env=os.environ.copy();env['YUNJI_BROWSER_FIXTURES']=str(path)
        result=subprocess.run([node,'browser_extended.cjs'],cwd=ROOT/'tests',env=env,creationflags=FLAGS)
        path.unlink(missing_ok=True)
        return result.returncode
    finally:
        frontends.close()
        runtime.close()
        (runtime.work/'browser-fixtures-private.json').unlink(missing_ok=True)
        evidence.update(completedAt=datetime.datetime.now(datetime.timezone.utc).isoformat(),sourceUnchanged=evidence['sourceFingerprints']==application_fingerprints(),logDirectory=str(runtime.work))
        (ROOT/'reports/browser-execution.json').write_text(json.dumps(evidence,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')


if __name__ == '__main__':
    raise SystemExit(main())

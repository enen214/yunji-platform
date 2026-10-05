# 云迹重制工程

当前阶段：核心业务已实现并具备本地执行证据，正在进行完整功能验收与交付收口。**尚未达到最终交付门禁**。查看 `reports/release-gate.json` 和 `docs/当前阶段与验收结果.md`，不要把构建成功或用例关联覆盖率当作全项目完工率。

本工程已建立独立 Git 版本管理；当前 `main` 已跟踪私有 GitHub 仓库 `qianyue303jiaojie/yunji-platform`。版本规则和只迁数据的旧库迁移边界见 `docs/版本与数据迁移策略.md`。

业务位于 `backend/agri-modules/yunji-content`，管理端位于 `apps/admin`，用户端位于 `apps/client`。公司基座来源记录在 `docs/decisions/framework-source.json`。样本目录 `yangben` 用于需求研究，不作为新业务代码或旧表兼容实现的起点。

## 从空库执行本地验收

环境：Python 3、JDK 21、Maven 3.9、MySQL 8、Redis、Node.js/npm。默认工具位置与本机一致；换电脑时设置对应变量：

| 变量 | 内容 |
| --- | --- |
| `YUNJI_TEST_MYSQL_BIN` | 包含 mysql.exe、mysqld.exe、mysqladmin.exe、mysqldump.exe 的目录 |
| `YUNJI_TEST_MAVEN` | mvn.cmd 完整路径 |
| `YUNJI_TEST_JAVA` | java.exe 完整路径 |
| `YUNJI_REDIS_SERVER` | redis-server.exe 完整路径 |

在项目根目录执行：

```powershell
python scripts/acceptance.py
```

运行器创建新的 `.runtime/run-*` 目录，启动独立 MySQL（33308）、Redis（16379）和 API（18088），应用基座结构及 V1–V15 迁移，加载合成夹具，执行接口与数据库不变量检查，最后停止自己的进程。占用端口时直接报错，不接管已有实例。结果写入 `reports/latest.json`；数据库、文件和运行日志保留在该次目录中。

浏览器验收先安装测试依赖和浏览器，再在根目录运行：

```powershell
Set-Location tests
npm ci
npx playwright install chromium
Set-Location ../apps/admin
npm ci
Set-Location ../client
npm ci
Set-Location ../..
python scripts/browser_acceptance.py
python scripts/gate_report.py
```

浏览器脚本启动真实管理端（5174）和 H5（5173），执行登录、草稿创建、审核发布、用户列表及详情，写入 `reports/browser.json` 和 `reports/browser/*.png`。浏览器脚本覆盖核心资讯、用户写操作、资料、评审、提醒和系统管理页面；结果写入 `reports/browser.json`、`reports/browser-extended.json` 与 `reports/browser-execution.json`。

## 本地人工工作台

项目根目录执行：

```powershell
python scripts/workbench.py start
```

另一终端执行：

```powershell
python scripts/workbench.py code alice
python scripts/workbench.py authorize alice --quota 5
python scripts/workbench.py status
# 验证完成后停止自己启动的服务
python scripts/workbench.py stop
```

管理端打开 `http://127.0.0.1:5174/#/login`。仅隔离夹具环境使用 admin/admin123、test1/666666（创作者）、test/666666（审核员）；真实环境不得使用这些夹具账号。H5 打开 `http://127.0.0.1:5173/`。合成客户单次登录码由测试运行器持有的本地密钥签发；自动化和人工工作台均可签发合成客户登录码；`python scripts/workbench.py start` 启动完整本地工作台，`code alice` 获取短时单次码。

每次启动本地运行器都是新数据库，不会沿用上一次人工操作的数据。Ctrl+C 结束后运行器停止自己的服务，旧证据目录保留。

## 构建

```powershell
# backend，已配置 JDK 21 和 Maven
mvn -B -pl agri-admin -am verify
```

```powershell
# apps/admin
npm run typecheck
npm run build
```

```powershell
# apps/client
npm run typecheck
npm run build:h5
npm run build:mp-weixin
```

小程序编译产物位于 `apps/client/dist/build/mp-weixin`。编译通过不能代替微信开发者工具、体验版和真机验收；实际 AppID 和 HTTPS 合法域名尚未完成配置验证。

## 迁移、生产配置与外部平台

迁移历史保存每个文件 SHA256；已应用迁移改写时拒绝继续。升级新增迁移，不修改旧迁移；本地 `framework-schema.sql` 和 fixtures 包含初始账号资料，不能直接作为生产初始化方案。`deploy/` 与 `scripts/database_ops.py` 提供生产初始化、备份恢复和 Windows 等价演练；目标 Linux 仍需在接收机实测。

后端环境变量清单见 `docs/当前阶段与验收结果.md`。默认 profile 为 prod，默认关闭本地网关。生产必须关闭 `yunji.local-enabled`，不得导入测试夹具；身份 HMAC/加密密钥须持久保管，不能像一次性验收实例一样每次随机生成。

微信 code 登录具有真实 HTTP 适配代码，本地只验收合成交换。通知账本、额度预占、重试、UNKNOWN 冻结目前采用 LOCAL_FAKE；真实微信订阅消息、公众号、企微授权/绑定/回调/发送适配与送达验收仍待完成；没有平台资源时生产任务保持拒绝，不把填写凭据当作上线。

## 可重复验收与研发打包

```powershell
python scripts/build_acceptance.py
python scripts/acceptance.py
python scripts/browser_acceptance.py
python scripts/operations_acceptance.py
python scripts/contract_reconciliation.py
python scripts/provenance_audit.py
python scripts/security_inventory.py
python scripts/gate_report.py
python scripts/delivery_bundle.py --destination D:/yunjiwxCongxie/deliveries
```

后端构建与启动验收按上面的顺序执行。每次运行拥有独立 JAR 副本和隔离进程。在线漏洞数据库失败会记录失败，不把不可达当作零漏洞；依赖整改和真实平台/目标 Linux 验收是生产发布门禁。打包产物用于研发接收，完整剩余工作见 `docs/交付与剩余门禁.md`。

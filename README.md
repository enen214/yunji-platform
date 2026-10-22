# 云迹重制工程

> **2026-10-22 接续交接**：本地人工服务已停止，按用户指令将本轮C端、后台、微信登录、V23迁移、演示数据及验收文档接续到昨日分支。接收流程见 [本次GitHub交接说明](docs/GitHub接续交接-20261022.md)，以远端完整提交SHA为准；本次不是生产发布授权。

> 默认本地人工工作台附6篇三类验收资讯、3个专题和3张自有轮播图；正式数据库初始化不导入。见 [演示数据与人工验收](docs/演示数据与本地人工验收-20261022.md)。空态测试可加 `--no-demo-data`。

> **2026-10-22 C 端反馈对齐（当前本地分支 `feature/client-prototype-rebuild-20261021`，本轮接续交接）**：先读 [本轮设计、业务规则与升级步骤](docs/C端反馈对齐设计与交接-20261022.md) 和 [本轮验收记录](docs/C端反馈对齐本地验收记录-20261022.md)。本轮新增 V23 独立活动专题、版本化三类详情及关注/强提醒联动，沿用同日新微信登录。本文下方早期分支、V22 上限和验收数字均为历史；后端/管理端/C 端必须配套升级，真实平台、Linux 和安全发布门禁继续保留。

> **2026-10-22 微信手机号登录更新（随本轮接续交接）**：已接入真实微信身份与可选手机号授权，复用了经用户授权的应用凭据，官方凭据检查通过；原生授权和真机端到端仍待实测。详见 [登录接入、开发工具测试与交接](docs/微信手机号登录接入与验收-20261022.md)。下方 10 月 21 日及更早的推送/验收结论仅适用于对应历史版本。

> 本轮接收更新：用户已完成人工试用并授权推送，工作台已停止。本次接收分支为 [feature/client-prototype-rebuild-20261021](https://github.com/qianyue303jiaojie/yunji-platform/tree/feature/client-prototype-rebuild-20261021)；以下“未自动推送/仅本地”等描述为当时开发阶段记录。接收以该分支远端完整 SHA 为准，旧分支和旧 ZIP 不自动更新；真实平台、Linux 和安全发布门禁继续保留。

> **2026-10-21 C 端原型重制**：本地分支 feature/client-prototype-rebuild-20261021，未自动推送。本轮重做 uni-app 页面与交互，并扩展真实筛选、关注归属、标签批量保存和提醒对象查询。先读 [设计与开发交接](docs/C端原型重制设计与开发交接-20261021.md)、[本轮验收](docs/C端原型重制本地验收记录-20261021.md)。以下旧分支和验收数字为历史记录，当前状态以本轮报告为准。


> **2026-10-16 当前本地候选版**：`feature/wechat-ux-closure-20261016`，基于 `57d6bbb`。本轮补小程序控件边界、原生曝光观察、企微运营入口、用户统计和审计暂停。先读 [本轮交接](docs/微信交互与企微运营收口交接-20261016.md)。此分支尚未推送；下方 10 月 13 日 GitHub 地址是历史接收基线。

> 2026-10-13 接手重制：本轮接收分支 `release/test-handoff-20261013`，新增后台工作区和变更型强提醒。操作与交接见 [本轮说明](docs/强提醒与后台重制开发交接-20261013.md)。真实平台发送和目标环境验收仍有独立门禁。
> 2026-10-12 三端改造：先读 [本轮交接与使用说明](docs/三端改造交接与使用说明-20261012.md)、[当前验收结果](docs/当前阶段与验收结果.md) 和 [逐项核实对照](docs/spec/三端改造逐项验收对照.md)。2026-10-13 按用户指令将本轮源码、文档和报告归档至 `feature/brand-yunji`；该分支现为历史快照，本轮请使用下方新接收分支。旧交付 ZIP 不自动更新。

当前是研发候选版；本轮补齐变更型强提醒的本地业务语义，最终验收状态见本轮报告。**尚未达到生产发布门禁**；真实微信/企微、目标 Linux、安全整改和接收团队确认分别验收。机器状态以 [reports/release-gate.json](reports/release-gate.json) 为准。

本工程从授权的公司 `cis4j` 首次框架基座重制业务；`yangben` 仅用于需求研究和来源核查，不引入旧 demo 的业务代码、旧表兼容层或部署脚本。本期使用全新库，不迁旧数据。

后端业务模块位于 `backend/agri-modules/yunji-content`，管理端位于 `apps/admin`，C 端位于 `apps/client`（uni-app 单一源代码，同时构建 H5 和微信小程序）。公司基座来源记录在 `docs/decisions/framework-source.json`；新业务边界和实际门禁见项目总说明书。

## 交接文档入口

| 读者/目的 | 文档 |
| --- | --- |
| 项目负责人、整体架构与交付范围 | [项目总说明书](docs/云迹重制项目总说明书.md) |
| 研发人员、接口与状态规则 | [开发与维护手册](docs/开发与维护手册.md) |
| 本地安装、启动、构建和验收 | [本地开发与验收使用说明](docs/本地开发与验收使用说明.md) |
| 客户、内容编辑、审核员、运营人员 | [C 端与管理后台操作手册](docs/C端与管理后台操作手册.md) |
| 部署团队、升级、备份与恢复 | [部署团队交接操作书](docs/部署团队交接操作书.md)、[试验部署交接清单](docs/试验部署交接清单.md) |
| Git 版本和将来只迁数据 | [版本与数据迁移策略](docs/版本与数据迁移策略.md) |
| 需求决策、证据与剩余工作 | [纯净需求实现决策](docs/spec/纯净需求实现决策-20261006.md)、[当前阶段与验收结果](docs/当前阶段与验收结果.md)、[交付与剩余门禁](docs/交付与剩余门禁.md) |
| 接收签字 | [接收团队验收记录模板](docs/接收团队验收记录模板.md) |

## 二次开发与强提醒

接手开发先读 [二次开发详细教程](docs/二次开发详细教程与注意事项.md) 和 [强提醒逻辑专项核查](docs/强提醒逻辑核查与后续开发说明-20261012.md)。本轮已重新实现已读抑制、用户级汇总/设置、更替触发及即时成功降级，详见 [当前开发交接](docs/强提醒与后台重制开发交接-20261013.md)。旧专项核查保留为历史决策，真实平台授权与发送仍单独交接。

## 获取本轮接收分支

私有仓库成员在空目录执行：

```powershell
git clone --branch feature/client-prototype-rebuild-20261021 --single-branch https://github.com/qianyue303jiaojie/yunji-platform.git
Set-Location yunji-platform
git rev-parse HEAD
```

已有仓库先保存自己的改动，再执行 `git fetch origin`、`git switch feature/client-prototype-rebuild-20261021`、`git pull --ff-only origin feature/client-prototype-rebuild-20261021`。记录实际提交 SHA；不要从旧分支取本轮功能，不自动合并 main。

先读 [测试与生产接力清单](docs/测试与生产接力清单-20261013.md)。这是研发测试候选版，真实平台、安全与目标环境门禁仍未通过。仓库包含源码、文档和报告，构建产物需按下文重新生成。私有仓库访问由所有者授权。

## 本地启动速查

当前本地运行器仅验证过 Windows。需要 Python 3.10+、JDK 21、Maven 3.9、MySQL 8 服务端与客户端、Redis、Node.js/npm。完整安装与工具路径见 [本地说明](docs/本地开发与验收使用说明.md)。在仓库根目录执行：

```powershell
python -m pip install -r scripts/requirements.txt
Set-Location apps/admin
npm ci
Set-Location ../client
npm ci
Set-Location ../../tests
npm ci
npx playwright install chromium
Set-Location ..
python scripts/build_acceptance.py
python scripts/workbench.py start
```

另一终端在仓库根目录执行：

```powershell
python scripts/workbench.py code alice
python scripts/workbench.py authorize alice --quota 5
python scripts/workbench.py status
# 人工验证完成后
python scripts/workbench.py stop
```

- C 端 H5：`http://127.0.0.1:5173/#/`
- 管理端：`http://127.0.0.1:5174/#/login`
- API：`http://127.0.0.1:18088`

隔离夹具管理员 `admin/admin123`、创作者 `test1/666666`、审核员 `test/666666` 仅用于此本地环境。C 端在开发登录页使用 `local-client` 和短时单次合成码。每次启动创建新库，不延续上次手工数据；不会接管已占用的 33308/16379/18088/5173/5174 端口。生产配置不能使用夹具或本地网关。

## 验收与构建速查

先停止手工工作台，按顺序执行，勿并发抢占固定端口：

```powershell
python scripts/build_acceptance.py
python scripts/client_compat_acceptance.py
python scripts/reminder_acceptance.py
python scripts/acceptance.py
python scripts/browser_acceptance.py
python scripts/operations_acceptance.py
python scripts/contract_reconciliation.py
python scripts/sbom_inventory.py
python scripts/security_inventory.py
python scripts/three_end_review.py
python scripts/feature_review.py
python scripts/docker_static.py
python scripts/gate_report.py
```

研发侧另执行 `python scripts/provenance_audit.py`；它依赖工程外授权样本与基座提交，干净 GitHub 接收机不应为运行它而复制旧 demo。来源证据已在 [reports/provenance.json](reports/provenance.json) 和 [来源核查说明](docs/decisions/源码来源核查.md) 中记录。

历史 10 月 13 日参考证据：原 API 282/282、新提醒 57/57、浏览器 115/115。10 月 16 日最终结果见 [当前阶段](docs/当前阶段与验收结果.md)，不要混用旧数量。报告需核对时间和源码指纹，退出码为 0 不等于安全风险解除。浏览器报告包括 `browser.json`、`browser-extended.json`、`browser-closure.json` 和 `browser-execution.json`。

后端构建从 `backend/` 执行 `mvn -B -pl agri-admin -am verify`；管理端从 `apps/admin/` 执行 `npm run typecheck`、`npm run build -- --base=/admin/`；C 端从 `apps/client/` 执行 `npm run typecheck`、`npm run build:h5`、`npm run build:mp-weixin`。微信小程序编译产物为 `apps/client/dist/build/mp-weixin`，真实 AppID 和 HTTPS API 地址必须在构建前配置。

## 服务器交接

在受控构建机使用 `python scripts/delivery_bundle.py --destination <工程外目录>` 生成研发接收包。Git 仓库不包含运行依赖缓存，拉取源码后需要安装依赖和构建。交付包包含源码、部署模板、迁移、文档、报告和构建产物；生成时须重新核对 manifest 和源码指纹，旧 ZIP 不自动随 Git 更新。

生产配置入口是 [deploy/api.env.example](deploy/api.env.example) 和部署手册第 5 节。数据库迁移到 V22，只增不改；首次 `bootstrap` 替换管理员密码并停用框架初始账号，不在每次升级重跑。身份 HMAC、加密密钥和 token secret 应稳定保管。

无微信资源的服务器只能验后台、公开 H5 和基础运维；生产 H5 当前没有独立客户登录方案，客户写操作和真实通知仍需平台联调。不得使用 `LOCAL_FAKE` 或合成登录代替正式平台能力。

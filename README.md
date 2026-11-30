# 云迹重制工程

当前本地分支：`feature/product-baseline-rebuild-20261027`。这是产品基线重制候选，**本轮按用户2026-10-28授权推送研发分支，本地可推送检查与生产发布批准分别判断**。不迁旧业务数据，不引用yangben demo业务代码。公司cis4j授权基座保留。C端uni-app单源码构建H5/微信小程序，后台独立Web。

| 需要做什么 | 现行入口 |
|---|---|
| 理解本轮架构、功能、限制和交接 | [产品基线开发与交接](docs/产品基线重制开发与交接-20261027.md) |
| 核对所有234条需求 | [逐条台账](docs/spec/产品基线逐条台账-20261027.md)、[机器台账](docs/spec/product-baseline-20261027.json) |
| 查看最新真实验收与候选门禁 | [验收记录](docs/产品基线本地验收记录-20261027.md)、[门禁JSON](reports/product-release-gate.json) |
| 接手改代码 | [本轮二次开发教程](docs/产品基线二次开发教程-20261027.md)、[工程决策](docs/decisions/产品基线工程决策-20261027.md) |
| 空库安装、增量升级与回滚 | [安装说明](database/install/README.md)、[部署交接](docs/部署团队交接操作书.md) |
| 用户/运营逐步操作与接力 | [操作验收手册](docs/产品基线操作与接力验收手册-20261027.md) |
| 批量导入 | [JSON格式与恢复指南](docs/批量导入格式与恢复指南-20261027.md) |
| 审计过程与旧决定 | [本轮开发日志](docs/开发日志-20261027-产品基线重制.md)、[历史README](docs/README历史-20261022.md) |

在仓库根目录配置Python/Java21/Maven3.9/MySQL8/Redis/Node工具链并安装依赖后：

```powershell
python scripts/workbench.py start
# 另一个终端获取两分钟有效、仅可使用一次的本地客户登录码
python scripts/workbench.py code alice
```

本地C端 `http://127.0.0.1:5173`，管理端 `http://127.0.0.1:5174`。工作台默认附合成资讯/专题/轮播；正式initialize和安装快照不含演示数据。工作台Ctrl+C停止。完整工具安装见 [本地开发说明](docs/本地开发与验收使用说明.md)。

复跑：`python scripts/product_candidate_acceptance.py`，再 `python scripts/product_release_gate.py`。前者构建并顺序执行本轮API/浏览器/演示/运维恢复/安装快照/兼容/登录/来源检查；后者拒绝缺失或过期证据。旧版reports/release-gate.json是旧产品审查口径，不能代替本轮 product-release-gate.json。

已知未完成包括真实提醒传输接线、微信云存储端到端及本地副本整改、头像编辑、实际活动独立页、外部告警与目标每日备份定时配置；微信开发工具/真机、Linux amd64 Docker、安全发布和接收团队验收仍独立门禁。逐条台账中“实现入口存在”不是已验收完成。

仓库和分支提交以实际 `git rev-parse HEAD` 与远端SHA核对；本轮2026-10-28已获用户分支推送授权；不合并main。不要用旧分支、历史交付ZIP或旧验收数字替代当前源码。

## 攻略自由排版（FREE_LAYOUT）升级须知

升级到含攻略编辑器的版本（commit `a21938e` 起）**必须按顺序执行迁移**：

```
V28 → V29 → V30
```

- 缺 `V29`：`article_version` 没有 `guide_layout`，文章详情/管理端列表报 `Unknown column 'v.guide_layout'`
- 缺 `V30`：没有 `guide_layout_draft`，编辑器保存草稿报 `Unknown column 'v.guide_layout_draft'`
- 缺 V29/V30 时 `content_type_definition` 里 `GUIDE` 仍是 `renderer=LONG_IMAGE`，管理端不会出现攻略编辑器入口
- `V27` 曾有两个同号文件（`phone_identity` / `provider_dispatch`），后者已顺延为 **`V31__provider_dispatch.sql`**（内容一字未改，只改文件名）。`scripts/database_ops.py` 的 `RENAMED` 映射会把库里登记的旧名自动改写成新名，已升级环境不会重复执行；**不要再改成 `V27b` 之类**——脚本按 `__` 前的数字排序，`int('27b')` 会直接抛错
- 已应用迁移的 SQL 文件**一个字节都不要改**（包括加注释）：`schema_history` 存了 sha256，改动会让 `migrate` 直接报「已应用迁移被修改」并中止

其他口径：

- 校验规则条数以接口为准：`GET /api/v1/admin/articles/guide-layout/rules`（当前 49 条：阻断 34 / 警告 15），不要按方案里的「31 条」验收。溯源：`a21938e` 是 45 条（34 + 11）→ 加 `IMAGE_URL_EMPTY_PATH` 到 46 → 加能力预检与固定高度三条到 49；问题清单里写的「44 条 / 33 阻断」与这些版本都对不上，属估算，别拿它当基线
- 字号按 **375px 画布**填写；编辑器与读者端同用 `px`，所见即所得，不要做 rpx 换算
- 攻略写操作分两步：`PUT /{id}/guide-layout` 存草稿（线上不变），`POST /{id}/guide-layout/publish` 才上线（服务端会按标点切句固化）
- StylePlan 的样式有**两种形状，二选一**，读取方必须都支持：`styles{sid:{...}}`（`planVersion=1`，逐句展开）与 `styleTable[]` + `styleIndex{sid:下标}`（`planVersion=2`，按签名去重）。两端 `styleForSid` 都有 fallback，两种都能渲染
- 去重形状默认**没开**，用开关切：`-Dyunji.guide.planMirror=false`。
  · 默认（兼容形状，`planVersion=1`）：与改造前逐字节等价，3000 句 281KB，只认 `styles` 的旧版小程序照常渲染；
  · 打开后（去重形状，`planVersion=2`）：3000 句 281KB → 88KB（实测 -69%），但旧版小程序读不到样式（回落默认字号）。
- ⚠️ 打开这个开关的前提是：**线上小程序已经能读 `styleTable/styleIndex`**。顺序必须是先发小程序端、再改后端；
  反过来会出现"发布一篇新攻略、用户手机上那篇变成默认字号"，而且没有任何报错。
- 形状不自作聪明：`planVersion` 跟着真实形状写，不写死。`scripts/guide-validator-probe/PlanShapeProbe.java`
  会同时验两种形状，并断言"两种形状逐句样式完全一致"
- 方案里写的是「31 条校验」，实现按「能拦住的全拦住」做到 49 条。多出来的是这几类，不是新增需求：① 结构自洽（`SCHEMA_*`、`ELEMENTS_*`、`PARENT_*`、`STYLES_INVALID`、`READING_ORDER_*` 5 条）；② 尺寸/坐标（`RECT_*` 4 条、`BODY_ROTATED`、`DECOR_ROTATED`）；③ 正文完整性（`BODY_TEXT_EMPTY`、`BODY_MISSING`、`ELEMENT_NO_TEXT`、`SENTENCE_TEXT_*`、`SENTENCE_NOT_SPLIT`、`SENTENCE_ORDER_INVALID`）；④ 图片（`IMAGE_URL_MISSING`、`IMAGE_URL_NOT_HTTPS`、`IMAGE_URL_EMPTY_PATH`）；⑤ 样式取值（`STYLE_FONT_SIZE`、`STYLE_LINE_HEIGHT`、`STYLE_COLOR`、`STYLE_REF_MISSING`、`STYLE_INVALID`）；⑥ 能力预检（`CAP_STYLE_UNSUPPORTED` 样式键没实现、`CAP_FONT_FAMILY` 自定义字体、`RECT_FIXED_HEIGHT` 固定高度当前不生效）。全量明细见下方折叠表

<details>
<summary>校验规则 49 条全量明细（阻断 34 / 警告 15）</summary>

| 规则码 | 级别 | 含义 |
|---|---|---|
| `LAYOUT_EMPTY` | 阻断 | 排版文档为空 |
| `LAYOUT_NOT_JSON` | 阻断 | 排版文档不是合法 JSON |
| `LAYOUT_NOT_OBJECT` | 阻断 | 根节点不是对象 |
| `SCHEMA_MISSING` | 阻断 | 缺少 schema |
| `SCHEMA_UNSUPPORTED` | 阻断 | schema 版本不支持 |
| `ELEMENTS_EMPTY` | 阻断 | 元素列表为空 |
| `ELEMENTS_TOO_MANY` | 阻断 | 元素数量超上限（300） |
| `ELEMENT_ID_MISSING` | 阻断 | 元素缺少 id |
| `ELEMENT_ID_DUPLICATE` | 阻断 | 元素 id 重复 |
| `ELEMENT_TYPE_INVALID` | 阻断 | 元素类型不支持 |
| `ELEMENT_ROLE_INVALID` | 阻断 | 元素角色不支持 |
| `RECT_MISSING` | 阻断 | 元素缺少坐标 |
| `RECT_OUT_OF_RANGE` | 阻断 | 坐标/宽度不在 0~1 |
| `RECT_WIDTH_ZERO` | 阻断 | 元素宽度为 0 |
| `RECT_OVERFLOW` | 阻断 | 元素右边超出画布 |
| `BODY_ROTATED` | 阻断 | 正文元素被旋转 |
| `IMAGE_URL_MISSING` | 阻断 | 图片元素缺少地址 |
| `IMAGE_URL_NOT_HTTPS` | 阻断 | 图片不是 https:// |
| `SENTENCES_EMPTY` | 阻断 | 句子列表为空 |
| `SENTENCES_TOO_MANY` | 阻断 | 句子数量超上限（3000） |
| `SENTENCE_ID_MISSING` | 阻断 | 句子缺少 id |
| `SENTENCE_ID_DUPLICATE` | 阻断 | 句子 id 重复 |
| `SENTENCE_ELEMENT_MISSING` | 阻断 | 句子指向不存在的元素 |
| `SENTENCE_TEXT_EMPTY` | 阻断 | 句子内容为空 |
| `SENTENCE_TEXT_TOO_LONG` | 阻断 | 单句长度超上限（2000 字） |
| `BODY_TEXT_EMPTY` | 阻断 | 没有任何正文句子 |
| `BODY_MISSING` | 阻断 | 没有任何 role=body 元素 |
| `READING_ORDER_MISSING` | 阻断 | 缺少 readingOrder |
| `READING_ORDER_UNKNOWN` | 阻断 | readingOrder 引用不存在的句子 |
| `READING_ORDER_DUPLICATE` | 阻断 | readingOrder 重复引用 |
| `READING_ORDER_INCOMPLETE` | 阻断 | readingOrder 漏句 |
| `PARENT_MISSING` | 阻断 | 父元素不存在 |
| `PARENT_CYCLE` | 阻断 | 父子关系成环 |
| `STYLES_INVALID` | 阻断 | styles 不是对象 |
| `ELEMENT_NO_TEXT` | 警告 | 正文元素没有句子 |
| `DECOR_ROTATED` | 警告 | 装饰元素有旋转 |
| `CONTAINER_HIDDEN` | 警告 | 容器被隐藏，子元素不会显示 |
| `ZORDER_DUPLICATE` | 警告 | zOrder 重复 |
| `STYLE_INVALID` | 警告 | 样式值不是对象 |
| `STYLE_FONT_SIZE` | 警告 | 字号超出 10~72 |
| `STYLE_LINE_HEIGHT` | 警告 | 行高超出 1~3 |
| `STYLE_COLOR` | 警告 | 颜色格式不合法 |
| `STYLE_REF_MISSING` | 警告 | 引用了不存在的样式 |
| `SENTENCE_NOT_SPLIT` | 警告 | 单句含多个句末标点（发布时自动切分） |
| `SENTENCE_ORDER_INVALID` | 警告 | 句子 order 重复或为负 |
| `IMAGE_URL_EMPTY_PATH` | 警告 | 图片地址只有 https:// 没有路径 |
| `CAP_STYLE_UNSUPPORTED` | 警告 | 样式键没有实现，写了也不会生效 |
| `CAP_FONT_FAMILY` | 警告 | 自定义字体不支持（小程序字体族会漂移） |
| `RECT_FIXED_HEIGHT` | 警告 | 设了高度（hStrategy 或 rect.h）但当前版本不生效，按内容撑开 |

</details>

## 提醒跟踪的重复提交口径

「添加提醒」页不再预拉规则去过滤已加过的目标（列表打开更快）。重复提交不会产生重复行，兜底在**后端**，不在前端：

- 真正写入的是 `reminder_tracking`（不是 `notification_rule`）。`ReminderTrackingService.save()` 先 `SELECT ... WHERE user_id=? AND target_type=? AND target_id=? FOR UPDATE`，再 `require(id != null || existing.isEmpty(), 409, "此对象已有跟踪，请编辑现有规则")`——同一目标重复提交得到 **409 + 明确文案**，不静默去重。
- `notification_rule` 只在文章被替换时由 `ArticleCommands` 改指向，靠 `uk_rule_user_hash(user_id, rule_hash)` 保证规则不重复；它和 C 端「添加提醒」不是同一条链路，不要混着讲。

所以前端少拉 10 页规则是安全的：用户最多少看到"已加过"的标记，点下去会被 409 挡住并提示去编辑现有规则。

# 开发提示词：bixi 微信模块（公众号/服务号 + 小程序）

> 这份文件是**交给另一个开发 Agent 的执行说明**，自包含。读完即可开工，不需要再问背景。
> 它不包含任何实现代码；所有"怎么做"由执行者决定，所有"必须遵守什么"在下面写死。

---

## 简单性约束（硬）

> 本节优先级**高于本文档其他所有内容**。与后面任何"建议""可预留""进阶"冲突时，以本节为准，并在改动包里写下冲突点与你的取舍。

1. **最小可用实现**：每个功能只做到需求文档 §5 对应验收标准能过。不做"顺手"的能力，不加"既然写了就一起做"的东西。
2. **禁止不必要的抽象**：不引入设计模式（工厂、策略、责任链、模板方法等），除非仓库里已有同类写法且你只是沿用；不建事件总线、不建消息中间件抽象、不建通用分发 SPI；不自建缓存层（有 Redis 就用现有 Redis 能力，没有就先不缓存）；不做微服务拆分，本期就是一个服务。
3. **新增必须先证伪**：每新增一个依赖、一张表、一个接口、一个配置项，先在改动包里写一句"**现有能力为什么不够**"（引用具体类/表/注解）。写不出来就不加。
4. **不为"以后可能扩展"预留接口**：不建 SPI、不建扩展点、不建空实现、不建占位枚举值（例如给 `account_type` 预留 `OA`）、不写只为未来服务的 `if` 分支。需求文档 §3.2 的推迟项一律**零代码**。
5. **优先复用**：能用 `bixi-common-*`（core / security / mybatis / log / oss / mq / xss）就不新写；能用现有注解（`@HasPermission`、`@SysLog`、`@Inner`）、现有投递台账（`sys_notice_delivery_ledger` 及其 transition 表）、现有 `sys_file` + OSS、现有 Quartz、现有参数表 `sys_public_param`、现有字典，就不另起一套。**能复用却新建，视为缺陷。**
6. **数量护栏**：单次改动超出「1 张表 + 3 个接口 + 5 个代码文件」时，先停下，用三行说明为什么必要，得到确认再继续。整期新增总量超出需求文档 §5 的 MVP 清单时同理。
7. **模块拆分同理**：`bixi-wechat-api` 只在**确有跨模块消费者**时才建。若本期只有本模块与前端使用，只建 `bixi-wechat-biz`，并在改动包说明理由。不得为"以后可能有消费者"预建 api 模块。
8. **自检**：交付前对每个新增项问一句"删掉它，验收标准还能过吗？"——能过就删。

---

## 0. 你的任务

在 bixi 仓库中新建一个**可独立启停的微信模块**，支持公众号/服务号与小程序两条线，覆盖：账号接入、回调入站、身份绑定、下行消息、菜单与二维码运营工具、权限/菜单/审计/租户/双模部署。

**你只做需求文档已确认的范围。** 需求全文见 `/workspace/wechat-module-requirements.md`（与本文档同批产出）。两者冲突时以需求文档的验收标准为准，以本文档的工程约束为准。

**本期禁止：** 写微信支付、企业微信、第三方平台、小程序前端工程、图文群发、多客服。理由与触发条件见需求文档 §3.2，不要自行扩大。

---

## 1. 开工前必读（按顺序）

| 顺序 | 文件 | 你要从中得到什么 |
| --- | --- | --- |
| 1 | `/workspace/wechat-module-requirements.md` | 功能清单、验收标准、数据模型建议、待确认问题 |
| 2 | `AGENTS.md` | 模块地图、依赖规则、定义完成（DoD）、命令清单 |
| 3 | `docs/1_ARCHITECTURE.md` | 双模边界、依赖方向、架构门禁四条规则 |
| 4 | `docs/control/CHANGE-POLICY.md` | 分支命名、commit trailer、四段改动包、**必须停下先问的 8 种情形** |
| 5 | `docs/control/FEATURE-INVENTORY.md` | 功能状态口径（缺失/半成品/待验收/可用）、§3 能力就绪登记格式 |
| 6 | `docs/notification/PROVIDER_CONTRACT.md` | 通知渠道 Provider 唯一性规则、投递台账状态机、密钥脱敏约定 |
| 7 | `docs/evidence/README.md` | 证据文档四段格式 |
| 8 | `sql/migrations/V1__schema.sql`、`V2__seed.sql`、`V3__constraints.sql`、`V4__indexes.sql`、`V5__seata_undo_log.sql` | 现有表结构、菜单权限种子格式、约束/索引分层写法 |

如果仓库里存在 `.codegraph/`，先跑 `codegraph explore "<你要改的概念>"` 再全文搜索。

---

## 2. 目标（可判定）

| 编号 | 目标 | 判定方式 |
| --- | --- | --- |
| G1 | 多租户接入多个公众号/小程序账号，密钥安全 | 后台 CRUD 可用，AppSecret 永不回显 |
| G2 | 回调入站可验证、可追溯、幂等 | 重复推送只一条记录；验签失败零写入 |
| G3 | 微信身份与 bixi 用户唯一绑定 | 绑定表唯一约束 + 重放用例通过 |
| G4 | 下行消息有台账、有状态、有重试 | 状态机与重试用例通过 |
| G5 | cloud/single 双模一致，模块可关闭 | 双模同一套验收通过；关闭时端点 404 |

**完成的最低标准**：`make guardrails`、`make architecture-check`、`make backend-cloud-ci`、`make backend-single-ci`、`make frontend-ci` 通过，`make verify-cloud` 与 `make verify-single` 通过，证据文档写入 `docs/evidence/<YYYYMMDD>-wechat/README.md` 且四段齐全。

---

## 3. 范围

### 3.1 要做

1. 模块骨架 `bixi-module/bixi-wechat-api` + `bixi-module/bixi-wechat-biz`，cloud 独立应用 + single 可选装配。
2. 账号接入与密钥管理（含 token 集中缓存）。
3. 统一回调入口（验签、AES 解密、去重、落库、异步处理）。
4. 入站事件查询页。
5. 网页授权绑定 + 小程序 `code2session` 登录。
6. 下行消息：公众号模板/订阅通知、小程序订阅消息，含台账与重试。
7. 自定义菜单管理与发布、带参二维码。
8. 权限、菜单、审计、租户、配置、双模部署、验收脚本与证据。

### 3.2 不要做（出现即视为超范围）

- 微信支付、退款、对账；企业微信；第三方平台代运营。
- 小程序前端工程（uni-app/Taro/原生）、微信内 H5、JS-SDK 签名。
- 图文群发、素材群发、多客服工作台、粉丝自动建号。
- 不改 `bixi-auth` 的令牌签发模型（微信登录只做"绑定 + 换取既有会话"，若你认为必须改，先停下问）。
- 不修复 bixi 第一阶段的既有缺陷（租户/幂等/私密文件），只要求不扩大缺陷面。
- 不重构既有模块、不"顺手优化"、不新增与微信无关的抽象。

---

## 4. 模块边界与依赖（硬约束）

### 4.1 目录与职责

| 模块 | 内容 | 禁止 |
| --- | --- | --- |
| `bixi-module/bixi-wechat-api` | 跨模块契约、DTO、常量、Feign 适配声明（**仅当确有其他模块消费微信能力时建立**，见「简单性约束」第 7 条） | 不得出现 `@Service`/`@Mapper`/`ServiceImpl`/Controller（`api-implementation` 门禁会失败） |
| `bixi-module/bixi-wechat-biz` | 唯一的 Controller / Service / Mapper / 实体 / 应用入口 | 不得被 `bixi-common/*` 依赖 |
| `bixi-gateway` | 新增 `/wechat/**` 路由 + 回调放行 + 限流 | 不得写业务分层代码（`entry-business-code` 门禁） |
| `bixi-single` | 增加 `bixi-wechat-biz` 依赖 + 开关 | 不得复制任何业务实现 |

### 4.2 依赖方向

```
bixi-single / bixi-wechat 应用入口
        ↓
bixi-wechat-biz
        ↓
bixi-wechat-api  +  bixi-common-*
```

### 4.3 三条必须自己遵守、否则髹不过门禁的规则

1. **禁止 `biz-to-biz`**：`bixi-wechat-biz` 不得依赖 `bixi-upms-biz`。需要用户、租户、组织数据时，只能依赖 `bixi-upms-api` 中 `com.lotus.bixi.*.api.service` 下的传输无关契约。
2. **禁止 localhost Feign 回环**，禁止在入口模块复制业务代码。
3. 消费者只依赖 `*-api/service` 契约；cloud 选 Feign 适配器，single 选 `@Primary` 本地适配器，同一接口两套实现。

> 如果你发现现有 `bixi-upms-api` 没有可用契约（例如"按 openid 查/绑用户"），**停下来先问用户**，不要为了跑通而 import `bixi-upms-biz`。这是需求文档 §14-Q5。

---

## 5. 必须遵守的仓库规范

### 5.1 Flyway 与 SQL

- 唯一手写目录是 `sql/migrations/`。**已执行文件一律不改**：`V1`（结构）、`V2`（种子）、`V3`（约束）、`V4`（索引）、`V5`（seata undo_log）已占用，新改动从 **`V6`** 开始前滚。
- 建议拆分（与基线同样的分层）：
  - `V6__wechat_schema.sql`：建表
  - `V7__wechat_constraints.sql`：唯一键 / 外键 / 检查约束
  - `V8__wechat_indexes.sql`：查询索引
  - `V9__wechat_seed.sql`：菜单、按钮权限、字典种子
- 迁移执行者：cloud 下**只有 `bixi-upms` 执行 Flyway**，新建的微信服务**不得**执行迁移；single 由 `bixi-single` 执行。
- **必须同步的门禁脚本与文档**（否则 `make guardrails` 会红）：
  - `scripts/check-permission-consistency.mjs`、`scripts/check-menu-pages.mjs`、`scripts/generate-feature-inventory.mjs` 目前**硬编码**只读 `sql/migrations/V2__seed.sql`。新增 `V9` 种子后，这三个脚本必须扩展为读取新种子文件，否则新增权限一律被判"缺失"、新增菜单不会进台账。
  - `scripts/check-schema-docs.mjs` 硬编码读取 `V1–V5` 并断言 `sql/README.md`、`sql/DATABASE.md` 里的表数 / 索引约束数 / 权限数。新增表后必须把它纳入该脚本的文件列表，并同步更新两份文档中的数字（当前断言为"总表数 100（68 个项目表 + 32 个 Flowable 引擎表）"）。
- 以上三处改动必须与迁移**同一批提交**，不能留到后面补。
- 如果你认为"扩展门禁脚本"超出授权范围，按 §11 停下来问，不要用"把菜单塞回 V2"绕过去。

### 5.2 权限

- 命名 `<domain>_<resource>_view|add|edit|del`，蛇形小写。
- 后端每个接口用 `@HasPermission("<串>")`；前端按钮用 `v-auth="'<串>'"`。
- 每个权限串必须在种子文件里有对应的 `sys_menu` 行（`type='2'` 按钮），否则 `check-permission-consistency.mjs` 失败。
- 本次至少要落这些串：`wechat_account_view/add/edit/del`、`wechat_message_view`、`wechat_message_retry`、`wechat_menu_view/edit`、`wechat_qrcode_view/add`、`wechat_binding_view/del`。
- **读接口也要权限**，不能只保护写接口。

### 5.3 菜单与页面

- 顶层目录建议 `/wechat`，菜单 ID 使用空闲的 **8000 段**（已核对：`V2__seed.sql` 中 8xxx 全部未占用）。
- 每个叶子菜单的 `path` 必须对应真实页面文件，`check-menu-pages.mjs` 会校验：
  - `/wechat/account/index` → `bixi-ui/src/views/wechat/account/index.vue`
  - `/wechat/message/index` → `bixi-ui/src/views/wechat/message/index.vue`
  - `/wechat/outbound/index` → `bixi-ui/src/views/wechat/outbound/index.vue`
  - `/wechat/menu/index` → `bixi-ui/src/views/wechat/menu/index.vue`
  - `/wechat/qrcode/index` → `bixi-ui/src/views/wechat/qrcode/index.vue`
  - `/wechat/binding/index` → `bixi-ui/src/views/wechat/binding/index.vue`
- **没有页面就不要建菜单**。纯后台能力（token 缓存、台账重试、指标）不建菜单，也不进 FEATURE-INVENTORY §2，只能按该文档 §3「能力就绪模块」登记。
- 前端页面必须要有：加载态、空态、错误态、表单校验、按钮权限、窄屏可用。参照 `bixi-ui/src/views/demo/task` 与 `bixi-ui/src/views/admin/file`。

### 5.4 审计

- 每个写操作加 `@SysLog("...")`，包括：账号增改删/启停/连通性检查、菜单保存与发布、二维码生成、下发、人工重试与确认、解绑。
- 回调和异步链路没有自然人主体：必须显式使用**系统主体 + 来源标记**，不允许读取请求线程的残留身份。
- 审计内容不得包含 AppSecret、签名、Authorization、完整报文。

### 5.5 租户

- 所有微信表带 `tenant_id`，行隔离由 `BixiTenantLineInnerInterceptor` 负责，不要手工拼租户条件。
- 租户**只能**来自登录会话，或回调入口的 `app_id` 反查；绝不接受请求参数/请求头里的 `tenant_id`。
- 允许"忽略租户"的查询**只有一条**：`app_id → 租户/账号` 的反查，且必须：
  1. 只查账号表，只返回租户 ID + 账号 ID + 密钥引用；
  2. 只在回调装配层可达，业务 Service 不可直接调用；
  3. 在任何业务写入之前完成；
  4. 有负向测试（伪造 app_id 读不到任何租户；停用账号被拒）。
- 跨租户访问一律按"未找到"处理，不返回"无权限"。

### 5.6 密钥

- 所有密钥默认空，必须由环境变量 / Nacos / Secret 注入；纯空白值拒绝启动或拒绝使用。
- AppSecret、EncodingAESKey 若落库必须加密（Jasypt 已在 `pom.xml` 声明），字段名以 `_cipher` 结尾，查询接口只返回掩码。
- 密钥排除在 `toString` 之外；不进日志、错误响应、台账、异常消息。
- 新增配置项必须四处齐备，否则 `make runtime-config-check` 失败：`compose.yaml`、`deploy/nacos/*-dev.yml`、`deploy/native/nacos/*-prod.yml`、`bixi-single/src/main/resources/application-{dev,prod}.yml`。

### 5.7 双模装配

- cloud：`bixi-wechat-biz` 内含独立应用入口（参照 `BixiAiApplication` / `WorkflowApplication` 的现有做法），网关加路由，Nacos 加配置。
- single：`bixi-single/pom.xml` 增加 `bixi-wechat-biz` 依赖，用 `@ConditionalOnProperty` + `BIXI_WECHAT_ENABLED` 控制装配，参照现有 `AI_ENABLED`、`workflow.enabled` 的模式。
- 注意 `bixi-single` 对 `com.lotus.bixi` 是宽扫描，**关闭开关时所有微信 Bean 都必须不装配**，端点必须是 404，不能只是"返回错误"。
- 两种形态共用同一套 Controller / Service / Mapper / 前端页面；出现 `if (cloud)` / `if (single)` 分支即视为设计错误。

---

## 6. 数据表与迁移（建议，需架构审计确认命名）

> **7 张表是上限，不是目标。** 按「简单性约束」第 3、5 条，先尝试复用：下发台账优先用 `sys_notice_delivery_ledger`（含其 transition 表），二维码图片用 `sys_file` + OSS。若需求文档 §14-Q8 的结论是复用通知台账，则下表 `wx_outbound_message` 与 `wx_outbound_transition` **不建**。每张最终要建的表，在改动包里各写一句"现有表为什么不够"。

| 表 | 用途 | 必须有的约束 |
| --- | --- | --- |
| `wx_account` | 账号（仅 `MP` / `MINI`，不预留其他值） | `uk (tenant_id, app_id)` |
| `wx_user_binding` | openid/unionid ↔ `user_id` | `uk (tenant_id, account_id, open_id)`；索引 `(tenant_id, user_id)`、`(tenant_id, union_id)` |
| `wx_inbound_event` | 入站消息/事件 | `uk (tenant_id, account_id, dedup_key)`；索引 `(tenant_id, event_type, received_at)`、`(tenant_id, process_state)` |
| `wx_outbound_message` | 下行消息与状态（复用通知台账时不建） | `uk (event_id)`；索引 `(tenant_id, state)`、`(tenant_id, sent_at)` |
| `wx_outbound_transition` | 状态流转留痕（复用通知台账时不建） | 索引 `(event_id, created_at)` |
| `wx_menu` | 菜单版本与发布状态 | 账号内"仅一条生效"的约束需评审后定 |
| `wx_qrcode` | 带参二维码 | `uk (tenant_id, account_id, scene, qr_type)` |

**硬要求：**

1. `dedup_key` / `event_id` 必须由业务语义决定（租户 + 账号 + 消息标识），不能用时间戳或随机数。
2. 台账类表不存正文、地址、密钥、签名；正文只存摘要（`payload_digest`），入站原报文另表且设长度上限。
3. 不要把新字段继续加到 `sys_user`；`wx_openid`/`mini_openid` 的处置按需求文档 §14-Q7 的结论执行。
4. 表名、字段名、`account_type` 枚举值在动手前请架构审计师确认一次，避免建表后再改。
5. 迁移只加不改：`V1`–`V5` 已执行，一律不动；新增从 `V6` 起，且不为了"对齐四段分层"而硬拆成四个文件——如果一次建表放一个 `V6` 更简单，就放一个 `V6`（拆分的唯一理由是评审要求，不是强迫症）。

---

## 7. 接口清单（路径 / 方法 / 权限 / 审计）

### 7.1 后台接口（需登录 + 权限，前缀 `/wechat`）

| 方法 | 路径 | 权限 | 审计 | 说明 |
| --- | --- | --- | --- | --- |
| GET | `/wechat/account/page` | `wechat_account_view` | — | 账号分页（AppSecret 掩码） |
| GET | `/wechat/account/{id}` | `wechat_account_view` | — | 账号详情（掩码） |
| POST | `/wechat/account` | `wechat_account_add` | 是 | 新增账号 |
| PUT | `/wechat/account` | `wechat_account_edit` | 是 | 编辑账号 |
| PUT | `/wechat/account/status` | `wechat_account_edit` | 是 | 启停 |
| DELETE | `/wechat/account/{id}` | `wechat_account_del` | 是 | 删除 |
| POST | `/wechat/account/{id}/check` | `wechat_account_edit` | 是 | 连通性检查 |
| GET | `/wechat/message/page` | `wechat_message_view` | — | 入站事件分页 |
| GET | `/wechat/message/{id}` | `wechat_message_view` | — | 入站详情（脱敏） |
| GET | `/wechat/outbound/page` | `wechat_message_view` | — | 下发台账分页 |
| GET | `/wechat/outbound/{eventId}` | `wechat_message_view` | — | 单条下发详情 |
| POST | `/wechat/outbound/{eventId}/retry` | `wechat_message_retry` | 是 | 人工重试（必须带原因） |
| POST | `/wechat/outbound/{eventId}/confirm` | `wechat_message_retry` | 是 | UNKNOWN 人工确认（必须带原因） |
| GET | `/wechat/menu` | `wechat_menu_view` | — | 本地菜单配置 |
| GET | `/wechat/menu/remote` | `wechat_menu_view` | — | 拉取线上菜单（差异对比用） |
| PUT | `/wechat/menu` | `wechat_menu_edit` | 是 | 保存菜单结构 |
| POST | `/wechat/menu/publish` | `wechat_menu_edit` | 是 | 发布到微信 |
| GET | `/wechat/qrcode/page` | `wechat_qrcode_view` | — | 二维码列表 |
| POST | `/wechat/qrcode` | `wechat_qrcode_add` | 是 | 生成（同参数幂等） |
| GET | `/wechat/binding/page` | `wechat_binding_view` | — | 绑定关系列表 |
| DELETE | `/wechat/binding/{id}` | `wechat_binding_del` | 是 | 解绑 |

### 7.2 匿名 / 公开接口（无 bixi token，必须限流 + 验签）

| 方法 | 路径 | 保护方式 | 说明 |
| --- | --- | --- | --- |
| GET | `/wechat/callback/{accountKey}` | 微信签名校验 | 服务器配置校验，原样返回 `echostr` |
| POST | `/wechat/callback/{accountKey}` | 签名/`msg_signature` + 时间窗 + 去重 + 限流 | 入站消息与事件 |
| GET | `/wechat/oauth/authorize-url` | `state` 生成 + 频率限制 | 返回网页授权地址 |
| GET | `/wechat/oauth/callback` | `state` 校验 + `code` 一次性 | 网页授权回调，完成绑定 |
| POST | `/wechat/mini/login` | `code` 一次性 + 频率限制 | 小程序 `code2session` 换取会话 |

### 7.3 跨模块契约（`bixi-wechat-api`）

至少提供"向指定用户发送微信消息"的服务契约：参数含租户、账号、模板标识、收件用户、业务数据、`eventId`；返回台账状态与 `eventId`。消费者只依赖该接口，cloud 走 Feign 适配、single 走本地实现。**不要**让其他模块直接调 `wx_outbound_message` 表。

---

## 8. 前后端任务拆分（按此顺序，不可颠倒）

| 批次 | 任务 | 承接角色 | 依赖 |
| --- | --- | --- | --- |
| B0 | 确认需求文档 §14 的 Q1–Q6、Q11；确认是否新增 `bixi-upms-api` 契约 | 用户 + 架构审计师 | — |
| B1 | 模块骨架：`bixi-wechat-api`/`bixi-wechat-biz`、cloud 应用入口、single 依赖与开关、网关路由、Nacos 与 Compose 配置 | 后端 | B0 |
| B2 | SQL：`V6`–`V9` + 扩展三个门禁脚本 + 更新 `sql/README.md`、`sql/DATABASE.md` 数字 | 后端 | B1 |
| B3 | 账号接入与密钥管理 + token 集中缓存（WX-01/WX-02） | 后端 + 前端 | B2 |
| B4 | 回调入口：验签、解密、去重、落库（WX-04/WX-05） | 后端 | B3 |
| B5 | 入站查询页与权限（WX-06） | 后端 + 前端 | B4 |
| B6 | 网页授权绑定 + 小程序登录（WX-09/WX-10） | 后端 + 前端（绑定页） | B4 |
| B7 | 下发入口 + 台账 + 重试（WX-13/WX-14/WX-16） | 后端 | B4 |
| B8 | 菜单管理与发布、带参二维码（WX-17/WX-18） | 后端 + 前端 | B3 |
| B9 | 双模黑盒验收 + 证据文档 + 台账推进（WX-25） | 测试验收 | B5–B8 |

前端页面（B3/B5/B6/B8 中）：账号页、入站消息页、下发记录页、菜单管理页、二维码页、绑定关系页。每页都要有 `v-auth` 按钮权限、接口错误提示、分页、空态。

---

## 9. 双模部署与配置项

| 关注点 | 做法 |
| --- | --- |
| cloud 应用 | 新增 `bixi-wechat` 服务入口；网关新增 `/wechat/**` 路由（注意现有 `BixiRequestGlobalFilter` 对**所有**请求做 `StripPrefix=1` 重写，路由前缀要与 `/auth`、`/admin`、`/gen`、`/job`、`/ai` 的写法一致） |
| 回调路由 | 单独一条不校验 token 的路由 + 独立限流；确认经过 `StripPrefix` 后能打到服务的真实路径 |
| single | `bixi-single/pom.xml` 加依赖；`BIXI_WECHAT_ENABLED=false` 时零装配 |
| 配置四处 | `compose.yaml`、`deploy/nacos/bixi-wechat-biz-dev.yml`（新建）、`deploy/native/nacos/bixi-wechat-biz-prod.yml`（新建）、`bixi-single/src/main/resources/application-{dev,prod}.yml` |
| 迁移执行者 | cloud 只有 `bixi-upms` 跑 Flyway；微信服务关闭 Flyway |

建议配置键（命名请与架构确认）：`wechat.enabled`、`wechat.callback.path-prefix`、`wechat.token.refresh-ahead-seconds`、`wechat.outbound.max-attempts`、`wechat.inbound.max-body-bytes`、`wechat.rate-limit.qps`。

---

## 10. 验收命令与证据要求

### 10.1 每批至少跑

```bash
git diff --check
make architecture-check
make guardrails
```

### 10.2 涉及编译/行为时必须跑

```bash
make backend-cloud-ci
make backend-single-ci
make frontend-ci
```

### 10.3 收尾必须跑（双模运行验收）

```bash
make start-cloud-acceptance && make verify-cloud
make start-single-acceptance && make verify-single
```

> 注意：`acceptance` 影子域（`/dictAggregate`、`/publicParam`）是 dev-only，业务代码不得引用；微信模块也不得与之发生路径冲突。

### 10.4 焦点测试

按模块跑 Maven 单测，cloud/single 两个 Profile 都要跑（参照 `docs/notification/PROVIDER_CONTRACT.md` 的写法）。必须覆盖的正负用例：

1. 验签失败、时间戳超窗、`msg_signature` 错误 → 拒绝且零写入。
2. 同一 `dedup_key` 并发推送 → 只一条记录。
3. 跨租户：用 A 租户 token 查 B 租户账号/事件 → 未找到。
4. 伪造 `app_id` 回调 → 不读出任何租户；停用账号回调 → 拒绝。
5. 密钥：查询响应、日志、异常、`toString` 均不含明文。
6. 下发：`SENT` 拒绝重试、超过 3 次拒绝、空原因拒绝、`FAILED` 可重试。
7. 关闭开关时端点 404、Bean 不装配。
8. 小程序 `code` 重放、网页授权 `state` 伪造 → 失败且不留数据。

### 10.5 证据文档

写入 `docs/evidence/<YYYYMMDD>-wechat/README.md`，严格四段（见 `docs/evidence/README.md`）：

1. **基线**：分支、commit、`git status --short`、环境（cloud/single、是否一次性库）。
2. **命令与结果**：命令 / 退出码 / 结果三列，不接受"已通过"。
3. **通过项与未执行项**：未执行项必须写原因（如"无公网回调地址，验签仅单元级验证"）。
4. **已知限制**：外部依赖、未覆盖矩阵、环境缺口。

**没有公网回调就不得声称"验签已通过"**；只能写"单元级验证通过，HTTP 端到端未执行，原因：无公网域名"。这一条是硬要求。

---

## 11. 什么时候必须停下来问（不要自己拍板）

命中任意一条，先输出方案对比（影响面 / 风险 / 回滚方式），等用户确认：

1. 需要修改 `sql/migrations/V1`–`V5` 任何已执行文件。
2. 需要给 `make architecture-check` 新增 allowlist 例外，或需要 `bixi-wechat-biz` 依赖 `bixi-upms-biz`。
3. 需要新增/修改 `bixi-upms-api` 契约（B0 未确认时）。
4. 需要改 `bixi-auth` 的认证/令牌模型（微信登录路径）。
5. 需要把菜单/权限种子写回 `V2__seed.sql` 而不是新增迁移。
6. 需要新增部署入口/微服务之外的第二种进程形态。
7. 环境缺依赖（无 JDK / Docker / MySQL）却要判定"运行时行为正确"。
8. 需求文档 §14 的 Q1（资质）、Q2（公网回调）答案未知却要给出"已完成"结论。

---

## 12. 提交与交付

- 分支：`ai/wechat` 或 `trae/wechat`，从当前主线切出，**不直接改 `main`**。
- commit trailer 三行必填：`AI-Assisted: true`、`Reviewed-By: pending`、`Evidence: docs/evidence/<YYYYMMDD>-wechat/README.md`。
- **默认不 push**，除非用户明确要求。
- 每次交付给四段改动包：① 说明与边界；② 关键 diff（文件路径 + 关键行，不贴整文件）；③ 验证证据（命令、退出码、环境、未执行项及原因）；④ 未完成项与风险。
- 交付前检查：`git symbolic-ref -q HEAD` 不是 detached HEAD；`git status` 干净或只含你声明要交的文件。

---

## 13. 完成定义（逐条打勾才能说"做完了"）

- [ ] `bixi-wechat-biz` 建立（`bixi-wechat-api` 仅在确有跨模块消费者时建立，并说明理由），cloud 可独立启动，single 可开关装配。
- [ ] `make architecture-check` 通过且**没有新增 allowlist 例外**。
- [ ] `V6`–`V9` 迁移建立；三个门禁脚本已扩展；`sql/README.md` 与 `sql/DATABASE.md` 数字已更新；`make guardrails` 通过。
- [ ] 12 个权限串在种子中存在，后端 `@HasPermission` 与前端 `v-auth` 全部命中。
- [ ] 6 个菜单的 `path` 都能解析到真实页面文件。
- [ ] 所有写操作有 `@SysLog`；回调链路使用系统主体 + 来源标记。
- [ ] 所有微信表带 `tenant_id`；"忽略租户"的查询只有 `app_id` 反查一条且有负向测试。
- [ ] 密钥全部外部注入，响应掩码，日志与 `toString` 无明文。
- [ ] 新增配置在四处齐备，`make runtime-config-check` 通过。
- [ ] `make backend-cloud-ci`、`make backend-single-ci`、`make frontend-ci` 通过。
- [ ] `make verify-cloud` 与 `make verify-single` 通过。
- [ ] 证据文档四段齐全，未执行项写明原因。
- [ ] `node scripts/generate-feature-inventory.mjs` 后 `git diff` 能看到微信功能行；`codegraph sync .` 与 `git diff --check` 通过。
- [ ] 没有一行代码属于 §3.2 的"不要做"清单。
- [ ] 没有为"以后可能扩展"预留的 SPI、扩展点、空实现或占位枚举；每个新增依赖/表/接口/配置项都有一句"现有能力为什么不够"的说明。

---

## 14. 已知坑（来自当前仓库事实，别踩）

1. **门禁脚本硬编码迁移文件**：`check-permission-consistency.mjs`、`check-menu-pages.mjs`、`generate-feature-inventory.mjs` 只读 `V2__seed.sql`；`check-schema-docs.mjs` 只读 `V1–V5`。不扩展它们的直接后果是"权限被判缺失、菜单不进台账、表数断言失配"。
2. **`V5` 已被占用**（`V5__seata_undo_log.sql`），新迁移从 `V6` 开始，不要覆盖。
3. **cloud 只有一个 Flyway 执行者**（`bixi-upms`）；新服务加 Flyway 会造成双写迁移历史。
4. **网关全局重写路径**：`BixiRequestGlobalFilter` 对所有请求做 `StripPrefix=1`，回调路由写错前缀会表现为"签名通过但 404"。
5. **通知渠道唯一性**：`NoticeChannel.WECHAT` 已有一个 Provider。要么新增渠道枚举，要么替换默认 Bean；不允许靠 `@Primary`/Bean 顺序覆盖（见 `docs/notification/PROVIDER_CONTRACT.md`）。
6. **`sys_user` 已有 `wx_openid`/`mini_openid`**：不要重复造字段，也不要假设它们可信（无绑定表、无唯一约束）。
7. **`bixi-single` 宽扫描 `com.lotus.bixi`**：只加 `@ConditionalOnProperty` 到 Controller 上不够，Service/Mapper/自动配置也要一起受控，否则"关闭"只是表面关闭。
8. **`acceptance` 影子域**：路径不得与生产控制器重复，业务代码不得引用。

---

## 15. 你需要向我（需求方）回报什么

每完成一个批次，回一段固定格式：

1. 完成了哪些功能编号（WX-xx）。
2. 改了哪些文件（路径 + 关键行）。
3. 跑了哪些命令、退出码。
4. 哪些验收项没跑、为什么。
5. 下一批要做什么、卡在哪。

**不要**在一次性回报里写"全部完成"。我按批次验收，任何一批缺第 3 项或第 4 项，按 `Reviewed-By: pending` 处理。

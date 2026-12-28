# A1：编译期通知 Provider 契约

本切片仅整理已有通知发送扩展点。Provider 随应用一起编译、打包和启动，不支持远程 JAR、热加载、独立扩展运行时、模板市场、新通知渠道或新增 Webhook 签名能力。

## 模块边界

- `bixi-upms-api`：`api.service.NoticeChannelSender`、`api.dto.NoticeChannelRequest`、`api.dto.NoticeChannelResult` 和既有 `api.constant.NoticeChannel`。
- `bixi-upms-biz`：唯一的 `NoticeChannelDispatcher`、收件人/租户校验、渠道配置和 Email、SMS、WeChat、Webhook HTTP 实现。
- cloud 和 single 扫描同一套 biz 组件；不增加部署模式分支、Feign 调用或 single 专用实现。

三个发送契约只依赖 Java 和已有渠道枚举，因此迁入 API；Provider 编译时无需依赖 biz、Spring、HTTP 客户端或供应商 SDK。实现按部署需要注册为 Spring Bean，dispatcher 通过 `List<NoticeChannelSender>` 收集 Provider。新增契约测试使用 JDK 编译器，以 API 产物作为唯一 classpath 验证这一边界。

## 注册与投递规则

1. 仅允许 EMAIL、SMS、WECHAT、WEBHOOK；IN_APP 仍由既有 SSE notifier 处理。
2. `channel()` 必须返回稳定、非空的外部渠道。空 Provider、空渠道和 IN_APP 注册明确失败。
3. 每个渠道最多一个 Provider；即使 Provider 关闭，重复注册也会在装配时抛出包含渠道和实现类的异常，不受注册顺序影响。替换已有实现时，部署方必须移除对应的默认 Bean，不能靠 Bean 顺序或 `@Primary` 覆盖。
4. 无 Provider 返回 `CHANNEL_UNAVAILABLE`；不会回退到其他渠道。
5. `enabled()` 返回 false 时，dispatcher 直接返回 `DISABLED`，不会调用 `send`，并保留其优先于地址缺失的结果语义。现有 HTTP Provider 仍读取各自的 `bixi.notice.channels.*.enabled` 配置；自定义 Provider 负责在 `enabled()` 中表达自己的启停配置。
6. 请求必须携带正数租户 ID，并与当前 `TenantContextHolder` 一致；收件人必须存在且租户明确相同，空租户也拒绝投递。
7. 收件人 ID 以 dispatcher 的独立参数为准，地址从当前租户内查询到的用户解析，不信任请求中预填的 ID/地址。Email 使用 email，SMS 使用 phone，WeChat 优先 wxOpenid、其次 miniOpenid，Webhook 不要求联系人地址。
8. 请求的通知 ID、标题、内容和 `userNoticeId` 继续传给 Provider；结果码和 `SEND_EXCEPTION` 失败语义不变。直接调用 Provider 的代码须自行执行启停与租户检查。

## 兼容边界

保留请求字段、所有已有构造器、`withUserNoticeId`、结果工厂方法和发送方法签名。仓库调用方及既有测试已切换 API import，`PublishedNoticeNotifier` 继续按相同结果处理投递状态。旧 biz 包的三个类型已迁走；外部源码若使用旧包名，需要更新 import 并重新编译，不提供旧二进制兼容桥。

空租户收件人和重复/非法注册从宽松处理改为明确拒绝，是本切片有意收紧的边界。

## 验证与限制

`NoticeChannelExtensionContractTest` 覆盖 API 独立编译、cloud/single 最小 Spring 上下文装配、注册冲突、缺失与关闭 Provider、租户拒绝、联系人地址、四个既有外部渠道、异常结果和 SSE 分流。既有 `NoticeChannelDispatcherTest` 与 `PublishedNoticeNotifierTest` 用于确认 HTTP 载荷和调用方行为。

验证命令：

```bash
make architecture-check
mvn -Pcloud -pl bixi-module/bixi-upms-biz -am -Dtest=NoticeChannelExtensionContractTest -Dsurefire.failIfNoSpecifiedTests=false test
mvn -Psingle -pl bixi-single -am -Dtest=NoticeChannelExtensionContractTest -Dsurefire.failIfNoSpecifiedTests=false test
mvn -Pcloud -pl bixi-module/bixi-upms-biz -am -Dtest=NoticeChannelDispatcherTest,PublishedNoticeNotifierTest,NoticeDeliveryModeTest -Dsurefire.failIfNoSpecifiedTests=false test
mvn -Psingle -pl bixi-single -am -Dtest=NoticeChannelDispatcherTest,PublishedNoticeNotifierTest,NoticeDeliveryModeTest -Dsurefire.failIfNoSpecifiedTests=false test
codegraph sync .
git diff --check
```

2026-11-13 在 `fb0d1dc` 基础上的未提交工作树执行：上述命令均退出 0。契约测试 cloud/single 各 36 项，既有回归 cloud/single 各 16 项，均为 0 失败、0 错误、0 跳过。行为修复前的首轮 cloud 契约测试共 32 项、10 项失败，复现重复注册、关闭 Provider 被调用和空租户收件人放行等问题；修复后原 32 项通过，再补充 4 项内置 Provider 配置装配用例。

这些测试不等于完整应用启动、双模 HTTP 运行验收、真实供应商送达、数据库重试或回执闭环；本切片不执行四环境发行门禁。

## A2 依赖

A1 交接时，项目状态与路线图尚未定义通知 A2 的具体目标。随后用户明确授权下述 A2「可信 Webhook」，继续依赖 A1 的 API、唯一注册规则和启停/租户拒绝语义，不回退或复制 A1 实现。

## A2：可信 Webhook

### 签名与事件身份

现有 Webhook 渠道启用后必须签名，未配置签名密钥返回 `SIGNING_NOT_CONFIGURED`，不会发出 HTTP 请求；渠道关闭仍优先返回 `DISABLED`。Email、SMS、WeChat 的发送协议不变。cloud/single 使用同一个 `WebhookNoticeChannelSender`。

| HTTP 头 | 格式与含义 |
| --- | --- |
| `X-Bixi-Webhook-Id` | `bixi-notice-v1-<tenantId>-<noticeId>-<recipientId>`，三个 ID 均为正整数；`recipientId` 是 `sys_user.id`，不是 `sys_user_notice.id` |
| `X-Bixi-Webhook-Timestamp` | 当前 UTC Unix 秒的十进制字符串，不带符号和前导零 |
| `X-Bixi-Webhook-Signature` | `sha256=<64 位小写 hex HMAC-SHA256>` |

签名输入固定为 UTF-8 编码的 `timestamp + "." + eventId + "."`，随后追加**实际发送的原始请求体字节**。HTTP sender 只序列化一次，再签名并发送相同字符串的 UTF-8 字节；接收端不得先解析、格式化或重新编码 JSON。签名比较使用固定长度、恒定时间比较。

事件 ID 固定到租户、通知和收件人用户（`sys_user.id`），不随重试次数、时间戳、签名、正文或 `userNoticeId` 变化。因此同一通知向同一收件人的再次发送仍是同一事件；需要新的业务副作用时，应创建新的通知 ID。缺少任一身份字段时返回 `INVALID_EVENT`，不会生成可能与其他收件人冲突的事件 ID。A1 的 dispatcher 继续负责可信租户与收件人解析。`sys_user_notice.id` 只作为本地收件人投递 CAS 栅栏，不进入 Webhook 事件 ID 或 A3 台账 `recipient_id`。

### 密钥与时间窗口配置

发送端配置：

```yaml
bixi:
  notice:
    channels:
      webhook:
        enabled: ${NOTICE_WEBHOOK_ENABLED:false}
        endpoint: ${NOTICE_WEBHOOK_ENDPOINT:}
        signing-secret: ${NOTICE_WEBHOOK_SIGNING_SECRET:}
```

`NOTICE_WEBHOOK_SIGNING_SECRET` 默认空，必须通过未跟踪环境配置或 Secret 系统注入；推荐至少 32 个随机字节。它与既有 Bearer Token、API Key、回执认证密钥相互独立。密钥按原始 UTF-8 文本使用，不进行 Base64 解码或去除首尾空格；纯空白密钥拒绝。Compose、cloud Nacos 开发/原生生产模板和 single 配置均已接通该变量。

有效窗口由**接收端**控制，不能被发送端的未签名头覆盖。示例配置为：

- `BIXI_WEBHOOK_SIGNING_SECRET`：与发送端签名密钥完全相同。
- `BIXI_WEBHOOK_MAX_AGE_SECONDS`：默认 `300`，允许整数 `1..86400`。
- `BIXI_WEBHOOK_STATE_FILE`：私有、可持久化的本地事件台账路径；CLI 默认 `./webhook-events.json`。
- `PORT`：CLI 默认 `8787`，仅监听本机回环地址。

接收端只接受 `0 <= now - timestamp <= window`；窗口边界有效，任何未来时间戳、非规范时间戳和过期请求均返回 401。读取请求后校验一次，在串行副作用提交前再次校验，防止请求排队期间过期。双方需要同步时钟。每次重试使用新时间戳与签名，但事件 ID 不变。

### 接收端去重与副作用

可运行示例与测试见 [`examples/webhook-receiver`](../../examples/webhook-receiver/README.md)，仅使用 Node.js 22+ 内置模块，不是完整 SDK 或新的 Bixi 接口。

1. 校验三个必需头、原始请求体签名与时间窗口，使用恒定时间比较；拒绝缺失、重复或格式错误的签名头，限制请求体为 1 MiB。
2. 以完整事件 ID 去重，重复事件返回 `409 DUPLICATE_EVENT`；即使重新签名、修改正文或超过旧签名有效期，也不再产生副作用。
3. 示例的全部业务副作用是“记录一条已接受事件”。事件 ID、接受时间与正文 SHA-256 在同一台账中一起提交，不存储原始正文。写入使用私有临时文件、文件同步、原子重命名和目录同步。
4. 同一实例串行处理提交，同一台账由排他锁保护，覆盖并发请求和正常重启。去重 ID 不随签名过期而删除，也不自动清理。
5. 台账损坏、不可用或已被其他实例持有时启动失败；提交结果不确定时返回 503，并拒绝后续提交直到恢复。崩溃遗留锁需先确认旧进程退出，再仅清理锁文件并保留台账。

本地文件台账适用于单进程示例，不提供多实例分布式事务。真实业务应使用共享持久化唯一事件键，并把业务写入或 outbox 与去重记录放入同一数据库事务；不能在登记成功后直接执行任意外部调用并宣称“恰好一次”。

### 日志、安全与兼容边界

- HTTP 传输异常只返回固定 `HTTP_ERROR` 文本，不把可能携带密钥、签名或正文的异常消息传给上层持久化/日志；配置的签名密钥、API Key、Bearer Token 和回执密钥排除在 `toString` 外。
- 接收端仅使用固定错误响应/日志，不记录请求头、正文、密钥、完整签名或原始异常。签名保证认证与完整性，不加密正文；远程部署仍需 HTTPS 和受控网络入口。
- 已启用的旧 Webhook 必须先升级接收端并配置共享密钥；不存在静默退回无签名的选项。A1 的 API 包、构造器、Provider 注册和其他渠道保持不变；旧的缺少收件人身份的 Webhook 直接调用现在明确失败。
- 重复事件按要求返回 409，Bixi 会把它记录为 HTTP 失败；若首次副作用已提交但响应丢失，后续重试不会重复执行，但投递状态需要查询或对账。这是后续接入真实业务时必须处理的确认边界。
- 无数据库 schema 迁移、无新增 HTTP 权限入口。密钥轮换、完整应用 HTTP 验收、真实供应商送达和多实例生产接收端不在本切片内。

### A2 验证记录

指定命令：

```bash
mvn -Pcloud -pl bixi-module/bixi-upms-biz -am -Dtest=WebhookSigningTest,NoticeChannelDispatcherTest -Dsurefire.failIfNoSpecifiedTests=false test
mvn -Psingle -pl bixi-single -am -Dtest=WebhookSigningTest,NoticeChannelDispatcherTest -Dsurefire.failIfNoSpecifiedTests=false test
node --test examples/webhook-receiver/receiver.test.mjs
git diff --check
```

2026-11-13 在 `fb0d1dc` 及 A1 未提交工作树上执行：两条 Maven 命令均退出 0，各 35 项通过（签名 23 项、既有 dispatcher 12 项）；Node 命令退出 0，21 项通过；均为 0 失败、0 错误、0 跳过，`git diff --check` 退出 0。覆盖正确签名、固定跨语言向量、正文/签名篡改、过期/未来时间戳、窗口边界、稳定 ID、并发/重启去重、关闭不出站、共享双模契约和日志脱敏。

补充回归与收尾命令：

```bash
mvn -Pcloud -pl bixi-module/bixi-upms-biz -am -Dtest=NoticeChannelExtensionContractTest,PublishedNoticeNotifierTest,NoticeDeliveryModeTest -Dsurefire.failIfNoSpecifiedTests=false test
mvn -Psingle -pl bixi-single -am -Dtest=NoticeChannelExtensionContractTest,PublishedNoticeNotifierTest,NoticeDeliveryModeTest -Dsurefire.failIfNoSpecifiedTests=false test
make runtime-config-check
codegraph sync .
```

上述命令均退出 0；A1 回归双模各 40 项通过，无失败、错误或跳过。未执行完整应用 HTTP 验收、四环境发行、真实供应商送达、生产多实例事务或密钥轮换演练。

## A3：通知投递可靠性与对账

### 台账状态契约

外部渠道每个稳定 `eventId` 在 `sys_notice_delivery_ledger` 中只有一行，`event_id` 由数据库唯一约束保护并发创建。台账的 `recipient_id` 与 A2 的事件头使用同一个 `sys_user.id`；`sys_user_notice.id` 仍只用于本地投递状态 CAS。正文、地址和凭据不落盘：台账只保存 `payload_sha256`、`recipient_hash` 及有界错误分类/文本。

- `PENDING`：台账已创建，尚未得到明确结果；领取发送尝试时递增 `attempt_count`。
- `SENT`：发送端收到明确的 2xx 响应。该状态是终态，人工入口拒绝再次发送。
- `FAILED`：收到明确的非 2xx 或可判定业务失败；保留脱敏分类和最多 500 字错误摘要。
- `UNKNOWN`：超时、连接断开、响应丢失或其他无法判断远端是否已产生副作用的结果。不能把这些情况伪装成失败或成功。

最大尝试次数固定为 3（初次发送计入一次）；并发领取使用状态和尝试次数的 CAS 加租约，唯一键阻止同一事件产生第二行。`FAILED` 和 `UNKNOWN` 可以由有权限的操作人按原 `eventId` 受控重试；超过上限、`SENT` 或仍有活动租约时拒绝。重试只筛选台账记录的原始收件人，并沿用 cloud/single 既有 `PublishedNoticeNotifier` 发送路径，因此重试继续使用同一个 `eventId`，不创建第二套 sender 或 MQ。每次状态转换在 `sys_notice_delivery_ledger_transition` 追加不可变记录，保存前后状态、尝试次数、系统或人工操作者和有界原因；台账行同时保留最新状态。人工重试和确认由 `@SysLog`、`reconciled_by`、`reconciled_at` 与原因关联到操作人。HTTP 发送异常不得将正文、密钥、签名或凭据写入日志或错误字段。

### 对账入口与权限

`/notice/delivery/{eventId}` 查询单个事件，`/notice/delivery/unresolved` 查询当前租户的 `FAILED`/`UNKNOWN` 事件；两者要求 `sys_notice_view`。`POST /notice/delivery/{eventId}/retry` 和 `/confirm` 要求 `sys_notice_send`，必须提供原因。服务层再次校验 `TenantContextHolder` 与台账租户，跨租户事件按“未找到”拒绝，低权限用户由服务端权限拦截，不能依赖前端隐藏按钮。`SENT` 重试、空原因、未认证操作者和超过上限均失败且不出站。

### 迁移与恢复

新表由 `bixi-project-documents/sql/migrations/20261113_notice_delivery_ledger.sql` 增量创建，规范新库同时写入 `01_schema.sql`。迁移先在停写维护窗口运行，重复执行只核对兼容结构和唯一索引，不覆盖现有 `sys_notice`/`sys_user_notice` 数据。回滚需先降级应用并归档台账，确认归档后才可人工删除 `sys_notice_delivery_ledger`；回滚不会删除既有通知数据。正式迁移、回滚和恢复验证必须在隔离数据库完成，当前工作包不连接真实业务库。

### A3 验证边界

已覆盖台账幂等、唯一约束入口、状态转换历史、UNKNOWN 受控重试、SENT 拒绝、最大尝试次数、租户隔离、权限注解、人工原因/操作者和敏感字段脱敏的单元契约；cloud/single 使用同一 reconciliation service。隔离 MySQL 8.0 已执行迁移首次/重复/带数据重复/双表回滚验证。未覆盖真实供应商、四环境发行门禁、跨实例分布式锁、完整应用 HTTP 流程及真实业务数据库迁移。

### 后续依赖

真实生产接入依赖在隔离数据库完成 `20261113_notice_delivery_ledger.sql` 的重复执行、回滚和恢复演练，并把 UNKNOWN 的人工确认与供应商回执策略定版；A4 才能在此台账上扩展自动化对账或供应商级指标。模板、远程 JAR、热加载和新通知渠道仍不在范围内。

## A4：通知运营对账与生产证据

A4 在 A3 台账上增加运营查询和证据边界，不改变发送状态机、event ID、CAS 租约或重试上限。`NoticeDeliveryReconciliationService` 是 cloud/single 共用实现；服务层从 `TenantContextHolder` 取得租户，并重新要求 `sys_notice_view`，控制器同时保留 `@HasPermission`。`GET /notice/delivery/page` 支持 UTC `from/to`（闭开区间，from 等于 to 返回空窗口）、状态、渠道和 1..100 分页；`GET /notice/delivery/metrics` 输出固定状态/渠道/错误分类计数、失败率、UNKNOWN 比例、耗尽重试数、延迟桶和最早/最近未解决时间；`GET /notice/delivery/{eventId}` 与 `/unresolved` 只返回脱敏 `NoticeDeliverySummary`。响应不含正文、收件地址、`recipientHash`、`payloadSha256`、密钥、签名、Authorization 或原始异常。

回执状态只接受 provider-neutral 摘要，归一为 `REMOTE_CONFIRMED_SUCCESS`、`REMOTE_CONFIRMED_FAILURE`、`UNKNOWN` 三类。重复回执保持幂等，`SENT` 不允许被迟到失败逆转；错误租户、无效摘要或未验证签名不写入 transition。真实供应商回执密钥、签名和保留策略仍需单独确认，A2 接收端示例不构成供应商送达证据。

隔离归档演练使用 `scripts/notice-delivery-archive.mjs`：输入仅为台账/transition 摘要和 `sys_notice`/`sys_user_notice` 哨兵，生成 SHA-256 manifest；相同摘要重复恢复幂等，冲突拒绝，不覆盖文件。脚本不连接数据库、不启动服务、不删除生产表。完整 HTTP 证据使用只读探针 `scripts/notice-delivery-blackbox.mjs`，需要已启动的隔离 cloud/single URL 和 token；缺少运行环境时返回 blocked，不把单元测试冒充 HTTP 通过。

## A5：通知源事件幂等（NOTICE-03）

`NoticeMessageDTO` 新增 `sourceEventId`（源事件稳定幂等键，最长 128 字符）。当消息不带 `noticeId` 时，消费者必须携带非空 `sourceEventId`，否则抛 `IllegalArgumentException`，不再静默地每次新建通知。消费者先按 `tenant_id + source_event_id` 查询已有通知并复用；并发创建撞上唯一键时捕获 `DuplicateKeyException` 后重查复用，因此 Rabbit 重试和多实例 fan-out 只会产生一条 `sys_notice` 与一套收件人。带 `noticeId` 的既有路径保持不变。

持久化由 `sys_notice.source_event_id`（`varchar(128)`、`utf8mb4_bin`、可空）与唯一键 `uk_sys_notice_source_event (tenant_id, source_event_id)` 保证；人工创建的通知该列为 NULL，不受唯一约束影响。全新库由 `01_schema.sql` 提供，既有库执行 `bixi-project-documents/sql/migrations/20261227_notice_source_event.sql`（校验列/索引定义、拒绝既有重复值、可重复执行）。`sourceEventId` 只在消费者创建已发布通知时写入，管理端编辑接口不能声明或修改该键。

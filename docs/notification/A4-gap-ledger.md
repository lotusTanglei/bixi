# A4 通知运营对账与生产证据 Gap Ledger

> 工作包：A4「通知运营对账与生产证据」；基线 `fb0d1dc`，所有结论均限于当前未提交工作树。
> 证据标签：**有证据**=源码/测试/命令可复核；**文档声明**=既有文档约束；**推断**=尚未运行验证。

## 阶段审计

| 切片 | 当前结论 | 证据 | 缺口/边界 |
| --- | --- | --- | --- |
| A3 状态机 | 已验证 | **有证据**：`bixi-module/bixi-upms-api/src/main/java/com/lotus/bixi/upms/api/entity/NoticeDeliveryLedger.java:20-55` 定义 `PENDING/SENT/FAILED/UNKNOWN`、`MAX_ATTEMPTS=3`；`.../service/impl/NoticeDeliveryLedgerServiceImpl.java:47-181` 实现唯一 event ID、CAS attempt、状态转换和脱敏；`NoticeDeliveryLedgerTest`、`NoticeDeliveryReconciliationTest` | 状态机单元证据不等于完整 HTTP 证据 |
| A3 审计与权限 | 已实现未验收 | **有证据**：`.../NoticeDeliveryLedgerTransition.java:11-29` 为不可变转换行；`.../NoticeDeliveryReconciliationController.java:31-63` 使用 `sys_notice_view`/`sys_notice_send`；`.../NoticeDeliveryReconciliationServiceImpl.java:28-106` 重复执行租户检查 | 完整 cloud/single HTTP、生产 RBAC 配置仍未执行 |
| cloud/single 复用 | 已验证 | **有证据**：`PublishedNoticeNotifier`、`NoticeDeliveryLedgerServiceImpl`、`NoticeDeliveryReconciliationServiceImpl` 位于 upms-biz；A3 双模定向测试各 11/11 | 真实进程装配和网络路径未执行 |
| A2 HMAC/event ID | 已验证 | **有证据**：`docs/notification/PROVIDER_CONTRACT.md` A2 章节；`WebhookSigningTest`、`examples/webhook-receiver/receiver.test.mjs` | 真实供应商回执和密钥轮换不在范围 |
| 迁移首次/重复/回滚 | 已验证（隔离库） | **有证据**：台账表结构在 `sql/migrations/V1__schema.sql`、约束在 `V3__constraints.sql`、索引在 `V4__indexes.sql`，规则见 `.../migrations/README.md`；A3 隔离 MySQL 记录 | 真实业务库禁止连接；归档/恢复操作仍需 A4 演练 |
| 运营批次查询 | 已实现未验收 | **有证据**：`NoticeDeliveryReconciliationServiceImpl` 提供 tenant-context、时间窗、状态/渠道、分页和 provider-neutral 摘要；Controller 暴露 `/page`、`/metrics` | 完整 cloud/single HTTP 和生产 RBAC 仍未执行 |
| 回执分类 | 已实现未验收 | **有证据**：`NoticeReceiptClassification`、`NoticeReceiptService` 将回执归一为成功/失败/未知；重复回执沿用 CAS | 真实供应商签名回执适配仍待外部契约；A2 receiver 不是回执证据 |
| 保留/归档/恢复 | 已实现未验收 | **有证据**：`scripts/notice-delivery-archive.mjs` 及 5 项归档测试覆盖摘要 manifest、行数/文件完整性、敏感字段、哨兵、重复恢复和冲突拒绝；本轮独立运行 `node --test scripts/notice-delivery-archive.test.mjs` 通过 | 真实 MySQL 归档、锁表和恢复仍未执行 |
| 指标/告警导出 | 已实现未验收 | **有证据**：`NoticeDeliveryMetrics` 与 `/metrics` 提供状态/渠道/错误分类、失败率、UNKNOWN、耗尽重试、延迟桶和最早/最近未解决时间 | Actuator/SBA 生产接入和告警阈值仍待运维确认 |
| 完整 HTTP 黑盒 | 环境阻塞 | **有证据**：`scripts/notice-delivery-blackbox.mjs` 只读探针及静态测试；运行需要隔离应用 URL/token | 当前未提供隔离 cloud/single 运行凭据；不可将单元测试写成 HTTP 通过 |

## A4-1 数据与状态契约

台账一行对应一个稳定 `event_id`，唯一键是并发创建和重复投递的幂等栅栏。状态含义：

- `PENDING`：已预留或正在 CAS 租约内发送，结果尚未确认。
- `SENT`：发送端收到明确 2xx；终态，任何人工重试都拒绝。
- `FAILED`：收到明确非 2xx/业务拒绝；可在 attempt 未耗尽时人工重试。
- `UNKNOWN`：超时、连接断开、响应丢失或异常抛出，不能判断远端副作用；只允许受保护的人工重试或确认。

一次初始发送计入一次 attempt，最大 3 次。每次状态变化向 transition 表追加一行，包含 `tenant_id,event_id,from_state,to_state,attempt_count,actor_id,reason,created_at`。transition 不更新、不删除。人工操作需提供有界原因，服务层重新检查当前租户和权限。

### Provider-neutral 聚合字段

| 字段 | 来源 | 是否持久化 | 脱敏规则 |
| --- | --- | --- | --- |
| `tenantId` | `NoticeDeliveryLedger.tenantId` | 否（查询 DTO） | 仅在已授权租户范围返回 |
| `channel` | `NoticeDeliveryLedger.channel` | 是 | 枚举 EMAIL/SMS/WECHAT/WEBHOOK |
| `state` | `NoticeDeliveryLedger.state` | 是 | 仅四状态 |
| `errorCategory` | `NoticeDeliveryLedger.errorCategory` | 是 | 分类枚举，不返回原异常 |
| `attemptCount` | `NoticeDeliveryLedger.attemptCount` | 是 | 非负且不超过 3 |
| `eventId` | `NoticeDeliveryLedger.eventId` | 是 | 稳定 ID，可作为操作索引 |
| `payloadSha256` | `NoticeDeliveryLedger.payloadSha256` | 是 | 只返回摘要是否存在，不返回正文 |
| `recipientHash` | `NoticeDeliveryLedger.recipientHash` | 是 | 不返回地址或可逆凭据 |
| `firstAttemptAt,lastAttemptAt,reconciledAt` | 台账 | 是 | 仅时间，不含正文 |
| `transitionCount,lastTransitionAt` | transition 聚合 | 否（派生） | 计数/时间 |

永不落库或出现在日志/响应：正文、邮箱/手机号/openid、Webhook URL、签名、密钥、Authorization、完整供应商响应和异常原文。

### 示例（provider-neutral）

```json
{
  "eventId": "bixi-notice-v1-7-42-1001",
  "channel": "WEBHOOK",
  "state": "UNKNOWN",
  "attemptCount": 2,
  "errorCategory": "HTTP_ERROR",
  "retryable": true,
  "reconciled": false,
  "payloadSha256Present": true,
  "firstAttemptAt": "2026-11-14T06:00:00Z",
  "lastAttemptAt": "2026-11-14T06:01:00Z"
}
```

## A4-2 查询/批次契约（目标）

现有 reconciliation service/controller 是唯一装配边界。A4 查询扩展必须在服务层完成租户检查，过滤条件包括：`tenantId`（来自上下文，不信任请求）、UTC `from/to`（闭开区间，from 不得晚于 to）、可选 `state`/`channel`、`page` 从 1 开始、`size` 限制在 1..100。空窗口返回空结果；未知 event、越权租户和非法时间窗口统一返回不可枚举错误。结果只含上表字段和总数/状态计数，不返回正文、收件地址或错误原文。

`SENT` 为终态；`FAILED`/`UNKNOWN` 的 `retryable` 仅在 attempt < 3 且没有活动 CAS 租约时为真；`PENDING` 不应被运营批次当作已送达。重复 GET 必须幂等，不触发发送或状态变化。`GET /notice/delivery/{eventId}`、`/unresolved`、`/page` 只返回 `NoticeDeliverySummary`，不返回正文、地址摘要、payload 摘要、密钥或原始错误；服务层重新检查 `sys_notice_view` 和租户上下文。

## A4-3 回执/人工确认三分类

回执适配器只能消费经验证的供应商摘要（稳定 event ID、供应商状态、签名验证结果、时间戳），不能直接信任 A2 Webhook receiver 示例。映射固定为：

1. **远端已成功** → `SENT`，终态，记录操作者/供应商回执摘要，不允许重试。
2. **远端未成功** → `FAILED`，保留分类，可按次数上限重试。
3. **无法判断** → `UNKNOWN`，人工确认或受控重试；不得降级为 FAILED。

重复回执只能返回当前状态；错误 event ID、租户、签名或过期时间戳拒绝且不写 transition。禁止 `SENT→FAILED/UNKNOWN` 状态逆转。真实供应商接入需要共享密钥/证书、回执签名规范、事件保留和外部幂等键，均待单独确认。

## A4-4 保留/归档/恢复（目标与前置）

建议保留期由运维确认；默认演练只针对隔离 MySQL。归档包只含台账/transition 的结构化行和 SHA-256 清单，正文、地址、密钥不在包内。流程：停写通知 → 导出摘要 → 校验行数/摘要 → 归档 → 在隔离库恢复 → 重复恢复以唯一 event ID 拒绝或幂等 → 检查 `sys_notice`/`sys_user_notice` 行数哨兵 → 记录回滚。不得使用 `mysql --force` 掩盖冲突，真实业务库不操作。

## A4-5 指标字典

| 指标 | 口径 | 维度 | 敏感性 |
| --- | --- | --- | --- |
| `notice_delivery_total` | 台账行计数 | tenant/channel/state | 仅计数 |
| `notice_delivery_failure_rate` | FAILED / (SENT+FAILED) | tenant/channel/window | 分母不足时返回 null |
| `notice_delivery_unknown_total` | UNKNOWN 行计数 | tenant/channel | 仅计数 |
| `notice_delivery_retry_exhausted_total` | attempt >= 3 且 state != SENT | tenant/channel | 仅计数 |
| `notice_delivery_latency_seconds` | first→SENT 或 last→now | channel/state | 仅桶化 P50/P95/P99 |
| `notice_delivery_oldest_unresolved_seconds` | now - 最早 FAILED/UNKNOWN | tenant/channel | 仅数值（实现同时返回对应时间戳供审计） |
| `notice_delivery_transition_total` | transition 行计数 | tenant/channel/from/to | 不含 reason |

高基数 event ID 只在受保护的单事件查询中出现，不作为公共指标标签。所有导出均重新执行租户和权限检查，异常文本仅暴露分类。实现中的未知错误分类归入 `OTHER`，延迟桶固定为 `lt_1m/1m_5m/5m_15m/15m_1h/gte_1h`。

## A4-6/A4-7 证据边界

- **有证据**：A3 focused cloud/single、A1/A2 通知回归、隔离 MySQL 迁移记录（见 `PROVIDER_CONTRACT.md` 与迁移 README）。
- **已实现未验收**：运营查询、人工确认/重试入口的完整 HTTP、JSON 脱敏和分页组合；`scripts/notice-delivery-blackbox.mjs` 可在隔离运行时执行。
- **环境阻塞**：真实应用 HTTP、生产数据库、真实供应商、四环境发行门禁；若本轮环境不可用，必须保存失败点和日志路径。
- A4 机器可读证据清单建议写入 `docs/notification/A4-evidence.json`，每项包括 `slice,mode,command,exitCode,testCount,startedAt,endedAt,result,log`。

## 后续依赖（建议，待确认）

1. A4-2 查询 DTO/分页实现和 controller/service 正负测试。
2. A4-3 供应商回执签名适配边界与状态转换矩阵。
3. A4-4 隔离 MySQL 归档/恢复脚本及保留期决策。
4. A4-5 复用现有 Actuator/SBA 的 provider-neutral 指标导出。
5. A4-6 cloud/single 黑盒脚本及受保护测试租户。

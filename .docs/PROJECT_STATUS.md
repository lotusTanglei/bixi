# Bixi 项目状态总账

> 冻结范围日期：2026-10-05；最近维护：2026-11-15（本轮证据收口）
>
> 2026-11-11 维护起点（有证据）：本地 `main@c740b83`，领先 `origin/main@2b5649d` 1 个提交，工作区干净。未 reset、rebase 或覆盖已有提交。
>
> 历史运行验收基线（文档声明）：`2b5649d`，由 `c740b83` 记录；不等于本轮最终维护提交。

本文档是当前维护范围和验收状态的交接入口。路线图、专项计划和旧续接提示词继续保留为历史材料；它们不能覆盖用户确认的维护范围和当前证据。

## 2026-11-15 当前状态（本轮证据）

- **有证据（本轮独立验证，本地 Compose L1）**：`make verify-cloud`、`make verify-single`、`make verify-security-cloud`、`make verify-security-single`、`make verify-negative-cloud`、`make verify-negative-single` 均通过；覆盖基础 Acceptance、低权限拒绝、错误边界和导入回滚。
- **有证据（本轮独立验证，本地 Compose L1）**：`BIXI_MODE=cloud|single node scripts/tenant-isolation-acceptance.mjs` 通过，证明当前测试夹具中的租户分页、详情、写入、导出和导入隔离。
- **有证据（本地 Compose L1；协作 agent 执行并回报，主 agent 复核）**：通知黑盒已覆盖 cloud/single 分页、指标、未解决查询、非法分页、事件详情、跨租户隐藏、低权限拒绝和响应脱敏；single 还完成人工确认成功与已耗尽重试拒绝。`HTTP 200 + code=1` 业务拒绝已按失败处理，未将业务拒绝计作成功。真实 provider 和正常重试送达仍未验证。
- **有证据（本轮独立验证，L2；迁移结果仅作背景记录）**：同样旁路下 `quartz-jdbc-failover-test` 使用临时 MySQL 8.4.3 通过；迁移 harness 的历史临时结果不纳入当前开发阶段验收。这只证明 JDBC 锁/故障恢复切片，不代表完整应用 HA 或目标环境 SLO。cloud/single Quartz HTTP 成功、失败任务和清理流程也已通过本地验收。
- **有证据（本轮独立验证，本地 deterministic fixture L1）**：`node scripts/test-dashscope-provider.mjs` 验证同步、SSE 和 embedding 协议形状；`node --test scripts/test-ai-session-ui.mjs` 通过 5/5。真实 DashScope/Embedding provider 未验证。
- **有证据（本轮独立验证，L1）**：localhost 浏览器验证码登录、动态菜单、受保护任务页以及表单空态/错误态已观察；真实浏览器视口、网络失败和目标环境行为仍未形成完整证据包。
- **有证据（本轮独立验证，L0）**：`bixi-ui/tests/table-request-order.test.mjs` 2/2、`bixi-ui/tests/browser-auth.test.mjs` 6/6、`scripts/test-workflow-ui.mjs` 50/50 通过，覆盖网络失败、刷新重试、重复提交锁和旧响应隔离；这些合同测试不替代固定视口浏览器 L1。
- **有证据（本轮独立验证，L0/L1）**：`make frontend-ci` 与独立 `npm run build:prod` 通过，前端合同、ESLint 和 Vite production build 均通过；第三方 `vform3-builds` 的 eval 仅产生构建警告。
- **未验证/环境阻塞**：真实通知 provider 与回执、真实 AI provider、生产数据库备份恢复、目标环境制品晋级/升级/回滚、目标环境容量/SLO/HA、多数据库 L3 兼容矩阵和生态扩展均未完成。ActBox、WebDeck、OpsPilot 保持暂停。

> 用户范围调整：项目处于开发阶段，迁移不纳入当前开发目标、阶段退出条件或后续工作排序。迁移源码、SQL 和历史结果保留为背景记录，当前工作聚焦业务功能与双模本地闭环。
>
> 阶段三决策：用户确认暂缓 3.1–3.6；目标环境、真实 provider、生产恢复、容量/SLO、兼容矩阵和生态扩展不进入当前开发待办。

以上当前状态只更新证据口径，不替代下方历史维护段落；旧日期和旧 HEAD 的段落均保留为历史记录。

## 2026-11-13 A3：通知投递可靠性与对账闭环

- 在保留 A1/A2/B1/B2 未提交成果的基础上，新增 `sys_notice_delivery_ledger` 独立投递台账；cloud 和 single 复用同一 `NoticeDeliveryLedgerService`、`PublishedNoticeNotifier` 和对账服务，不复制 MQ 或 sender。
- 外部事件状态为 `PENDING`、`SENT`、`FAILED`、`UNKNOWN`。event ID 全局唯一；payload 只保存 SHA-256 摘要，收件地址只保存摘要，错误文本有界且脱敏。发送状态更新带 attempt CAS，避免旧 worker 覆盖人工重试状态。
- 明确 2xx 为 `SENT`，非 2xx 为 `FAILED`，超时/连接断开/响应丢失为 `UNKNOWN`；最多 3 次尝试。`SENT` 禁止重试，`FAILED`/`UNKNOWN` 通过受保护对账入口按原 event ID 定向重试，并记录操作者、时间和原因。
- 新增租户隔离的状态查询、未解决列表、人工确认和重试入口，权限为 `sys_notice_view`/`sys_notice_send`；跨租户按未找到拒绝。迁移为 `20261113_notice_delivery_ledger.sql`，可重复执行，回滚先归档并删除新表，不修改既有通知表。
- A3 精确台账/对账命令 cloud 与 single 各 11/11 通过（含不可变状态转换审计）；扩展的 Dispatcher、Notifier、Ledger、Reconciliation 回归双模各 29/29 通过。包含 Webhook 的最终通知回归双模各 52/52 通过。`event_id` 与 A2 Webhook 头统一使用 `sys_user.id`，本地 `sys_user_notice.id` 只作 CAS 栅栏。隔离 MySQL 8.0 已验证首次迁移、重复执行、带数据重复执行和双表回滚，既有通知/收件人哨兵行保留；未操作真实业务数据库。真实供应商、四环境发行和完整应用 HTTP 流程未验收。

## 2026-11-14 A4：通知运营对账与生产证据

- 在 A3 共用台账和对账服务上增加 provider-neutral 分页查询、指标聚合和脱敏摘要：支持租户上下文、时间窗、状态/渠道过滤、1..100 分页；新增 `/notice/delivery/page` 与 `/notice/delivery/metrics`，单事件和未解决列表也只返回摘要，不返回正文、地址摘要、payload 摘要、密钥、签名或原始错误。
- 指标固定为状态/渠道/错误分类计数、失败率、UNKNOWN 比例、重试耗尽、固定延迟桶和最早/最近未解决时间；未知错误分类归入 `OTHER`，不使用 event ID 作为公共标签。cloud/single 继续复用同一 `NoticeDeliveryReconciliationServiceImpl`。
- 增加三分类 provider-neutral 回执结果（远端已成功、远端未成功、无法判断）和隔离 JSON 归档/恢复演练：摘要 manifest 使用 SHA-256，旧通知哨兵保持，相同摘要重复恢复幂等、冲突拒绝。归档脚本不连接数据库、不启动服务、不删除生产表。
- 完整 HTTP 黑盒由 `scripts/notice-delivery-blackbox.mjs` 提供只读探针；需隔离运行中的 cloud/single URL 和 token。当前环境未提供凭据，探针执行结果记录为阻塞，不将单元测试写成 HTTP 通过。真实数据库、供应商、四环境发行仍未执行。
- 最新收口证据：A4 focused cloud/single 各 `24/24`（含回执三分类、SENT 终态和 UNKNOWN 保持测试）；本轮归档与黑盒隔离脚本 `6/6`，其中归档完整性负向场景覆盖篡改文件、manifest 摘要和行数；A1/A2 通知回归 cloud/single 各 `66/66`。`make architecture-check`、`make runtime-config-check`、`codegraph sync .` 和 `git diff --check` 均退出 0。机器可读明细见 [`A4-evidence.json`](notification/A4-evidence.json)；无隔离应用 URL/token 时，黑盒探针按约定退出码 2 并不发起 HTTP 请求。

## 2026-11-13 B2：离线渲染与双模编译验证

- 在保留 A1/A2/B1 未提交工作树的基础上，复用 B1 本地 DTO 示例、现有 `TemplateUpdatePackageLoader` 和生产 `VelocityKit`；未新增业务模块、模板市场或运行时加载逻辑。
- 新增 `OfflineTemplateContributionRenderTest`：真实 Velocity 渲染两次得到相同字节，检查包名、包路径、类名、record 字段和无残留变量；使用 Java 17 `JavaCompiler --release 17` 编译并反射验证 `name()` 访问行为。非法模型输入在正式输出前拒绝。
- 新增 `OfflineTemplateSingleAssemblyTest`：验证 single 组合根复用同一个 generator renderer，并渲染同一示例；不启动 Spring、不访问数据库。
- 新增 `scripts/template-contribution-acceptance.mjs`：强制 `--offline` 和 Maven `-o`，在隔离临时目录复制输入，先拒绝损坏副本，再运行对应 cloud/single Maven 测试；解析本次重写的 Surefire 报告确认目标类实际执行，记录输入/输出文件摘要、命令和日志。
- 证据：cloud 渲染 Maven 3/3；single 渲染 Maven 3/3（generator 上游 3/3 + single 装配 2/2）；cloud/single acceptance 均退出 0，输出 Java/class 摘要一致。完整日志和临时 `acceptance.json` 路径在本轮收尾报告中列出。
- 结论限定为离线渲染、Java 17 编译和双模装配。完整 CRUD、HTTP 权限/租户/审计、数据库迁移、真实远程来源和四环境发行仍未验收。

## 2026-11-13 B1：可复现模板贡献

- 在 `fb0d1dc` 与已有 A1/A2 未提交工作树上增量增加离线作者预检；保留通知实现、配置、测试与文档，不提交、不推送、不创建 tag。
- 新增最小模板贡献目录、Node 内置模块校验脚本、负向脚本测试及现有 Loader 兼容性测试。固定 revision、原始字节摘要、精确版本、MIT 许可证和路径边界失败时返回非零，不产生半成品输出。
- 兼容性与许可证使用独立 sidecar，严格运行时 Manifest 和 Loader 不变；cloud/single 继续复用现有 generator 实现。作者说明及兼容边界见[可复现模板贡献](generator/TEMPLATE_CONTRIBUTIONS.md)。
- Node 脚本测试 101/101；附加 `mvn -o -Pcloud` 运行现有 Loader 6 项与贡献兼容性 25 项，共 31/31，无失败、错误或跳过。示例 CLI、`make architecture-check` 和 `make runtime-config-check` 均退出 0。
- 离线预检不联网、不安装依赖、不启动服务、不访问数据库、不渲染或安装模板。SHA-256 不是数字签名，作者声明不能替代独立来源审批；真实生成、构建和运行验收留给直接后续切片。

## 2026-11-13 A2：可信 Webhook

- 继续在 `fb0d1dc` 及 A1 未提交工作树上增量实现；未 reset、clean、回退或提交 A1。用户明确授权现有 Webhook 的签名与接收端示例，不新增通知渠道、远程 JAR、热加载、模板市场或 SDK，发行仍暂不处理。
- 同一个 Webhook sender 为 cloud/single 增加 HMAC-SHA256、当前 Unix 秒时间戳及租户/通知/收件人稳定事件 ID；缺少密钥或事件身份明确失败，关闭时不出站。
- 接收端示例默认 300 秒有效窗口，拒绝未来、过期、篡改、错误签名和重复事件；用单所有者持久化台账证明并发与正常重启后的副作用去重。签名、配置、兼容与确认边界见[通知 Provider 契约 A2](notification/PROVIDER_CONTRACT.md#a2可信-webhook)。
- 指定双模 Maven 测试各 35/35，接收端 Node 测试 21/21；A1 契约/notifier/投递模式回归双模各 40/40，均无失败、错误或跳过；`make runtime-config-check`、`codegraph sync .` 与 `git diff --check` 退出 0。
- 不把最小 Spring 上下文、回环 HTTP 测试或单进程文件台账声明为完整应用/真实供应商送达/多实例事务验收；未运行四环境发行门禁，没有创建 tag、提交或推送。

## 2026-11-13 A1：编译期通知 Provider 契约

- 起点为 `fb0d1dcf3b19ececf2b1b91cca3933c41be58831`，工作区干净；本切片结果保留为未提交工作树改动，没有创建 tag、提交或推送。
- 本次用户明确授权仅实施 A1；下方 2026-11-11 的范围声明保留为历史，不扩展为远程 JAR、热加载、模板市场、新渠道或新增 Webhook 签名任务，发行仍暂不处理。
- 发送接口、请求与结果迁入 `bixi-upms-api`，cloud/single 继续复用 biz 内同一个 dispatcher 和现有四类外部渠道实现。
- 重复 Provider 注册明确失败；关闭 Provider 不调用 `send`；缺失 Provider、租户不匹配和收件人租户不明均拒绝投递。契约与兼容边界见[通知 Provider 契约](notification/PROVIDER_CONTRACT.md)。
- `make architecture-check` 退出 0；指定 cloud/single Maven 契约测试分别通过 36/36，既有 dispatcher/notifier/投递模式回归分别通过 16/16，均无失败、错误或跳过；`codegraph sync .` 与 `git diff --check` 退出 0。完整命令与覆盖边界见契约文档。
- 未执行四环境发行门禁、双模完整应用运行验收或真实供应商送达；不将编译期契约测试声明为上述运行证据。

## 2026-11-11 收敛维护

- **有证据**：首次修复 `scripts/verify-runtime-config.sh` 个人路径检查误扫被忽略 `.idea/workspace.xml` 的问题；当时的 YAML 负向探针仍被拒绝，前端密钥产物扫描没有放宽。
- **有证据**：随后对已跟踪运行配置做负向验证，发现 Nginx `.conf` 与 `.conf.template` 漏检个人路径；已补齐这两种后缀，并在既有脚本测试中验证 YAML/Nginx 拒绝与 `.idea` 排除。失败重现、修复后回归和本次门禁见[运行配置维护补充](../test-evidence/maintenance-20261111/runtime-path-followup/README.md)。
- **有证据**：`make architecture-check`、修复后 `make runtime-config-check`、`make backend-cloud-ci`（28 模块）、`make backend-single-ci`（25 模块）、`make frontend-ci` 和前端产物密钥扫描完成。后端环境条件跳过 79 项，原因和逐套件数据明确归档，不把这些项目写成通过。
- **有证据**：变更和命令、退出码、失败重现、负向探针、跳过项见[维护执行记录](../test-evidence/maintenance-20261111/README.md)。本轮没有运行应用发行、没有创建 tag 或推送。
- **文档声明（用户已确认）**：发行状态为“暂不处理”；不推进四环境发行门禁，不将历史本机运行结果绑定为当前发行 `PASS`。
- **文档声明（用户已确认）**：只维护现有能力，不新增业务模块、SPI、Webhook、模板市场、工程构建器或独立扩展运行时。未来方向见[路线记录](3_ROADMAP.md#2026-11-11-维护范围与未来建议)。

## 状态口径

- **已验证**：有本轮可复现的静态、构建、迁移或运行证据。
- **已实现，未验收**：代码已经存在，但本轮没有完成所需运行闭环。
- **未完成**：尚未实现必要链路。
- **未验证/环境阻塞**：实现可能存在，但当前没有足够环境或运行证据确认。

不使用整体完成百分比。每个能力只进入一个状态，并绑定下一步证据。

## 历史 Acceptance 冻结范围

历史切片只冻结并验收以下两个已有资源及其共享运行链路：

1. HTTP：`/admin/dictAggregate`
2. HTTP：`/admin/publicParam`
3. 前端入口：`/acceptance/dictAggregate/index`、`/acceptance/publicParam/index`
4. 部署模式：cloud 和 single，共用 `bixi-upms-biz` 的一套 Controller、Service、Mapper 和 API DTO。
5. 数据与权限：新库菜单、管理员角色 1 授权、存量菜单迁移、按钮权限、写操作审计。

本轮不宣称完成其他路线图阶段，也不纳入外部短信/邮件送达、Quartz/SBA 故障接管、生产恢复目标、完整多租户负向矩阵或性能/高可用演练。

## 历史 Acceptance 切片记录

以下是 `c740b83` 延续的 `2b5649d` 验收文档声明；本轮当前命令结果以上方维护执行记录为准，不能用历史切片声明替代当前完整运行或发行证据。

- Acceptance 菜单稳定 ID 和管理员授权：字典 `7200-7209`，公共参数 `7210-7216`；新库 SQL 与存量迁移契约检查通过。
- 存量菜单迁移支持重复执行、保留兼容记录展示字段，并在 ID/身份冲突时拒绝写入；迁移回归和静态契约检查通过。
- Acceptance 后端 DTO、Controller、Service、Mapper、权限注解、导入失败结果和审计注解已覆盖；`AcceptanceServiceBehaviorTest` 通过 `6/6`。
- 前端 API、页面表单校验、按钮权限、加载/错误/空状态和生产构建通过；前端契约测试通过。
- `make architecture-check` 通过。
- `make runtime-config-check` 通过。
- `make backend-cloud-ci` 与 `make backend-single-ci` 在历史 `2b5649d` 上均退出 0；分别完成 28/28、25/25 模块的完整 `clean verify`，未使用测试跳过参数。
- `bixi-ui` `npm run build:prod` 退出 0，`node --test tests/browser-auth.test.mjs` 为 6/6；产物扫描未命中 `VITE_OAUTH2_*`、`VITE_PWD_ENC_KEY` 或 `basicAuth`。
- 使用全新临时 Compose 项目和数据库卷，`make verify-cloud` 与 `make verify-single` 均退出 0，覆盖登录、刷新、短信拒绝、管理员权限、示例任务 CRUD、两组 Acceptance 资源 CRUD、筛选、详情、非法请求、未知 ID、空删除、非法导入、XLSX 导出、写审计日志和 Workflow 关闭态检查；详见 [`test-evidence/verify-20261111/README.md`](../test-evidence/verify-20261111/README.md)。

## 历史切片结论

历史文档声明 Acceptance 切片达到当时退出条件。两种部署模式当时的记录如下；本轮仅修复静态门禁，不重新声明应用运行验收：

| 模式 | 入口 | 运行验收 | 结论 |
| --- | --- | --- | --- |
| cloud | `http://localhost:8080`，Gateway/Auth/UPMS | 临时全新卷 `make verify-cloud` | 通过（历史文档声明） |
| single | `http://localhost:8080`，single/Auth/UPMS | 临时全新卷 `make verify-single` | 通过（历史文档声明） |

`scripts/acceptance.mjs` 是当前切片的统一黑盒入口；它按运行模式读取 `.env`，不会把某一种部署实现复制到另一种模式。

## 已知限制与未验证项

- 历史文档声明证明两个 Acceptance 资源和既有 Demo Task 的双模运行闭环；本轮未重跑该应用验收，不代表整个 Bixi 路线图完成。
- 前端已完成静态契约和生产构建验证；真实浏览器尺寸、键盘操作、跨页面并发点击和网络抖动仍按 [黑盒测试计划](BLACKBOX_TEST_PLAN.md) 执行。
- 租户隔离的完整跨租户正负矩阵、低权限角色全量矩阵、导入大小/行数上限、重复业务键和真实存量迁移冲突环境仍需按计划补跑。
- 外部短信、邮件、微信、Webhook 的供应商送达，Quartz/SBA 故障接管和生产级恢复目标不在本轮退出条件内。
- A3 台账行保留最新状态，`sys_notice_delivery_ledger_transition` 在同一事务追加不可变状态转换历史；真实生产审计查询和保留周期仍需单独定版。
- 直接复用旧 `bixi` 数据卷时，`make verify-cloud` 曾因缺少 `bixi-browser` 数据行返回 401；全新卷按当前 SQL 初始化后通过。旧卷迁移或重置策略待单独确认。

## 下一步门禁

下一次维护先核对实际分支、HEAD、工作区、领先提交和本文件的维护证据；只选择与既有缺陷直接相关的验证切片。发行继续暂不处理。没有新的范围决策，不扩展 Acceptance 或其他业务代码。

## 本轮收口检查

本轮已在最终工作树执行并记录：

```bash
make architecture-check
make runtime-config-check
git diff --check
```

不修改 `.docs/.chiwen.state.json`。本轮提交可在上述门禁通过后创建；推送仍需维护者确认。

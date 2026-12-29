# 证据索引（Evidence Index）

> 用途：**任何"这个功能验证过吗"的问题，都应该能在这里找到唯一答案。**
> 找不到，就是没有证据 —— 不要用"我印象里测过"回答。
> 本索引人工维护（证据本身就是人工产物），新增证据时必须同时补这里的一行。

## 1. 三类证据源

| 目录 | 谁写的 | 格式要求 | 覆盖范围 |
| --- | --- | --- | --- |
| `docs/evidence/<YYYYMMDD>-<scope>/README.md` | S0–S4 / P1 这类工程切片 | 基线、命令与退出码、通过项、未执行项、已知限制（见 `docs/evidence/README.md`） | 结构、SQL、门禁、安全、示例域 |
| `test-evidence/<YYYYMMDD>-<scope>/` | 历史维护与一次性清洗 | 同上，允许附带 `*.txt`/`*.json` 原始摘录 | 环境清理、本机预验证、历史维护 |
| `docs/workflow/EVIDENCE-*.md`、`docs/security/*.md` | 工作流 / 安全连续性开发 | 自带"结论""未完成/限制"段 | 流程引擎、可靠投递、认证授权 |

审计与提案不是证据：`docs/audits/**`、`docs/plans/**` 只说明"问题是什么、打算怎么做"，结论不能替代验证。

## 2. 按功能域索引

| 功能域 | 证据 | 日期 | 结论 | 未完成 / 不能证明什么 |
| --- | --- | --- | --- | --- |
| 工程结构 / 文档 | [S1 文档迁根](../evidence/20261228-s1-docs/README.md)、[S1b SQL 迁根](../evidence/20261228-s1b-sql-root/README.md)、[S0 清洗](../../test-evidence/s0-cleanup-20261228/README.md) | 2026-12-28 | 文档与 SQL 统一到根 `docs/`、`sql/`，旧树移除 | 未做运行级验证；S0 只做删除与路径修复 |
| 掌控机制 | [control](../evidence/20261228-control/README.md) | 2026-12-28 | 功能台账、证据索引、变更政策落地；台账 `--check` 接入 `make guardrails` | 未跑 `make`/`mvn`/`docker`；25 个功能仍待验收；证据索引仍靠人工维护 |
| 数据库演进 | [S2 Flyway](../evidence/20261228-s2-flyway/README.md) | 2026-12-28 | Flyway 接管 `V1–V4`，cloud 由 upms 执行、single 由 single 执行 | 未在真实 MySQL 重放；已执行过旧基线的库需重建 |
| 防漂移门禁 | [S3 guardrails](../evidence/20261228-s3-guardrails/README.md) | 2026-12-28 | 权限 / 菜单页面 / 文档数字三条脚本化检查，修掉 6 条无页面菜单与 2 个无法授权的权限串 | 目录行自身 `path` 不校验；多余权限只提示不失败 |
| 安全（认证 / 审计 / 限流） | [P1 security](../evidence/20261228-p1-security/README.md)、[security/PROGRESS](../security/PROGRESS.md)、[浏览器密钥边界](../security/BROWSER_AUTH_SECRET_2026-10-14.md) | 2026-09-21 ~ 2026-12-28 | 登录/令牌/权限双模黑盒收口；删除日志、改密、锁定、解锁补 `@SysLog`；匿名短信增加 IP 与全局维度限流 | 未跑 Java 与容器；短信供应商侧送达未验证；Seata 未接入 |
| 验收机制 | [P1 acceptance](../evidence/20261228-p1-acceptance/README.md) | 2026-12-28 | 影子域改为 `@ConditionalOnProperty` 默认关闭，种子移 `sql/dev/`，生产 404 | 未在真实容器验证 404；acceptance 套件需显式开 flag |
| 示例业务 / 结构 | [S4 结构](../evidence/20261228-s4-structure/README.md)（审计 [S4 demo 迁出](../audits/2026-12-28-s4-demo-extraction.md) 仅作背景，非证据） | 2026-12-28 | demo 迁出被 `biz-to-biz` 与 cloud 装配约束否决；common 模块保留/合并结论成型 | demo 未迁出；seata 仍为"能力就绪"未接入 |
| 工作流 | [阶段一](../workflow/EVIDENCE-STAGE1.md)、[1A](../workflow/EVIDENCE-1A.md)/[1B](../workflow/EVIDENCE-1B.md)/[1C](../workflow/EVIDENCE-1C.md)、[2A](../workflow/EVIDENCE-2A.md)–[2G](../workflow/EVIDENCE-2G.md)、[3A](../workflow/EVIDENCE-3A.md)/[3B](../workflow/EVIDENCE-3B.md)、[4F](../workflow/EVIDENCE-4F.md)、[Phase2 迁移](../workflow/EVIDENCE-PHASE2-MIGRATION-20260927.md) | 2026-09-21 ~ 2026-09-28 | 基础审批闭环、幂等、Outbox/Inbox、双 owner 恢复、双副本锁定与接管均有过实测 | 阶段二可靠协作、生产级恢复、数据库高可用、跨地域容灾均**未**完成；各文档均声明不代表整体完成 |
| 通知投递 | [通知投递闭环](../workflow/EVIDENCE-NOTICE-DELIVERY.md) | 2026-09-26 | 收件人级投递状态、管理重试、provider-neutral HTTP 通道 | 第三方送达回执、SBA 监控、完整运行态未验证 |
| Quartz / AI / 租户 | [C 黑盒](../workflow/EVIDENCE-C-BLACKBOX.md)、[云租户隔离 JSON](../workflow/EVIDENCE-CLOUD-TENANT-ISOLATION-20260927.json) | 2026-09-27 | single 与 cloud 栈的 HTTP 黑盒；云 AI 用本地确定性 provider | 真实 DashScope 未验证；AI/RAG 关闭态另有单独限制 |
| 环境维护 | [维护记录](../../test-evidence/maintenance-20261111/README.md)（含 `runtime-path-followup`）、[历史预验证](../../test-evidence/verify-20261111/README.md) | 2026-11-11 | `.idea` 与 Nginx 个人路径修复；本机预验证 | `verify-20261111` 明确不能作为当前维护提交或发行的 PASS |

## 3. 全量清单（按时间倒序）

| 日期 | 路径 | 来源 | 结论一句话 |
| --- | --- | --- | --- |
| 2026-12-29 | [SysLog 导入修复](../evidence/20261229-fix-syslog-import/README.md) | `ai/fix-syslog-import` | cloud UPMS 与 single 编译通过，3 项审计测试通过 |
| 2026-12-28 | `docs/evidence/20261228-control/` | `ai/control` | 掌控机制落地：台账 + 索引 + 变更政策 + 过期拦截 |
| 2026-12-28 | `docs/evidence/20261228-s4-structure/` | `ai/s4-structure` | demo 不迁出，给方案与 common 提案 |
| 2026-12-28 | `docs/evidence/20261228-p1-acceptance/` | `ai/p1-acceptance` | 影子域默认关闭，验收能力保留 |
| 2026-12-28 | `docs/evidence/20261228-p1-security/` | `ai/p1-security` | 审计日志补口 + 短信双维度限流 + 架构门禁扩展 |
| 2026-12-28 | `docs/evidence/20261228-s3-guardrails/` | `ai/s3-guardrails` | 三条防漂移脚本落地并修掉现有违规 |
| 2026-12-28 | `docs/evidence/20261228-s2-flyway/` | `ai/s2-flyway` | Flyway 成为唯一迁移入口 |
| 2026-12-28 | `docs/evidence/20261228-s1b-sql-root/` | `ai/s1b-sql-root` | SQL 上提到根 `sql/` |
| 2026-12-28 | `docs/evidence/20261228-s1-docs/` | `ai/s1-docs` | 文档统一到根 `docs/` |
| 2026-12-28 | `test-evidence/s0-cleanup-20261228/` | `ai/s0-cleanup` | 清理死文件与路径 |
| 2026-10-14 | `docs/security/BROWSER_AUTH_SECRET_2026-10-14.md` | `codex/browser-auth-secret` | 浏览器密钥边界冻结 |
| 2026-09-28 | `docs/workflow/EVIDENCE-2G.md` | workflow | owner 进程重启与隔离运行矩阵 |
| 2026-09-27 | `docs/workflow/EVIDENCE-C-BLACKBOX.md`、`EVIDENCE-PHASE2-MIGRATION-20260927.md` | workflow | Quartz/通知/AI 黑盒、Phase 2 迁移实测 |
| 2026-09-26 | `docs/workflow/EVIDENCE-NOTICE-DELIVERY.md` | workflow | 通知收件人投递闭环 |
| 2026-09-25 | `docs/workflow/EVIDENCE-4F.md` | workflow | 表单、BPMN 与双模复核 |
| 2026-09-24 | `docs/workflow/EVIDENCE-2F.md` | workflow | 双 owner 恢复与审计入口 |
| 2026-09-22 | `docs/workflow/EVIDENCE-2E.md`、`EVIDENCE-3A.md`、`EVIDENCE-3B.md`、`EVIDENCE-2C.md` | workflow | 补偿切片、锁 owner、双副本接管 |
| 2026-09-22 | `docs/security/PROGRESS.md` | security | 第一阶段安全双模黑盒收口 |
| 2026-09-21 | `docs/workflow/EVIDENCE-STAGE1.md`、`EVIDENCE-1A/1B/1C.md`、`EVIDENCE-2A/2B.md` | workflow | 阶段一审批闭环、幂等与投递原语 |
| 2026-11-11 | `test-evidence/maintenance-20261111/`、`test-evidence/verify-20261111/` | 维护 | 环境修复；后者不可作为当前 PASS |
| — | `docs/audits/completion-report.md`、`docs/audits/database-contract-audit.md` | 审计 | 历史完成度与数据库契约问题（**非证据**） |

## 4. 证据缺口（来自台账的 `待验收`）

`docs/control/FEATURE-INVENTORY.md` §2 里状态为 `待验收` 的功能，含义是"有页面、有后端、有测试引用，但没有证据文档提到它"。当前缺口集中在：

- 权限管理域的菜单 / 部门 / 岗位 / 文件管理；
- 开发平台域全部 6 个功能（代码生成、数据源、模板、模板分组、字段、生成页面）；
- 工作流域的表单管理与表单设计器/版本。

补证据的方式固定：跑一次真实链路（`make start-cloud-acceptance && make verify-cloud`，或针对单功能的 HTTP 用例），把命令、退出码、结论写进新的 `docs/evidence/<YYYYMMDD>-<scope>/README.md`，然后回到本文件补一行。

## 5. 维护规则

1. **先有证据文档，再有索引行**：不允许只写索引不写文档。
2. **结论必须可证伪**："已通过"不算结论，要写清跑的是什么、退出码是什么、哪些没跑。
3. **日期用文档自身的冻结日期**，不用提交日期。
4. **历史证据不重写**：`test-evidence/verify-20261111` 这类已声明"不能作为当前 PASS"的文档保持原样，只在索引里标注限制。
5. **与台账联动**：功能状态从 `待验收` 提升到 `可用` 时，必须同时更新 `FEATURE-INVENTORY.md`（跑生成器）与本文件。

# 功能台账（Feature Inventory）

> 这份台账回答一个问题：**项目里"有菜单、有页面、有接口"的功能，各自到底做到了哪一步。**
> 表 2.1 / 2.2 由 `scripts/generate-feature-inventory.mjs` 从代码与种子生成；`make guardrails` 用 `--check` 拦截过期台账。

## 1. 口径

| 项 | 规则 |
| --- | --- |
| 功能来源 | `sql/migrations/V2__seed.sql` 的有效菜单行（`del_flag='0'`）。顶层菜单 = 功能域，带 `path` 且没有带 path 的有效子行 = 一个功能 |
| 前端页面 | 菜单 `path` 落到 `bixi-ui/src/views/<path>.vue`（或 `.tsx`），或命中 `bixi-ui/src/router/**` 的静态路由 |
| 后端接口 | ① 页面 import 的 `bixi-ui/src/api/**` 里的 `url:` 路径（剥掉 `/admin`、`/gen`、`/job` 网关前缀）→ 匹配 `*Controller` 的类级/方法级映射；② 兜底：菜单路径前缀匹配 Controller 类级 `@RequestMapping`。两者都失败时显示 `—` |
| 测试 | 后端 `src/test/java`、`scripts/*test*`/`acceptance*`/`*contract*`、`bixi-ui/tests/*`。命中方式：Controller 名（词边界）、接口端点、页面请求路径、菜单入口 |
| 证据 | `docs/evidence/**`、`test-evidence/**`、`docs/workflow/EVIDENCE-*.md`、`docs/security/**`；命中方式：页面请求路径或菜单入口（不用内部类名，避免"同一个模块里提过"就算证据）。**审计与提案不算证据**：`docs/audits/**`、`docs/plans/**` 说明问题与打算，不构成验证记录 |
| 不计入 | `com.lotus.bixi.acceptance` 影子域（dev-only）、无菜单入口的内部端点（如 `/internal/**`）、纯后台能力 |

**状态判定**（严格按顺序，第一个命中即定级）：

| 状态 | 条件 | 含义 |
| --- | --- | --- |
| `缺失` | 没有页面，或没有匹配到后端接口 | 菜单点了没有闭环 |
| `半成品` | 页面与后端齐，但没有任何测试引用 | 代码写了，没人验证过 |
| `待验收` | 有测试，但没有证据文档提到这条入口 | 有自动化或被人工测过，但缺"跑过什么、结论是什么"的记录 |
| `可用` | 页面、后端、测试、证据四者齐 | 有闭环且有可追溯证据 |

「测试」「证据」两列是**引用面**，不是覆盖率证明：命中即列出，最多 2 条 + 计数。真正的覆盖结论只能从对应测试与证据文档里读。

## 2. 功能台账（自动生成）

<!-- BEGIN GENERATED: feature-inventory -->
<!-- 由 scripts/generate-feature-inventory.mjs 生成，勿手改；口径见本文 §1。 -->

**汇总**：35 个带页面功能、7 个功能域；可用 10、待验收 25、半成品 0、缺失 0。

### 2.1 功能域汇总

| 功能域 | 带页面功能 | 按钮权限 | 可用 | 待验收 | 半成品 | 缺失 |
| --- | --- | --- | --- | --- | --- | --- |
| 权限管理（`/admin`） | 5 | 28 | 1 | 4 | 0 | 0 |
| 系统管理（`/system`） | 8 | 36 | 1 | 7 | 0 | 0 |
| 系统监控（`/daemon`） | 1 | 1 | 0 | 1 | 0 | 0 |
| 示例业务（`/demo`） | 2 | 10 | 2 | 0 | 0 | 0 |
| 开发平台（`/gen`） | 6 | 29 | 0 | 6 | 0 | 0 |
| 工作流（`/workflow`） | 9 | 13 | 2 | 7 | 0 | 0 |
| AI服务（`/ai`） | 4 | 14 | 4 | 0 | 0 | 0 |

### 2.2 功能明细

| 功能 | 菜单 ID | 入口 | 后端 Controller | 前端页面 | 测试 | 证据 | 状态 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 用户管理 | 1100 | `/admin/user/index` | SysUserController<br>SysDeptController +1 | `src/views/admin/user/index.vue` | SysLogAuditAnnotationTest.java<br>UpmsImportAuditTest.java +12 | workflow/EVIDENCE-C-BLACKBOX.md | 可用 |
| 菜单管理 | 1200 | `/admin/menu/index` | SysMenuController | `src/views/admin/menu/index.vue` | UpmsManagementPermissionTest.java<br>acceptance-negative.mjs +3 | — | 待验收 |
| 角色管理 | 1300 | `/admin/role/index` | SysRoleController<br>SysMenuController | `src/views/admin/role/index.vue` | UpmsImportAuditTest.java<br>UpmsManagementPermissionTest.java +2 | — | 待验收 |
| 部门管理 | 1400 | `/admin/dept/index` | SysDeptController | `src/views/admin/dept/index.vue` | UpmsImportAuditTest.java<br>UpmsManagementPermissionTest.java +1 | — | 待验收 |
| 岗位管理 | 1600 | `/admin/post/index` | SysPostController | `src/views/admin/post/index.vue` | UpmsRequestValidationContractTest.java | — | 待验收 |
| 操作日志 | 2100 | `/admin/log/index` | SysLogController | `src/views/admin/log/index.vue` | SysLogAuditAnnotationTest.java<br>UpmsManagementPermissionTest.java +4 | — | 待验收 |
| 字典管理 | 2200 | `/admin/dict/index` | SysDictController | `src/views/admin/dict/index.vue` | AcceptanceServiceBehaviorTest.java<br>LegacyDictPermissionTest.java +7 | — | 待验收 |
| 参数管理 | 2210 | `/admin/param/index` | SysPublicParamController | `src/views/admin/param/index.vue` | AcceptanceServiceBehaviorTest.java<br>LegacyPublicParamControllerTest.java +3 | — | 待验收 |
| 代码生成 | 2300 | `/gen/table/index` | GenDatasourceConfigController<br>GenTableController +2 | `src/views/gen/table/index.vue` | GeneratorEnabledAssemblyTest.java<br>GeneratorControllerSecurityTest.java +19 | — | 待验收 |
| 终端管理 | 2400 | `/admin/client/index` | SysClientController | `src/views/admin/client/index.vue` | SysClientManagedBrowserTest.java<br>SysClientSecretResponseTest.java +5 | — | 待验收 |
| 令牌管理 | 2600 | `/admin/token/index` | SysTokenController | `src/views/admin/token/index.vue` | UpmsManagementPermissionTest.java<br>browser-auth.test.mjs +16 | — | 待验收 |
| 任务管理 | 2800 | `/job/job-manage/index` | SysJobController | `src/views/job/job-manage/index.vue` | SysJobControllerFilterTest.java<br>SysJobControllerMutationTest.java +5 | — | 待验收 |
| 文件管理 | 2906 | `/admin/file/index` | SysFileController | `src/views/admin/file/index.vue` | SysFileControllerSecurityTest.java<br>frontend-fixes.test.mjs | — | 待验收 |
| 缓存监控 | 4002 | `/ext/cache` | SysSystemInfoController | `src/views/ext/cache.vue` | UpmsManagementPermissionTest.java<br>security-acceptance.mjs | — | 待验收 |
| 示例任务 | 5001 | `/demo/task/index` | DemoTaskController | `src/views/demo/task/index.vue` | DemoTaskControllerTest.java<br>AiMenuVisibilityTest.java +6 | evidence/20261228-control/README.md | 可用 |
| 请假申请 | 5010 | `/demo/leave/index` | LeaveRequestController | `src/views/demo/leave/index.vue` | LeaveRequestIntegrationTest.java<br>LeaveRecoveryControllerTest.java +4 | evidence/20261228-control/README.md<br>evidence/20261228-s3-guardrails/README.md +1 | 可用 |
| 我的待办 | 6001 | `/workflow/task/todo` | TaskController | `src/views/workflow/task/todo.vue` | WorkflowMenuVisibilityTest.java<br>WorkflowRemoteContractTest.java +5 | — | 待验收 |
| 我的已办 | 6002 | `/workflow/task/done` | TaskController | `src/views/workflow/task/done.vue` | WorkflowMenuVisibilityTest.java<br>WorkflowRemoteContractTest.java +5 | — | 待验收 |
| 我发起的流程 | 6003 | `/workflow/process/instance` | ProcessInstanceController<br>WorkflowCommandController | `src/views/workflow/process/instance.vue` | ProcessInstanceControllerTest.java<br>WorkflowRemoteContractTest.java +4 | — | 待验收 |
| 流程定义 | 6004 | `/workflow/definition/index` | ProcessDefinitionController | `src/views/workflow/definition/index.vue` | WorkflowApprovalIntegrationTest.java<br>acceptance.mjs +2 | workflow/EVIDENCE-3B.md | 可用 |
| 可靠投递 | 6005 | `/workflow/recovery/index` | WorkflowRecoveryController | `src/views/workflow/recovery/index.vue` | WorkflowRecoveryControllerTest.java<br>test-workflow-ui.mjs | workflow/EVIDENCE-3A.md | 可用 |
| 表单管理 | 6006 | `/workflow/form/index` | FormController<br>FormVersionController +1 | `src/views/workflow/form/index.vue` | WorkflowApprovalIntegrationTest.java<br>acceptance.mjs +1 | — | 待验收 |
| 表单设计器 | 6007 | `/workflow/form/designer` | FormController<br>FormVersionController +1 | `src/views/workflow/form/designer.vue` | WorkflowApprovalIntegrationTest.java<br>acceptance.mjs +1 | — | 待验收 |
| 表单版本 | 6008 | `/workflow/form/version` | FormController<br>FormVersionController +1 | `src/views/workflow/form/version.vue` | WorkflowApprovalIntegrationTest.java<br>acceptance.mjs +1 | — | 待验收 |
| 字段权限 | 6009 | `/workflow/form/permission` | FormController<br>SysRoleController +4 | `src/views/workflow/form/permission.vue` | UpmsImportAuditTest.java<br>UpmsManagementPermissionTest.java +5 | — | 待验收 |
| AI对话 | 7001 | `/ai/chat/index` | AiSessionController<br>AiController | `src/views/ai/chat/index.vue` | AiConditionalConfigurationTest.java<br>AiControllerSecurityContractTest.java +4 | evidence/20261228-s3-guardrails/README.md<br>workflow/EVIDENCE-C-BLACKBOX.md | 可用 |
| AI知识库 | 7002 | `/ai/knowledge/index` | AiController<br>AiSessionController | `src/views/ai/knowledge/index.vue` | AiConditionalConfigurationTest.java<br>AiControllerSecurityContractTest.java +4 | evidence/20261228-s3-guardrails/README.md<br>workflow/EVIDENCE-C-BLACKBOX.md | 可用 |
| AI文档 | 7003 | `/ai/document/index` | AiController<br>AiSessionController | `src/views/ai/document/index.vue` | AiConditionalConfigurationTest.java<br>AiControllerSecurityContractTest.java +4 | evidence/20261228-s3-guardrails/README.md<br>workflow/EVIDENCE-C-BLACKBOX.md | 可用 |
| AI配置 | 7004 | `/ai/config/index` | AiSessionController<br>AiController | `src/views/ai/config/index.vue` | AiConditionalConfigurationTest.java<br>AiControllerSecurityContractTest.java +4 | evidence/20261228-s3-guardrails/README.md<br>workflow/EVIDENCE-C-BLACKBOX.md | 可用 |
| 数据源管理 | 9005 | `/gen/datasource/index` | GenDatasourceConfigController | `src/views/gen/datasource/index.vue` | GeneratorEnabledAssemblyTest.java<br>GeneratorManagementSecurityTest.java | — | 待验收 |
| 生成页面 | 9007 | `/gen/gener/index` | GeneratorController<br>GenTableController +1 | `src/views/gen/gener/index.vue` | GeneratorEnabledAssemblyTest.java<br>GeneratorControllerSecurityTest.java +18 | — | 待验收 |
| 模板管理 | 9051 | `/gen/template/index` | GenTemplateController | `src/views/gen/template/index.vue` | GenTemplateControllerSecurityTest.java<br>GenTemplateServiceImplTest.java +8 | — | 待验收 |
| 模板分组 | 9059 | `/gen/group/index` | GenGroupController | `src/views/gen/group/index.vue` | GeneratorEnabledAssemblyTest.java<br>GeneratorManagementSecurityTest.java | — | 待验收 |
| 字段管理 | 9065 | `/gen/field-type/index` | GenFieldTypeController | `src/views/gen/field-type/index.vue` | GeneratorEnabledAssemblyTest.java<br>GeneratorManagementSecurityTest.java | — | 待验收 |
| 通知管理 | 2003471392852377602 | `/admin/notice/index` | SysNoticeController | `src/views/admin/notice/index.vue` | NoticeDeliveryReconciliationControllerTest.java<br>SysFileControllerSecurityTest.java +10 | evidence/20261228-s3-guardrails/README.md<br>workflow/EVIDENCE-C-BLACKBOX.md | 可用 |

<!-- END GENERATED: feature-inventory -->

## 3. 能力就绪模块（不在台账内）

有些模块是"能力已就绪、默认不接入产品"，它们没有菜单入口，因此不进入 §2 的台账，但必须在这里登记，否则会被误认为遗漏或死代码。

| 模块 | 当前状态 | 默认行为 | 就绪标准（满足才可接入产品） | 维护文档 |
| --- | --- | --- | --- | --- |
| `bixi-common-seata` | 能力就绪，未接入 | 没有任何应用依赖该 jar（等价于默认关闭）；`seata-config.yml` 只在模块进入类路径时生效 | ① 在 `bixi-common-bom` 登记版本；② 接入前把 `seata.enabled` 改为 `false` 并给 `SeataAutoConfiguration` 加 `@ConditionalOnProperty` 开关；③ 用当前 Spring Boot 3.4 / Spring Cloud 2024 验证 Seata 客户端可用；④ 至少一个跨服务事务用例在 cloud 双服务 + TC 环境下通过并留证据 | [common 模块合并提案 §2](../plans/2026-12-28-common-module-consolidation.md) |

## 4. 怎么用

1. **接手一个功能域**：先看 §2.1 找域，再看 §2.2 该域下的功能状态。`缺失`/`半成品` 是需要立刻处理的风险；`待验收` 是"能跑但没人留下证据"，优先补证据而不是重写。
2. **改完功能**：运行 `node scripts/generate-feature-inventory.mjs`，`git diff` 里必须能看到该功能的列变化或状态变化。忘记更新时 `make guardrails` 会失败并给出首个差异行。
3. **提状态**：`待验收 → 可用` 的唯一路径是补一份 `docs/evidence/<YYYYMMDD>-<scope>/README.md`，并在里面写清命令、退出码与结论（模板见 `docs/evidence/README.md`）。
4. **登记新模块**：能力就绪但未接入的模块，按 §3 的格式补一行；不要在 §2 里手工造行（会被生成器覆盖）。
5. **与变更流程的关系**：任何把功能从 `缺失/半成品` 推到 `可用` 的改动，按 [CHANGE-POLICY](CHANGE-POLICY.md) 提交，并在改动包的"验证证据"一段引用更新后的台账行。

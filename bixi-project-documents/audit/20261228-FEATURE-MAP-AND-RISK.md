# Bixi 功能地图与风险清单（只读审计 · 第 1 步）

- 审计日期：2026-12-28
- 审计对象：`/workspace/bixi-eoao3isw`，HEAD `eb426a8`（工作区干净）
- 审计方式：只读。阅读源码、SQL、脚本、文档；执行可离线运行的 Node 契约测试；**未修改任何代码**
- 审计环境限制（影响结论可信度，请先看这一条）：
  - 沙箱内**没有 JDK / Maven / MySQL / Redis / Docker**，因此**未执行** `make architecture-check`、`backend-*-ci`、`make verify-cloud|single`。凡是“编译通过 / 运行验收通过”的说法，本次都**无法独立复现**，只能引用仓库内历史证据（`test-evidence/`、`PROJECT_STATUS.md`）。
  - `git log` 只有 1 个提交（`eb426a8 fix(audit): complete audit remediation and close second-round findings`），历史被压缩，**无法按提交追溯“哪段是 AI 生成”**。
  - `.codegraph/` 只有 `.gitignore`，索引不存在，`codegraph` 命令也未安装，索引类检索全部退化为文本检索。

---

## 一、结论先行

**总体判断：架构骨架是可信的，风险集中在“多个功能竖切面各自为政 + 权限/租户等横切面只在部分入口生效 + 文档已不能作为事实来源”。**

具体三条：

1. **双模共用一套实现这条底线守住了**（有证据，见 §3）。`bixi-single` 里只有 1 个主类，没有 controller/service/mapper 副本；`bixi-workflow-biz` 对 `bixi-upms-biz` 的依赖是 `test` scope，生产代码只 import `upms-api` 契约。这块可以放心，后续改动的重点不是“是否复制”，而是“是否有人破窗”。
2. **最该先处理的是两件“看起来能跑、实际是特权面”的东西**：定时任务的 `className/methodName` 没有任何白名单（等价于给有 `sys_job_add` 的人一个反射执行器），以及匿名请求可以用 `TENANT-ID` 头自选租户后自助注册（single 模式可直接打，cloud 被网关兜底）。这两条都属 P0，且都能在几小时内收敛。
3. **第二类问题是“重复实现 + 影子功能”，它会持续制造新的审计债**：`com.lotus.bixi.acceptance` 把“字典/公共参数”整套 CRUD（entity/DTO/VO/service/mapper/controller/前端页面/菜单/权限）又实现了一遍，和正式域**写同一张 `sys_dict` / `sys_public_param` 表**，且两套页面都在菜单里可见。此外还有若干“后端有 API 和权限行、前端没有页面”的功能（租户管理、敏感词），以及若干“菜单指向不存在页面”的入口。

**本次确认的高风险问题共 10 条（P0×2、P1×6、P2×2），详见 §4。**

---

## 二、功能地图（按模块）

规模基线（本次实测）：主代码 Java **796** 个文件，测试 Java **261** 个；HTTP 端点 **357** 个；Vue 页面/组件 **166** 个；`01_schema.sql` 建表 **67** 处；迁移脚本 **48** 个；`scripts/` 下 **110** 个脚本，其中 **79** 个是测试类脚本（68 个 Node 测试 + `.py`/`.sh` 测试）。

### 2.1 后端模块

| 模块 | 代码归属 | 端点 | 测试类 | 主要功能 | 可信度评级 |
| --- | --- | --- | --- | --- | --- |
| `bixi-common/*` | 13 个子模块，236 个 Java | — | 59 | core/security/mybatis/datasource/feign/log/oss/mq/xss/seata/swagger/ai/workflow 基础设施 | **可信**（边界正确，无 `bixi-*` 业务依赖；security/mybatis/log 有针对性单测） |
| `bixi-upms-biz` | 230 个 Java | 180 | 70 | 用户/角色/菜单/部门/岗位/字典/参数/日志/客户端/Token/文件/通知/站内信/敏感词/租户/注册/短信/示例域 demo、验收影子域 acceptance | **混合**：核心 RBAC 可信；通知、租户、acceptance 需重点审 |
| `bixi-upms-api` | 96 个 Java | — | 5 | UPMS 契约、DTO、Feign 适配、6 个传输无关 service 契约 | **可信**（不依赖 `upms-biz`，契约分层清晰） |
| `bixi-workflow-biz` | 109 个 Java | 78 | 38 | 流程定义/部署/实例/任务/表单/表单权限/命令/恢复 | **较可信**：上传校验、XXE、候选人、认领越权都有实现；协作/恢复路径复杂，仍需审 |
| `bixi-workflow-api` | 93 个 Java | — | 9 | 工作流契约与 DTO | **可信** |
| `bixi-ai-biz` | 34 个 Java | 22 | 13 | 会话/消息/流式对话/模型配置/知识库/向量/多语言 | **待审**：会话归属已做校验，但真实 provider 从未验证 |
| `bixi-ai-api` | 23 个 Java | — | 0 | AI 契约 | **待审**（同模块 0 测试） |
| `bixi-generator` | 97 个 Java | 52 | 28 | 数据源/表导入/字段类型/模板/模板组/预览/下载/落盘生成 | **较可信**：路径白名单、口令只写都有实现；数据源任意 JDBC URL 是遗留面 |
| `bixi-quartz` | 58 个 Java | 17 | 21 | 任务 CRUD/启停/立即执行/执行记录/集群 | **高风险**：反射执行无白名单 |
| `bixi-monitor` | 6 个 Java | 0 | 1 | SBA 监控、缓存监控 | **待审**：独立应用，凭据来自配置 |
| `bixi-auth` | 38 个 Java | 8 | 8 | OAuth2.1 授权、密码/短信/浏览器登录、验证码、Token 查询与吊销 | **较可信**：验证码强制、租户额度/密码策略；**无登录失败锁定** |
| `bixi-gateway` | 16 个 Java | 0（路由在 Nacos） | 5 | 路由、安全过滤、限流、FROM 头清洗 | **可信但不可复现**：路由配置不在仓库，验证依赖外部 Nacos |
| `bixi-single` | 4 个 Java（1 主类） | — | 3 | 单体组合根 | **可信**（无业务代码；`architecture-check` 有专门规则守护） |

### 2.2 UPMS 子域明细（按“是否闭环”分类）

| 子域 | 后端 API | 权限行（02_data.sql） | 前端页面 | 菜单入口 | 结论 |
| --- | --- | --- | --- | --- | --- |
| 用户/角色/菜单/部门/岗位/字典/参数/日志/客户端/文件 | 有 | 有 | 有 | 有 | **闭环，可信** |
| Token 管理 | 有 | 有 | 有 | 有 | 闭环 |
| 通知 notice + 投递台账 + 回执 | 有（`/notice/*`） | 有 | 有（含 record-dialog） | 有（其中“通知记录”菜单无页面，见 P1-7） | 逻辑闭环，但复杂度高、真实 provider 未验证 |
| 站内信 user-notice | 有 | 有 | 有 | 菜单未在 `02_data.sql` 中检出 | 待核 |
| 敏感词 sensitive-word | 有（`/sensitive-word`） | 有（`sensitive_word_*`） | **无** | **无页面菜单** | **半成品**，见 P1-4 |
| 租户 tenant | 有（`/tenant`） | 有（`tenant_*`） | **无** | **无页面菜单** | **半成品**，见 P1-4 |
| 系统信息/缓存 system | 有（`/system`） | 有（`sys_system_view`） | 未找到独立页面 | 有按钮行 | 待核 |
| 注册 register | 有（`/register/user`） | 无（匿名） | 有登录页注册入口 | — | **P0**，见 P0-2 |
| 短信 mobile | 有（`/mobile/{mobile}`） | 无（匿名） | 登录页使用 | — | **P1**，见 P1-6 |
| 示例 dept/leave | 有 | 有 | 有 | 有（恢复页为隐藏菜单且无页面） | 示例域，闭环 |
| **acceptance 影子域** | 有（`/dictAggregate`、`/publicParam`） | 有（`acceptance_*`） | 有（`views/acceptance/*`） | **有（与正式字典并列可见）** | **P1：重复实现**，见 P1-3 |

### 2.3 前端（`bixi-ui`）

- 页面分布：`admin` 30、`workflow` 21、`gen` 15、`ai` 14、`home` 5、`demo` 5、`login` 4、`acceptance` 4、`job` 3、`error` 2、`ext` 1。
- 路由完全由后端菜单驱动（`src/router/backEnd.ts:137-155`，`import.meta.glob('../views/**/*.{vue,tsx}')` + 路径匹配）。**因此“菜单数据 = 前端可达性”**，菜单/页面不一致的代价是页面直接打不开。
- 按钮权限：`v-auth` 只出现在 **33 个文件**（含组件），而 `views` 下有 **104 个 `.vue`**。这不是缺陷结论，但说明“按钮级权限”覆盖需要逐页核对（见 §4 末尾“待验证”）。
- 实测菜单一致性（脚本比对 49 条菜单路径 ↔ 页面文件）：**3 条菜单没有对应页面**，其中 2 条是可见菜单（见 P1-7）。

### 2.4 数据库 / SQL

- 分层约定：`01_schema` → `02_data` → `03_constraints` → `04_indexes`，全新空库一次性初始化。`01_schema.sql` 含 `DROP TABLE`，README 明确禁止重放——这条边界**必须继续守住**。
- 现状问题：
  - `01_schema.sql` 实际建表 67 处，而 `sql/README.md:8,21` 写“64 张表”。
  - 同一目录下另有 6 个历史整库脚本（`bixi.sql`、`bixi_ai.sql`、`bixi_form.sql`、`bixi_gen.sql`、`bixi_job.sql`、`bixi_workflow.sql`），与 `01`–`04` 内容重叠；新人无法判断哪份是事实来源。
  - `migrations/` 48 个增量脚本 + `generated/` 2 个生成菜单脚本，与 `02_data.sql` 的初始化数据存在“双写”关系（如 acceptance 菜单同时出现在 `02_data.sql:670-682` 和 `migrations/20261005_acceptance_menus.sql`）。
  - 多租户：`sys_tenant` 表存在，`BixiTenantLineHandler` 对未设置租户**抛异常（fail-closed，正确）**，但 `IGNORE_TABLES` 里放了 `sys_user_role / sys_role_menu / sys_user_post / sys_dept_relation`（无 `tenant_id` 列），还有一个 `sys_group_menu` 在 schema 中并不存在（死引用）。

---

## 三、可以确认“可信”的部分（建议作为基准/参考实现）

这些是本次**逐条看代码确认**的，可作为后续审计的对照样板：

| 结论 | 证据 |
| --- | --- |
| 双模只维护一套业务实现，组合根无业务代码 | `bixi-single/src/main/java` 仅 `BixiSingleApplication.java`（另有 3 个测试）；`scripts/verify-architecture.sh:41-45` 显式禁止 single 出现 controller/service/mapper/entity 目录 |
| 业务实现不反向依赖部署入口，公共模块不依赖业务实现 | 实测 `grep '<artifactId>bixi-' bixi-common/*/pom.xml` 无 `bixi-common` 之外命中；`*-api/pom.xml` 只依赖 common |
| 跨模块调用走传输无关契约 | `bixi-workflow-biz` 对 `bixi-upms-biz` 的依赖是 `<scope>test</scope>`（`pom.xml:22-28` 且有注释说明），生产代码只 import `upms.api.service.*` 与 `upms.api.dto.*` |
| `@Inner` 语义没有被当“关闭鉴权”乱用 | `BixiSecurityInnerAspect:49-55`：`value=true` 时，非 cloud 模式或缺少 `from=Y` 头一律 `AccessDenied`；网关 `BixiRequestGlobalFilter:45-47` 清洗外部 `FROM` 头。**因此不存在“@Inner 端点被公网匿名调用”的通用漏洞** |
| 租户隔离 fail-closed | `BixiTenantLineHandler:33-39` 取不到租户抛 `TenantNotSetException`；`BixiTenantLineHandlerTest` 覆盖 `sys_tenant` 忽略、`sys_user/gen_table` 不忽略 |
| 超级管理员的跨租户“切换/全租户只读”有明确约束 | `TenantContextFilter:45-73`（非超管带不同 `TENANT-ID` 直接 403；`ALL` 只读作用域仅超管可用） |
| 工作流 BPMN 上传有实质防护 | `WorkflowDefinitionCandidateValidator:81-106`（单可执行流程、processKey 格式、拒绝可执行内容、BPMN 模型校验、候选人存在性）；`:144-148` 关闭 DTD 与外部实体（XXE） |
| 工作流任务认领有越权校验 | `WfTaskServiceImpl:402`：非候选人不允许 `claim` |
| AI 会话按“会话 + 用户 + 租户 + 未删除”归属校验，且是统一入口 | `SessionServiceImpl:93` 定义 `requireOwnedSession`，`MessageServiceImpl:53,125,170` 与 `ChatServiceImpl:235` 全部复用它，没有绕过的旁路 |
| 代码生成落盘有路径策略 | `GeneratorOutputPolicy:24-67`：只允许相对路径、禁 `..`、禁符号链接、必须在 `allowedRoots` 白名单内 |
| 生成器数据源口令加密且不回传 | `GenDatasourceConfigServiceImpl:60,77-93` 用 Jasypt 加密；`GenDatasourceConfig:70-73` `@JsonProperty(WRITE_ONLY)` + `@ExcelIgnore` |
| 用户创建有密码策略、租户状态与配额校验 | `SysUserServiceImpl:90-135`（强密码、租户禁用拦截、`maxUserCount`、默认角色） |
| 权限命名与菜单数据基本对齐 | 实测代码里 **151** 个 `@HasPermission` 值，全部能在 `02_data.sql` 找到对应权限行 |

---

## 四、高风险问题清单（按风险排序）

> 标记：**确认**＝我已看到可复现证据；**疑似**＝代码特征指向，需运行验证；**待验证**＝本次环境无法判定。

### P0-1（确认）定时任务执行目标无白名单，等价于反射执行器

- 位置：`bixi-module/bixi-quartz/src/main/java/com/lotus/bixi/quartz/dto/SysJobMutationDTO.java:50-57`、`.../util/JavaClassTaskInvok.java:22-40`、`.../controller/SysJobController.java:309-327`
- 证据：DTO 对 `className/methodName` 只有 `@Size(max=500)`；执行时 `Class.forName(sysJob.getClassName()).newInstance()` 后 `getDeclaredMethod(sysJob.getMethodName()...)` 并 `invoke`；`/sys-job/run-job/{id}` 可立即触发。
- 影响：任何拿到 `sys_job_add`（或能改任务）的账号，可让服务端实例化任意无参构造类并调用其无参/单 String 参方法，属于“授权用户 → 服务端任意代码/能力执行”的高危面。代码里还内置了 `RestTaskDemo` 这类演示任务（`bixi-quartz/.../task/RestTaskDemo.java:27`），说明该执行链默认就是可用的。
- 建议：改为“bean 名 + 方法名”白名单（`applicationContext.getBean(name)` 且校验类型实现 `TaskInvok` 或在注册表内），彻底禁止 `className`；`methodParamsValue` 限制长度与格式；`run-job` 单独审计日志。
- 建议负责：后端工程师。验收：提交 `className=java.lang.Runtime` 的任务必须被拒绝；`bixi-quartz` 现有单测（`quartz-jdbc-failover-static-test` 等）不回归。

### P0-2（确认，single 可匿名利用；cloud 大概率被网关兜底）匿名请求可用 `TENANT-ID` 头自选租户并自助注册

- 位置：`bixi-common/bixi-common-security/src/main/java/com/lotus/bixi/common/security/component/TenantContextFilter.java:74-83`；`bixi-module/bixi-upms-biz/.../controller/SysRegisterController.java:35-40`；`.../service/impl/SysUserServiceImpl.java:90-135`
- 证据：未认证请求只要带 `TENANT-ID` 头，就被写入 `TenantContextHolder`（注释写“Only unauthenticated login flows may choose a tenant”），随后 `/register/user`（`@Inner(value=false)`）在**无验证码、无开关**的情况下创建用户，`saveUser` 会校验租户可用、占用 `maxUserCount` 配额，并自动分配 `USER_DEFAULT_ROLE` 默认角色。
- 影响：攻击者可在**任意已启用租户**注册账号并拿到该租户默认角色；同时消耗目标租户用户配额（可被用来做配额耗尽）。single 模式下 Nginx 直接把 `/api/admin/**` 转发到应用，`@Inner(value=false)` 即匿名可达；cloud 模式下 `/admin/register/user` 会被网关 `anyExchange().authenticated()` 拦截（`GatewaySecurityConfiguration:86`），但不排除 Nacos 路由另有放行——需按环境核对。
- 建议：注册接口加开关（默认关）+ 验证码/频率限制；匿名路径**禁止** `TENANT-ID` 决定租户（只允许“登录流程解析用户名→租户”这一条合法路径）；`USER_DEFAULT_ROLE` 落地校验为最小权限角色。
- 建议负责：后端 + 测试验收。验收：`scripts/security-acceptance.mjs` 增加“匿名注册换租户”负向用例。

### P1-3（确认）`acceptance` 影子域：同一张表两套 CRUD、两套页面、两个菜单

- 位置与证据：
  - 正式域：`bixi-upms-biz/.../upms/controller/SysDictController.java:42` `@RequestMapping("/dict")`；实体 `bixi-upms-api/.../upms/api/entity/SysDict.java:22`（无 `@TableName`，按类名推导为 `sys_dict`）
  - 影子域：`bixi-upms-biz/.../acceptance/controller/SysDictController.java:42` `@RequestMapping("/dictAggregate")`；实体 `bixi-upms-api/.../acceptance/api/entity/SysDict.java:11` 明确 `@TableName("sys_dict")`
  - 影子域全套：`bixi-upms-api/.../acceptance/**` 23 个类、`bixi-upms-biz/.../acceptance/**` 7 个类（mapper/service/controller）、前端 `bixi-ui/src/views/acceptance/**`、`bixi-ui/src/api/acceptance/dictAggregate.ts`
  - 两个**可见菜单并列**：`02_data.sql:166`（`/admin/dict/index` 字典管理）与 `02_data.sql:670`（`/acceptance/dictAggregate/index` 字典表），权限行 `02_data.sql:679-682` 等
  - 契约脚本把影子实现**冻结**：`scripts/acceptance-controller-contract.test.mjs:7-22` 断言 `dictAggregate/publicParam` 的 6 个权限必须存在
- 影响：①同一张 `sys_dict` 有两条写路径，校验、租户处理、导入导出、审计各一套，未来修 bug 只改一侧就会产生数据不一致；②产品上出现“字典管理 / 字典表”两个入口，用户无从判断；③删除成本被脚本抬高（改代码还要改契约脚本/菜单/前端）。
- 建议：先做“用途定性”——如果它只是验收夹具，就应降级为测试数据/测试脚本，**从生产菜单和权限中移除**；如果它有独立价值（导入导出、聚合视图），就把能力合并进正式 `sys_dict` 域，删除另一套 controller/service/mapper 与页面，并同步改 `acceptance-*.test.mjs`、`02_data.sql`、`migrations/20261005_acceptance_menus.sql`。
- 建议负责：后端（定性 + 合并）+ 前端（页面合并）+ 测试（契约脚本改写）。

### P1-4（确认）半成品功能：租户管理、敏感词“有 API 有权限，无页面无入口”

- 证据：`SysTenantController.java:34-69`（`tenant_view/add/edit/del`）、`SysSensitiveWordController`（`sensitive_word_*`）；权限行存在于 `02_data.sql:641,645` 等，但 `bixi-ui/src/views` 下没有 `tenant`、`sensitive-word` 目录，菜单也没有对应页面路径。
- 影响：功能对用户不可见，却真实占据 API 与权限面；租户是全局横切能力，长期“只做后端不做前端”会让租户隔离既没法验收也没法运营。
- 建议：二选一——补页面+菜单（租户管理本身是必要的运营能力）或标记为“内部/未启用”并从权限菜单中清理，避免继续被当成已完成功能。

### P1-5（确认）审计日志缺口：删日志本身不留痕，改密/锁定不留痕

- 证据：`SysLogController.java:63-67` 批量删除日志只有 `@HasPermission("sys_log_del")`，**无 `@SysLog`**；`SysUserController.java:185-189`（`/user/edit` 有日志）、`:224-227`、`:235-239`（`/lock`、`/unlock` 无 `@SysLog`）、`:241-246`（`/password` 改密无 `@SysLog`）。
- 影响：安全事件的溯源链在“删日志、锁账号、改密码”这三类最敏感动作上断开；等保/审计场景属于硬伤。
- 建议：写操作统一 `@SysLog`；日志删除要记录“删了多少条 + 操作者 + 查询条件”。

### P1-6（确认）匿名短信接口只有“单号码 60 秒”限流，无 IP/全局限流

- 证据：`SysMobileController.java:32-35`（`@Inner(value=false)`，网关也显式放行 `GET /admin/mobile/*`，`GatewaySecurityConfiguration:84`）；`SysMobileServiceImpl.java:63-70` 仅用 Redis `setIfAbsent` 做 60 秒/号码节流。
- 影响：可被脚本遍历号码池触发短信，造成费用损失与骚扰；结合 P0-2 的 `/user/details` 用户枚举（`SysUserController.java:109-115`，仅返回值常量，但可用于判断账号是否存在）可先枚举再定向轰炸。
- 建议：IP 维度 + 全局维度限流、图形/滑块验证、按租户配额；返回统一话术避免账号枚举。

### P1-7（确认）菜单指向不存在的页面（用户点了就是空白/404）

- 实测方法：解析 `02_data.sql` 的 49 条菜单 `path`，与 `bixi-ui/src/views/**` 匹配（`path → views/<path>.vue | views/<path>/index.vue`）。脚本会报 13 条 `NO_PAGE`，其中 10 条是父级菜单（`/admin`、`/ai`、`/gen`、`/workflow`、`/demo`、`/notice`、`/system`、`/daemon`、`/admin/logs`）或 swagger 外链（`/api/swagger-ui.html`），属正常；**剩下 3 条是叶子页面**：
- 命中：
  - `/gen/metadata`（`02_data.sql:218`，“元数据管理”，`visible='1'` 可见）→ 无 `views/gen/metadata/index.vue`
  - `/admin/notice/record`（`02_data.sql:238`，“通知记录”，`visible='1'`，无子菜单）→ 只有 `views/admin/notice/record-dialog.vue`，不是路由页
  - `/demo/leave/recovery`（`02_data.sql:468`，“请假恢复”，`visible='0'` 隐藏）→ 无对应页面
- 影响：可见菜单打不开是直接的信任损耗；隐藏菜单说明“有路由无页面”的历史残留。
- 建议：补页面或从 `02_data.sql` 删除/改为按钮级权限；并把“菜单路径 ↔ 页面文件”比对纳入 `frontend-ci`（本次脚本可直接复用）。

### P1-8（确认）`architecture-check` 有覆盖盲区，挡不住本次发现的几类问题

- 现状：`scripts/verify-architecture.sh` 检查 6 条规则（common→biz、api→biz/入口、biz→入口、Feign 类型直用、single 回环、single 内业务目录）+ `mvn validate` 两个 profile。
- 未覆盖（都能用 grep 低成本补上）：
  - `*-biz` → 另一 `*-biz` 的**非 test** 依赖（现在 workflow→upms 是 test scope 才合规，但无门禁）
  - `bixi-auth` / `bixi-gateway` 内出现 `controller/service/mapper/entity` 目录（只查了 single）
  - `*-api` 模块内出现 `@RestController` / `@Service` 实现（现在靠人看）
  - `com.lotus.bixi.acceptance` 这类“影子业务域”出现在生产模块
- 建议：把上述 4 条加进脚本，并在 PR 模板里要求贴 `make architecture-check` 输出。

### P2-9（确认）文档已不能作为事实来源，需先修文档再谈验收

- `.docs/2_CAPABILITIES.md`：**58 项能力 0 项勾选**（`- [ ]` 58 个、`- [x]` 0 个），而代码里绝大多数已实现。该文件开头写着“虚假勾选是最高级别文档事故”，现在的问题相反——**清单整体失效**，无法用于判断“哪些可信”。
- `.docs/PROJECT_STATUS.md`：大量以 `c740b83` / `2b5649d` 为基线描述证据，但当前仓库只有 `eb426a8` 一个提交，这些哈希在本仓库中不存在，历史证据不可追溯。
- `bixi-project-documents/sql/README.md:8,21` 写 64 张表，实际 67 处建表。
- 建议：本轮审计产出（本文）先作为临时事实来源；随后把 `2_CAPABILITIES.md` 改成“逐项打勾 + 证据路径”的格式，未验证项明确标 `未验证`。

### P2-10（确认代码路径 / 风险取决于授权）生成器数据源可连接任意 JDBC URL

- 证据：`GenDatasourceConfigServiceImpl.java:124-167`（`checkDataSource` 用用户提交的 `url/username/password` 直接 `DriverManager.getConnection`，`addDynamicDataSource` 建 Druid 数据源）。
- 影响：拥有 `codegen_datasource_add` 的用户可让服务端连任意主机/端口（内网探测、弱口令试探、响应时间侧信道）。口令本身已加密且不回传，这部分是好的。
- 建议：URL 主机白名单/内网段黑名单、连接与查询超时、错误信息脱敏、仅允许运维配置而非在线新增。

### 其余“待验证”项（不占风险编号）

- **登录无失败锁定**：`bixi-auth` 里没有失败次数/锁定逻辑，仅靠图形验证码（`ValidateCodeFilter:36-57`，且 `ignoreClients` 客户端可跳过验证码）。需确认生产配置里 `ignoreClients` 是否为空。
- **`v-auth` 覆盖**：33 个文件含 `v-auth`，`views` 共 104 个 `.vue`，需逐页核对“有按钮无权限指令”的情况（`AGENTS.md` 要求按钮权限与后端一致）。
- **AI provider**：`PROJECT_STATUS.md` 自述“真实 DashScope/Embedding provider 未验证”，本次也无法验证；需确认 `ai_model_config` 是否含密钥字段、密钥是否只从环境变量注入。
- **cloud 路由不可见**：`bixi-gateway/src/main/resources/application.yml` 无路由定义，路由在 Nacos。意味着“cloud 模式到底暴露了哪些路径”无法从仓库静态判断，直接影响 P0-2 的严重度评估。
- **通知投递台账**（`sys_notice_delivery_ledger*` + HMAC 回执）：设计与测试看起来完整（`NoticeReceiptController` 有 HMAC、默认关闭、租户上下文恢复），但 48 个迁移脚本 + 台账状态机是最容易积累隐性 bug 的地方，建议单独立项审。

---

## 五、测试资产与覆盖缺口

**资产是厚的**（这点值得肯定）：261 个 Java 测试 + 79 个测试类脚本（含 `acceptance.mjs`、`security-acceptance.mjs`、`acceptance-negative.mjs`、`tenant-isolation-acceptance.mjs`、`quartz-jdbc-failover-test`、`notice-delivery-blackbox.mjs`）+ `test-evidence/` 留痕。

本次能离线执行的 9 个静态契约测试全部通过（`acceptance-controller-contract`、`acceptance-menu-contract`、`acceptance-frontend-contract`、`public-param-schema` 等，9/9 pass）。

**缺口**：

| 缺口 | 说明 |
| --- | --- |
| 编译与运行证据不可复现 | 本环境无 JDK/Maven/MySQL，`backend-*-ci`、`verify-cloud/single` 全部未执行；仓库内证据指向已不存在的 commit |
| `bixi-ai-api` 0 测试 | 23 个契约类无任何测试 |
| 影子域测试 | `AcceptanceServiceBehaviorTest` 只测了这一套，等于用测试锁死重复实现 |
| 前端 L1 证据 | `PROJECT_STATUS.md` 自述“真实浏览器视口/网络失败未形成完整证据包” |
| 菜单/页面一致性 | 无自动化；本次用一次性脚本才发现 3 处不一致 |
| 权限/审计覆盖 | 无“每个写端点必须有 @SysLog 和 *_add/edit/del”的静态门禁 |

---

## 六、建议的审计顺序（可直接排期）

> 原则：先“止损”（安全面），再“去重”（结构债），后“深水区”（复杂业务）。每阶段出口统一为：`architecture-check` + 双模 CI + 对应 `verify-*` + 更新本文档状态列。

**阶段 0：把“能不能跑”变成事实（先决条件，必须先做）**
- 在具备 JDK17 + Maven + MySQL + Redis 的环境跑：`make architecture-check`、`make backend-cloud-ci`、`make backend-single-ci`、`make frontend-ci`，再 `make start-cloud && make verify-cloud`、`make start-single && make verify-single`。
- 产出：一份“当前真实绿灯清单”。在这之前，任何“已完成功能”的说法都只算声明。
- 同时：重建 `.codegraph` 索引（`codegraph sync .`），否则后续审计继续靠 grep。

**阶段 1：P0 止损（安全面，优先做，改动小）**
1. P0-1 定时任务执行目标白名单（后端，改动集中在一个 DTO + 一个 invoker）
2. P0-2 匿名注册 + `TENANT-ID` 自选租户（后端+测试）
3. 顺手做 P1-6 短信限流、P1-5 审计日志补齐（同一人可以一起改）

**阶段 2：结构债收敛（决定后续审计成本）**
1. P1-3 acceptance 影子域定性 + 合并（这是本轮最值得投入的重构）
2. P1-4 租户/敏感词：补页面或明确下线
3. P1-8 补 `architecture-check` 规则 + P1-7 菜单/页面一致性门禁
4. P2-9 文档纠偏（`2_CAPABILITIES.md` 按真实状态重写，作为“功能地图”的长期载体）

**阶段 3：复杂业务深审（按竖切面，一次只审一个闭环）**
- 3.1 工作流：定义上传 → 部署 → 发起 → 待办 → 审批/驳回/转办 → 表单权限 → 终态回调 → 恢复。重点是“越权”和“重复终态/幂等”，参考实现是 demo/leave。
- 3.2 通知：渠道配置 → 发送 → 台账状态机 → 回执 → 对账重试。重点是“状态不可逆”和“重试幂等”。
- 3.3 AI：会话 → 流式 → 模型配置 → 知识库上传/向量化。重点是“会话归属、密钥来源、上传限制、真实 provider”。

**阶段 4：外围与体验**
- 生成器 SSRF 收敛（P2-10）、模板上传边界、生成产物是否仍是一套实现
- 前端：`v-auth` 逐页核对、无页面 API 的取舍、`views/gen/design` 等历史残留清理
- Monitor/Quartz 集群/发布脚本（`deploy/`、`compose.*.yaml`、`scripts/*deploy*`）

**建议的“审计节奏”**：每个切片只做一件事，产出三样东西——①现象与证据（文件:行号）②最小可失败用例 ③双模验证结果。验收不通过就不进入下一个切片，避免再次形成“大量未验证功能堆积”。

---

## 附录 A：本次执行的核查命令（可复现）

```bash
# 规模与结构
find . -path '*/src/main/java/*' -name '*.java' | wc -l
find . -path '*/src/test/java/*' -name '*.java' | wc -l
grep -rhoE '@(Get|Post|Put|Delete|Patch)Mapping' bixi-module/*/src/main/java | wc -l

# 架构边界
grep -rn '<artifactId>bixi-' bixi-common/*/pom.xml | grep -v 'bixi-common'
grep -Hn '<artifactId>bixi-.*-biz</artifactId>' bixi-module/*/pom.xml
grep -rho 'import com\.lotus\.bixi\.upms\.[a-zA-Z0-9_.]*' bixi-module/bixi-workflow-biz/src/main/java | sort | uniq -c

# 权限：代码声明 vs SQL 数据
grep -rhoE '@HasPermission\("[^"]+"\)' --include=*.java bixi-module | sed 's/.*("//;s/")//' | sort -u > /tmp/perms.txt
while read p; do grep -q "'$p'" bixi-project-documents/sql/02_data.sql || echo "MISSING $p"; done < /tmp/perms.txt

# 匿名端点
grep -rn '@Inner(value = false)' --include=*.java bixi-module -A6 | grep -E 'Mapping|public '

# 影子域
grep -rln 'package com\.lotus\.bixi\.acceptance' --include=*.java | sed 's#/src/main/java.*##' | sort | uniq -c
grep -n '@TableName("sys_dict")' bixi-module/bixi-upms-api/src/main/java/com/lotus/bixi/acceptance/api/entity/SysDict.java

# 菜单 ↔ 页面一致性（P1-7 用的就是这段，可直接复跑）
cat > /tmp/menu-check.mjs <<'EOF'
import fs from 'node:fs';
const sql = fs.readFileSync('bixi-project-documents/sql/02_data.sql', 'utf8');
const paths = new Set();
for (const m of sql.matchAll(/VALUES \(\d+, '[^']*', (?:'[^']*'|NULL), (?:'[^']*'|NULL), '(\/[^']+)'/g)) paths.add(m[1]);
for (const p of [...paths].sort()) {
  const rel = p.replace(/^\//, '');
  const ok = [`bixi-ui/src/views/${rel}.vue`, `bixi-ui/src/views/${rel}/index.vue`].some(fs.existsSync);
  if (!ok) console.log('NO_PAGE', p);
}
EOF
node /tmp/menu-check.mjs

# 可离线执行的契约测试（本次 9/9 通过）
node --test scripts/acceptance-controller-contract.test.mjs scripts/acceptance-menu-contract.test.mjs \
            scripts/acceptance-frontend-contract.test.mjs scripts/public-param-schema.test.mjs
```

## 附录 B：本次**未**执行的验证（不要当成已通过）

- `make architecture-check`（需要 Maven，本环境无）
- `make backend-cloud-ci` / `backend-single-ci` / `frontend-ci`（需要 JDK/npm 依赖安装）
- `make verify-cloud` / `verify-single` / `verify-security-*` / `verify-negative-*`（需要运行中的 Compose 环境与 `.env`）
- 任何浏览器级验证（无运行环境）

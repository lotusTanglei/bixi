# bixi 编码与文档留存规范（草案 v0.1）

> 状态：**草案，未采纳**。`[采纳]` = 与现有代码、脚本、CI 一致，定稿后可直接生效；`[拍板]` = 需要你决定后才能写死。
>
> 依据（2026-12-28 读取）：`AGENTS.md`、`.docs/5_AI_DEVELOPMENT.md`、`.docs/4_DECISIONS.md`、`Makefile`、`.gitlab-ci.yml`、`scripts/verify-architecture.sh`、`scripts/migrate-workflow-schema.sh`、`bixi-project-documents/sql/*`、`bixi-project-documents/README.md`、`bixi-ui/src/{api,hooks,directive,views/demo/task}`、`test-evidence/*/README.md`。
>
> 定位：只补「现有约定没写死、AI 最容易走偏」的部分，不重复 `AGENTS.md` 的模块地图和命令清单。

## 0. 三条总原则 `[采纳]`

1. **一个事实一个家**：权限名、URL、表名、命令只在一处定义，其他位置只能引用。
2. **先抄参考实现**：新代码先按 `demo/task` 的形状写，再谈抽象；不因"以后可能复用"提前分层。
3. **没跑过的不写结论**：验证结论必须能对上命令与退出码。

体量约束：编码规范总计 ≤ 60 条，每条一行。能进 `make` 门禁的优先脚本化，脚本管不到的才靠 review。超出 60 条时先删，不加长。

## 1. 编码规范

### 1.1 Java 分层与依赖

`[采纳]`

- 包结构 `com.lotus.bixi.<domain>.{controller,service,service.impl,mapper,entity,dto}`；有子域时再分层（如 `upms.demo.leave.*`）。
- 调用方向固定 `controller → service 接口 → impl → mapper`；controller 不直接调 mapper。
- 跨模块只依赖 `*-api` 下的 `api.service` 接口；禁止 `import ...api.feign.Remote*Service`（`scripts/verify-architecture.sh` 已卡）。
- 部署差异只允许出现在装配层：cloud 用 Feign 适配器，single 用本地适配器；`bixi-single` 不得出现 `controller/service/mapper/entity`（已卡）。
- 改动 pom、模块边界、Feign、API 契约后必须执行 `make architecture-check`。
- 不允许为单模写特判分支、localhost Feign 回环或复制一份业务实现。

`[拍板]` 是否引入 ArchUnit 之类编译期规则（多一个依赖，换来更早失败）。

### 1.2 命名

`[采纳]`

- 类后缀：`XxxController`、`XxxService`、`XxxServiceImpl`、`XxxMapper`；请求模型 `XxxDTO` / `XxxQuery`；响应模型 `XxxVO`；实体与表名对应且不加后缀（现有 `DemoTask`、`LeaveRequest`）。
- 权限串 `<domain>_<resource>_view|add|edit|del`，snake_case；后端 `@HasPermission`、`02_data.sql` 菜单按钮、前端 `v-auth` 三处**逐字一致**。
- URL 在模块内写 `/demo/task`，列表 `/page`、详情 `/details/{id}`，写操作 POST/PUT/DELETE 共用资源路径；`/admin` 前缀只出现在前端 API 层，由网关/Nginx 负责差异。
- `@SysLog` 标题写成"动作+资源"（`新增示例任务`），稳定到可被验收脚本断言；不用拼接变量。
- 数据库表 `<前缀>_<资源>`，字段 snake_case，`tenant_id / del_flag / create_* / update_*` 与全库保持一致。

### 1.3 异常与日志

`[采纳]`

- 统一返回 `R<T>`：成功 `R.ok(data)`，失败 `R.failed(msg)`；分页数据用 MyBatis-Plus `Page<T>`。
- Controller 不写 `try-catch`；业务校验失败抛 `CheckedException`，鉴权失败抛 `BixiDeniedException`，交给全局处理器转换。不新造平行异常体系。
- 禁止 `System.out`、`printStackTrace()`；使用 `@Slf4j`。
- 日志不得输出密码、token、密钥、完整手机号/邮箱；排查需要时打脱敏值或主键。
- 每个写接口必须有 `@SysLog`；分页与详情必须有 `@HasPermission("*_view")`。
- 捕获异常必须保留原始堆栈（`log.error("...", e)`），不允许 `e.getMessage()` 吞栈。

### 1.4 接口契约与 DTO/VO

`[采纳]`

- 入参用 Jakarta Validation（`@NotBlank/@Size/@Pattern` 等）+ Controller `@Valid`；提示语写中文，面向最终用户。
- 查询条件独立成 `XxxQuery`，不复用 Entity；可选条件用条件重载 `like(StrUtil.isNotBlank(x), ...)`，禁止拼恒真/恒假条件。
- 实体不出 `-biz`；需要跨模块传输时在 `*-api` 定义 DTO；展示用 VO 单独建，不往 Entity 里塞展示字段。
- 改字段、改路径、改权限名都算契约变更，必须在改动说明里写兼容性与双模影响。
- 新增接口同步更新 Swagger 注解（`@Tag` / `@Operation`），描述写中文。

### 1.5 Vue 前端

**目录** `[采纳]`

- API：`src/api/<domain>/<resource>.ts`，与后端 Controller 一一对应，导出 `fetchList / getObj / addObj / putObj / delObj`（参照 `src/api/demo/task.ts`）。
- 页面：`src/views/<domain>/<resource>/index.vue` + 同目录 `form.vue`；弹窗表单用 `defineAsyncComponent` 懒加载。
- 页面私有组件留在同目录；**被第二个页面复用**才上提到 `src/components`。
- 新增跨页面逻辑放 `src/hooks/useXxx.ts`，并补 `bixi-ui/tests/*.test.mjs`。
- 不新增平级顶层目录；不按 cloud/single 复制页面。

**组件与 hooks** `[采纳]`

- 一律 `<script setup lang="ts" name="demoTask">` + Composition API，不写 Options API。
- 列表用 `useTable`，提示用 `useMessage/useMessageBox`，字典用 `useDict`；不重写已有 hook 的能力。
- 表格必须具备：`v-loading`、分页、空态、`min-width` 列宽、操作列 `fixed="right"`。
- 表单必须具备：`rules` 校验、提交中禁用、失败提示。
- 新增第三方依赖或更换 UI 库属于 `[拍板]` 事项，需说明体积、替代方案与移除成本。

**权限** `[采纳]`

- 按钮级 `v-auth="'demo_task_add'"`；满足任一 `v-auths`；全部满足 `v-auth-all`（实现见 `bixi-ui/src/directive/authDirective.ts`）。
- 前端隐藏**不是**权限边界，后端注解才是；review 必查两边是否都写了。
- 已知文档漂移：`.docs/modules/bixi-ui/README.md` 写的是 `v-hasPermi / v-hasRole`，实际是 `v-auth / v-auths / v-auth-all`。照旧文档写新页面会直接失效，按第 2.5 节处置。

### 1.6 SQL 变更

`[采纳]`

- 新库初始化顺序固定 `01_schema → 02_data → 03_constraints → 04_indexes`，四层职责不混：建表（含主键、表内唯一键）、种子数据、外键/CHECK/额外唯一约束、性能索引。
- `01_schema.sql` 含 `DROP TABLE`，**禁止对任何有数据的库重放**；已有库只走迁移。
- 存量库改动只放 `bixi-project-documents/sql/migrations/YYYYMMDD_<topic>.sql`，只增不改；能写成可重复执行就写，不能则在校验里显式说明。
- 迁移文件名必须命中 `scripts/migrate-workflow-schema.sh` 的 scope 匹配词（`*workflow*`、`*flowable*`、`*reliable*`、`*demo_leave*`、`*idempotency*`）；否则 workflow scope 会静默跳过。新增后先 `bash scripts/migrate-workflow-schema.sh --list --scope workflow` 确认出现在清单里。
- 结构变更三处同步：`01_schema.sql`（新库）、`migrations/`（存量库）、`02_data.sql` + 对应迁移（菜单与按钮权限）。
- 索引进 `04_indexes.sql`，不写进建表语句；约束进 `03_constraints.sql`，不只写进建表。
- 不写库名、明文密码、个人绝对路径、环境地址；字符集 `utf8mb4`。

`[拍板]` 分模块脚本 `bixi.sql / bixi_ai.sql / bixi_workflow.sql / bixi_form.sql / bixi_gen.sql / bixi_job.sql` 与 01–04 内容重叠，是漂移来源（实测 `01_schema.sql` 有 67 个 `CREATE TABLE`，`sql/README.md` 写 64；`bixi.sql` 18 个，README 写 16）。选项：A 标注"历史快照，不再维护"；B 删除，只留 01–04 + migrations；C 由脚本从 01 生成只读快照。

## 2. 文档留存规范

### 2.1 目录归属 `[采纳]`

| 目录/文件 | 放什么 | 谁维护 |
| --- | --- | --- |
| `AGENTS.md`、`README.md` | 机器入口、人入口；命令变更必须同步 | 人工 |
| `.docs/0,1,2,5_CHANGELOG` | 索引、架构、能力矩阵、文档变更日志 | AI 维护，不手改 |
| `.docs/3_ROADMAP`、`4_DECISIONS`、`6_*`、`PROJECT_STATUS` | 路线图、ADR、基线、状态总账 | 人工（AI 只辅助排版） |
| `.docs/.chiwen.state.json` | 生成状态 | 禁止手改 |
| `bixi-project-documents/sql/` | 数据库唯一事实源 | 人工 |
| `bixi-project-documents/plans/` | 计划、设计、**本类草案** | 人工 |
| `bixi-project-documents/validation/` | 审计报告、可复核的验证结论 | 人工 |
| `test-evidence/<scope>-<YYYYMMDD>/` | 一次执行的原始证据 | 执行者 |
| `docs/superpowers/` | 历史 spec，只读 | 冻结 |

- 不新增平级文档根目录；新文档必须落上表之一。
- 判断标准：**能被代码推翻的**进 `bixi-project-documents` 或 `.docs`；**一次执行的输出**进 `test-evidence`。

### 2.2 命名 `[采纳]`

- 计划/审计：`YYYY-MM-DD-<主题>.md`（如 `2026-12-28-...`）。
- 证据目录：`<scope>-YYYYMMDD`，日期不加横线（与 `test-evidence/maintenance-20261111` 一致）。
- 主题用中文短语或小写英文短横线，同一目录内不混用。
- 原始输出保留 `.txt / .json / .gz` 原样，不改写成结论。

### 2.3 必须留存的四类记录 `[采纳]`

1. **决策**：`.docs/4_DECISIONS.md`，按现有 ADR 模板（状态 / 背景 / 决策 / 后果 / 日期）。只记难回退的选择，不记实现细节。
2. **变更**：commit message 用 Conventional Commits（现状 `fix(audit): ...`），body 写影响模块、契约/SQL 变更与证据路径。
3. **验收证据**：`test-evidence/<scope>-<date>/README.md`，必备四段——基线（仓库/分支/commit/工作树状态）、命令与退出码表、通过项与**未执行项**、已知限制与阻塞；引用同目录原始输出。
4. **审计报告**：`bixi-project-documents/validation/`，每条含 `文件路径:行号`、证据、影响面、优先级、责任角色（后端/前端/测试），并区分「确认 / 疑似 / 待验证」。

模板要点：证据不许只写"通过"；必须有 commit + 命令 + 退出码 + 关键输出摘录；未执行项必须显式列出，不允许留空。

### 2.4 不该进仓库的内容 `[采纳]`

- 已有规则：`.env`、构建产物（`target/`、`dist/`）、`node_modules/`、本地数据卷、`.trae/`、`.claude/`、`.tmp/`、个人 notepad。
- 追加：任何密钥/令牌/真实手机号；个人绝对路径（如 `/Users/...`）；完整运行日志与 >1MB 二进制；一次性调试脚本（放 `/tmp`，需要复用的进 `scripts/` 并配测试）。
- 坑位提醒：`.gitignore` 忽略了 `*.sh`，只放行 `scripts/`、`deploy/`、`bixi-ui/docker-build.sh`。新增脚本若放在 `bixi-project-documents/tools/` 之类位置会被静默忽略，**新脚本一律进 `scripts/`**。
- 坑位提醒：`.gitignore:134` 忽略整个 `docs/`，但 `docs/superpowers/` 下已有 9 个文件被跟踪且被 `README.md` 引用；在 `docs/` 下新增文件不会进 Git。见 Q6。

### 2.5 文档漂移处置 `[采纳]`

- 文档里的数字、清单、路径必须可验证：能生成就生成，不能生成就在 review 时对照命令输出。
- 发现漂移就地修正，commit body 注明"docs: 修正 X 与代码不一致"，不攒到"以后统一改"。
- 已知待修（不影响本规范起草，可列为独立小任务）：`.docs/modules/bixi-ui/README.md` 的权限指令名；`bixi-project-documents/sql/README.md` 的表数与分模块表数。

## 3. AI 辅助开发规则

### 3.1 每次改动必须附「改动包」`[采纳]`

四段缺一不算完成：

1. **变更说明**：意图、改动范围（模块/文件）、影响面（是否触及契约、SQL、权限）、回滚方式。
2. **关键 diff**：只给逻辑相关片段，≤200 行；纯格式化、生成代码给路径即可。
3. **验证证据**：命令 + 退出码 + 关键输出；共享行为必须给 cloud 与 single 两份，未跑要写"未执行 + 原因"。
4. **未完成项**：TODO、已知限制、需要人判断的点。

证据落盘到 `test-evidence/<scope>-<YYYYMMDD>/`，README 按 2.3 模板；临时日志不入库。

### 3.2 不直接推送 `[采纳]`

- AI 只在 `trae/*`、`ai/*` 分支提交；禁止直接 push `main`，禁止 `--force`，禁止 `--no-verify` 跳过钩子。
- 合并由人执行。人 review 最低清单：权限三处一致 / 写操作有 `@SysLog` / SQL 与迁移一致 / 双模证据存在 / 无密钥与个人路径泄漏 / 无本任务无关的顺带改动。
- 任务外的工作树改动不得顺带提交，也不得为了"干净"丢弃他人的未提交改动。

### 3.3 AI 参与标注 `[采纳]`

commit trailer 固定两行，标题仍用 Conventional Commits：

```text
feat(upms): add contract approval endpoint

AI-Assisted: Trae (DeepSeek-V4.1-Flash)
Reviewed-By: <Git 用户名>
Evidence: test-evidence/upms-20261228/
```

- squash 时保留 trailer；revert 时保留原作者信息。
- `Reviewed-By` 由执行合并的人在合并前补，不由 AI 代填。

`[拍板]` 是否加 CI 校验 trailer（否则只是约定）；备选或叠加手段：强制 `ai/` 分支前缀 + MR 标签。

### 3.4 可审计性 `[采纳]`

任何一次改动都要能回答三个问题：**谁改的**（分支 + trailer）、**改了什么**（diff + 变更说明）、**凭什么说验证过**（证据文件里的命令与退出码）。

- 不接受"AI 生成后人工重写，但结论沿用旧结论"；结论与命令必须对得上。
- 审计以证据文件与 CI 记录为准，不采信 MR 描述里的口头结论。

## 4. 最小落地路径

1. 定稿后落一份给人读的入口（`CONTRIBUTING.md` 或并入 `AGENTS.md`，见 Q1），正文引用本规范细项，不复制。
2. 零成本项立即做：修正权限指令文档漂移、SQL README 表数；把 3.1 的改动包模板贴进 MR 模板。
3. `[拍板]` 后才做：CI 校验 trailer、`make docs-check`（校验 ADR/证据必填段落）、证据自动归档。

## 5. 待拍板清单

| 编号 | 问题 | 选项 | 我的建议 |
| --- | --- | --- | --- |
| Q1 | 规范放哪 | A 新建根 `CONTRIBUTING.md`；B 并入 `AGENTS.md`；C 拆 `.docs/6_CODING_STANDARDS.md` | A（人读入口）+ `AGENTS.md` 保持机器入口并互相链接，避免三份并存 |
| Q2 | AI 标注机制 | A commit trailer；B 分支前缀 + MR 标签；C 两者都做 | C 的最轻版本：分支前缀 + trailer，暂不加 CI 校验 |
| Q3 | 双模验证是否强制 | A 全部改动都跑 cloud+single；B 分级：前端/文档级只跑 `frontend-ci`/静态检查，后端与契约级必须双模 | B（成本可控，且能守住真正的风险面） |
| Q4 | `test-evidence` 入库粒度 | A 全量入库；B 只入库 README + 摘要，原始日志走 CI artifacts；C 不入库 | B；当前 `.gz` 入库可保留但新增大日志不再提交 |
| Q5 | 分模块 `bixi_*.sql` | A 标历史快照；B 删除；C 生成只读快照 | A 先止血，稳定后再 B |
| Q6 | `docs/` 被 ignore 却已跟踪 | A 从 `.gitignore` 移除 `docs/` 并明确其为留存目录；B 迁移这 9 个文件到 `bixi-project-documents/` 后保持忽略；C 维持现状 | B（现状最易误导，且 `README.md` 已链接这些文件，需同步改链） |
| Q7 | ADR 形式 | A 单文件 `4_DECISIONS.md` 追加；B 每决策一文件 `decisions/ADR-xxx.md` | A，条目超过 ~10 条再拆 |
| Q8 | 是否加文档/提交门禁 | A 不加，靠 review；B 加最小校验（trailer 格式、证据必填段） | B，但只在 CI 的一次性 job 里，不阻塞主构建 |
| Q9 | 语言 | 文档中文；commit 英文；代码注释中文 | 按此执行，除非你想统一为英文 |

## 6. 与现有文档的关系

- `AGENTS.md` 仍是 AI 的强制契约；本规范不改变其任何条款，只补细节。
- `.docs/5_AI_DEVELOPMENT.md` 已有编码要点，本规范与其重叠处**以本规范为准并回写**，避免两处各说一套。
- 本文件是草案，不入 `.docs/` 知识体系，不改代码，不提交 Git。

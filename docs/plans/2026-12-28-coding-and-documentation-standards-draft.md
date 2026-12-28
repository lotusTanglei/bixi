# bixi 编码与文档留存规范（最终版）

> 状态：**最终版，2026-12-28 生效**，替代 v1/v2 草案。修改本规范走 ADR（`docs/adr/`），不直接改正文。
>
> 前提：项目未上线、无真实用户、个人项目。不背兼容包袱；目录、模块、SQL 组织可改，必要时整体重写。判断标准只有三条：**更简单、更正确、更可维护**。
>
> 入口：`CONTRIBUTING.md`（人读，本规范入口）· `AGENTS.md`（AI 契约）· `README.md`（怎么跑）。不出现第四份。

## 0. 原则与已定方向

### 0.1 原则

1. **约束优先于风格**：双模一套实现、依赖单向、权限边界在后端，不讨论。
2. **机制优先于人肉**：能脚本判定的不写"请注意"；判不了的才写条款。
3. **重写要有边界**：整体重写某模块前先给提案（范围、明确不做什么、验收、回滚），批准后执行。
4. **不为统一而统一**：`/page`、`/details/{id}`、`R<T>` 这类现有选择不违反简单性，保留；RESTful 纯度不是目标。
5. **语言**：文档、注释、界面文案中文；commit message 英文 Conventional Commits。

编码条款总量上限 50 条，每条一句话；超了就删。

### 0.2 已定方向

| 方向 | 结论 |
| --- | --- |
| 数据库演进 | **Flyway**：`sql/migrations/` 唯一手写目录，版本号严格递增，单一执行者 |
| 目录 | **`docs/` + 根 `sql/`**：删除 `docs/` 与 `bixi-project-documents/` |
| AI 留痕 | **分支前缀 + commit trailer 都做**，不设 CI 强制校验 |

## 1. 现有约定：继承与丢弃

| 现有做法 | 判定 | 处置 |
| --- | --- | --- |
| cloud/single 共用同一套 Controller/Service/Mapper/前端，部署入口只做组合 | 继承 | 不可协商 |
| 依赖方向 `部署入口 → 业务实现 → api 契约/common`，由 `scripts/verify-architecture.sh` 守 | 继承 | 新规则继续加进这个脚本 |
| 权限串 `<domain>_<resource>_view/add/edit/del` + `@HasPermission` + `v-auth` | 继承 | "三处对齐"改为脚本校验（S3） |
| 每个写操作 `@SysLog`，标题可被断言 | 继承 | 保留 |
| `R<T>`、MyBatis-Plus `Page`、Jakarta Validation | 继承 | 保留 |
| `api/dto/entity` 分包，`Query/DTO/VO` 与 Entity 分离 | 继承 | 保留 |
| `useTable / useMessage / useDict` + `views/<domain>/<resource>/{index,form}.vue` | 继承 | 保留 |
| `demo/task` 作为唯一参考实现 | 继承，位置改 | 从 `bixi-upms-biz` 迁出为独立示例模块（S4） |
| `01→02→03→04` 由 compose 挂载按文件名顺序初始化 | 丢弃 | 由 Flyway 的 V1–V4 承担（S2） |
| `migrations/` + 日期文件名 + `*workflow*` 通配选文件的自研 runner | 丢弃 | Flyway 接管，删除 runner 与 make 目标（S2） |
| `bixi.sql / bixi_ai.sql / bixi_workflow.sql / bixi_form.sql / bixi_gen.sql / bixi_job.sql` | 丢弃 | 与 01 重复且已漂移（01 实测 67 个 `CREATE TABLE`，`sql/README.md` 写 64；`bixi.sql` 18 vs 16）。S1 |
| `docs/` 中 chiwen 自动生成的 `0_INDEX / 1_ARCHITECTURE / 2_CAPABILITIES / 5_CHANGELOG` | 丢弃 | 自动生成≠可验证：已出现 `v-hasPermi/v-hasRole`（实际 `v-auth/v-auths/v-auth-all`）与表数错误。S1 |
| `docs/` 与 `bixi-project-documents/` 双文档树 | 丢弃 | 合并进 `docs/`（S1） |
| `.gitignore` 忽略 `docs/`，但该目录 9 个文件已被跟踪且被根 README 链接 | 丢弃 | 新 `docs/` 全量跟踪（S1） |
| `bixi-ui/src/views/acceptance/*` + `sql/generated/acceptance_*_menu.sql` | 丢弃 | 验收脚手架混进产品 UI 与种子数据（S0） |
| `bixi-ui/src/main.js`、`components/HelloWorld.vue` | 丢弃 | 脚手架残留：`index.html:26` 加载 `main.ts`；HelloWorld 无引用（S0） |
| `bixi-common-seata` | 丢弃 | 全仓无 `@GlobalTransactional`、无任何 pom 引用（S0） |
| `test-evidence/**` 的 `.gz` 原始日志入库 | 部分继承 | 只留 README 摘要与关键输出（S1） |
| `monitor/generator/quartz` 扁平，`ai/upms/workflow` 拆 api/biz | 保留并立规则 | 拆 api 的唯一理由是"别的模块要调用"，不是对称美观 |

## 2. 编码规范

### 2.1 Java 分层与依赖

1. 包结构 `com.lotus.bixi.<domain>.{controller,service,service.impl,mapper,entity,dto}`；子域再分包。
2. 调用方向 `controller → service 接口 → impl → mapper`；controller 不碰 mapper。
3. 跨模块只依赖 `*-api` 的 `api.service` 接口；禁止 import `Remote*Service`。
4. 部署差异只在装配层（cloud=Feign，single=本地适配器）；`bixi-single` 不得出现 controller/service/mapper/entity。
5. 只有被其他模块调用才拆 `-api/-biz`，否则单模块扁平。
6. 事务边界在 service impl；controller 不加 `@Transactional`。
7. 不跨模块直接查对方表，包括只读 join。
8. 改 pom / 模块 / Feign / 契约后必须 `make architecture-check`。

### 2.2 命名

1. 类后缀 `XxxController / XxxService / XxxServiceImpl / XxxMapper`；入参 `XxxDTO`、查询 `XxxQuery`、出参 `XxxVO`；实体与表对应、不加后缀。
2. 权限串 snake_case 四段式；后端不写裸字符串，统一引用 `<Domain>Permissions` 常量。
3. URL 用模块内相对路径：`GET /demo/task/page`、`GET /demo/task/details/{id}`、写操作 POST/PUT/DELETE 同资源路径；`/admin` 只在前端 API 层出现。
4. `@SysLog` 标题 = 中文「动作+资源」，不拼变量。
5. 表名 `<前缀>_<资源>`，字段 snake_case；`tenant_id / del_flag / create_* / update_*` 全库一致。

### 2.3 异常与日志

1. 统一 `R<T>`；分页用 `Page<T>`。
2. 业务异常只有两类：`BixiDeniedException`（拒绝）、`CheckedException`（校验失败），由全局处理器转换；不新造第三套。
3. 错误码引用 `ErrorCodes`，不写裸数字。
4. Controller 不写 `try-catch`；捕获必须保留堆栈 `log.error("...", e)`。
5. 禁止 `System.out` / `printStackTrace()`；用 `@Slf4j`。
6. 日志禁止输出密码、token、密钥、完整手机号/邮箱。

### 2.4 接口契约与 DTO/VO

1. 入参一律 Jakarta Validation + `@Valid`，提示语中文、面向用户。
2. 查询条件独立成 `XxxQuery`，不复用 Entity；可选条件用条件重载，禁止拼恒真/恒假条件。
3. 实体不出 `-biz`；跨模块传输用 `*-api` DTO；展示用 VO 单独建。
4. 改字段/路径/权限名算契约变更，必须写影响面与双模验证结论。
5. 新接口同步 `@Tag`/`@Operation`，描述中文。

### 2.5 Vue 前端

1. `src/api/<domain>/<resource>.ts` 与后端 Controller 一一对应，导出 `fetchList / getObj / addObj / putObj / delObj`。
2. 页面 `src/views/<domain>/<resource>/{index.vue,form.vue}`，弹窗表单 `defineAsyncComponent`。
3. 页面私有组件留同目录；第二个页面复用才上提 `src/components`。
4. 跨页面逻辑放 `src/hooks/useXxx.ts`，并补 `bixi-ui/tests/*.test.mjs`。
5. 一律 `<script setup lang="ts" name="xxx">`，不写 Options API；`tsconfig` 保持 `strict: true`。
6. 列表用 `useTable`，提示用 `useMessage/useMessageBox`，字典用 `useDict`；不重写已有 hook。
7. 表格必须有 `v-loading`、分页、空态、`min-width` 列宽、操作列 `fixed="right"`。
8. 表单必须有 `rules`、提交中禁用、失败提示。
9. 权限指令固定 `v-auth / v-auths / v-auth-all`，文档与代码同步。
10. 前端隐藏不是边界，后端注解才是；review 查两边。
11. 新依赖或换 UI 库属重大变更，先给替代方案与移除成本。

### 2.6 SQL 与数据库演进（Flyway）

1. **唯一事实源**：`sql/migrations/`。根目录不再有 `01–04` 顶层脚本、不再有分模块 `bixi*.sql`。
2. 版本文件命名 `V<序号>__<snake_case_描述>.sql`（双下划线），序号从 1 连续递增，不复用、不回填、不跳号。
3. 基线由现有四层整理而来，保持可读拆分：`V1__schema.sql`（建表与表内主键/唯一键）、`V2__seed.sql`（菜单、权限、字典等种子）、`V3__constraints.sql`（外键、CHECK、额外唯一约束）、`V4__indexes.sql`（性能索引）。之后每次变更单独新增 `V5__...`。
4. **只前滚**：Flyway 社区版无 undo；回滚靠数据库备份或新增修复版本，不手改已执行文件（checksum 会失败）。
5. 单一执行者：cloud 中仅 `bixi-upms` 执行迁移，其他服务 `spring.flyway.enabled=false`；single 由 `bixi-single` 执行。禁止多服务并发迁移。
6. 迁移文件构建时复制进执行者 classpath（`db/migration`），Git 中只有根 `sql/migrations/` 一份，不出现第二份拷贝。
7. 新库与存量库都靠 Flyway 收敛，不再有"初始化脚本 vs 增量脚本"两套路径；测试环境一律用一次性新库，禁止对共享库重放基线。
8. 运行期密钥不进 `V*.sql`；密钥注入与迁移分离，迁移只负责结构与静态种子。
9. 结构变更三处同步：`V*.sql`、菜单/权限种子（`V2` 或新版本）、对应的 `docs/` 记录（如涉及决策）。
10. 不写库名、明文密码、个人绝对路径、环境地址；字符集 `utf8mb4`；表清单由脚本从迁移生成，不手写数字。
11. 依赖：`flyway-core` + `flyway-mysql`，版本交给 Spring Boot BOM；不锁自定义版本。
12. 索引单独版本文件，不塞进建表；约束单独版本文件，不散落在业务迁移里。

### 2.7 重写规则

1. 允许整体重写单模块，但先提交提案：现状问题、目标边界、**明确不做什么**、验收（双模 + 黑盒 + 证据）、回滚。
2. 重写不顺带改无关模块，不为"顺手统一"扩大范围。
3. 完成后旧实现、旧脚本、旧文档一并删除，不留兼容层与过渡目录。

## 3. 文档留存规范

### 3.1 目录（最终形态）

```text
README.md           怎么跑
CONTRIBUTING.md     怎么改（本规范入口）
AGENTS.md           AI 契约
docs/
  adr/              每决策一个文件 NNNN-<标题>.md
  plans/            计划、设计、规范草案（含历史 spec 归档 plans/archive/）
  audits/           审计报告
  evidence/         <YYYYMMDD>-<scope>/README.md + 关键输出摘录
sql/
  migrations/       Flyway 唯一手写目录
  README.md         表清单（脚本生成）与迁移说明
```

- 文档树只有 `docs/` 与根 `sql/`；旧的 `.docs/` 已并入 `docs/`，`bixi-project-documents/` 只剩 `sql/`（S1 暂留），`docs/superpowers/` 已迁入 `docs/plans/archive/`。
- 归属判断：能被代码推翻的进 `docs/`；一次执行的输出进 `docs/evidence/`；schema 与种子进 `sql/`。

### 3.2 命名

1. 计划/审计：`YYYY-MM-DD-<主题>.md`。
2. ADR：`NNNN-<kebab-title>.md`，四位序号只增不改；被取代在文首写 `Superseded by NNNN`。
3. 证据目录：`docs/evidence/<YYYYMMDD>-<scope>/`，日期无横线。
4. 迁移：`V<序号>__<snake_case>.sql`（见 2.6）。

### 3.3 必须留存的四类记录

1. **决策**：`docs/adr/NNNN-*.md`，含 状态 / 背景 / 决策 / 后果 / 日期。只记难回退的选择。
2. **变更**：commit message 用 Conventional Commits；body 写影响模块、契约与 SQL 变更、证据路径。
3. **验收证据**：`docs/evidence/<date>-<scope>/README.md`，必备四段——基线（分支 + commit + 工作树状态）、命令与退出码表、通过项与**未执行项**、已知限制。原始日志不入库，只贴关键输出。
4. **审计报告**：`docs/audits/`，每条含 `文件路径:行号`、证据、影响面、优先级、责任角色，并区分「确认 / 疑似 / 待验证」。

底线：不许只写"已通过"；必须有 commit、命令、退出码、输出摘录；未执行项必须显式列出。

### 3.4 文档可验证性

1. 数字、清单、路径必须可复查：能由脚本生成的由脚本生成（如表数），不能的写明获取命令。
2. 发现与代码不一致就地修正，commit body 注明 `docs: 修正 X 与代码不一致`，不攒批。
3. 不再引入"AI 自动生成整篇架构文档"的机制；生成物只作草稿，定稿必须人工核对。

### 3.5 不入库

1. `.env`、`target/`、`dist/`、`node_modules/`、本地数据卷、`.trae/`、`.claude/`、`.tmp/`、个人 notepad。
2. 密钥/令牌/真实手机号；个人绝对路径（`/Users/...`）；完整运行日志与 >1MB 二进制；一次性调试脚本（放 `/tmp`，要复用的进 `scripts/` 并配测试）。
3. 新脚本一律进 `scripts/`，并修正 `.gitignore` 中"`scripts/`、`deploy/` 之外 `*.sh` 被静默忽略"的规则。

## 4. AI 辅助开发规则

### 4.1 改动包（每次必附，缺一不算完成）

1. **变更说明**：意图、范围（模块/文件）、影响面（契约 / SQL / 权限）、回滚方式。
2. **关键 diff**：逻辑相关片段 ≤200 行；纯格式化与生成代码给路径。
3. **验证证据**：命令 + 退出码 + 关键输出。触及契约、SQL、权限或共享业务时，必须给 cloud 与 single 两份；未跑写明"未执行 + 原因"。
4. **未完成项**：TODO、已知限制、需要人判断的点。

### 4.2 分支与合并

1. AI 只在 `ai/*`、`trae/*` 分支提交；禁止直接 push `main`、禁止 `--force`、禁止 `--no-verify`。
2. 合并由人执行。review 最低清单：权限三处一致 / 写操作有 `@SysLog` / SQL 与迁移版本一致 / 双模证据存在 / 无密钥与个人路径 / 无范围外改动。
3. 任务外的未提交改动不得顺带提交，也不得为"干净"丢弃他人改动。

### 4.3 AI 参与标注（已定：分支前缀 + trailer）

1. 分支名 `ai/<topic>` 或 `trae/<topic>`；主题小写短横线。
2. commit 末尾固定 trailer，标题仍为 Conventional Commits：

```text
feat(upms): add contract approval endpoint

AI-Assisted: Trae (DeepSeek-V4.1-Flash)
Reviewed-By: <Git 用户名>
Evidence: docs/evidence/20261228-upms/
```

3. `Reviewed-By` 由合并人补，AI 不代填；squash 保留 trailer，revert 保留原作者信息。
4. 不设 CI 强制校验；缺失 trailer 视为 review 未完成，由合并在合并前补齐。

### 4.4 可审计性

1. 任何改动都能回答三问：谁改的（分支 + trailer）、改了什么（diff + 说明）、凭什么说验证过（证据文件）。
2. 不接受"AI 写完人工改写但沿用旧结论"；结论必须与命令对得上。
3. 审计以证据文件与 CI 记录为准，不采信 MR 描述里的口头结论。

## 5. 配套重构执行顺序

依赖关系：S0 可与 S1 并行；S2 必须在 S1 之后（路径引用一次改完再切迁移）；S3 依赖 S1（文档路径）与 S2（表清单来源）；S4 独立，最后做。每个阶段单独提交、单独验证，不混在一起。

### S0 止血：删死代码与死模块（可立即做，风险最低）

1. 删除 `bixi-common-seata` 模块及 reactor 声明。
2. 删除 `bixi-ui/src/main.js`、`bixi-ui/src/components/HelloWorld.vue`。
3. 删除 `bixi-ui/src/views/acceptance/*` 与 `sql/generated/acceptance_*_menu.sql`，验收改用一次性数据，不进产品 UI 与种子。
4. 创建根 `CONTRIBUTING.md`：正文即本规范（第 5、6 节改为链接到 `docs/plans/`），`README.md` 与 `AGENTS.md` 各加一行指向它。
5. 验证：`make backend-cloud-ci`、`make backend-single-ci`、`make frontend-ci`、`make verify-cloud`、`make verify-single`。

### S1 目录搬迁：docs/ + sql/（先搬不改语义）

1. 新建 `docs/{adr,plans,audits,evidence}`；按第 6 节映射表迁移 `docs/` 与 `bixi-project-documents/`。
2. `sql/` 上提到根：暂时保留 `sql/01–04` 与 `sql/migrations/`（原文件不动），只改 compose 挂载的 5 行路径；S2 再转换版本号。
3. 删除 6 个分模块 `bixi*.sql`；修正 `sql/README.md` 的表数与引用（表数改由脚本生成）。
4. `docs/5_AI_DEVELOPMENT.md` 的有效条款并入 `CONTRIBUTING.md` 与 `AGENTS.md` 后删除该文件。
5. 修正 `.gitignore`：跟踪 `docs/`，放开必要脚本；删除 `docs/`、`bixi-project-documents/` 目录。
6. 更新全部引用：`compose.yaml` 挂载、`deploy/`、`scripts/`、`.gitlab-ci.yml`、`README.md`、`AGENTS.md`、`CONTRIBUTING.md`。
7. 验证：`make doctor`、双模启动与 `verify-*`、`grep` 确认无残留旧路径、README 无失效链接。

### S2 Flyway 接管（S1 之后）

1. 引入 `flyway-core` + `flyway-mysql`；执行者定为 `bixi-upms`（cloud）与 `bixi-single`。
2. 由现有四层生成 `V1__schema.sql / V2__seed.sql / V3__constraints.sql / V4__indexes.sql`。
3. 逐个核对 49 个历史迁移的结构与菜单变更是否已包含在基线；已包含则丢弃，未包含的并入对应基线文件；不保留历史迁移链（未上线，无已部署库需要兼容）。
4. 移除 compose 的 `01–04` initdb 挂载；`05_runtime_secrets.sh` 只保留密钥职责，或改为应用启动时注入，密钥不进 `V*.sql`。
5. 删除 `scripts/migrate-workflow-schema.sh`、`make workflow-schema-migrate / phase2-schema-migrate / phase2-migration-list` 及测试。
6. 验证：空库全量迁移成功；二次启动 `validate` 通过；双模 `verify-*` 通过；错误版本号场景脚本会失败。

### S3 防漂移（S2 之后，可分批）

1. 权限一致性校验：`@HasPermission` 常量值 = 种子数据 = 前端 `v-auth` 字面量，接入 CI。
2. 表清单生成：`sql/README.md` 的表数与清单由脚本从迁移生成，不再手写。
3. 文档数字校验：关键数字（表数、模块数）断言，故意改错必须失败。

### S4 结构性优化（最后做，独立提案）

1. `demo`（含 `demo.leave`）从 `bixi-upms-biz` 迁出为独立示例模块。
2. 评估合并低频 `bixi-common-*` 模块（按"是否被两个以上模块使用"判定）。

## 6. 文档迁移映射

| 原路径（S1 前） | 当前去向 |
| --- | --- |
| `.docs/4_DECISIONS.md` | 现为 `docs/4_DECISIONS.md`；后续拆成 `docs/adr/0001-*.md` |
| `.docs/3_ROADMAP.md` | 现为 `docs/3_ROADMAP.md` |
| `.docs/6_RELEASE_BASELINE.md`、`7_MAIN_INTEGRATION.md`、`RELEASE_1_0_0_LEDGER.md`、`PROJECT_STATUS.md` | 现位于 `docs/` |
| `.docs/BLACKBOX_TEST_PLAN.md`、`COMPATIBILITY_MATRIX.md`、`EXTENSION_DECISION_GATE.md`、`PHASE_1B_DESIGN.md` | 现位于 `docs/`；过期的直接删 |
| `.docs/workflow/`、`security/`、`generator/`、`quartz/`、`notification/`、`modules/` | 现位于 `docs/`；纯进度流水后续删除 |
| `.docs/0_INDEX.md`、`1_ARCHITECTURE.md`、`2_CAPABILITIES.md`、`5_CHANGELOG.md`、`.chiwen.state.json` | 现位于 `docs/`，作为生成物保留，后续清理 |
| `.docs/5_AI_DEVELOPMENT.md` | 现为 `docs/5_AI_DEVELOPMENT.md`；有效条款并入 `CONTRIBUTING.md` / `AGENTS.md` 后删除 |
| `.docs/users/` | 现为 `docs/users/`；个人空间不入库 |
| `bixi-project-documents/plans/*.md` | `docs/plans/` |
| `bixi-project-documents/validation/*.md` | `docs/audits/` |
| `bixi-project-documents/tools/start-tools.sh` | `scripts/start-tools.sh` |
| `bixi-project-documents/sql/{01..04,migrations}` | `sql/`（S1 原样搬迁），S2 再转为 `sql/migrations/V1..V4` 与后续版本 |
| `bixi-project-documents/sql/DATABASE.md`、`DATA_DICTIONARY.md` | 合并为 `sql/README.md` 的表清单与说明 |
| `docs/superpowers/{specs,plans}` | `docs/plans/archive/` |
| `test-evidence/<scope>-<date>/` | `docs/evidence/<date>-<scope>/`，只留 README 与关键输出 |

## 7. 生效与维护

1. 本规范生效后，新增代码与文档按本规范执行；存量在对应重构阶段（S0–S4）收敛。
2. 规范本身变更走 ADR；ADR 通过后更新本文件并提升版本号（如 `最终版 v1.1`）。
3. 条款与 `AGENTS.md` 冲突时以本规范为准，并同步回写 `AGENTS.md`。
4. 本文档是规范正文，不是代码；不随代码一起"顺手改"，只通过 ADR 变更。

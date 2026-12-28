# bixi 编码与文档留存规范 v2（待定稿）

> 前提：项目**未上线、无真实用户、个人项目**。在用户明确要求前不背兼容包袱；目录、模块、SQL 组织都可以改，必要时整体重写。判断标准只有三条：**更简单、更正确、更可维护**。
>
> 本文替代 v1 草案。v1 中「现有代码就是这样」的理由全部重新审过，不再作为保留依据。
>
> 已定：规范落 **根目录 `CONTRIBUTING.md`**，`AGENTS.md` 保持机器入口，两者互相链接，不出现第三份。
>
> 待定：第 5 节的 A / B / C 三项。其余条款直接生效。

## 0. 取舍原则

1. **约束优先于风格**：双模一套实现、依赖单向、权限在后端，这些是产品约束，不讨论。
2. **机制优先于人肉**：能用脚本或 CI 判定的，不写进"请注意"；判不了的才写条款。
3. **重写要有边界**：整体重写某一模块前必须先给提案（范围、不做什么、验收方式、回滚），批准后执行；不允许边写边扩大范围。
4. **不为了统一而统一**：`/page`、`/details/{id}` 这类现有契约不违反简单性，保留；RESTful 纯度不是目标。
5. **语言**：文档、代码注释、界面文案用中文；commit message 用英文 Conventional Commits。

体量上限：编码规范 ≤ 50 条，每条一句话。超了就删，不加长。

## 1. 现有约定：继承什么、丢掉什么

| 现有做法 | 判定 | 处置 |
| --- | --- | --- |
| cloud/single 共用同一套 Controller/Service/Mapper/前端，部署入口只做组合 | **继承** | 不可协商 |
| 依赖方向 `部署入口 → 业务实现 → api 契约/common`，由 `scripts/verify-architecture.sh` 守 | **继承** | 新规则继续往这个脚本里加 |
| 权限串 `<domain>_<resource>_view/add/edit/del` + `@HasPermission` + `v-auth` | **继承** | 但把"三处人工对齐"改成脚本校验（P2-1） |
| 每个写操作 `@SysLog`，标题可被断言 | **继承** | 保留 |
| `R<T>` 统一返回、MyBatis-Plus `Page`、Jakarta Validation | **继承** | 保留 |
| `demo/task` 作为唯一参考实现 | **继承（位置要改）** | 它现在寄生在 `bixi-upms-biz/.../demo`，应独立成模块（P1-1） |
| `api/dto/entity` 分包，`Query/DTO/VO` 与 Entity 分离 | **继承** | 保留 |
| `useTable / useMessage / useDict` + `views/<domain>/<resource>/{index,form}.vue` | **继承** | 保留 |
| `01→02→03→04` 由 compose 挂载按文件名顺序初始化（`compose.yaml:81-85`） | **部分继承** | 新库可用；作为唯一增量机制不合格，见决策 A |
| `migrations/` + 日期文件名 + 靠 `*workflow*`/`*phase2*` 通配选文件的 runner | **丢弃** | 通配选文件、双 scope、人工 confirm 变量三重耦合；见决策 A |
| `bixi.sql / bixi_ai.sql / bixi_workflow.sql / bixi_form.sql / bixi_gen.sql / bixi_job.sql` | **丢弃** | 与 01 重复且已漂移（01 实测 67 张 `CREATE TABLE`，`sql/README.md` 写 64；`bixi.sql` 18 张，README 写 16）。P0-1 |
| `.docs/` 里 chiwen 自动生成的 `0_INDEX / 1_ARCHITECTURE / 2_CAPABILITIES / 5_CHANGELOG` | **丢弃** | 自动生成≠可验证：已出现 `v-hasPermi/v-hasRole`（实际是 `v-auth/v-auths/v-auth-all`）、表数错误 |
| `.docs/` 与 `bixi-project-documents/` 两套文档树 | **丢弃** | 合成一套，见决策 B |
| `.gitignore` 忽略 `docs/`，但该目录下 9 个文件已被跟踪且被根 README 链接 | **丢弃** | 规则与实际冲突，新人新增文件不会进 Git |
| `bixi-ui/src/views/acceptance/*` + `sql/generated/acceptance_*_menu.sql` | **丢弃** | 验收脚手架混进产品 UI 与种子数据。P0-4 |
| `bixi-ui/src/main.js`、`bixi-ui/src/components/HelloWorld.vue` | **丢弃** | 脚手架残留：`index.html:26` 加载的是 `main.ts`；`HelloWorld.vue` 无引用。P0-3 |
| `bixi-common-seata` | **丢弃** | 全仓无 `@GlobalTransactional`、无任何 pom 引用，纯死模块。P0-2 |
| `test-evidence/**` 里的 `.gz` 原始日志入库 | **部分继承** | 只入库 README 摘要 + 关键输出，原始大日志不入库（P2-3） |
| `monitor/generator/quartz` 是扁平模块，`ai/upms/workflow` 才拆 api/biz | **保留并立规则** | 拆 api 的唯一理由是"别的模块要调用"，不是对称美观 |

## 2. 编码规范

### 2.1 Java 分层与依赖

1. 包结构 `com.lotus.bixi.<domain>.{controller,service,service.impl,mapper,entity,dto}`；子域再分包（`upms.leave.*`）。
2. 调用方向 `controller → service 接口 → impl → mapper`；controller 不碰 mapper。
3. 跨模块只能依赖 `*-api` 的 `api.service` 接口；禁止 import `Remote*Service`。
4. 部署差异只出现在装配层（cloud=Feign，single=本地适配器）；`bixi-single` 不得出现 controller/service/mapper/entity。
5. 只有"被其他模块调用"才拆 `-api/-biz`；否则单模块扁平。
6. 事务边界在 service impl；controller 不加 `@Transactional`。
7. 不跨模块直接查对方表，包括"只读 join"。
8. 改 pom / 模块 / Feign / 契约后必须 `make architecture-check`。

### 2.2 命名

1. 类后缀：`XxxController / XxxService / XxxServiceImpl / XxxMapper`；入参 `XxxDTO`、查询 `XxxQuery`、出参 `XxxVO`；实体与表对应、不加后缀。
2. 权限串 snake_case，四段式 `view/add/edit/del`；**后端不得写裸字符串**，统一引用 `<Domain>Permissions` 常量。
3. URL 模块内相对路径：列表 `GET /demo/task/page`、详情 `GET /demo/task/details/{id}`、写操作 POST/PUT/DELETE 同资源路径；`/admin` 前缀只在前端 API 层出现。
4. `@SysLog` 标题 = 中文「动作+资源」（`新增示例任务`），不拼变量。
5. 表名 `<前缀>_<资源>`，字段 snake_case；`tenant_id / del_flag / create_* / update_*` 全库一致。

### 2.3 异常与日志

1. 统一 `R<T>`：成功 `R.ok(data)`，失败 `R.failed(msg)`；分页用 `Page<T>`。
2. 业务异常只有两类：`BixiDeniedException`（拒绝）与 `CheckedException`（校验失败），都由全局处理器转换；不新造第三套异常体系。
3. 错误码引用 `ErrorCodes`，不在业务代码里写裸数字。
4. Controller 不写 `try-catch`；捕获必须保留堆栈 `log.error("...", e)`。
5. 禁止 `System.out` / `printStackTrace()`；用 `@Slf4j`。
6. 日志禁止输出密码、token、密钥、完整手机号/邮箱。

### 2.4 接口契约与 DTO/VO

1. 入参一律 Jakarta Validation + `@Valid`，提示语写中文、面向用户。
2. 查询条件独立成 `XxxQuery`，不复用 Entity；可选条件用条件重载，禁止拼恒真/恒假条件。
3. 实体不出 `-biz`；跨模块传输用 `*-api` 的 DTO；展示用 VO 单独建。
4. 改字段/路径/权限名都算契约变更，必须写影响面与双模验证结论。
5. 新接口同步 `@Tag`/`@Operation`，描述中文。

### 2.5 Vue 前端

1. `src/api/<domain>/<resource>.ts` 与后端 Controller 一一对应，导出 `fetchList / getObj / addObj / putObj / delObj`。
2. 页面 `src/views/<domain>/<resource>/{index.vue,form.vue}`；弹窗表单 `defineAsyncComponent`。
3. 页面私有组件留在同目录；**第二个页面复用**才上提 `src/components`。
4. 跨页面逻辑放 `src/hooks/useXxx.ts`，并补 `bixi-ui/tests/*.test.mjs`。
5. 一律 `<script setup lang="ts" name="xxx">`，不写 Options API；`tsconfig` 保持 `strict: true`。
6. 列表用 `useTable`，提示用 `useMessage/useMessageBox`，字典用 `useDict`；不重写已有 hook。
7. 表格必须有 `v-loading`、分页、空态、`min-width` 列宽、操作列 `fixed="right"`。
8. 表单必须有 `rules`、提交中禁用、失败提示。
9. 权限指令固定为 `v-auth / v-auths / v-auth-all`（`src/directive/authDirective.ts`），文档与代码必须同步。
10. 前端隐藏不是边界，后端注解才是；review 查两边。
11. 新增第三方依赖或换 UI 库属于重大变更，需先给替代方案与移除成本。

### 2.6 SQL 与结构变更

1. **唯一事实源**：新库初始化 + 增量迁移；`bixi*.sql` 分模块脚本删除，不再维护。
2. 新库初始化仍为四层，职责不混：建表（含主键、表内唯一键）→ 种子/菜单/权限 → 外键与 CHECK → 性能索引。
3. `01_schema.sql` 含 `DROP TABLE`，禁止对任何有数据的库重放；测试环境一律用一次性新库。
4. 存量库改动只放 `migrations/`，只增不改；同日多变更按执行顺序编号（`20261228_01_...`）。
5. 结构变更至少三处同步：建表脚本、迁移脚本、菜单/权限种子数据。
6. 索引写 `04_indexes.sql`，不塞进建表；约束写 `03_constraints.sql`。
7. 不写库名、明文密码、个人绝对路径、环境地址；字符集 `utf8mb4`。
8. 迁移机制本身的替换见决策 A；在 A 落地前，文件名必须命中 runner 的 scope 匹配词，且先用 `--list` 确认进入清单。

### 2.7 重写规则

1. 允许整体重写单个模块，但必须先提交提案：现状问题、目标边界、**明确不做什么**、验收方式（双模 + 黑盒 + 证据）、回滚方式。
2. 重写不得顺带改无关模块；不得为了"顺手统一"扩大范围。
3. 重写完成后，旧实现与相关文档/脚本一并删除，不留"兼容层""过渡目录"。

## 3. 文档留存规范

### 3.1 目录（目标形态，见决策 B）

```text
docs/
  adr/          每决策一个文件：NNNN-<标题>.md
  plans/        计划、设计、规范草案
  audits/       审计报告
  evidence/     <YYYYMMDD>-<scope>/README.md + 关键输出
sql/            建表、种子、约束、索引、migrations（与 docs 分离：schema 不是文档）
```

- 一套文档树，不再有 `.docs/` 与 `bixi-project-documents/` 双轨。
- 根目录只保留三个入口：`README.md`（怎么跑）、`CONTRIBUTING.md`（怎么改）、`AGENTS.md`（AI 契约）。
- 判断归属：**能被代码推翻的**进 `docs/`；**一次执行的输出**进 `docs/evidence/`；**schema 与种子**进 `sql/`。

### 3.2 命名

- 计划/审计：`YYYY-MM-DD-<主题>.md`。
- ADR：`NNNN-<kebab-title>.md`，四位序号，只增不改；被取代时在文首写 `Superseded by NNNN`。
- 证据：`docs/evidence/<YYYYMMDD>-<scope>/`，日期无横线。

### 3.3 必须留存的四类记录

1. **决策**：`docs/adr/NNNN-*.md`，含 状态 / 背景 / 决策 / 后果 / 日期。只记难回退的选择。
2. **变更**：commit message 用 Conventional Commits（现状 `fix(audit): ...` 合格）；body 写影响模块、契约与 SQL 变更、证据路径。
3. **验收证据**：`docs/evidence/<date>-<scope>/README.md`，必备四段——基线（分支 + commit + 工作树状态）、命令与退出码表、通过项与**未执行项**、已知限制。原始日志不入库，只贴关键输出摘录。
4. **审计报告**：`docs/audits/`，每条含 `文件路径:行号`、证据、影响面、优先级、责任角色，并区分「确认 / 疑似 / 待验证」。

模板底线：不许只写"已通过"；必须有 commit、命令、退出码、输出摘录；未执行项必须显式列出。

### 3.4 文档可验证性

- 文档里的数字、清单、路径必须能复查：能由脚本生成的由脚本生成，不能的写明获取命令。
- 发现与代码不一致，就地修正，commit body 注明 `docs: 修正 X 与代码不一致`；不攒批。
- 禁止再引入"AI 自动生成整篇架构文档"的机制；生成物只做草稿，定稿必须人工核对。

### 3.5 不入库

- 已有：`.env`、`target/`、`dist/`、`node_modules/`、本地数据卷、`.trae/`、`.claude/`、`.tmp/`、个人 notepad。
- 追加：密钥/令牌/真实手机号；个人绝对路径（`/Users/...`）；完整运行日志与 >1MB 二进制；一次性调试脚本（放 `/tmp`，要复用的进 `scripts/` 并配测试）。
- `.gitignore` 现状会把 `scripts/`、`deploy/` 之外的 `*.sh` 静默忽略；新脚本一律进 `scripts/`，并修正这条规则（P2-3）。

## 4. AI 辅助开发规则

### 4.1 改动包（每次必附，缺一不算完成）

1. **变更说明**：意图、范围（模块/文件）、影响面（契约 / SQL / 权限）、回滚方式。
2. **关键 diff**：逻辑相关片段 ≤200 行；纯格式化与生成代码给路径。
3. **验证证据**：命令 + 退出码 + 关键输出。触及契约、SQL、权限或共享业务时，必须给 cloud 与 single 两份；未跑写明"未执行 + 原因"。
4. **未完成项**：TODO、已知限制、需要人判断的点。

### 4.2 分支与合并

- AI 只在 `trae/*`、`ai/*` 分支提交；禁止直接 push `main`、禁止 `--force`、禁止 `--no-verify`。
- 合并由人执行；review 最低清单：权限三处一致 / 写操作有 `@SysLog` / SQL 与迁移一致 / 双模证据存在 / 无密钥与个人路径 / 无范围外改动。

### 4.3 AI 参与标注（决策 C）

- 无论选哪种机制，必须满足：能从 Git 历史直接看出哪些提交有 AI 参与、谁复核过。
- 推荐落法（若选 trailer）：

```text
feat(upms): add contract approval endpoint

AI-Assisted: Trae (DeepSeek-V4.1-Flash)
Reviewed-By: <Git 用户名>
Evidence: docs/evidence/20261228-upms/
```

- `Reviewed-By` 由合并人补，AI 不代填；squash 保留 trailer。

### 4.4 可审计性

- 任何改动都能回答三问：谁改的、改了什么、凭什么说验证过。
- 不接受"AI 写完人工改写但沿用旧结论"；结论必须与命令对得上。
- 审计以证据文件与 CI 记录为准，不采信 MR 描述里的口头结论。

## 5. 待拍板（仅 3 项）

**A. 迁移机制**

- A1 引入 Flyway（Spring Boot 原生支持），`01–04` 折叠为 `V1..V4`，现有 49 个迁移整理为 `V5..`，删除自研 runner 的文件名通配与 confirm 变量。**推荐**：排序、checksum、失败定位都是现成的，唯一代价是一次性整理 SQL 历史。
- A2 保留自研 runner，改为 `V<序号>__<描述>.sql` 严格顺序，删除通配匹配与双 scope。
- A3 维持现状（不推荐：文件名拼错即静默跳过，已发生风险）。

**B. 目录重构范围**

- B1 只合并文档树为 `docs/`，SQL 留在 `bixi-project-documents/sql`。
- B2 `docs/` + 根 `sql/` 都上提到根，删除 `bixi-project-documents/`。**推荐**：schema 与文档彻底分开，compose 只改 5 行挂载。
- B3 维持双树（不推荐：漂移已发生）。

**C. AI 标注机制**

- C1 commit trailer（`AI-Assisted` + `Reviewed-By`）。
- C2 分支前缀 + MR 标签（不动 commit）。
- C3 两者都做，暂不加 CI 强校验。**推荐**：C3 的最轻版本，成本近零且历史可查。

## 6. 配套重构清单

标注 `P0` = 规范生效前置，`P1` = 结构性，`P2` = 防漂移。每项都写验证方式。

| 编号 | 动作 | 验证 |
| --- | --- | --- |
| P0-1 | 删除 6 个 `bixi*.sql` 分模块脚本，修正 `sql/README.md` 引用与表数 | 新库 init 成功；README 无失效链接 |
| P0-2 | 删除 `bixi-common-seata` 模块及 reactor 声明 | `make backend-cloud-ci`、`backend-single-ci` 通过 |
| P0-3 | 删除 `bixi-ui/src/main.js`、`components/HelloWorld.vue` | `npm run build:prod`、`frontend-ci` 通过 |
| P0-4 | 移除 `views/acceptance/*` 与 `sql/generated/acceptance_*_menu.sql`（或迁 dev-only profile） | 菜单无空路由；验收脚本改用独立数据 |
| P1-1 | `demo`（含 `demo.leave`）从 `bixi-upms-biz` 迁出为独立示例模块 | 双模构建 + `verify-cloud` / `verify-single` |
| P1-2 | 目录重构（按决策 B 执行），同步 compose、deploy、CI、README 链接 | `make doctor` + 双模启动 |
| P1-3 | 迁移机制切换（按决策 A 执行） | 空库全量 + 存量库增量各跑一次 |
| P2-1 | 新增权限一致性校验：`@HasPermission` 常量值 = 种子数据 = 前端 `v-auth` 字面量 | 故意改错一处，脚本必须失败 |
| P2-2 | 文档数字/清单校验（表数等由脚本生成或断言） | 故意改错表数，检查失败 |
| P2-3 | 修正 `.gitignore`：跟踪 `docs/`、放开必要脚本 | `git status` 不再出现"新增文件凭空消失" |

## 7. v1 的 Q1–Q9 去了哪里

| 原问题 | v2 结论 | 位置 |
| --- | --- | --- |
| Q1 规范放哪 | 已定：根 `CONTRIBUTING.md` + `AGENTS.md` 双入口 | 文首 |
| Q2 AI 标注 | 未定，收敛为决策 C；推荐 trailer + 分支前缀，不加 CI 强校验 | 5.C / 4.3 |
| Q3 双模验证是否强制 | 不再作为选项：契约/SQL/权限/共享业务必跑双模，纯前端与文档级只跑对应 CI | 4.1 |
| Q4 证据入库粒度 | 定为只入库 README 摘要 + 关键输出，原始日志不入库 | 3.3 / 3.5 |
| Q5 分模块 `bixi*.sql` | 定为删除，不再维护（漂移已实测） | 1 / 2.6.1 / P0-1 |
| Q6 `docs/` ignore 冲突 | 并入决策 B，推荐 B2（`docs/` + 根 `sql/`） | 5.B / 3.1 |
| Q7 ADR 形式 | 定为每决策一文件 `docs/adr/NNNN-*.md` | 3.2 / 3.3 |
| Q8 文档/提交门禁 | 定为做，但作为 P2 防漂移项，不阻塞主构建 | 6 / P2-1、P2-2 |
| Q9 语言 | 定为文档中文、commit 英文、注释中文 | 0.5 |

## 8. 与现有文档的关系

- `AGENTS.md` 仍是 AI 的强制契约，本规范只补细节，不改其条款；冲突时以本规范为准并回写 `AGENTS.md`。
- `.docs/5_AI_DEVELOPMENT.md` 的编码要点在本规范定稿后被取代，保留为历史或删除（随决策 B）。
- 本文是草案，不改代码、不提交 Git。

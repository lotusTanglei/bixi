# S3 — 权限 / 菜单 / 文档数字防漂移门禁

## 1. 基线

- 分支：`ai/s3-guardrails`（从 `ai/s2-flyway` 的 `1402b59` 切出）
- 工作树：开始前干净
- 范围：新增三个零依赖 Node 检查脚本 + 一处共享 SQL 解析器，接进 `make guardrails`、`ci-gate` 与 GitLab CI 独立 job；按脚本实测结果修掉当前违规，并按实测修正文档数字
- 明确不做：不改业务行为（唯一后端改动是删除两个永远无法授权的权限串）；不新建空页面占位；不引入第三方依赖

## 2. 三个门禁脚本

| 脚本 | 检查什么 | 失败条件 |
| --- | --- | --- |
| `scripts/check-permission-consistency.mjs` | 后端 `@HasPermission`（含数组、`value =`、常量引用）与前端 `v-auth` 引用的权限串，是否能全部在 `V2__seed.sql` 有效菜单行里找到 | 任一引用找不到种子权限行；注解里的常量解析不到字符串 |
| `scripts/check-menu-pages.mjs` | `V2__seed.sql` 有效菜单的 `path` 是否能落到 `bixi-ui/src/views/<path>.vue`（或 `.tsx`）或静态路由（`bixi-ui/src/router/**` 的 `path:`） | 叶子菜单有路径但没有页面组件 |
| `scripts/check-schema-docs.mjs` | 从 `V1–V4` 实测总表数/项目表/引擎表/表内索引/唯一约束/性能索引/有效菜单权限，与 `sql/README.md`、`sql/DATABASE.md` 的写死数字逐项比对 | 文档数字与实测不一致，或断言行被删掉 |

共享解析器 `scripts/lib/sql-insert-parser.mjs`：解析 `INSERT [IGNORE] INTO t (cols) VALUES (...),(...)`（含跨行、不同列集、转义引号），供权限与菜单两个脚本使用；不解析 `UPDATE`/`DELETE`/存储过程。

三个脚本都从脚本自身位置定位仓库根，可在任意工作目录执行；退出码非 0 即失败，输出是可读的中文差异清单。

### 2.1 本轮实测值

| 指标 | 值 |
| --- | --- |
| 有效菜单行 | 200（其中带 path 45） |
| 叶子菜单通过 | 45（目录 8、视图 37、外部链接 0） |
| 种子有效权限行 | 154 |
| 后端 `@HasPermission` 引用 | 384 处 |
| 前端 `v-auth` 引用 | 117 处 |
| 总表数 / 项目表 / 引擎表 | 99 / 67 / 32 |
| V1 表内索引 / V3 唯一约束 / V4 性能索引 | 80 / 27 / 85 |

## 3. 修掉的违规

### 3.1 与审计前提的偏差（先说结论）

任务给出的前提是「3 条无页面菜单（`/gen/metadata`、`/admin/notice/record` 两条可见 + 第三条）」。`docs/audits/` 下只有 `completion-report.md` 与 `database-contract-audit.md`，两者都没有菜单页清单，因此按脚本实测为准：

- `/admin/notice/record` 在基线里已经是 `del_flag='1'`（软删除），用户实际看不到；同类还有 3 条重复的软删除通知菜单与 1 条 `测试`/`/gen` 脏行。
- 实测「点击后没有页面」的菜单是 6 条：`/api/swagger-ui.html`、`/demo/leave/recovery`、`/ai/chat`、`/ai/knowledge`、`/ai/document`、`/ai/config`；另有 1 条目录行 `/gen/metadata` 自身路径无页面。
- 其中 4 条 AI 菜单的页面**本来就存在**，只是路径少了 `/index`（前端 `dynamicImport` 只认 `<path>.vue`，不认目录 index），属于路径写错而不是页面缺失，因此修路径而不是删菜单。

### 3.2 逐条处理

| 菜单 | 证据 | 处理 |
| --- | --- | --- |
| `4001` 文档扩展 `/api/swagger-ui.html` | 可见菜单；`embedded='1'` 但路径是站内相对地址，前端只在 `path.startsWith('http')` 时走 iframe，其余走 `dynamicImport`，结果 `component=undefined`，点击白屏 | 删除菜单行与 `sys_role_menu(1,4001)` 授权行 |
| `9050` 元数据管理 `/gen/metadata` | 目录行自身路径无页面 | 删除目录行；子菜单 `9051` 模板管理、`9059` 模板分组、`9065` 字段管理**上提到 `9000` 开发平台**，三个页面全部保留；删除 `sys_role_menu(1,9050)` |
| `5015` 请假恢复 `/demo/leave/recovery` | `visible='0'`，`views/demo/leave/` 下只有 `index/form/detail`，无 `recovery.vue` | 删除菜单行与授权行；权限行 `5016/5017`（`demo_leave_recovery_view/edit`，后端仍在用）改挂到 `5010` 请假申请，权限不丢 |
| `7001`–`7004` AI 对话/知识库/文档/配置 | 页面存在于 `views/ai/*/index.vue`，菜单路径写成 `/ai/chat` 等，前端匹配不到 | 路径改为 `/ai/chat/index`、`/ai/knowledge/index`、`/ai/document/index`、`/ai/config/index`（与全站 `<模块>/<页>/index` 约定一致） |
| `2003845299325349889` 通知记录 `/admin/notice/record` | `del_flag='1'`，通知记录已改为 `views/admin/notice/record-dialog.vue` 弹窗 | 物理删除该行；同时删除 3 条重复的软删除通知菜单（`2003464807845371906`、`2003465229045768193`、`2003845114759196673`）与 1 条 `测试`/`/gen` 脏行（`1865408965681963009`）。基线不再播种任何软删除菜单行 |
| 权限 `wf_form_perm_view` / `wf_form_perm_edit` | 只出现在 `SysRoleController.listRoles` 的 `@HasPermission` 数组里，种子从未有过这两个权限行，任何角色都不可能持有 | 从注解移除。该接口仍由 `sys_role_view`、`sys_user_add`、`sys_user_edit`、`sys_notice_add`、`sys_notice_edit` 任一放行，行为不变 |

改完后种子自洽性（脚本复核）：200 条菜单行、无孤儿 `parent_id`、200 条角色授权且无悬空引用、无重复授权、无软删除行。

### 3.3 文档数字

`sql/README.md` 与 `sql/DATABASE.md` 原有的「99 = 67 + 32」与实测一致，未改。`sql/DATABASE.md` 新增「基线统计（脚本校验）」表，把索引/约束/权限数字显式写出来，供 `check-schema-docs.mjs` 逐行比对：

| 指标 | 数值 |
| --- | --- |
| 总表数 | 99 |
| 项目表 | 67 |
| Flowable 引擎表 | 32 |
| V1 表内索引 | 80 |
| V3 唯一约束 | 27 |
| V4 性能索引 | 85 |
| 有效菜单权限 | 154 |

## 4. 接线

| 位置 | 变更 |
| --- | --- |
| `Makefile` | 新增 `guardrails` 目标（依次跑三个脚本），加入 `.PHONY` 与 `ci-gate` 依赖 |
| `.gitlab-ci.yml` | 新增独立 job `guardrails`（`node:22.23.1`，`stage: build`），不依赖 Maven/Docker |
| `AGENTS.md` | 命令清单加入 `make guardrails`；Definition Of Done 增加该门禁 |
| `CONTRIBUTING.md` | 常用命令加入 `make guardrails`；提交前自查的「权限串三处一致」标注由该门禁拦截 |
| `sql/migrations/README.md` | 规则 7 说明三个脚本检查什么，改迁移后必须仍通过 |

## 5. 命令与退出码

工具链：`node v22.23.4`、`bash`、`git`、`python3`；**无 `make` / `java` / `mvn` / `docker`**，无 `PyYAML`、无 `codegraph` CLI。

| 命令 | 退出码 | 结果 |
| --- | --- | --- |
| `node scripts/check-permission-consistency.mjs` | 0 | 154 权限行全部可授予；3 条未被引用但只提示 |
| `node scripts/check-menu-pages.mjs` | 0 | 45 条带路径菜单全部落地 |
| `node scripts/check-schema-docs.mjs` | 0 | 13 条文档断言全部一致 |
| `node scripts/acceptance-menu-contract.test.mjs` | 0 | pass 2 |
| `node scripts/ops-contract-regression.test.mjs` | 0 | 全部 pass |
| `node scripts/test-generator-ui.mjs` | 0 | pass 6 |
| `node scripts/test-quartz-schema.mjs` | 0 | pass 1 |
| `node scripts/test-quartz-ui.mjs` | 0 | pass |
| `node scripts/test-notice-ui.mjs` | 0 | 1/1 |
| `node scripts/test-ai-session-ui.mjs` | 0 | pass |
| `node scripts/public-param-schema.test.mjs` | 0 | pass |
| `node bixi-ui/tests/frontend-fixes.test.mjs` | 0 | pass |
| `node bixi-ui/tests/gen-design-removed.test.mjs` | 0 | pass 4（含「种子不得出现 9006」断言） |
| `node scripts/test-workflow-ui.mjs` | 1 | `Cannot find module 'typescript'`（缺 `bixi-ui/node_modules`，环境限制） |
| `node bixi-ui/tests/browser-auth.test.mjs` | 1 | 同上 |
| `node bixi-ui/tests/router-empty-menu.test.mjs` | 1 | 同上 |
| `node bixi-ui/tests/table-request-order.test.mjs` | 1 | 同上 |
| `git diff --check` | 0 | 无空白错误 |

### 5.1 反证：门禁确实会失败

三次故意制造漂移，跑完立即还原（还原后三个脚本重新为 0）：

| 制造的问题 | 命令 | 退出码 | 输出 |
| --- | --- | --- | --- |
| 新增 `GuardrailProbe.java`，注解 `@HasPermission("zzz_probe_missing_permission")` | `node scripts/check-permission-consistency.mjs` | 1 | 缺失 1 处，定位到 `GuardrailProbe.java:8` |
| 追加菜单行 `999999` 路径 `/probe/missing/index` | `node scripts/check-menu-pages.mjs` | 1 | 无页面菜单 1 条，`menu_id=999999` |
| 把 `sql/DATABASE.md` 的「V4 性能索引」改成 86 | `node scripts/check-schema-docs.mjs` | 1 | 差异：文档 86 / 实测 85 |

## 6. 未执行项

| 项 | 原因 |
| --- | --- |
| `make guardrails`、`make ci-gate` | 环境无 `make`；已逐条执行三个 node 命令，并静态核对 Makefile 缩进为 Tab |
| GitLab CI 的 `guardrails` job | 无 GitLab Runner；只做了 YAML 结构与缩进核对（本机无 PyYAML 可解析校验） |
| `mvn compile` / Java 测试（含 `SysRoleController` 改动的编译） | 环境无 `java` / `mvn` |
| 真实 MySQL 重放 V1–V4（`scripts/verify-flyway.sh sql`） | 环境无 `docker` |
| `make verify-cloud` / `verify-single`、前端 `npm run build:prod` | 无 `docker`、无 `bixi-ui/node_modules` |
| `codegraph sync .` | 环境无 `codegraph` CLI |

可复现命令（有对应环境的机器上）：

```bash
make guardrails
scripts/verify-flyway.sh sql
make verify-cloud && make verify-single
```

## 7. 已知限制与未完成项

1. **菜单检查只覆盖「叶子菜单」**：判定规则是「没有带 path 的有效子行 → 必须有页面」。目录行自身的 `path` 不校验，因为项目约定目录可携带与子路由不同前缀的路径（如 `2000 系统管理` 的 `/system` 与子路由 `/admin/**`），前端靠 `redirect` 跳转。因此本轮 `/gen/metadata` 这类「目录自身路径无页面」的问题是**人工按指令清理**的，脚本不会拦。要收紧必须先统一目录语义（工作项：把目录行的 `path` 定义为「要么为空、要么是子路由前缀」，再改前端 `backEndComponent`，属于 S4）。
2. **权限检查的「多余」只提示不失败**：当前有 3 个种子权限行既无 `@HasPermission` 也无 `v-auth`：`acceptance_sys_dict_item_add/edit/del`（明细按钮由 Aggregate 页复用的通用按钮渲染）。是否删除需要产品判断，因此不设失败门槛。
3. **路径必须显式写 `/index`**：前端 `dynamicImport` 只做 `<path>.vue` 前缀匹配，`/ai/chat` 不会自动落到 `views/ai/chat/index.vue`。本轮按约定把 AI 菜单改成 `/ai/*/index`，没有改前端解析器；若后续想支持「目录 index 自动解析」，需要改 `bixi-ui/src/router/backEnd.ts` 并做浏览器验证。
4. **修改 V2 会改变 Flyway checksum**：本轮直接修 `V2__seed.sql`（删行、改路径），与「只前滚、不改已执行文件」的常规做法冲突。适用于「项目未上线、基线只有一版」的当前阶段；任何已执行过旧 V2 的本地库必须 `flyway clean` 或重建库后再启动，否则 `validate-on-migrate` 会报 checksum 不一致。这也是本轮不新增 `V5` 的原因：新增版本只能"先播种再删除"，会让基线长期保留错误行。
5. **V2 改动未在真实 MySQL 上执行过**：改动只有「整行删除」「字符串改路径」「`parent_id` 改指向」三类，未触碰列结构，但未在本轮实测。需要在有 Docker 的环境补跑 `scripts/verify-flyway.sh sql`。
6. **`/api/swagger-ui.html` 菜单被删除后，Swagger UI 只能通过网关地址直接访问**。若要恢复成菜单入口，需要把它做成绝对地址的外部链接菜单（`path` 以 `http` 开头），这属于产品决策，本轮不做。
7. **删除的 AI 菜单路径变更未做浏览器验证**（无前端构建环境）。若 `/ai/*/index` 在运行态仍打不开，说明问题在前端解析器而不是种子路径，按第 3 条处理。

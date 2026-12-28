# 变更政策（Change Policy）

> 这份文件把"AI 改代码"从口头约定变成可检查的流程。目标不是增加流程，而是让**谁改了什么、验证到什么程度、谁批准**在仓库里留痕。
> 与 `AGENTS.md`（Definition Of Done）、`CONTRIBUTING.md`（提交规范）配套：本文只管"流程与审批"，不管"怎么写代码"。

## 1. 适用对象

- 所有 AI 产出（Claude / Codex / Trae 等）的代码、配置、SQL、文档改动；
- 所有人工改动同样适用（流程一致，审批人可以更少）；
- 不适用：本地临时实验（不入库）、`docs/users/<你>/` 个人空间。

## 2. 分支与提交

| 项 | 要求 |
| --- | --- |
| 分支名 | `ai/<scope>` 或 `trae/<scope>`，`<scope>` 用短横线（如 `ai/control`、`trae/p2-quartz`）；禁止直接在 `main` 上改 |
| 起点 | 从当前确认过的主线切出，并在改动包"基线"一段写明父提交 |
| 提交粒度 | 一个逻辑改动一个 commit；补丁归档另起一个 commit |
| commit trailer | 三行必填：`AI-Assisted: true`、`Reviewed-By: pending`（review 后改为审批人）、`Evidence: docs/evidence/<scope>/README.md`（无证据也必须写，并在改动包里说明为什么没有） |
| 推送 | **默认不推远端**；只有用户明确要求才 push，且不 force-push 到 `main`/`master` |

## 3. 四段改动包（每次交付必须给）

1. **说明**：改了什么、为什么改、边界（明确"不做什么"）。
2. **关键 diff**：按文件给出路径与关键行；不贴整文件。
3. **验证证据**：命令、退出码、环境（有/无 JDK、Docker、MySQL），以及**未执行项与原因**。
4. **未完成项与风险**：剩余风险、下一手要做什么、哪些结论是"待验证"。

缺第 3 段或第 4 段的交付，按 `Reviewed-By: pending` 处理，不能合并。

## 4. 审批

| 角色 | 职责 | 何时必须介入 |
| --- | --- | --- |
| 仓库 owner（用户） | 终审、拍板取舍、批准推送 | 所有合并前；任何"必须停下"的情形 |
| 架构审计师 | 判断是否破坏 `cloud`/`single` 共用一套实现、模块边界、SQL 分层 | 涉及模块/API/Feign/依赖/SQL 结构/新增进程 |
| 测试验收工程师 | 给出可复现的验收证据 | 涉及行为变更、权限、认证、迁移 |

`Reviewed-By` 的取值只有三种：`pending`（未审）、具体人名/角色、`user-approved`（用户明确批准）。**不允许**把 `pending` 当作通过。

## 5. 必须停下、先给方案的情形

命中任意一条时，**不要直接改**，先输出方案对比（影响面 / 风险 / 回滚方式）等用户拍板：

1. 改动会让 `make architecture-check` 失败，或需要给它开新的 allowlist 例外；
2. 模块边界变化：新增 `*-biz`、新增部署入口/微服务、调整 `bixi-common` 依赖方向；
3. 要改已经执行过的 Flyway 迁移文件（只能新增 `V<n+1>` 前滚）；
4. 触碰 `.env`、密钥、构建产物、本地数据卷、`docs/.chiwen.state.json`、`bixi-project-documents/sql/01_schema.sql`；
5. 认证/授权模型、权限串语义、Token 生命周期变化；
6. 删表、删列、批量改数据、重放 `DROP TABLE` 脚本；
7. **无法在本地验证但会影响运行时行为**（模块图、扫描、路由、装配、迁移顺序），且当前环境缺依赖（无 JDK/Docker/DB）；
8. 需求本身与既有架构约束冲突（例：把示例域拆成业务模块 → 触发 `biz-to-biz`）。

第 7 条是硬约束：**"改完必须起容器才知道对不对"的改动，不允许在没有容器的环境里直接交付为已完成。**

## 6. 如何标记"未验证"

- 任何没跑过的验证，必须在改动包第 3 段与 `docs/evidence/.../README.md` 的「未执行项」里逐条列出，写明原因（环境缺什么）。
- 允许写"静态核对：`bash -n` / `node --check` / `grep` 结果"，但**不能**替代编译或运行结论。
- 反例：直接写"已通过测试"但没给命令与退出码 → 视为未验证。
- 环境补齐后必须补跑，并在证据文档追加一段"补验"记录，而不是改写历史结论。

## 7. 验证门槛（合并前）

| 门槛 | 命令 | 说明 |
| --- | --- | --- |
| 防漂移 | `make guardrails` | 权限串 / 菜单页面 / 文档数字 / 功能台账 / acceptance 契约测试 |
| 架构 | `make architecture-check` | 依赖方向、`biz-to-biz`、入口业务代码、API 实现、影子域位置 |
| 编译与单测 | `make backend-cloud-ci`、`make backend-single-ci` | 无 JDK 环境时标记未执行 |
| 前端 | `make frontend-ci` | 无 `node_modules` 时标记未执行 |
| 运行级 | `make start-cloud-acceptance && make verify-cloud`、`make start-single-acceptance && make verify-single` | 行为变更的最终依据 |
| 台账 | `node scripts/generate-feature-inventory.mjs --check` | 功能状态变化必须同步 |

## 8. Review 清单（逐条勾）

- [ ] 分支名符合 `ai/*` / `trae/*`，未直接改 `main`，未推送。
- [ ] 三行 trailer 齐全，`Reviewed-By` 不是伪造的通过。
- [ ] 四段改动包齐全，边界（不做什么）写清楚。
- [ ] 新增/修改的权限串在 `V2__seed.sql` 或 `sql/dev/` 中存在，且 `@HasPermission` 与 `v-auth` 一致。
- [ ] 写操作有 `@SysLog`，读/写都有 `@HasPermission`。
- [ ] SQL 只新增 `V<n+1>`，未改已执行文件；表/索引/权限数字已同步到 `sql/README.md`、`sql/DATABASE.md`。
- [ ] `cloud` 与 `single` 用的是同一套业务实现，没有在入口模块复制业务代码，没有 localhost Feign 回环。
- [ ] 证据文档已写入 `docs/evidence/<scope>/README.md`，并在 `docs/control/EVIDENCE-INDEX.md` 补行。
- [ ] 功能状态变化已反映到 `docs/control/FEATURE-INVENTORY.md`（跑生成器，不手改表格）。
- [ ] 未执行项与剩余风险已写明，结论中没有"应该没问题"这类表述。

## 9. 回滚

| 情形 | 做法 |
| --- | --- |
| 单个 commit 有问题 | `git revert <sha>`，保留历史；不要 `reset --hard` 抹掉 |
| 迁移已执行 | 不回滚迁移文件，新增 `V<n+1>` 修正；数据修复写成可重复执行的脚本 |
| 配置/环境改坏 | 用备份快照恢复，并在证据文档记录恢复命令与验证结果 |
| 门禁被绕过 | 回滚该 commit，并在本文件记录绕过原因，避免重复发生 |

回滚本身也走同一套 trailer 与证据要求，`Evidence:` 指向记录回滚验证的那份 README。

## 10. 紧急修复（P0）

允许先修后补证据，但必须同时满足：

1. 用户明确同意走紧急通道；
2. diff 最小化，且不触碰 §5 的任何一条；
3. 24 小时内补齐证据文档与索引行，`Reviewed-By` 才能从 `pending` 改为具体人；
4. 在 `docs/control/README.md` 的风险表里留一行，直到补完证据再删。

## 11. 与其它文档的关系

| 文档 | 关系 |
| --- | --- |
| `AGENTS.md` | 定义"什么算做完"（DoD）与各模式命令；本文定义"谁批准、怎么留痕" |
| `CONTRIBUTING.md` | 提交信息格式与代码规范；trailer 要求以本文为准 |
| `docs/5_AI_DEVELOPMENT.md` | AI 任务模板；四段改动包与其中的模板一致 |
| `docs/control/FEATURE-INVENTORY.md` | 改动影响功能状态时的事实来源 |
| `docs/control/EVIDENCE-INDEX.md` | 证据归档位置与结论索引 |
| `scripts/verify-architecture.sh`、`make guardrails` | 会被执行的约束；本文只引用，不重复定义规则 |

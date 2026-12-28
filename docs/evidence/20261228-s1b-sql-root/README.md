# S1b — SQL 目录上提到根 `sql/`

## 1. 基线

- 分支：`ai/s1b-sql-root`（从 `ai/s1-docs` 的 `b22b8bf` 切出）
- 工作树：开始前干净（`git status --short` 无输出）
- 范围：`bixi-project-documents/sql/` → 根 `sql/`；删除 `bixi-project-documents/` 旧目录；修正全部引用
- 明确不做：不引入 Flyway；不改 SQL 内容；不执行任何 SQL；不改 acceptance；不推远端

## 2. 搬迁结果

`git mv bixi-project-documents/sql sql`，Git 记录为 64 个 rename + 78 个引用修正（`git diff --cached --name-status` 无 `A`/`D`，即无内容丢失）。`bixi-project-documents/` 已空并删除。

```text
sql/
├── 01_schema.sql  02_data.sql  03_constraints.sql  04_indexes.sql
├── bixi.sql  bixi_ai.sql  bixi_form.sql  bixi_gen.sql  bixi_job.sql  bixi_workflow.sql
├── DATABASE.md  DATA_DICTIONARY.md  README.md
├── generated/        # acceptance_dictAggregate_menu.sql、acceptance_publicParam_menu.sql
└── migrations/       # 49 个增量脚本 + README.md
```

`generated/` 与 `migrations/` 原样保留（前者被 `scripts/acceptance-menu-contract.test.mjs` 与生成器 catalog 引用）。

## 3. 引用修正范围

| 类别 | 文件 | 变更 |
| --- | --- | --- |
| 生成器 | `BixiGeneratorDefaultProperties.java:105` | 白名单 `"bixi-project-documents/sql"` → `"sql"` |
| 生成器 | `generator/default-v1/catalog.json:18` | 菜单 SQL `outputPath` → `sql/generated/...` |
| 构建 | `bixi-upms-biz/pom.xml:135`、`bixi-workflow-biz/pom.xml:116` | testResource `../../sql` |
| Java 测试 | 17 个（mq 8、ai 1、generator 5、workflow 2、upms 0） | 路径字面量与 `Path.of("sql", ...)` |
| 脚本 | 26 个 `scripts/*.mjs/.sh/.py` | 前缀替换；`migrate-workflow-schema.sh` case 分支去重 |
| 部署 | `compose.yaml:81-84`、`deploy/native/package.sh:79,81` | `./sql/...`、`"$root"/sql/...` |
| 文档 | `README.md`、`AGENTS.md`、`CONTRIBUTING.md`、`docs/**`、`skills/**`、`bixi-ui/src/views/gen/design/README.md` | 路径与目录树描述 |

## 4. 6 个 `bixi*.sql`：**未删除**

按"先确认无引用再删，有引用停下说明"执行，实测有 3 处**可执行代码**直接读取这些快照，删除会破坏测试：

| 引用点 | 读取的文件 | 断言内容 |
| --- | --- | --- |
| `scripts/public-param-schema.test.mjs:8` | `sql/bixi.sql` | `sys_public_param.active_key` 生成列与 `key NOT NULL`，与 `01_schema.sql` 对拍防漂移 |
| `scripts/test-quartz-schema.mjs:7` | `sql/bixi_job.sql` | `sys_job_record` 重试/恢复列 |
| `bixi-module/bixi-ai-biz/.../AiSchemaContractTest.java:45` | `sql/bixi_ai.sql` | AI 六表继承 `BaseEntity` 的全部列 |

因此本轮**保留**这 6 个文件（已随目录迁到 `sql/`），删除需要先决定这三处对拍测试的去向。规范 0.2 已把它们的删除列为"丢弃"目标，但那是内容层面的决策，不是路径迁移的一部分。

## 5. 命令与退出码

工具链：`node v22.23.4`、`rg 15.2.0`；**无 `java` / `mvn` / `make` / `docker`**（`command -v` 全部 NOT FOUND）。

| 命令 | 退出码 | 结果 |
| --- | --- | --- |
| `node scripts/validate-skills.mjs` | 0 | Skill package validation passed |
| `node scripts/validate-skills.test.mjs` | 0 | pass 21 / fail 0 |
| `node scripts/public-param-schema.test.mjs` | 0 | pass 2 / fail 0 |
| `node scripts/acceptance-menu-contract.test.mjs` | 0 | pass 3 / fail 0 |
| `node scripts/ops-contract-regression.test.mjs` | 0 | pass 6 / fail 0 |
| `node scripts/test-quartz-schema.mjs` | 0 | pass 2 / fail 0 |
| `node scripts/test-workflow-business-occurrence-schema.mjs` | 0 | pass 2 / fail 0 |
| `node scripts/workflow-cluster-failover.test.mjs` | 0 | pass 33 / fail 0 |
| `node scripts/test-generator-ui.mjs` | 0 | pass 6 / fail 0 |
| `node scripts/test-workflow-process-restart.test.mjs` | 0 | pass 7 / fail 0 |
| `bash scripts/test-stage3-decision-contract.sh` | 0 | passed（L0 scope gate） |
| `bash scripts/test-stage3-observability-contract.sh` | 0 | passed（L0 static evidence only） |
| `node scripts/test-active-natural-key-migration.test.mjs` | 0 | pass |
| `node scripts/test-browser-client-migration.test.mjs` | 0 | pass |
| `node scripts/test-legacy-public-param-migration.test.mjs` | 0 | pass |
| `node scripts/test-workflow-recovery-tenant-migration.test.mjs` | 1 | **基线已失败**（见 §6） |
| `node bixi-ui/tests/gen-design-removed.test.mjs` | 1 | 3/6 通过，第 3 例**基线已失败**（见 §6） |
| `git diff --check` | 0 | 工作树无空白错误 |

> `git diff --check` 对"新增 `.patch` 文件"的那次提交会报 trailing whitespace——这是 diff 文件自身的格式（`+ ` 空行、缩进前空格），既有 `docs/plans/2026-12-28-s1-docs.patch` 在 `b22b8bf` 中加入时同样触发（`git show --check b22b8bf` 可复现）。代码与文档改动本身无空白问题。

## 6. 既有失败（与本次改动无关，已用基线 worktree 复核）

在 `git worktree add /tmp/base-s1b b22b8bf`（搬迁前基线）中跑同样两条命令，失败完全一致：

- `test-workflow-recovery-tenant-migration.test.mjs:9`：断言 `20260929_workflow_recovery_tenant_scope.sql` 含 `SELECT a.id, CAST(u.tenant_id AS CHAR) ... JOIN sys_user u ... AND a.request_id IS NULL`，实际迁移文件里没有该 SELECT 形态。属于 SQL 内容与测试期望漂移，不是路径问题。
- `bixi-ui/tests/gen-design-removed.test.mjs:55`：读取 `.audit/sql-patches/remove_gen_design_menu.sql` 抛 `ENOENT`，`.audit/` 不在仓库内。

## 7. 未执行项

| 项 | 原因 |
| --- | --- |
| `mvn -q -DskipTests compile` / 任何 Maven 编译 | 无 `java` / `mvn` |
| 17 个 Java 测试（含 `AiSchemaContractTest`、`GeneratorOutputPolicyTest`） | 同上；只做了路径字面量的静态核对 |
| `make architecture-check` / `runtime-config-check` / `doctor` | 无 `make` |
| `make verify-cloud` / `make verify-single` / acceptance | 无 `docker`，且无 MySQL/Redis/RabbitMQ |
| 5 个 `scripts/test-*.py` 迁移测试 | 需要 Docker 起 MySQL 容器（`docker` 缺失） |
| 不执行任何 SQL | 本轮约定 |

## 8. 已知限制与残余引用

1. **旧路径仍有 16 行命中，全部属于历史记录或按约定不动的 SQL**：
   - `docs/plans/*.patch`（2 个文件，87 行）：`git format-patch` 产物，改写会破坏补丁逐字有效性，保持原样。
   - `docs/evidence/20261228-s1-docs/README.md`（7 行）与 `docs/plans/2026-12-28-coding-and-documentation-standards-draft.md`（8 行）：前者是 S1 轮次的冻结证据，后者是规范里的搬迁映射表与 S1 任务步骤——都是"当时做过什么"的记录，改写即失真。
   - `sql/02_data.sql:216`（1 行注释）：按"不改 SQL 内容"保留。
2. **可执行/配置引用已零命中**：`git grep -n "bixi-project-documents" -- . ':!*.patch' ':!*.sql'` 只剩上述 15 行文档记录，代码、脚本、pom、compose、Makefile 中为 0。
3. `docs/modules/bixi-project-documents/` 这个文档镜像目录名未改（内容已改为描述根 `sql/`）；目录改名会与内部 `sql/README.md` 页面冲突，留给后续文档轮次处理。

## 9. 生成器行为变化

只有一处功能性变化：

- 菜单 SQL 输出目录 `bixi-project-documents/sql/generated/` → `sql/generated/`（`catalog.json` 的 `menu-sql` 模板）。仍在生成器输出白名单内，写入策略不变。
- 白名单从 `bixi-project-documents/sql` 改为 `sql`：`GeneratorOutputPolicy` 用 `target.startsWith(root)` 判定，两者都是"整个 SQL 目录"，**允许范围等价，没有放宽到项目根**。
- 其他模板（entity/dto/mapper/service/controller/frontend）路径不含该前缀，行为不变。

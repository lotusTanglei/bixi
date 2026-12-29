# S2 — Flyway 接管数据库演进

## 1. 基线

- 分支：`ai/s2-flyway`（从 `ai/s1b-sql-root` 的 `966a260` 切出）
- 工作树：开始前干净
- 范围：基线 V1–V4、合并 48 个历史迁移、删除 6 个历史快照、Flyway 执行者接线、密钥注入改到应用启动后、停用自研 runner
- 明确不做：不改业务代码行为；不引入 Flyway Teams 特性；不删除 `sql/generated/`（生成器与 acceptance 仍在用）

## 2. 基线构成

| 文件 | 来源 | 行数 |
| --- | --- | --- |
| `sql/migrations/V1__schema.sql` | 原 `sql/01_schema.sql` 全文 + Flowable 7.1.0 三个上游建表脚本 | 2649 |
| `sql/migrations/V2__seed.sql` | 原 `sql/02_data.sql` 全文 + Flowable 运行时属性两行种子 | 772 |
| `sql/migrations/V3__constraints.sql` | 原 `sql/03_constraints.sql` 全文 | 177 |
| `sql/migrations/V4__indexes.sql` | 原 `sql/04_indexes.sql` 全文 + 通知回执索引 | 248 |

表数：67 个项目表 + 32 个 Flowable 引擎表 = 99。

## 3. 48 个历史迁移的处置（逐项核对结果）

用脚本把每个迁移的建表、加列、加索引、加约束、种子 ID 与 `01–04` 基线逐项比对：

| 结论 | 数量 | 说明 |
| --- | --- | --- |
| 已被基线完全覆盖 | 43 | 建表、加列、加索引、加约束、菜单/权限/字典种子 ID 全部已在基线中；其中 3 个是纯运行期操作（见下） |
| Flowable 建表 | 3 | `20260922_flowable_{common,engine,history}_7_1_0.sql` 原样并入 V1（20+7+5=32 张表，含上游 SHA-256 头注释） |
| Flowable 运行时属性 | 1 | `20260922_flowable_runtime_properties.sql` 两行 `cfg.*` 种子并入 V2 |
| 通知回执索引 | 1 | `20260928_notice_receipts.sql` 的 `idx_sys_user_notice_receipt` 并入 V4 |

合计 48 个迁移文件，全部删除，`sql/migrations/` 只剩 V1–V4 与 README。

43 个"完全覆盖"里有 3 个是纯运行期操作，基线不需要也无法表达，随文件一起删除：

- `20260921_phase1b_tenant_backfill.sql`：给存量行回填 `tenant_id`。新库由 V2 直接写入正确的 `tenant_id`。
- `20261227_dept_relation_backfill.sql`：闭包表回填。`V2__seed.sql` 已内置等价的递归 CTE 回填。
- `20261227_quartz_clear_global_pause.sql`：清除旧版本留下的 `_ALL_GROUPS_PAUSED_` 标记。新库不存在该标记。

### 合并取舍（与逐条迁移语义的差异）

1. **Flowable 表进入基线**：过去新库靠 raft/迁移脚本按需创建，现在 V1 直接建好 32 张 `ACT_*`/`FLW_*` 表。`WORKFLOW_SCHEMA_UPDATE` 保持 `false`，引擎不再自行建表；这消除了"开发库自动建表、生产库手工迁移"两套路径。
2. **Flowable 的索引与约束仍内联在 V1**：规范 2.6.12 要求索引单独成版本文件，但 Flowable 的 DDL 是上游 `flowable.mysql.create.*.sql` 的原样拷贝（带 SHA-256 头）。手工拆分会让上游升级时无法逐字比对，因此保留内联，并把这条差异记在此处。
3. **迁移中的存储过程与 `DELIMITER` 全部消失**：基线改用幂等 DDL/DML 直接表达终态。Flyway 不支持 MySQL `DELIMITER`，这是能合并的前提。
4. **`DROP TABLE IF EXISTS` 保留在 V1**：内容未改，但保护从"人工约定"换成了 `baseline-on-migrate=false`——非空且无 `flyway_schema_history` 的库会直接失败，不会重放。
5. **删除了 5 个"存量库迁移安全性"测试**（`test-*-migration.py`）与 6 个针对迁移文件的静态断言：它们的被测对象已不存在。基线 SQL 的可执行性改由 `scripts/verify-flyway.sh` 覆盖（本轮未执行，见 §7）。
6. **删除了 workflow 故障演练里的"受控迁移"环节**：该环节验证的是 runner 的停机守卫与延迟迁移，runner 已退役。演练仍覆盖停止/重启副本、Nacos 实例数、v2 实例跨重启完成。

## 4. 运行时接线

| 位置 | 变更 |
| --- | --- |
| `bixi-module/bixi-upms-biz/pom.xml` | 新增 `flyway-core`、`flyway-mysql`（版本交给 Spring Boot BOM）；新增资源复制 `../../sql/migrations` → classpath `db/migration`（`filtering=false`） |
| `bixi-single/pom.xml` | 不重复声明依赖：通过 `bixi-upms-biz` 传递获得 Flyway 与唯一一份 `db/migration` |
| `bixi-upms-biz/application.yml` | `spring.flyway.enabled=true`、`locations=classpath:db/migration`、`baseline-on-migrate=false`、`validate-on-migrate=true`、`clean-disabled=true`、`out-of-order=false` |
| `bixi-single/application.yml` | 同上（single 的唯一执行者） |
| auth / gateway / monitor / generator / quartz / ai-biz / workflow-biz | `spring.flyway.enabled=false` |
| `compose.yaml` | 删除 4 个 `docker-entrypoint-initdb.d` SQL 挂载；密钥脚本改挂 `/opt/bixi/runtime-secrets.sh` |
| `compose.release.yaml` | MySQL 健康检查去掉 `.bixi-init-complete` 条件（该标记随 initdb 一起废弃，否则与"应用健康后才注入密钥"形成死锁） |
| `deploy/native/init-db.sh` | 不再执行 SQL；空库时提示先启动应用让 Flyway 建库，非空但无 `sys_user` 时拒绝执行；有表时只注入密钥 |
| `deploy/native/package.sh` | 发行包复制整个 `sql/migrations/`，不再枚举 01–04 与 Flowable 文件 |

## 5. 密钥注入方案（`V*.sql` 不含密钥）

- 密钥仍在 `.env` 生成（`make init-env`），仍由 `deploy/mysql/05_runtime_secrets.sh` 以幂等 UPDATE 写入 `sys_user` 与 `sys_oauth_client_details`。
- 触发时机从"MySQL initdb 最后一步"改为"迁移执行者健康后"：
  - Compose：`scripts/bixi.sh` 在 `wait_for_url upms`（cloud）或 `wait_for_url single`（single）之后调用脚本。
  - native：应用首次启动完成迁移后运行 `ops/init-db.sh`。
- 密钥没有进入任何 `V*.sql`：V2 只写入占位行，真实哈希与 secret 由脚本覆盖。

## 6. 命令与退出码

工具链：`node v22.23.4`、`bash 5`；**无 `java` / `mvn` / `make` / `docker`**。

| 命令 | 退出码 | 结果 |
| --- | --- | --- |
| `node --test scripts/*.test.mjs`（30 个文件） | 26×0 / 4×1 | 4 个失败与本次无关，已在 `966a260` 基线复核为同样失败（见 §6.1） |
| `node scripts/validate-skills.mjs` | 0 | Skill package validation passed |
| `node scripts/test-quartz-schema.mjs` | 0 | pass 1 |
| `node scripts/test-workflow-business-occurrence-schema.mjs` | 0 | pass 1 |
| `node scripts/test-generator-ui.mjs` | 0 | pass 6 |
| `node bixi-ui/tests/gen-design-removed.test.mjs` | 0 | pass 4（改动前 3 个失败） |
| `bash scripts/verify-runtime-config.sh` | 0 | Runtime configuration checks passed |
| `bash scripts/generator-ci-makefile.test.sh` | 0 | passed |
| `bash -n`（全部现存 `.sh`） | 0 | 语法通过 |
| `node --check`（改动的 `.mjs`） | 0 | 语法通过 |
| `python3 -c XML parse`（3 个 pom） | 0 | 结构合法 |
| `git diff --check` | 0 | 无空白错误 |

### 6.1 四个既有失败（与本次无关，已用基线 worktree 复核）

在 `git worktree add /tmp/base-s2 966a260` 中跑同样四条命令，失败完全一致：

- `scripts/test-generated-import-export-frontend.test.mjs`
- `scripts/test-generated-parent-child-frontend.test.mjs`
- `scripts/test-generator-parent-child-ui.test.mjs`
- `scripts/test-local-test-preflight.test.mjs`（10 pass / 1 fail）

前三个依赖未安装的 `bixi-ui/node_modules`；第四个是既有的 daemon 失败分支断言。均不是本次改动引入。

## 7. 未执行项

| 项 | 原因 |
| --- | --- |
| `mvn compile` / 全部 Maven 构建与 Java 测试 | 环境无 `java` / `mvn` |
| `make architecture-check` / `runtime-config-check` / `doctor` | 环境无 `make` |
| `scripts/verify-flyway.sh sql`（空库执行 V1–V4） | 环境无 `docker` |
| `scripts/verify-flyway.sh single` / `cloud`（空库全量 + 二次 validate） | 无 `docker`，且需要完整 JVM 构建 |
| `make verify-cloud` / `verify-single` | 无 `docker` |

可复现命令（在有 Docker 的机器上）：

```bash
scripts/verify-flyway.sh sql      # 空库顺序执行 V1-V4，断言 99 张表 / 32 张引擎表 / 种子行
scripts/verify-flyway.sh single   # single：空库全量 + 重启后 validate 与幂等
scripts/verify-flyway.sh cloud    # cloud：同上，执行者为 bixi-upms
```

## 8. 已知限制

1. **Flyway 与 dynamic-datasource 的实际握手未验证**。`spring.datasource.dynamic` 提供主 `DataSource` Bean，Flyway 默认用它；若启动期出现连接路由问题，需要显式配置 `spring.flyway.url/username/password`。此项必须在有 Docker 的环境跑一次 `verify-flyway.sh cloud` 确认。
2. **基线 SQL 未经真实 MySQL 执行**。V1–V4 是把四份已验证过的脚本拼接而来，外加 Flowable 上游 DDL；拼接顺序与历史 compose 初始化顺序一致，但没有在本轮实际执行。
3. **任务表 `sys_job_record` 等 Quartz 表**仍在 V1（原 01_schema），Quartz 自身的 `QRTZ_*` 也由 V1 创建，`spring.quartz.jdbc.initialize-schema` 的既有配置未改动。
4. `docs/plans/*.patch` 与历史证据文件保留原文，其中的旧文件名不再指向实际文件。
5. **`docs/generator/EVIDENCE-DISABLED-RUNTIME.md` 与本次改动冲突**：该证据写着"新库 `ACT_*` 表数量为 0"，而 V1 现在恒定创建 32 张引擎表。它是历史证据快照，未改写；需要重测后另开一轮更新。

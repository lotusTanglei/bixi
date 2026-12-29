# sql/migrations — Flyway 唯一手写目录

本目录是 bixi 数据库结构与种子的**唯一事实源**。构建时被复制进迁移执行者的类路径（`db/migration`），由 Flyway 在应用启动时执行。

## 基线

| 版本 | 文件 | 内容 |
| --- | --- | --- |
| V1 | `V1__schema.sql` | 建表与表内主键/唯一键；含 Flowable 7.1.0 引擎表（上游建表脚本原样保留） |
| V2 | `V2__seed.sql` | 菜单、权限、字典、角色授权、OAuth 客户端、生成器字典等种子数据 |
| V3 | `V3__constraints.sql` | 外键、CHECK、额外唯一约束 |
| V4 | `V4__indexes.sql` | 性能索引 |
| V5 | `V5__seata_undo_log.sql` | Seata AT 模式 `undo_log`（能力默认关闭，只有启用分布式事务的库才用到） |

之后的每次变更新增 `V6__...`、`V7__...`，序号连续递增，不复用、不回填、不跳号。文件命名 `V<序号>__<snake_case_描述>.sql`（双下划线）。

`V5` 是"按能力前滚"的例子：它不改 `V1`–`V4`，只在启用 Seata 的部署里产生实际作用。`undo_log` 表已存在时 `V5` 会失败而不是静默跳过——这是有意的，避免跳过结构不一致的表。

## 执行者

- **cloud**：只有 `bixi-upms` 执行迁移，其余服务 `spring.flyway.enabled=false`。
- **single**：由 `bixi-single` 执行；`bixi-upms-biz` 提供迁移文件，类路径上只有一份。
- 禁止多服务并发迁移；`baseline-on-migrate=false`，非空且无 `flyway_schema_history` 的库会直接失败，不会重放基线。

## 规则

1. **只前滚**：不改已执行的文件（checksum 会失败）；回滚靠数据库备份或新增修复版本。
2. **新库与存量库同一条路径**：不再区分"初始化脚本"与"增量脚本"，也删除了自研 runner（原 `scripts/migrate-workflow-schema.sh`）与 `make workflow-schema-migrate / phase2-schema-migrate / phase2-migration-list`。
3. **运行期密钥不进 `V*.sql`**：`V%` 只负责结构与静态种子。管理员密码哈希与 OAuth client secret 由 `deploy/mysql/05_runtime_secrets.sh` 在迁移执行者健康后注入（Compose 下由 `scripts/bixi.sh` 调用；native 部署见 `deploy/native/init-db.sh`）。
4. **不使用 `DELIMITER` 与存储过程**：Flyway 不支持 MySQL `DELIMITER`，基线已把所有历史过程式迁移改写为幂等 DDL/DML。
5. **Flowable 引擎表**：`V1` 已创建全部 `ACT_*` / `FLW_*` 表，`WORKFLOW_SCHEMA_UPDATE` 保持 `false`；引擎升级时才需要新的 `V*`。
6. 字符集 `utf8mb4`；不写库名、明文密码、个人绝对路径、环境地址。
7. 表清单由脚本从迁移生成，不手写数字。`make guardrails` 会跑 `scripts/check-schema-docs.mjs`（表数/索引数/权限数与 `sql/README.md`、`sql/DATABASE.md` 的断言比对）、`scripts/check-permission-consistency.mjs`（`@HasPermission`/`v-auth` 与 `V2` 权限行比对）、`scripts/check-menu-pages.mjs`（菜单路径与 `bixi-ui/src/views` 比对）。改迁移后这三个脚本必须仍通过。

## 迁移记录

Flyway 在目标库维护 `flyway_schema_history`。`SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;` 可查看已应用版本。

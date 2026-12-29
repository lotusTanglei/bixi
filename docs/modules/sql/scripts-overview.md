# SQL 脚本

本目录是 Bixi 数据库结构与种子的唯一事实源，全部内容由 Flyway 在应用启动时执行。没有独立的初始化脚本，也没有按日期命名的增量迁移文件。

## 迁移文件

| 版本 | 文件 | 作用 |
|---:|---|---|
| V1 | `V1__schema.sql` | 创建所有模块的基础表，含 32 张 Flowable 7.1.0 引擎表（`ACT_*` / `FLW_*`） |
| V2 | `V2__seed.sql` | 写入菜单、字典、权限、角色授权和 OAuth 客户端等种子数据 |
| V3 | `V3__constraints.sql` | 添加外键、CHECK、额外唯一约束 |
| V4 | `V4__indexes.sql` | 添加查询和唯一索引 |

按版本顺序执行：先建表，再装载种子数据，然后添加约束，最后创建索引。`V3__constraints.sql` 会校验已有数据；菜单和部门使用 `-1`、`0` 等根节点哨兵值，因此不添加可能拒绝这些根记录的自引用外键。

执行者：cloud 由 `bixi-upms` 执行，single 由 `bixi-single` 执行，其余服务 `spring.flyway.enabled=false`。构建时本目录被复制到执行者类路径的 `db/migration`。

运行期密钥（管理员密码哈希、OAuth client secret）不进入 `V*.sql`，由 `deploy/mysql/05_runtime_secrets.sh` 在迁移执行者健康后注入，语句幂等可重复执行。

## 执行边界

`baseline-on-migrate=false`：`V1`–`V4` 只对全新空库生效，非空且没有 `flyway_schema_history` 的库会直接失败，不会重放基线。

完整规则、执行者约定和回滚边界见 [`sql/migrations/README.md`](../../../sql/migrations/README.md)。迁移失败时先看 `flyway_schema_history` 和执行者日志，修复后前滚新的 `V*` 版本，不要手工重放 `V1`–`V4`。

## 设计文档

- [`DATABASE.md`](../../../sql/DATABASE.md)：数据库结构和模块关系。
- [`DATA_DICTIONARY.md`](../../../sql/DATA_DICTIONARY.md)：表、字段和取值说明。

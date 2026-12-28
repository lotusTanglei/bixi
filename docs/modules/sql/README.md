# sql — 数据库脚本与数据字典

本目录维护 Bixi 的数据库结构、种子数据、数据库说明和数据字典。脚本与后端实体、Mapper 和运行配置共同构成数据库契约。

## 目录结构

```text
sql/
├── DATABASE.md                 # 数据库设计说明
├── DATA_DICTIONARY.md          # 表和字段说明
├── README.md                   # 数据库概览与 Flyway 说明
├── generated/                  # 生成器输出的菜单 SQL
└── migrations/                 # Flyway 唯一手写目录
    ├── README.md               # 迁移规则与执行者约定
    ├── V1__schema.sql          # 表结构与表内主键/唯一键（含 32 张 Flowable 引擎表）
    ├── V2__seed.sql            # 菜单、字典、权限和基础数据
    ├── V3__constraints.sql     # 外键、CHECK、额外唯一约束
    └── V4__indexes.sql         # 查询索引
```

结构、种子、约束和索引统一由 Flyway 的 `V1`–`V4` 承担，不再有按日期命名的增量迁移文件，也没有 `01` → `04` 的手工执行顺序。

## 使用边界

- 迁移由 Flyway 在应用启动时执行：cloud 由 `bixi-upms` 执行，single 由 `bixi-single` 执行，其余服务 `spring.flyway.enabled=false`。构建时 `sql/migrations` 被复制到执行者类路径的 `db/migration`。
- 执行规则与执行者约定见 [`sql/migrations/README.md`](../../../sql/migrations/README.md)，数据库概览见 [`sql/README.md`](../../../sql/README.md)。
- 迁移只对全新空库生效：`baseline-on-migrate=false`，非空且没有 `flyway_schema_history` 的库会直接失败，不会重放基线。
- 运行期密钥（管理员密码哈希、OAuth client secret）不进入 `V*.sql`，由 `deploy/mysql/05_runtime_secrets.sh` 在迁移执行者健康后注入。
- 新变更新增 `V5__…`、`V6__…`，序号连续递增；不改已执行文件（checksum 会失败），回滚靠备份或新增修复版本。

## 相关命令

```bash
# 结构由应用启动时的 Flyway 创建，无需单独执行迁移命令
make start-cloud   # cloud：bixi-upms 执行 V1–V4
make start-single  # single：bixi-single 执行 V1–V4

# 查看已应用版本
docker compose exec mysql mysql -uroot -p"$MYSQL_ROOT_PASSWORD" bixi \
  -e "SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;"
```

`WORKFLOW_SCHEMA_UPDATE` 保持 `false`，引擎表已由 `V1__schema.sql` 创建。

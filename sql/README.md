# Bixi 数据库文档

## 数据库脚本总览

**数据库类型**: MySQL 8.0.16+（必须执行 `CHECK` 约束）
**字符集**: utf8mb4
**排序规则**: utf8mb4_unicode_ci
**总表数**: 100 个（68 个项目表 + 32 个 Flowable 7.1.0 引擎表）

### 表分布

| 模块 | 表前缀 | 说明 |
|------|--------|------|
| 核心系统 | `sys_*` | 用户、角色、菜单、权限、字典等 |
| 工作流 | `wf_*` | 流程定义、实例、审批记录等 |
| 表单管理 | `wf_form`, `sys_form_permission` 等 | 动态表单、表单版本、表单权限等 |
| AI 模块 | `ai_*` | 会话、消息、文档、向量等 |
| 代码生成 | `gen_*` | 数据源、字段配置、模板等 |
| 定时任务 | `sys_job*`, `QRTZ_*` | 系统任务表和 Quartz 原生表 |
| 分布式事务 | `undo_log` | Seata AT 模式回滚日志，仅启用 Seata 的库使用（`V5`） |
| 工作流引擎 | `ACT_*`, `FLW_*` | Flowable 7.1.0 引擎表，上游建表脚本原样保留 |

表结构在 `migrations/V1__schema.sql`（项目表与引擎表）与 `migrations/V5__seata_undo_log.sql`（`undo_log`），`grep -c '^CREATE TABLE' sql/migrations/V1__schema.sql sql/migrations/V5__seata_undo_log.sql` 可复查项目表数。

`V1` → `V5` 由 Flyway 在应用启动时按版本顺序执行，只对**全新空库**生效。`baseline-on-migrate` 保持 `false`：非空且没有 `flyway_schema_history` 的库会直接失败，不会重放基线。

---

## 快速开始

- Docker Compose：按[项目快速开始](../../README.md#快速开始)创建并验收新环境；表结构由 `bixi-upms`（cloud）或 `bixi-single`（single）启动时的 Flyway 创建。
- Ubuntu 原生部署：按[原生发行指南](../../deploy/native/README.md#fresh-database-only)创建空库并先启动一次应用，再用发行包内的 `ops/init-db.sh` 注入运行期密钥。

运行期密钥（管理员密码哈希、OAuth client secret）不进入任何 `V*.sql`，由 `deploy/mysql/05_runtime_secrets.sh` 在迁移执行者健康后注入，语句幂等可重复执行。

不要手工重放 `V1`–`V5`，也不要把它们当作已有数据库的升级路径。迁移失败时先看 `flyway_schema_history` 与执行者日志；只有确认 `mysql-data` 是可丢弃的新卷时，才能执行 `make stop`、`docker volume rm bixi_mysql-data`，然后重试对应的 `make start-cloud` 或 `make start-single`。

### Seata `undo_log`（`V5`）

`bixi-common-seata` 默认关闭，只有显式启用分布式事务时才需要 `undo_log`。该表由 `V5__seata_undo_log.sql` 前滚创建，**没有**改动 `V1`–`V4` 基线：

- 全新空库：Flyway 按 `V1` → `V5` 顺序自动建表，无需手工操作。
- 已经执行过 `V1`–`V4` 的库（`flyway_schema_history` 中没有 `V5`）：应用下次启动时 Flyway 会自动补执行 `V5`，这是唯一的升级路径。
- 如果库中已有人工创建的 `undo_log`：`V5` 会因表已存在而失败，需人工比对结构（7 个字段 + `ux_undo_log(xid, branch_id)` 唯一键）后决定是否手工登记 `V5`。
- 每个参与全局事务的物理库都需要一张；cloud/single 默认共用一个库时只需一次。启用步骤与风险见 [bixi-common-seata 文档](../docs/modules/bixi-common/bixi-common-seata/README.md)。

---

## 📖 文档目录

```
sql/
├── README.md                      # 本文件（数据库概览与 Flyway 说明）
├── DATABASE.md                    # 数据库设计文档
├── DATA_DICTIONARY.md             # 数据字典
├── dev/                           # 开发/验收专用种子（不进 Flyway，生产不加载）
│   └── acceptance_seed.sql        # 验收影子域的按钮权限
├── generated/                     # 生成器输出的菜单 SQL
└── migrations/                    # Flyway 唯一手写目录
    ├── README.md                  # 迁移规则与执行者约定
    ├── V1__schema.sql             # 表结构与表内主键/唯一键（含 Flowable 引擎表）
    ├── V2__seed.sql               # 种子数据（菜单、字典、角色授权、OAuth 客户端）
    ├── V3__constraints.sql        # 外键、CHECK、额外唯一约束
    ├── V4__indexes.sql            # 性能索引
    └── V5__seata_undo_log.sql     # Seata AT 模式 undo_log（默认关闭，仅启用时需要）
```

`sql/dev/` 是唯一允许存在「非生产种子」的目录：里面的内容由部署脚本按开关显式加载，不参与 Flyway 版本管理，也不得出现 `sys_menu.path` 形式的产品路由。目前只有 `acceptance_seed.sql`，由 `scripts/bixi.sh acceptance-seed` 在 `BIXI_ACCEPTANCE_ENABLED=true` 时执行。

Compose 的运行时密钥由 `scripts/bixi.sh` 在迁移执行者（`bixi-upms` 或 `bixi-single`）健康后调用 `deploy/mysql/05_runtime_secrets.sh` 写入；Ubuntu 原生部署在应用首次启动完成迁移后运行发行包内的 `ops/init-db.sh` 注入。

---

## 🎯 核心设计理念

### 1. 多租户支持

业务主表通常包含 `tenant_id` 字段，支持 SaaS 多租户模式；中间关系表、Quartz 原生表和部分配置表按实际用途保留精简字段。

```sql
`tenant_id` VARCHAR(32) DEFAULT NULL COMMENT '租户id'
```

**隔离策略**：
- 通过 MyBatis Plus 拦截器实现数据隔离
- 查询时自动添加 `tenant_id` 条件
- 支持租户级数据备份和恢复

### 2. 逻辑删除

业务主表通常包含 `del_flag` 字段，实现软删除；中间关系表、Quartz 原生表和部分配置表按实际用途保留精简字段。

```sql
`del_flag` CHAR(1) DEFAULT '0' COMMENT '删除标志（0正常 1删除）'
```

**优点**：
- ✅ 数据可恢复
- ✅ 保留审计记录
- ✅ 支持数据统计分析

### 3. 审计字段

业务主表通常包含完整的审计字段：

```sql
create_by BIGINT       -- 创建人
update_by BIGINT       -- 修改人
create_time DATETIME   -- 创建时间
update_time DATETIME   -- 修改时间
```

**用途**：
- 完整的操作记录
- 便于问题追溯
- 支持合规要求

### 4. 主键设计

**统一使用 `BIGINT` 作为主键类型**：

```sql
id BIGINT NOT NULL COMMENT '主键ID'
```

**主键生成策略**：
- 使用雪花算法（Snowflake）
- 保证分布式环境下 ID 唯一性
- ID 长度 19 位

---

## 🔗 表关系说明

### RBAC 权限模型

```
sys_user (用户)
  ├── N:M sys_role (角色) ←────┐
  │         ↑                   │
  │         │ 通过              │
  │         │ sys_user_role     │
  │         │                   │
  ├── N:M sys_menu (菜单) ──────┴── 通过 sys_role_menu
  │
  └── N:1 sys_dept (部门)
```

**关键关系**：
- 用户-角色：多对多（`sys_user_role`）
- 角色-菜单：多对多（`sys_role_menu`）
- 用户-部门：多对一（`sys_user.dept_id` → `sys_dept.id`）

`sys_menu.parent_id` 和 `sys_dept.parent_id` 使用根节点哨兵值，因此约束脚本不为这两个字段创建自引用外键。

### 工作流模型

```
wf_process_definition (流程定义)
  └── 1:N wf_process_instance (流程实例)
        ├── 1:N wf_task (任务，Flowable原生表)
        └── 1:N wf_approval_record (审批记录)
```

**扩展说明**：
- 项目扩展了 Flowable 原生表
- 通过 `process_definition_id`、`process_instance_id` 关联
- 支持中国式审批（转办、委派、驳回、会签）

### AI 模块关系

```
ai_session (会话)
  └── 1:N ai_message (消息)

ai_document (文档)
  └── 1:N ai_embedding (向量嵌入)
```

**使用场景**：
- `ai_session` + `ai_message`：实时对话
- `ai_document` + `ai_embedding`：RAG 知识库

---

## 📝 数据字典

详细的数据字典请查看：[DATA_DICTIONARY.md](DATA_DICTIONARY.md)

### 通用枚举值

| 字段 | 值 | 含义 |
|------|-----|------|
| `del_flag` | 0 | 正常 |
| `del_flag` | 1 | 已删除 |
| `status` | 0 | 正常/启用 |
| `status` | 1 | 停用/禁用 |
| `status` | 2 | 审核中 |

---

## ⚙️ 配置说明

### MySQL 配置要求

**最低版本**: MySQL 8.0.16+

**推荐配置** (`my.cnf`):
```ini
[mysqld]
# 字符集
character-set-server=utf8mb4
collation-server=utf8mb4_unicode_ci

# 连接数
max_connections=500

# 缓存
innodb_buffer_pool_size=1G

# 日志
slow_query_log=1
slow_query_log_file=/var/log/mysql/slow.log
long_query_time=2
```

### 应用配置

**数据源配置** (`application.yml`):
```yaml
spring:
  datasource:
    driver-class-name: com.mysql.cj.jdbc.Driver
    url: jdbc:mysql://localhost:3306/bixi?useUnicode=true&characterEncoding=utf8&zeroDateTimeBehavior=convertToNull&useSSL=true&serverTimezone=GMT%2B8
    username: root
    password: your-password
```

---

## 🔍 索引优化

**基础索引已包含在初始化脚本中**，更多性能优化请查看：[V4__indexes.sql](migrations/V4__indexes.sql)

**常用查询索引**：
```sql
-- 用户表常用查询
CREATE INDEX idx_user_phone ON sys_user(phone);
CREATE INDEX idx_user_email ON sys_user(email);

-- 日志表时间范围查询
CREATE INDEX idx_log_type_date ON sys_log(type, create_time);

-- AI 消息会话查询
CREATE INDEX idx_msg_session_time ON ai_message(session_id, create_time DESC);
```

---

## 🔒 约束说明

**唯一约束**（新库初始化必须执行 [V3__constraints.sql](migrations/V3__constraints.sql)）：
```sql
-- 用户表按租户唯一；phone 和 email 为 NULL 时可有多条记录
ALTER TABLE sys_user ADD CONSTRAINT uk_user_tenant_username UNIQUE (tenant_id, username);
ALTER TABLE sys_user ADD CONSTRAINT uk_user_tenant_phone UNIQUE (tenant_id, phone);
ALTER TABLE sys_user ADD CONSTRAINT uk_user_tenant_email UNIQUE (tenant_id, email);

-- 未删除的字典类型按租户唯一；active_type 为 V1__schema.sql 中的生成列
ALTER TABLE sys_dict ADD CONSTRAINT uk_dict_tenant_active_type UNIQUE (tenant_id, active_type);
```

**外键约束**：
- `V3__constraints.sql` 同时创建外键和检查约束，按初始化顺序完整执行。

---

## 📦 数据库维护

### 备份

```bash
# 完整备份
mysqldump -u root -p bixi > bixi_backup_$(date +%Y%m%d).sql

# 仅备份结构
mysqldump -u root -p --no-data bixi > bixi_schema.sql

# 仅备份数据
mysqldump -u root -p --no-create-info bixi > bixi_data.sql
```

### 恢复

```bash
mysql -u root -p bixi < bixi_backup_20260328.sql
```

### 性能分析

```sql
-- 查看慢查询
SELECT * FROM mysql.slow_log ORDER BY query_time DESC LIMIT 10;

-- 分析表
ANALYZE TABLE sys_user;

-- 优化表
OPTIMIZE TABLE sys_log;
```

---

## 🛠️ 故障排查

### 常见问题

**1. 字符集问题**
```sql
-- 检查字符集
SHOW VARIABLES LIKE 'character%';
SHOW VARIABLES LIKE 'collation%';

-- 修改数据库字符集
ALTER DATABASE bixi CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

**2. 连接数不足**
```sql
-- 查看当前连接数
SHOW STATUS LIKE 'Threads_connected';

-- 查看最大连接数
SHOW VARIABLES LIKE 'max_connections';

-- 修改最大连接数（临时）
SET GLOBAL max_connections=500;
```

**3. 慢查询优化**
```sql
-- 启用慢查询日志
SET GLOBAL slow_query_log=1;
SET GLOBAL long_query_time=2;
```

---

## 📚 更多文档

- [数据库设计文档](DATABASE.md) - 详细的表结构和设计说明
- [数据字典](DATA_DICTIONARY.md) - 所有字段的详细说明
- [性能优化指南](#) - TODO: 待创建
- [升级指南](#) - TODO: 待创建

---

## 🤝 贡献

如需修改数据库结构，请遵循以下流程：

1. **修改 SQL 脚本**：
   - 在相应的 `.sql` 文件中添加变更
   - 或创建新的版本脚本（如：`V1.0.1__add_xxx.sql`）

2. **更新文档**：
   - 更新 `DATABASE.md` 中的表结构说明
   - 更新 `DATA_DICTIONARY.md` 中的字段说明
   - 更新 ER 图（如有变更）

3. **测试验证**：
   - 在本地测试 SQL 脚本可正确执行
   - 验证应用程序可正常运行

---

## 📄 许可证

[MIT License](../../LICENSE)

---

**最后更新**: 2026-03-28
**维护者**: Bixi Team

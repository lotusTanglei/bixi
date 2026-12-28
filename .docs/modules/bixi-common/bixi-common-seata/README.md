# bixi-common-seata

Seata 分布式事务客户端封装模块。**能力已就绪，但默认关闭；当前没有任何业务代码使用 `@GlobalTransactional`，也未在生产环境验证。**

## 当前状态

| 项目 | 状态 |
|---|---|
| 客户端依赖 | `org.apache.seata:seata-spring-boot-starter`，版本由 `bixi-common-bom` 的 `seata.version` 统一管理（当前 2.1.0，与 Spring Cloud Alibaba 2023.0.3.2 对齐） |
| 自动配置 | `SeataAutoConfiguration` 仅在 `seata.enabled=true` 时加载 |
| 默认值 | 引入本模块的应用默认 `seata.enabled=false`，不会连接 Seata Server |
| cloud 配置模板 | `deploy/nacos/application-dev.yml`、`deploy/native/nacos/application-prod.yml` 的 `seata.*` 段，registry/config 默认走 Nacos |
| 数据库 | 全新库由 `01_schema.sql` 创建 `undo_log`；已有库执行 `migrations/20261228_seata_undo_log.sql` |
| 验证 demo | `examples/seata-demo/`，两个服务各写一张表，第二步抛异常验证第一步回滚 |
| single | 未引入本模块，行为不变 |

## 模块职责

- 提供 Seata 客户端依赖和 `SeataAutoConfiguration`。
- 提供 `seata-config.yml` 作为客户端参数模板（事务组、重试、undo、传输、registry/config）。
- 通过 `SeataDefaultsEnvironmentPostProcessor` 把 `seata.enabled` 的默认值固定为 `false`，避免“只加依赖就尝试连接 Seata Server”。
- 不包含任何业务事务代码，也不替代业务侧的补偿、幂等和最终一致性设计。

## 关键文件

| 文件 | 说明 |
|---|---|
| `SeataAutoConfiguration.java` | 条件化自动配置入口，`seata.enabled=true` 时加载 |
| `SeataDefaultsEnvironmentPostProcessor.java` | 默认关闭 Seata 的环境后处理器 |
| `src/main/resources/seata-config.yml` | 客户端默认参数模板，优先级低于 Nacos/application.yml/环境变量 |
| `src/main/resources/META-INF/spring.factories` | 注册环境后处理器 |
| `src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` | 注册自动配置 |

## 如何启用

### cloud 模式

1. 选择需要参与全局事务的服务，在其 `pom.xml` 增加（版本由 BOM 管理，无需写版本号）：

   ```xml
   <dependency>
       <groupId>com.lotus</groupId>
       <artifactId>bixi-common-seata</artifactId>
   </dependency>
   ```

2. 在 **每个参与库** 执行 `undo_log` 迁移：

   ```bash
   mysql -h <host> -u <user> -p <database> < bixi-project-documents/sql/migrations/20261228_seata_undo_log.sql
   ```

3. 部署好 Seata Server（2.1.0），并把它注册到 Nacos。客户端模板默认读取：

   - `seata.registry.type=nacos`
   - `seata.registry.nacos.application=seata-server`
   - `seata.registry.nacos.server-addr=${NACOS_HOST}:${NACOS_PORT}`
   - `seata.registry.nacos.namespace=${NACOS_NAMESPACE}`
   - `seata.config.type=nacos`
   - `seata.config.nacos.data-id=seataServer.properties`

   如果 Seata Server 使用不同的 namespace、group 或 dataId，在 Nacos 中覆盖 `SEATA_REGISTRY_*`、`SEATA_CONFIG_*` 对应变量。

4. 打开开关：

   ```bash
   # .env（不要提交）
   SEATA_ENABLED=true
   SEATA_SERVER_ADDR=seata-server:8091
   ```

   或直接在 Nacos 中把 `seata.enabled` 改为 `true`。`SEATA_SERVER_ADDR` 只在 file 注册模式下使用；Nacos 注册模式以注册中心返回的地址为准。

5. 重启服务，确认日志出现 Seata 客户端初始化、并且能连上 TC。业务方法需要显式加 `@GlobalTransactional` 才会开启全局事务；本模块不会自动给现有接口加注解。

### single 模式

`bixi-single` 当前没有引入 `bixi-common-seata`，因此 `SEATA_ENABLED` 对 single 不生效，行为与改动前一致。

single 是单进程、单数据源部署，通常不需要分布式事务；如果确实要在 single 内验证 Seata AT，可临时把本模块加入 `bixi-single` 依赖，并使用 file 注册：

```yaml
seata:
  enabled: true
  tx-service-group: bixi_tx_group
  service:
    vgroup-mapping:
      bixi_tx_group: default
    grouplist:
      default: 127.0.0.1:8091
  registry:
    type: file
  config:
    type: file
```

该路径未在本次改动中验证，也不建议用于生产。

## undo_log 与数据库升级

- 全新空库：`bixi-project-documents/sql/01_schema.sql` 已包含 `undo_log`。
- 已有库：**不要重放 `01_schema.sql`**，执行 `bixi-project-documents/sql/migrations/20261228_seata_undo_log.sql`。
- 每个参与全局事务的物理库都要有 `undo_log`。默认 cloud/single 共用一个业务库时只需执行一次；独立数据源需要分别执行。
- 迁移脚本可重复执行：结构兼容时跳过，结构冲突时报错，不会覆盖已有数据。
- `undo_log` 会随事务量增长，需要在业务低峰期按 `log_created` 清理已完成的记录；Seata Server 也会清理自己存储的全局/分支事务记录，两者不是同一张表。

### 如果未来 Flyway 接管

当前仓库仍使用 `bixi-project-documents/sql/migrations` + `bixi_schema_migration` 账本。若按团队规范迁移到 Flyway：

1. 把现有 `01_schema`/`02_data`/`03_constraints`/`04_indexes` 固化为 `V1`~`V4` 基线，不再修改已执行文件。
2. 新增 `sql/migrations/V5__seata_undo_log.sql`，内容与本文件等价（`CREATE TABLE IF NOT EXISTS` + 结构校验）。
3. cloud 仅由 `bixi-upms` 执行 Flyway；single 由 `bixi-single` 执行；其余模块关闭 Flyway，避免多实例并发迁移。
4. 多数据库场景使用 Flyway 多 schema 配置或为每个服务单独配置迁移位置，不能假设所有服务共享一个库。

## 验证 demo

`examples/seata-demo/` 是一个独立的、仅用于开发的 Spring Boot 示例，不属于 Maven reactor，也不会被业务代码引用：

- `order` 服务：写 `bixi_seata_order.demo_order`，通过 `@GlobalTransactional` 调用 `stock` 服务。
- `stock` 服务：写 `bixi_seata_stock.demo_stock`，然后抛出异常。
- 预期：`order` 的第一步写入和 `stock` 的第二步写入都被回滚，两张表计数均为 0。
- 需要 Docker Compose（MySQL + Seata Server）和 JDK 17/Maven；缺少任一项时脚本会明确打印 `SKIPPED`。

```bash
cd examples/seata-demo
./verify.sh
```

手动执行步骤、端口、库名和清理方式见 [examples/seata-demo/README.md](../../../../examples/seata-demo/README.md)。

## 本次验证边界

- 已验证：模块编译、默认关闭单测、自动配置条件单测、双模 Maven reactor 校验、运行配置静态门禁、demo 编译。
- 未验证：真实 Seata Server + MySQL 下的两服务回滚。本次执行环境没有 Docker/MySQL/Seata Server，`examples/seata-demo/verify.sh` 按设计跳过。
- 未在生产环境验证：Seata Server 高可用、Nacos 鉴权、网络分区、TC 不可用时的降级、长事务、锁冲突、undo_log 清理、跨库/分库分表场景均未验证。

## 限制与风险

1. **默认关闭不等于零影响**：引入依赖后，Seata 的自动配置类仍在 classpath；本模块用环境后处理器把 `seata.enabled` 默认设为 `false`，但业务方仍应确认启动日志没有建立事务通道。
2. **AT 模式约束**：只支持支持主键/唯一键定位的 SQL；复杂 SQL、批量更新、无主键表、部分 DDL 可能无法正确生成回滚镜像。使用前必须在目标表上做回滚验证。
3. **全局锁竞争**：热点行并发更新会出现全局锁冲突和重试，可能放大 RT；需要评估业务峰值和 `lock.retry-*` 参数。
4. **可用性依赖**：启用后，服务启动和全局事务提交/回滚依赖 TC；TC 不可用时业务会失败或阻塞，不能把 Seata 当成“无成本开关”。
5. **undo_log 增长**：必须监控表大小并制定清理策略；清理不能删除仍在进行中的事务记录。
6. **数据源代理**：Seata 通过数据源代理接管连接。使用 dynamic-datasource、Druid、多数据源或读写分离时，需要确认每个实际数据源都被代理，必要时使用 `seata.excludes-for-auto-proxying` 排除不需要代理的数据源。
7. **Nacos 配置一致性**：`seata.registry.nacos.*` 与 `seata.config.nacos.*` 必须和 Seata Server 实际注册/配置一致；dataId 默认按 `seataServer.properties`，不一致时客户端会读不到 TC 配置。
8. **未接入业务**：当前没有任何 `@GlobalTransactional` 业务代码，不能据此宣称现有跨服务调用已经具备分布式事务保证。

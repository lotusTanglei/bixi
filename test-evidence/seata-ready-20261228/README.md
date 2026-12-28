# Seata 能力就绪（2026-12-28，Asia/Shanghai）

分支：`ai/seata-ready`（基于 `trae/agent-50812b893a3f39c1` 的 `eb426a8`）。
范围：让 `bixi-common-seata` 具备可启用、可迁移、可验证的能力；**不要求现有业务使用分布式事务，不给业务代码加 `@GlobalTransactional`，不改 `.env`。**

## 结论

- `bixi-common-seata` 保留，依赖改为 `org.apache.seata:seata-spring-boot-starter`，版本由 `bixi-common-bom` 的 `seata.version` 统一管理（2.1.0，与 Spring Cloud Alibaba 2023.0.3.2 对齐）。
- 模块默认关闭：`SeataDefaultsEnvironmentPostProcessor` 把 `seata.enabled` 的默认值固定为 `false`；显式配置仍可覆盖。
- cloud 配置模板写入 `deploy/nacos/application-dev.yml` 和 `deploy/native/nacos/application-prod.yml`，包含 tx-service-group、vgroup-mapping、data-source-proxy、Nacos registry/config；默认 `SEATA_ENABLED=false`。
- `undo_log` 已加入 `01_schema.sql`，并新增 `migrations/20261228_seata_undo_log.sql` 供已有库升级；迁移可重复执行、结构冲突会报错。
- 新增 `examples/seata-demo/`：两个独立 Spring Boot 服务各写一张表，第二步抛异常，脚本验证两张表都回滚；同时提供正向对照。
- `bixi-single` 未引入该模块，single 行为不变。

## 改动文件

新增：

- `bixi-common/bixi-common-seata/src/main/java/com/lotus/bixi/common/seata/SeataDefaultsEnvironmentPostProcessor.java`
- `bixi-common/bixi-common-seata/src/main/resources/META-INF/spring.factories`
- `bixi-common/bixi-common-seata/src/test/java/com/lotus/bixi/common/seata/SeataAutoConfigurationTest.java`
- `bixi-common/bixi-common-seata/src/test/java/com/lotus/bixi/common/seata/SeataDefaultsEnvironmentPostProcessorTest.java`
- `bixi-project-documents/sql/migrations/20261228_seata_undo_log.sql`
- `examples/seata-demo/`（pom、两个服务、SQL、Compose、README、verify.sh）

修改：

- `bixi-common/bixi-common-bom/pom.xml`：`seata.version=2.1.0`，新增 `seata-spring-boot-starter` 与 `bixi-common-seata` 的 dependencyManagement。
- `bixi-common/bixi-common-seata/pom.xml`：替换旧 Alibaba starter。
- `SeataAutoConfiguration.java`：修正包名/自动配置路径，条件化到 `seata.enabled=true`，移除重复的 `@EnableAutoDataSourceProxy`（交给官方 starter）。
- `seata-config.yml`：按 Seata 2.1.0 属性名重写，默认 file 注册/配置，Nacos 由部署模板覆盖。
- `AutoConfiguration.imports`：修正为真实类名。
- `bixi-project-documents/sql/01_schema.sql`：新增 `undo_log`。
- `deploy/nacos/application-dev.yml`、`deploy/native/nacos/application-prod.yml`：新增 `seata.*` 模板，默认关闭。
- `compose.yaml`、`.env.example`：新增 `SEATA_ENABLED=false`、`SEATA_SERVER_ADDR`，保持 opt-in。
- `scripts/verify-runtime-config.sh`：新增默认关闭与 Nacos 模板门禁。
- `.docs/modules/...`、`.docs/2_CAPABILITIES.md`：能力状态、启用方式、限制与风险。

完整 diff 见仓库根目录的 `seata-ready-key.diff`（导出产物，不提交）；`git diff --stat` 见 [diff-stat.txt](diff-stat.txt)。

## 验证命令与结果

以下均在当前工作树执行，未使用 `maven.test.skip`、`-DskipTests` 以外的跳过参数。

| 命令 | 退出码 | 结果与证据 |
| --- | ---: | --- |
| `mvn -Pcloud -pl bixi-common/bixi-common-seata -am -DskipTests package` | 0 | 模块及依赖编译/打包成功，`module-package.txt` |
| `mvn -Pcloud -pl bixi-common/bixi-common-seata org.apache.maven.plugins:maven-surefire-plugin:3.2.5:test` | 0 | 5 tests，0 失败/错误/跳过，`module-tests.txt` |
| `mvn -f examples/seata-demo/pom.xml -DskipTests package` | 0 | demo 编译打包成功，`demo-compile.txt` |
| `./examples/seata-demo/verify.sh` | 0 | 打印 `SKIPPED: missing docker`，**未执行真实回滚**，`demo-verify.txt` |
| demo 启动烟测（无 Seata Server） | 1 | 按预期在 TC 注册处失败，证明 file registry/grouplist 配置已生效，`demo-smoke-no-server.txt` |
| `./scripts/verify-architecture.sh` | 0 | cloud/single reactor 架构检查通过，`architecture-check.txt` |
| `./scripts/verify-runtime-config.sh` | 0 | 运行配置/默认关闭门禁通过，`runtime-config-check.txt` |
| `git diff --check` | 0 | 无空白错误，`diff-check.txt` |

补充说明：

- 本机 Maven 3.8.8 默认解析到 surefire 2.12.4，不能发现 JUnit 5 测试；因此上表显式使用 3.2.5。项目 CI 的测试发现机制未在本次改动中调整，这属于既有构建配置问题。
- 本机没有 `make`，所以用脚本直接执行 `make architecture-check` / `make runtime-config-check` 的底层命令。
- 本机没有 `.codegraph` 可执行文件，未能执行 `codegraph sync .`；未修改 `.codegraph` 索引。

## 未完成项

1. **真实两服务回滚未验证**：当前环境没有 Docker、MySQL、Seata Server，`examples/seata-demo/verify.sh` 按设计跳过。需要在具备这些依赖的环境执行，并把 `demo_order=0, demo_stock=0` 的输出补进本目录。
2. **cloud 真实 Nacos + Seata Server 未验证**：模板默认关闭，未启动 cloud 环境验证启用后的注册、配置拉取、TC 连接与回滚。
3. **single 启用路径未验证**：single 未引入模块，文档中的临时启用方式没有实际执行。
4. **Seata Server 高可用/存储未验证**：file 存储只用于 demo；生产需要独立评估 DB/Redis 存储、集群和 Nacos 鉴权。
5. **未修改任何业务代码**：没有给现有跨服务调用加 `@GlobalTransactional`，所以不能宣称现有业务已具备分布式事务保证。
6. **未推送远端**：按要求只在本地 `ai/seata-ready` 分支提交，并导出 patch。

## 风险

- **默认关闭依赖环境后处理器**：如果某个应用自定义了 `EnvironmentPostProcessor` 顺序或以更高优先级写入 `seata.enabled`，显式配置仍会生效；这是预期行为，但需要启动日志确认没有误连 TC。
- **AT 模式 SQL 约束**：无主键表、复杂批量 SQL、部分 DDL 可能无法生成正确回滚镜像；必须在目标表做实测。
- **全局锁与可用性**：启用后业务提交/回滚依赖 TC，热点行会出现锁竞争；TC 故障会放大业务失败面。
- **undo_log 增长**：需要监控和清理策略；清理不能删除进行中的事务记录。
- **多数据源**：dynamic-datasource/Druid/读写分离下需要确认每个物理数据源都被代理。
- **Nacos 配置一致性**：`registry.nacos.*` 与 `config.nacos.*` 必须和 Seata Server 实际注册/配置一致，dataId 默认按 `seataServer.properties`。
- **未生产验证**：以上能力只到“可编译、可配置、可跳过验证”的程度，不能作为生产可用结论。

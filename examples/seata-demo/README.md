# Seata AT 两服务回滚 demo（dev-only）

这是一个**仅用于开发验证**的独立示例，不属于 Bixi Maven reactor，也不会被任何业务模块依赖。它用来回答一个问题：Seata AT 开启后，第二个服务写库后抛异常，第一个服务已经写入的数据是否会被回滚。

## 场景

```
POST /order/rollback
  order-service (18081, bixi_seata_order)
    1. @GlobalTransactional 开启全局事务
    2. INSERT demo_order
    3. POST http://127.0.0.1:18082/stock/reserve?fail=true，携带 TX_XID
  stock-service (18082, bixi_seata_stock)
    4. INSERT demo_stock
    5. 抛 IllegalStateException
  => 期望 demo_order=0, demo_stock=0
```

`/order/commit` 是正向对照：`fail=false` 时两个服务都提交，期望 `demo_order=1, demo_stock=1`。

## 前置条件

- JDK 17、Maven 3.8+
- Docker 和 Docker Compose
- 端口 `3307`（MySQL）、`18091`（Seata Server）、`18081/18082`（两个服务）可用；可以通过环境变量覆盖前两个端口

## 一键验证

```bash
cd examples/seata-demo
./verify.sh
```

脚本会：

1. 启动 MySQL 8.4.3 和 Seata Server 2.1.0（file 存储模式）；
2. 用 `sql/init.sql` 创建两个库、两张业务表和各自的 `undo_log`；
3. 编译并启动两个 Spring Boot 进程；
4. 先跑正向对照，确认两个服务都能提交；
5. 再跑回滚场景，确认 HTTP 500 且两张表计数都为 0；
6. 默认清理容器和卷；设置 `SEATA_DEMO_KEEP=1` 可保留现场。

如果没有 Docker、Docker 未运行或缺少 JDK/Maven/curl，脚本会打印：

```text
SKIPPED: missing docker; cannot run the Seata rollback demo.
```

并以 0 退出。**跳过不等于验证通过**，不能把 SKIPPED 记成回滚已验证。

## 手动执行

```bash
# 1. 基础设施
docker compose up -d mysql seata-server

# 2. 等 MySQL 可用
docker compose exec -T mysql sh -c 'MYSQL_PWD=seata-demo mysqladmin ping -h 127.0.0.1 -uroot'

# 3. 编译
mvn -q -DskipTests package

# 4. 启动两个服务（两个终端）
MYSQL_HOST=127.0.0.1 MYSQL_PORT=3307 MYSQL_USERNAME=root MYSQL_PASSWORD=seata-demo \
  SEATA_SERVER_ADDR=127.0.0.1:18091 \
  java -jar target/bixi-seata-demo-1.0.0.jar --spring.profiles.active=stock

MYSQL_HOST=127.0.0.1 MYSQL_PORT=3307 MYSQL_USERNAME=root MYSQL_PASSWORD=seata-demo \
  SEATA_SERVER_ADDR=127.0.0.1:18091 \
  java -jar target/bixi-seata-demo-1.0.0.jar --spring.profiles.active=order

# 5. 正向对照
curl -i -X POST http://127.0.0.1:18081/order/commit

# 6. 回滚场景（应返回 500）
curl -i -X POST http://127.0.0.1:18081/order/rollback

# 7. 检查计数
docker compose exec -T mysql mysql -uroot -pseata-demo -N -B \
  -e 'SELECT COUNT(*) FROM bixi_seata_order.demo_order; SELECT COUNT(*) FROM bixi_seata_stock.demo_stock;'

# 8. 清理
docker compose down -v
```

## 关键实现说明

- `order` 服务用 `io.seata`/`org.apache.seata` 的 `@GlobalTransactional` 开启全局事务；这是 demo 代码，不是 Bixi 业务代码。
- 出站调用手动设置 `TX_XID` 请求头；`seata-spring-boot-starter` 的 HTTP 拦截器在 `stock` 服务入站时绑定 XID，使 `stock` 的写入加入同一个全局事务。
- 两个服务各有一个数据源和一个 `undo_log`；Seata 自动代理数据源。
- `stock` 先 INSERT 再抛异常，确保验证的是“第二步失败导致第一步回滚”，而不是“第二步没写”。

## 已知限制

- 使用 file registry/config，目的是不依赖 Nacos；Bixi cloud 模板使用 Nacos，见 `deploy/nacos/application-dev.yml`。
- 只验证 AT 模式回滚；未覆盖 TC 不可用、网络分区、锁冲突、undo_log 清理、分库分表、Seata Server 高可用。
- 本次提交所在环境没有 Docker/MySQL/Seata Server，脚本按设计跳过；真实回滚结果需要在具备上述依赖的环境执行后记录。

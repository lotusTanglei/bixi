# S4 审计：demo 示例域能否迁出 `bixi-upms-biz`

- 审计对象：`bixi-module/bixi-upms-biz/src/main/java/com/lotus/bixi/upms/demo/**`（含 `leave`）及其 SQL、前端、装配、验收引用
- 审计基线：分支 `ai/p1-acceptance` 的 `d36b0c0`
- 审计方式：只读代码与脚本实测；未执行 Maven / Docker / MySQL（环境限制见 §6）
- 结论等级：**确认的问题**（有文件行号或命令输出）／**待验证**（需要构建或运行环境）

## 0. 结论

**本次 S4 不执行迁出。** 不是"难度大"，而是三条硬约束中的任意一条都足以否决：

1. **`demo/leave` 与 UPMS owner 强耦合**：4 个文件在编译期直接引用 `bixi-upms-biz` 主源码里的 6 个类，并依赖 5 组 `upms*` owner bean 限定符。迁出即产生 `biz→biz` 主依赖，与 `AGENTS.md`「一个业务域只能有一个业务实现模块」和 `scripts/verify-architecture.sh` 的 `biz-to-biz` 规则直接冲突（§3.3 有反例输出）。
2. **cloud 形态没有合法的装配入口**：cloud 下 `/admin/demo/**` 的唯一宿主就是 `bixi-upms-biz` 自身（它同时是业务模块和 Spring Boot 应用）。新的 `*-biz` jar 要么被 `bixi-upms-biz` compile 依赖（=候选 1 违规），要么只能新建一个部署入口 `bixi-demo`，那就是**新增一个微服务**：12 处装配点 + 网关路由 + Nacos 配置 + 双模验收（§4 清单）。
3. **构建不可验证**：本环境无 `java` / `mvn` / `docker` / `mysql`。模块图、`@ComponentScan`/`@MapperScan`、Flyway 执行者、网关路由都属于"改完必须构建并起容器才能确认"的改动。按用户 S4 第 4 条约定，这种情况应停下给方案，而不是硬迁。

同时确认：**`demo/task` 本身是依赖干净的**（只依赖 `bixi-common-*`），一旦按 §4 补齐装配，它是可以迁的；真正挡住整包迁移的是 `demo/leave`。

## 1. 现状盘点

| 维度 | 实测值 | 证据 |
| --- | --- | --- |
| 主源码 | 24 个 Java 文件 | `find bixi-module/bixi-upms-biz/src/main/java/com/lotus/bixi/upms/demo -name '*.java' \| wc -l` |
| 测试 | 9 个 Java 文件 | 同上，路径 `src/test/java/...` |
| 代码量 | 3331 行（main + test） | `xargs wc -l` |
| 端点 | 4 组：`/demo/task`、`/demo/leave`、`/demo/leave/internal`、`/demo/leave/recovery` | 各 Controller 的 `@RequestMapping` |
| 表 | 4 张：`biz_demo_task`、`demo_leave_request`、`demo_leave_command`、`demo_leave_booking` | `sql/migrations/V1__schema.sql` |
| 种子 | 13 行 `sys_menu`（菜单 5000/5001、按钮 5002–5005、5010–5014、5016–5017） | `sql/migrations/V2__seed.sql:209-214,458-464` |
| 索引 | 6 行 | `sql/migrations/V4__indexes.sql` |
| 约束 | 0 行（`demo_leave_*` 的 CHECK 写在 V1 建表内） | `grep -c demo sql/migrations/V3__constraints.sql` |
| 前端 | 7 个文件（`api/demo/{task,leave}.ts` + `views/demo/task/{index,form}.vue` + `views/demo/leave/{index,form,detail}.vue`） | `find bixi-ui/src -path '*demo*'` |
| 黑盒验收 | `/admin/demo/task` 全 CRUD + `/admin/demo/leave` 流程与权限拒绝 | `scripts/acceptance.mjs:112-227,539-608` |
| 文档/技能引用 | 6 处路径引用 | `AGENTS.md:42`、`skills/bixi-context/SKILL.md:27,35`、`skills/bixi-feature/SKILL.md:29,36`、`scripts/validate-skills.mjs:18`、`scripts/validate-skills.test.mjs:21` |

## 2. 依赖边界实测

### 2.1 `demo/task`：依赖干净，可迁

`DemoTaskController` / `DemoTaskQuery` / `DemoTask` / `DemoTaskMapper` / `DemoTaskService` / `DemoTaskServiceImpl` 的全部项目内 import 只有：

- `com.lotus.bixi.common.core.util.R`
- `com.lotus.bixi.common.log.annotation.SysLog`
- `com.lotus.bixi.common.mybatis.base.BaseEntity`
- `com.lotus.bixi.common.security.annotation.HasPermission`

不引用 UPMS 契约、不引用 UPMS 服务、不引用 `upms*` bean。也就是说 `demo/task` 唯一缺的不是依赖，而是**装配宿主**。

### 2.2 `demo/leave`：直接依赖 `bixi-upms-biz` 主源码

| 引用位置 | 被引用类型 | 归属 |
| --- | --- | --- |
| `demo/leave/service/LeaveRequestService.java:18` | `com.lotus.bixi.upms.service.SysUserService` | `bixi-upms-biz` 主源码 |
| `demo/leave/config/LeaveReliableConfiguration.java:20` | `com.lotus.bixi.upms.mq.PublishedNoticeNotifier` | `bixi-upms-biz` 主源码 |
| `demo/leave/config/LeaveReliableConfiguration.java:21` | `com.lotus.bixi.upms.service.SysNoticeService` | `bixi-upms-biz` 主源码 |
| `demo/leave/config/LeaveReliableConfiguration.java:22` | `com.lotus.bixi.upms.service.SysUserRoleService` | `bixi-upms-biz` 主源码 |
| `demo/leave/config/LeaveReliableConfiguration.java:23` | `com.lotus.bixi.upms.workflow.WorkflowTaskNotificationHandler` | `bixi-upms-biz` 主源码 |
| `demo/leave/controller/LeaveRecoveryController.java:6` | `com.lotus.bixi.upms.service.UpmsRecoveryService` | `bixi-upms-biz` 主源码 |
| `src/test/.../LeaveRequestIntegrationTest.java:13` | `SysUserService` | 测试作用域，同样在 `bixi-upms-biz` |

另有 5 组 owner bean 限定符把 `leave` 绑死到 UPMS 的可靠投递装配上（`grep -rho '@Qualifier("upms[A-Za-z]*")' .../demo | sort | uniq -c`）：

```
   2 @Qualifier("upmsInboxExecutor")
   1 @Qualifier("upmsInboxStore")
   4 @Qualifier("upmsOutboxStore")
   1 @Qualifier("upmsQuarantineStore")
   1 @Qualifier("upmsTransport")
   1 @Qualifier("upmsWorkflowTaskNotificationCodec")
```

这些 bean 全部由 `bixi-upms-biz` 自己的配置类定义（`LeaveReliableConfiguration` 与 UPMS 恢复相关配置）。`leave` 本质是 **UPMS 作为流程 owner 的可靠投递样例**，不是通用示例；它和 `demo/task` 是两类东西。

### 2.3 反向引用

| 方向 | 位置 | 影响 |
| --- | --- | --- |
| 扫描 | `BixiUPMSApplication:29` `@ComponentScan("com.lotus.bixi.upms")`；`:30-34` `@MapperScan` 显式列出 `com.lotus.bixi.upms.demo.mapper`、`com.lotus.bixi.upms.demo.leave.mapper` | 迁出后必须改为对 `com.lotus.bixi.demo` 的显式扫描，否则 controller/mapper 全部不装配（运行期 404，编译期不报错） |
| 测试 | `bixi-module/bixi-workflow-biz/src/test/.../WorkflowUpmsAutomaticTaskIntegrationTest.java:9-25,243` 与 `...RabbitIntegrationTest.java:19-25,622` 引用 `demo.leave.*` 并为 `@MapperScan("com.lotus.bixi.upms.demo.leave.mapper")` | 迁出后要给 workflow-biz 增加对 demo 模块的 **test 作用域**依赖（门禁允许），并改扫描串 |
| 装配 | `bixi-single` 只用 `@SpringBootApplication`，靠包前缀 `com.lotus.bixi` 宽扫描 | 迁到 `com.lotus.bixi.demo` 仍会被扫到，single 侧依赖需要新增一条 |

## 3. 三种落地方案

| 方案 | 依赖方向 | 门禁结果 | 改动面 | 运行验证成本 | 结论 |
| --- | --- | --- | --- | --- | --- |
| A 保留现状（`demo` 留在 `bixi-upms-biz`） | 不变 | 通过 | 0 | 0 | **本次采用** |
| B 新建 `bixi-module/bixi-demo-biz` + 部署入口 `bixi-demo` | 入口→biz、single→biz | 通过 | 12 处（§4） | 需起 docker 全栈，新增一个服务 | 可行，但等于给示例域加一个微服务 |
| C 新建 `bixi-module/bixi-demo-biz`，由 `bixi-upms-biz` 装配 | upms-biz→demo-biz（compile） | **`biz-to-biz` 失败** | 2 处 | 无法通过门禁 | 禁止 |

### 3.1 方案 A：保留（本次采用）

`demo` 是"参考实现"，不是产品域。它必须同时出现在 cloud 与 single 两种形态里、且不引入额外进程；留在 `bixi-upms-biz` 恰好满足这个要求。代价是示例代码随产品模块发布（`bixi-upms-biz` 打包内含 4 个示例端点、4 张示例表、13 行示例菜单），这个代价目前可接受，因为项目未上线且示例是新人第一个阅读对象。

### 3.2 方案 B：新服务（可行，但需要完整一轮运行级验收）

`bixi-demo-biz` 只放 `demo/task`（依赖干净），`demo/leave` 要么留在 upms，要么先按 §5 解耦。装配必须新增部署入口 `bixi-demo`，因为 cloud 下没有任何"非业务入口"可以装配业务 jar。

### 3.3 方案 C：被门禁拒绝（实测反例）

把 `bixi-workflow-biz` 对 `bixi-upms-biz` 的 `<scope>test</scope>` 临时去掉（模拟方案 C 的 compile 依赖），执行 `sh scripts/verify-architecture.sh`（用桩 `mvn` 跳过 reactor 校验）：

```
P1 architecture checks: 1 violation(s), 0 allowlisted.
  violation [biz-to-biz] bixi-module/bixi-workflow-biz/pom.xml
    细节：main-scope dependency on bixi-upms-biz (scope=compile)
Architecture violation: 新增检查未通过，见上方清单。
exit=1
```

还原后脚本回到 `0 violation(s)`。同理，`bixi-upms-biz` 若新增对 `bixi-demo-biz` 的 compile 依赖，也会被同一条规则拦住。这条门禁是 P1 阶段刚建立的，S4 不应为了迁示例而给自己开例外。

## 4. 若确定要走方案 B：执行清单

前置：`demo/leave` 必须先解决（留 upms，或按 §5 解耦），否则 `bixi-demo-biz` 无法只依赖 `bixi-common-*` + `bixi-*-api`。

| # | 改动 | 位置 | 风险 |
| --- | --- | --- | --- |
| 1 | 新建业务模块 | `bixi-module/bixi-demo-biz/pom.xml`（依赖 `bixi-common-{core,mybatis,security,log}`） | 低 |
| 2 | 加入 reactor | `bixi-module/pom.xml:16-26` | 低 |
| 3 | 移动代码与改包名 | `com.lotus.bixi.upms.demo.*` → `com.lotus.bixi.demo.*`（`task` 与 `leave` 需分开处置） | 中，编译期即可发现 |
| 4 | 新建部署入口 | `bixi-demo/pom.xml`、`DemoApplication`、`application*.yml`；根 `pom.xml` 的 `<modules>` | 中 |
| 5 | single 装配 | `bixi-single/pom.xml` 增加依赖（宽扫描已覆盖包） | 低 |
| 6 | 容器编排 | `compose.yaml` 新增 `demo` 服务（`MODULE: bixi-module/bixi-demo-biz`）+ `depends_on` + 健康检查 | 中 |
| 7 | 网关路由 | `deploy/nacos/bixi-gateway-dev.yml` 需在 `/admin/**` 之前加 `Path=/admin/demo/**` 并复用同一 StripPrefix 语义 | **高**：顺序错会让 `/admin/demo/**` 仍打到 upms（404）或抢走 upms 的 `/admin/**` |
| 8 | Nacos 配置 | 新增 `deploy/nacos/bixi-demo-dev.yml` 与 `deploy/native/nacos/bixi-demo-prod.yml` | 中 |
| 9 | 启动脚本 | `scripts/bixi.sh:695`（build 列表）、`:700`（up 列表）、健康检查、`stop` | 中 |
| 10 | 安全边界 | `bixi-demo` 需 `@EnableBixiResourceServer` + 权限来源（cloud 走 Feign 契约） | 中 |
| 11 | Flyway | 只有 `bixi-upms` 执行迁移；`bixi-demo` 必须关闭 Flyway 并依赖 upms 先迁移 | 中，顺序错会 500 |
| 12 | 文档与技能 | `AGENTS.md:42`、`docs/1_ARCHITECTURE.md` 模块表/图、`skills/bixi-*`、`scripts/validate-skills*.mjs` | 低 |

验收：`make start-cloud-acceptance && make verify-cloud`、`make start-single-acceptance && make verify-single`，并新增「`/admin/demo/**` 必须打到 `bixi-demo`」的断言（当前 acceptance 只断言 200，不区分宿主，切换服务后可能静默仍走 upms）。

## 5. 建议的替代动作（按收益排序）

| 优先级 | 动作 | 收益 | 风险 |
| --- | --- | --- | --- |
| P0 | 在 `docs/1_ARCHITECTURE.md` 记录「demo 暂不拆」及其原因（本轮已做） | 防止后续 AI/人重复提议、重复踩门禁 | 无 |
| P1 | 补齐 `bixi-common-seata` 的"能力就绪"条件（BOM 登记 + 默认关闭 + 条件装配），**不删除**（2026-12-28 用户决策，见 common 模块提案 §2.2） | 消除"看着有、其实是死代码"的误解，同时保住能力资产 | 低，纯 pom/注解 + 文档同步 |
| P2 | 把 `demo/leave` 从 `demo` 语义里分离（改名为 UPMS owner 工作流样例，如 `com.lotus.bixi.upms.workflow.sample`），`demo` 只保留 `task` | 让"参考实现"只剩一个干净样例，为方案 B 扫清一半障碍 | 中，纯机械改名但影响 workflow-biz 两个测试、`@MapperScan` 串与文档，需一次编译验证 |
| P3 | 评估给示例域加 `bixi.demo.enabled` 开关（默认 `true`，生产可关） | 不改模块图就能让示例不出现在生产运行态 | 中，需与 acceptance 联动，且用户已要求"不改变 demo 行为"，默认值必须为 `true` |

不建议的做法：把 `demo` 复制一份到 `examples/` 并移出 reactor。两份代码必然漂移，且 `validate-skills.mjs` 等 6 处引用会指向死代码。

## 6. 未验证项与限制

| 项 | 原因 |
| --- | --- |
| `mvn -Pcloud/-Psingle validate\|compile` | 环境无 `java` / `mvn`（`verify-architecture.sh` 的 reactor 部分用桩 `mvn` 跳过，其余门禁全部真实执行） |
| docker 起全栈、`make verify-cloud` / `verify-single` | 环境无 `docker` / `mysql` / `redis` |
| 方案 B 的实际可行性（路由顺序、Flyway 顺序、权限解析） | 未执行，属于**待验证**；本文只给出改动清单与风险点，不宣称可行 |
| `bixi-ui` 前端测试 | 无 `bixi-ui/node_modules`，4 个既有测试在基线即失败 |

## 7. 一句话交接

> S4 不迁 `demo`。想迁，先做两件事：把 `demo/leave` 从 `demo` 里摘出去（它是 UPMS owner 样例），再决定是否为示例域新增一个 `bixi-demo` 微服务。前者可以小步做，后者必须先有能跑 docker 全栈的环境。

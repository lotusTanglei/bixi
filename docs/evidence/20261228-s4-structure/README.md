# S4 — 结构优化（demo 迁出评估 + common 模块合并提案）

## 1. 基线

- 分支：`ai/s4-structure`（从 `ai/p1-acceptance` 的 `d36b0c0` 切出）
- 工作树：开始前干净
- 范围：评估把 `bixi-upms-biz` 的 `demo` 包迁出为独立示例模块是否可行；评估低频 `bixi-common-*` 的保留/合并；**不执行**迁出、**不执行**合并
- 明确不做：不改任何 Java / pom / SQL / 前端代码；不新增模块；不动 `.env`、构建产物、`docs/.chiwen.state.json`

## 2. 结论

| 任务项 | 结论 |
| --- | --- |
| demo 迁出为 `bixi-module/bixi-demo-biz` | **本轮不迁**。`demo/leave` 编译期依赖 `bixi-upms-biz` 主源码 6 个类 + 5 组 `upms*` owner bean，拆出即 `biz→biz`；cloud 下没有除 `bixi-upms-biz` 之外的合法装配入口，只能新建微服务 `bixi-demo` |
| 低频 common 模块合并 | 提案已出：`bixi-common-seata` **保留为能力就绪模块、默认不接入**（2026-12-28 用户决策，替换了初稿的"删除候选"）；`bixi-common-ai` / `bixi-common-workflow` 保留并设观察期；其余保持 |
| 分支 / trailer / patch | 已按约定提交，未推远端 |

依据用户 S4 第 4 条："如果 demo 迁出导致循环依赖或构建不可验证，停下来给方案，不要硬迁"。两条都成立：`biz-to-biz` 门禁会拒绝（§3.2 反例），且本环境无 `java`/`mvn`/`docker`，模块图与扫描变更无法验证。

## 3. 关键证据

### 3.1 依赖边界

| 事实 | 证据 |
| --- | --- |
| `demo/task` 只依赖 `bixi-common-{core,log,mybatis,security}` | `DemoTaskController`/`DemoTaskServiceImpl`/`DemoTask`/`DemoTaskMapper` 的全部项目内 import |
| `demo/leave` 引用 `bixi-upms-biz` 主源码 | `LeaveRequestService:18`、`LeaveReliableConfiguration:20-23`、`LeaveRecoveryController:6`（详见审计文档 §2.2） |
| 5 组 owner bean 限定符 | `@Qualifier("upms{InboxExecutor,InboxStore,OutboxStore,QuarantineStore,Transport}")`、`upmsWorkflowTaskNotificationCodec`，共 10 处 |
| 迁出后装配会静默失效 | `BixiUPMSApplication:29` 的 `@ComponentScan("com.lotus.bixi.upms")` 与 `:30-34` 的三条 `@MapperScan` |
| 反向引用 | `bixi-workflow-biz` 两个集成测试 import `demo.leave.*` 并 `@MapperScan` 该包（test 作用域，门禁允许） |

### 3.2 门禁反例（证明方案 C 被拦住）

把 `bixi-module/bixi-workflow-biz/pom.xml` 里 `bixi-upms-biz` 的 `<scope>test</scope>` 临时删除，模拟"业务模块 compile 依赖业务模块"，执行：

```
$ PATH=/tmp/fakebin:$PATH sh scripts/verify-architecture.sh
P1 architecture checks: 1 violation(s), 0 allowlisted.
  violation [biz-to-biz] bixi-module/bixi-workflow-biz/pom.xml
    细节：main-scope dependency on bixi-upms-biz (scope=compile)
Architecture violation: 新增检查未通过，见上方清单。
exit=1
```

还原 pom 后重新执行为 `0 violation(s), 0 allowlisted`，`git status` 干净。

## 4. 命令与退出码

工具链：`node v22.23.4`、`bash`、`git`、`python3`；**无 `make` / `java` / `mvn` / `docker` / `mysql`**。

| 命令 | 退出码 | 结果 |
| --- | --- | --- |
| `node scripts/check-permission-consistency.mjs` | 0 | 种子权限 139 行、dev 种子 15 行（12 个被引用）、后端引用 384 处、前端 109 处，全部可授予 |
| `node scripts/check-menu-pages.mjs` | 0 | 183 条有效菜单（43 条带 path）全部落地 |
| `node scripts/check-schema-docs.mjs` | 0 | 13 条文档断言一致（99/67/32/80/27/85/139） |
| `PATH=/tmp/fakebin:$PATH sh scripts/verify-architecture.sh` | 0 | 0 violation、0 allowlisted；reactor 校验使用桩 `mvn` 跳过 |
| 同上（故意制造 `biz→biz`） | 1 | 见 §3.2，还原后恢复 0 |
| `node scripts/acceptance-controller-contract.test.mjs` | 0 | pass 4 / fail 0 |
| `node scripts/acceptance-menu-contract.test.mjs` | 0 | pass 4 / fail 0 |
| `node scripts/acceptance-isolation.test.mjs` | 0 | pass 6 / fail 0 / skipped 1（未设 `BIXI_ACCEPTANCE_PROBE_ORIGIN`） |
| `node scripts/validate-skills.mjs` | 0 | Skill package validation passed（含 6 处 demo 路径引用仍然存在） |
| `git diff --check` | 0 | 无空白错误 |

## 5. 交付物

| 文件 | 内容 |
| --- | --- |
| `docs/audits/2026-12-28-s4-demo-extraction.md` | demo 迁出可行性审计：盘点、依赖实测、A/B/C 三方案对比、方案 B 的 12 步执行清单与风险、替代动作优先级 |
| `docs/plans/2026-12-28-common-module-consolidation.md` | common 模块一页提案：14 个模块（含 bom）的规模/消费者/BOM 归属实测表、seata 的"保留 + 就绪条件"结论、两个单消费者模块的观察期结论、明确"不要合并"的组合 |
| `docs/1_ARCHITECTURE.md:124` | 在 §4 增加一段：demo 暂不拆分及其原因，指向审计文档，避免后续重复提议 |
| `docs/plans/2026-12-28-s4-structure.patch` | 本轮主改动补丁 |

## 6. 通过项与未执行项

### 6.1 通过项

- `demo` 迁出可行性的判定有可复现证据：依赖实测（§3.1）+ 门禁反例（§3.2），不是主观判断。
- 三个防漂移脚本与三个 acceptance 契约测试在同一基线下全部为 0，本轮未改动代码，因此不存在回归面。
- `bixi-common-seata` 的"0 消费者 + 不在 BOM + 自动配置永不加载"三点均可用命令复核（提案 §6）。
- 文档无新增漂移：`check-schema-docs.mjs` 13 条断言仍一致，`validate-skills.mjs` 的 6 处 demo 路径引用仍然有效。

### 6.2 未执行项

| 项 | 原因 |
| --- | --- |
| demo 包迁移（任何代码移动） | 见 §2，按 S4 第 4 条停在方案 |
| `bixi-common-seata` 删除 | 用户明确要求"评估…不执行合并"；且 2026-12-28 决策改为**保留为能力就绪模块**，本提案只给就绪条件与维护约定，不删 |
| `mvn -Pcloud/-Psingle validate\|compile`、`make backend-*-ci` | 环境无 `java` / `mvn` |
| docker 全栈、`make verify-cloud` / `verify-single` | 环境无 `docker` / `mysql` / `redis` |
| `make architecture-check` / `make guardrails` | 环境无 `make`；已逐条执行其组成命令（§4） |
| `codegraph sync .` | 环境无 `codegraph` CLI |
| `bixi-ui` 前端测试 | 无 `bixi-ui/node_modules`（4 个既有测试在基线即失败） |

## 7. 剩余风险与未完成项

1. **方案 B 未被验证**：审计里的 12 步是改动清单，不是已验证步骤。网关 `Path=/admin/demo/**` 的路由顺序、`bixi-demo` 关闭 Flyway 后的迁移顺序、cloud 下的权限来源，都需要能起 docker 全栈的环境才能确认。
2. **`demo/leave` 是长期耦合债**：它把"UPMS owner 的可靠投递样例"放在 `demo` 命名空间下，让 `demo` 看起来可以整体迁出。建议的下一步（审计 §5 P2）是把它改名/移出 `demo`，但那是纯机械改名 + workflow-biz 两个测试的改动，必须有一次编译验证，本环境做不到。
3. **`bixi-common-seata` 的表述原先失真**：S4 当时 `README.md:143`、`docs/1_ARCHITECTURE.md:61,99`、`docs/modules/bixi-common/**` 把它描述成"可用的分布式事务配置"，与实际（0 消费者、不在 BOM、自动配置不会加载）不符。2026-12-28 决策为**保留 + 默认不接入**，`1_ARCHITECTURE.md` 已标注「能力就绪」，就绪条件与登记位置见 `docs/control/FEATURE-INVENTORY.md` §3 与提案 §2.2；`docs/modules/bixi-common/**` 的旧描述仍待同步（未完成项）。
4. **示例域没有生产开关**：`demo` 的 4 组端点、4 张表、13 行菜单在任何环境都会装配。是否加 `bixi.demo.enabled`（默认 `true`）是产品决策，本轮未做。

# P1 — acceptance 影子域隔离（迁 dev-only，保留验收能力）

## 1. 基线

- 分支：`ai/p1-acceptance`（从 `ai/p1-security` 的 `489206f` 切出）
- 工作树：开始前干净
- 工具链：`node v22.23.4`、`bash`、`python3`、`git`；**无 `java` / `mvn` / `make` / `docker`**
- 目标：把「验收影子域只是测试脚手架」从口头约定变成默认 404 + 会失败的门禁
- 明确不做：不把 acceptance 合并回主业务域；不改 `scripts/acceptance.mjs` 的 CRUD 覆盖面；不动生产 `/dict`、`/param`

## 2. 开关与装配

| 关注点 | 变更 |
| --- | --- |
| 开关 | `bixi.acceptance.enabled`（环境变量 `BIXI_ACCEPTANCE_ENABLED`），`bixi-upms-biz` 与 `bixi-single` 的 `application.yml` 默认 `${BIXI_ACCEPTANCE_ENABLED:false}` |
| 控制器 | `SysDictController`、`SysPublicParamController` 加 `@ConditionalOnProperty(name="bixi.acceptance.enabled", havingValue="true")` |
| 服务 | `SysDictServiceImpl`、`SysPublicParamServiceImpl` 同上 |
| 装配 | 新增 `com.lotus.bixi.acceptance.config.AcceptanceAutoConfiguration`（`@AutoConfiguration` + 条件 + `@ComponentScan(controller, service)` + `@MapperScan(mapper)`），登记进 `AutoConfiguration.imports` |
| 组合根 | `BixiUPMSApplication` 的 `@ComponentScan`/`@MapperScan` 删掉 `com.lotus.bixi.acceptance`，不再引用影子域 |
| compose | `upms`、`single` 显式传 `BIXI_ACCEPTANCE_ENABLED: ${BIXI_ACCEPTANCE_ENABLED:-false}` |
| release | `start-cloud-release`、`start-single-release` 强制 `BIXI_ACCEPTANCE_ENABLED=false`，冻结镜像永远不装配 |

**为什么同时用自动配置和类级注解**：cloud 模式下组合根不再扫描该包，装配只能靠自动配置；single 模式的 `BixiSingleApplication` 位于 `com.lotus.bixi`，宽扫描一定会扫到这些类，只有类级 `@ConditionalOnProperty` 才能压住。两处开关同名同值，行为一致。

## 3. 种子与 UI

| 项 | 处理 |
| --- | --- |
| `V2__seed.sql` | 删除 7200/7210 两条页面菜单、15 条按钮权限、17 条角色授权（43 行） |
| `sql/dev/acceptance_seed.sql` | 新建：15 条权限行（`type='1'`、不可见、**无 path**，挂在 2000 下），`ON DUPLICATE KEY UPDATE` 幂等；同名角色授权 |
| `sql/generated/acceptance_*_menu.sql` | 删除（与基线重复，且内容含 `/acceptance/*` 路由）；`sql/generated/` 交由生成器运行期创建 |
| `bixi-ui/src/views/acceptance/**`、`src/api/acceptance/**` | 删除，产品 UI 不再有验收页面或 API 客户端 |
| 菜单数量 | 基线有效菜单行 200 → 183，带 path 45 → 43 |

不再建空页面：验收套件是纯 HTTP 黑盒（`scripts/acceptance*.mjs`），不需要 UI 入口，因此 dev 种子只补权限、不补菜单，`check-menu-pages` 也无新增待修项。

## 4. 脚本与门禁

| 文件 | 变更 |
| --- | --- |
| `scripts/acceptance.mjs` | 启动前 `requireAcceptanceFlag()`：`BIXI_ACCEPTANCE_ENABLED` 不是 `true` 就带命令提示失败；菜单断言从「必须有两条 acceptance 菜单」反转为「不得出现任何 `/acceptance` 路由」（新增 `collectMenuPaths`）；`checks` 去掉 `menu` |
| `scripts/acceptance-negative.mjs` | 同样的开关前置校验；BB-09 改为断言低权限菜单里完全没有 `/acceptance/` |
| `scripts/bixi.sh` | 新增 `apply_acceptance_seed()`（开关关闭时跳过）与 `acceptance-seed` 命令；两个 `start_*` 在执行者健康后调用；`load_env` 允许命令行覆盖该开关（`make start-*-acceptance` 才能压过 `.env` 的 false）；`upgrade_env` 补 `BIXI_ACCEPTANCE_ENABLED=false` |
| `Makefile` | 新增 `start-cloud-acceptance`、`start-single-acceptance`、`acceptance-seed`；`guardrails` 增加三个契约测试 |
| `scripts/check-permission-consistency.mjs` | 权限源合并 `sql/dev/*.sql`，并新增反向规则：dev 专用权限或 `/acceptance/*` 路由出现在 V1–V4 就失败 |
| `scripts/verify-architecture.sh` | 清空 allowlist（0 条例外）；修掉一个真实缺陷（见 §6） |
| `scripts/acceptance-controller-contract.test.mjs` | 保留 HTTP 契约断言，新增「控制器与服务都必须带开关」 |
| `scripts/acceptance-menu-contract.test.mjs` | 重写：dev 种子必须有 15 条权限与授权；V2 必须没有；产品 UI 与 `sql/generated` 不得存在验收页面/文件；控制器 `@HasPermission` 必须在 dev 种子里有授权 |
| `scripts/acceptance-isolation.test.mjs` | 新增：两个 yml 默认 false、compose 显式传值且默认 false、release 强制关闭、自动配置与 imports 正确、组合根不再引用、dev 种子加载有守卫、验收脚本拒绝裸跑；另有 `BIXI_ACCEPTANCE_PROBE_ORIGIN` 探针（开关关时断言 404） |
| `scripts/acceptance-frontend-contract.test.mjs` | 删除：断言的页面已按规范移除，替代断言并入 `acceptance-menu-contract.test.mjs` |
| `scripts/ops-contract-regression.test.mjs` | 种子权限来源合并 dev 种子，避免把 dev-only 权限误判为缺失 |

## 5. 命令与退出码

| 命令 | 退出码 | 结果 |
| --- | --- | --- |
| `node scripts/check-permission-consistency.mjs` | 0 | 基线 139 条 + dev 15 条；后端 384 处、前端 109 处引用全部可授予 |
| `node scripts/check-menu-pages.mjs` | 0 | 有效菜单 183 行、带 path 43 条全部落地 |
| `node scripts/check-schema-docs.mjs` | 0 | 13 条断言一致（权限数 139） |
| `node --test scripts/acceptance-controller-contract.test.mjs` | 0 | pass 4 |
| `node --test scripts/acceptance-menu-contract.test.mjs` | 0 | pass 4 |
| `node --test scripts/acceptance-isolation.test.mjs` | 0 | pass 6，skip 1（无部署，探针跳过） |
| `PATH=<桩 mvn> sh scripts/verify-architecture.sh` | 0 | `0 violation(s), 0 allowlisted` |
| `bash -n scripts/bixi.sh` / `scripts/verify-architecture.sh` | 0 | 语法通过 |
| `node --test scripts/ops-contract-regression.test.mjs` | 0 | pass 6 |
| `node --test scripts/acceptance-sms.test.mjs`、`acceptance-password.test.mjs` | 0 | 未受影响 |
| `node scripts/test-notice-ui.mjs`、`test-quartz-ui.mjs`、`test-ai-session-ui.mjs`、`test-quartz-schema.mjs`、`test-generator-ui.mjs` | 0 | 未受影响 |
| `node --test bixi-ui/tests/*.mjs`（5 个） | 0 | 未受影响 |
| `git diff --check` | 0 | 无空白错误 |

## 6. 反例（每条新检查都验证过会失败）

| 制造的违规 | 命中 | 退出码 |
| --- | --- | --- |
| 把 `application.yml` 默认值改成 true | `acceptance-isolation`：`bixi-upms-biz must default bixi.acceptance.enabled to false` | 1 |
| 删掉 `SysDictController` 上的 `@ConditionalOnProperty` | `acceptance-controller-contract`：`dictAggregate controller must stay behind bixi.acceptance.enabled` | 1 |
| 往 V2 写回 `acceptance_dict_aggregate_view` 与 `/acceptance/dictAggregate/index` | `acceptance-menu-contract`：`V2 still grants ...`；`check-permission-consistency`：`越界：dev 专用权限/路由出现在生产基线里` | 1 / 1 |
| 把 `com.lotus.bixi.acceptance` 加回组合根 `@ComponentScan` | `verify-architecture.sh`：`violation [acceptance-reference] .../BixiUPMSApplication.java` | 1 |

**反例 4 顺带修掉一个真实缺陷**：`verify-architecture.sh` 原来用 `awk 'NR==FNR {allowlist} ...' "$ALLOWLIST" "$VIOLATIONS"`；当 allowlist 为空文件时，`NR==FNR` 在第一行违规上仍成立，第一条违规被当成白名单吞掉。P1 之前 allowlist 恒有 1 条，缺陷被掩盖；本轮清空 allowlist 后立刻暴露（反例第一次跑出 0 violation）。已改为在 `BEGIN` 里 `getline` 读取 allowlist，空文件也照常报告全部违规。

## 7. 未执行项

| 项 | 原因 |
| --- | --- |
| `mvn -pl bixi-module/bixi-upms-biz -am test`（编译新增的自动配置与改动类） | 环境无 `java`/`mvn`，Java 改动仅静态复核 |
| `make start-cloud-acceptance` + `make verify-cloud`（开关打开后的真实 200 与全量 CRUD） | 无 `docker`，起不了 MySQL/Redis/Gateway |
| 生产默认 404 的运行期证明（`BIXI_ACCEPTANCE_PROBE_ORIGIN` 探针） | 同上；探针已就位但本机 skip |
| `make guardrails`（需要 `make`） | 无 `make`，逐个 node 命令等价执行 |
| Flyway 在空库上重放 V1–V4 | 无 MySQL |

可复现命令：

```bash
make start-cloud-acceptance && make verify-cloud
make start-single-acceptance && make verify-single
BIXI_ACCEPTANCE_PROBE_ORIGIN=http://localhost:8080 node --test scripts/acceptance-isolation.test.mjs
make guardrails && make architecture-check
```

## 8. 剩余风险

1. **V2 又被改了一次**：任何跑过旧 V2 的本地库必须重建（`make reset` 或删 `bixi_mysql-data` 卷），否则 Flyway checksum 校验失败。原因同 S3：只前滚会让基线永远带着 dev-only 的权限行。
2. **验收流程多了一步**：`make verify-*` 现在要求先用 `make start-*-acceptance` 启动，否则脚本会以明确提示退出（不是静默 404）。README、AGENTS.md DoD、`docs/1_ARCHITECTURE.md` 已同步。
3. **single 模式存在双重装配**：`BixiSingleApplication` 的宽扫描会命中 `AcceptanceAutoConfiguration` 与其 `@ComponentScan` 目标。Spring 的 `checkCandidate` 对同源同名定义按兼容跳过，情景已在同类项目验证，但本机无法编译/启动确认；若启动报 `BeanDefinitionOverrideException`，优先把自动配置类移出 `com.lotus.bixi` 扫描范围（或改为 `@Import` 显式列类）。
4. **dev 种子靠脚本加载，不靠数据库自己**：直接连库跑 `scripts/acceptance*.mjs` 会因缺少 15 条权限而 403。这是有意的（生产不该有这些行），但意味着绕过 `scripts/bixi.sh` 的环境需要自己加载 `sql/dev/acceptance_seed.sql`。
5. **影子域仍在**：本次只把它关进开关后面，没有把 23 个契约类 + 7 个实现类合并回主域。合并要动验收契约与历史证据，列为后续项。
6. **`sql/generated/` 目录不再入库**：生成器的菜单 SQL 输出目录改为运行期创建；如果部署只读挂载 `sql/`，需要预先创建该目录。
7. **IP/短信限流等 P1 安全项未在此分支回归**：它们依赖真实 Redis，本机未跑；本次改动只保证 `acceptance-sms` 静态契约未回归。

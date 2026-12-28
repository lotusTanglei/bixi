# 总集成记录：P0 安全加固 + Seata 能力就绪

> 本文记录 `ai/final-integration` 如何把两份外部 patch 合入当前代码树：应用顺序、逐处冲突的取舍、验证命令与未验证项。
> 读者应能据此在任意机器上复现同一结果，并判断哪些结论只是静态核对。

## 1. 基线与结果

| 项 | 值 |
| --- | --- |
| 最终分支 | `ai/final-integration`（从 `ai/control` 的 `0b33fe4` 切出） |
| 仓库最早基线 | `a1a0aed`（`feat: update workspace`，`git rev-list --max-parents=0 HEAD`） |
| 合并前 tip | `0b33fe4 docs: add control mechanism patch artifact` |
| 集成提交 | `b1a9792 feat(integration): merge P0 hardening and Seata capability patches` |
| 累计 patch | `docs/plans/patches/cumulative-a1a0aed-to-<tip>.patch`（见同目录 `MANIFEST.md`） |
| 推送状态 | **未推送远端** |

## 2. 输入 patch

| 顺序 | 文件 | 来源 | 文件数 | 主题 |
| --- | --- | --- | --- | --- |
| 1 | [`0001-p0-security.patch`](patches/0001-p0-security.patch) | `f11cd49`（`bixi-ai-bot`） | 21 | `fix(security): 定时任务反射白名单与匿名租户/自助注册加固` |
| 2 | [`0002-seata-capability.patch`](patches/0002-seata-capability.patch) | `b00f5b2`（唐磊） | 46 | `feat(seata): make bixi-common-seata capability-ready` |

两份 patch 都来自仍使用 `.docs/` 与 `bixi-project-documents/sql/` 的树，与当前仓库（`docs/` + 根 `sql/` + Flyway）不同源，因此 **`git am -3` 不适用**：`index` 行上的 blob 在本仓库不存在，3-way 无法建立基线。实际做法见 §3。

## 3. 应用方式

1. 按 `^diff --git` 把两份 patch 拆成逐文件片段（P0 21 段、Seata 46 段）。
2. 对每段先改写路径，再执行 `git apply --recount`；失败时回退 `git apply -3 --recount`；仍失败记为冲突，人工合并（§4）。
3. 路径映射规则：

| 原路径 | 本仓库目标 | 说明 |
| --- | --- | --- |
| `.docs/PHASE_1B_DESIGN.md`、`.docs/2_CAPABILITIES.md`、`.docs/modules/**` | `docs/**` | S1 已把文档树迁到根 `docs/` |
| `.docs/modules/bixi-project-documents/sql/README.md`、`bixi-project-documents/sql/README.md` | `sql/README.md` | 两处文档已合并为一份 |
| `bixi-project-documents/sql/migrations/README.md` | `sql/migrations/README.md` | 迁移规则文档 |
| `bixi-project-documents/sql/01_schema.sql` | **不应用** | 该脚本含 `DROP TABLE`，基线已固化为 `V1`–`V4` |
| `bixi-project-documents/sql/migrations/20261228_seata_undo_log.sql` | **不应用**，改写为 `sql/migrations/V5__seata_undo_log.sql` | 见 §5 |
| 其余（Java、pom、yml、examples、test-evidence、脚本） | 原路径 | 直接应用 |

4. 逐文件结果（共 67 段）：**APPLIED 61 + CONFLICT 3 + SKIP 3**。冲突与跳过全部列在 §4/§5。无 `git am` 中间态，工作树无残留冲突标记（`grep -rn '^<<<<<<<'` 为空）。
5. 复现工具：`scripts/apply-split-patches.mjs`（本次新增）。在 `0b33fe4` 的干净工作树上 `--dry-run` 复跑得到同样结果：

   ```bash
   git worktree add /tmp/replay 0b33fe4
   cd /tmp/replay && node /path/to/scripts/apply-split-patches.mjs --dry-run \
     docs/plans/patches/0001-p0-security.patch docs/plans/patches/0002-seata-capability.patch
   # 67 段：APPLIED 61、CONFLICT 3、SKIP 3
   ```

## 4. 冲突处理

| 文件 | 冲突原因 | 处理 |
| --- | --- | --- |
| `bixi-single/src/main/resources/application.yml` | 本仓库已有 `bixi.acceptance.enabled`（P1 影子域开关），P0 在 `bixi.deployment` 后插入 `bixi.security.tenant` | 两者都保留：`acceptance` 在前、`security.tenant` 在后；`register.user` 段正常落在 `generator` 与 `workflow` 之间 |
| `sql/migrations/README.md` | 原树用 `bixi_schema_migration` 账本 + 手工 CLI 执行，本仓库是 Flyway `V1–V5` | 保留 Flyway 叙述，补 `V5` 行、规则段与"按能力前滚"的说明；不引入手工执行流程 |
| `deploy/nacos/application-dev.yml` | 按顺序应用时 P0 已先改过（`security.tenant`、`register`），Seata 要在 `management` 前插入 `seata:` 整块 | 追加 `seata:` 块，**不覆盖** P0 的租户与注册键；注释中的 undo_log 说明改为指向 Flyway `V5` |
| `sql/README.md` | 两份 patch 各自修改旧 SQL 文档（表数 64→68、undo_log 升级段），本仓库该文档已是 Flyway 版本（99/67/32） | 保留本仓库结构，按 V1–V5 重写数字与说明；不引入 `01_schema.sql`/`mysql < ...` 的旧流程 |
| `deploy/native/nacos/application-prod.yml` | 非冲突：P0 先改、Seata 后改，上下文不重叠 | 自动应用，事后核对两组键同时存在（`tenant`/`register` 与 `seata.enabled`） |

## 5. SQL：undo_log 走 Flyway V5（不改 V1–V4）

| 项 | 处理 |
| --- | --- |
| 旧文件 `20261228_seata_undo_log.sql` | 不应用。它依赖 `DELIMITER`/存储过程做"可重复执行 + 结构校验"，Flyway 的 MySQL 解析器不认客户端 `DELIMITER`，直接纳入会在启动迁移时失败 |
| 新文件 | `sql/migrations/V5__seata_undo_log.sql`：纯 `CREATE TABLE`（7 字段 + `ux_undo_log(xid, branch_id)` 唯一键），不 `DROP`、不 `IF NOT EXISTS`。表已存在时迁移**失败并停下**，符合"不静默覆盖" |
| 执行者 | 未改动：cloud 由 `bixi-upms` 执行、single 由 `bixi-single` 执行，其余服务关闭 Flyway；`V*.sql` 由 `bixi-upms-biz/pom.xml` 的资源拷贝进入 `db/migration`，所以新版本自动随包发布 |
| 文档数字 | `sql/README.md`、`sql/DATABASE.md` 从 99/67/32 更新为 **100/68/32**，表内索引 80 → **81**，并新增 `undo_log` 表分布行与 V5 说明 |
| 门禁脚本 | `scripts/check-schema-docs.mjs` 从只统计 V1 改为 **V1 + V5**（指标更名 `V1–V5 表内索引`），否则文档与实测必然会漂移 |

## 6. 合入后检查

| 检查项 | 结果 | 证据 |
| --- | --- | --- |
| Seata 默认关闭 | 是 | `SeataDefaultsEnvironmentPostProcessor` 以最低优先级注入 `seata.enabled=false`；`SeataAutoConfiguration` 带 `@ConditionalOnProperty(prefix="seata", name="enabled", havingValue="true")`；`seata-config.yml` 仅在开关打开时由该类加载 |
| P0 白名单 | 在 | `JobInvokeTargetAllowlist` 新增，`SysJobController` 在保存与执行两侧调用，`JavaClassTaskInvok`/`SpringBeanTaskInvok` 执行前复核 |
| P0 租户 | 在 | `TenantContextFilter` 只对 `bixi.security.tenant.anonymous-select-paths` 命中的匿名请求信任租户头，并可限定可选租户 ID |
| P0 注册 | 在 | `SysRegisterController` 带 `@ConditionalOnProperty(name="register.user", havingValue="true")`，默认 404；`VITE_REGISTER_ENABLE=false` |
| Flyway 执行者 | 正确 | 执行者与资源拷贝逻辑未改动；`V5__seata_undo_log.sql` 随 `V*.sql` 进入类路径 |
| 示例模块隔离 | 正确 | `examples/seata-demo` 不在根 `pom.xml` 的 `<modules>` 中，`grep -c examples pom.xml` = 0 |

## 7. 验证命令与结果

环境：`node v22.23.4`、`bash`、`git`、`python3`；**无 `java` / `mvn` / `make` / `docker` / `mysql`**。

| 命令 | 退出码 | 结果 |
| --- | --- | --- |
| `node scripts/check-permission-consistency.mjs` | 0 | 139 条种子权限可授予，dev 种子 15/12，后端 384 / 前端 109 处引用全部命中 |
| `node scripts/check-menu-pages.mjs` | 0 | 183 条有效菜单（43 条带 path）全部落地 |
| `node scripts/check-schema-docs.mjs` | 0 | 13 条断言一致（100/68/32/81/27/85/139） |
| `node scripts/generate-feature-inventory.mjs --check` | 0 | 35 功能 / 7 域（可用 10、待验收 25） |
| `PATH=/tmp/fakebin:$PATH sh scripts/verify-architecture.sh` | 0 | 0 violation、0 allowlisted；reactor 段用桩 `mvn` 跳过 |
| `node scripts/acceptance-controller-contract.test.mjs` | 0 | pass 4 |
| `node scripts/acceptance-menu-contract.test.mjs` | 0 | pass 4 |
| `node scripts/acceptance-isolation.test.mjs` | 0 | pass 6 / skipped 1 |
| `bash scripts/verify-runtime-config.sh` | 0 | 运行期配置契约、发行入口、Nacos ACL、HTTPS、Generator/AI/Workflow 契约全部通过（含新增 seata 键） |
| `bash -n scripts/verify-runtime-config.sh` | 0 | 语法通过 |
| `bash -n examples/seata-demo/verify.sh` | 0 | 语法通过 |
| `git diff --check` | 0 | 无空白错误 |

## 8. 未验证项

| 项 | 原因 |
| --- | --- |
| `mvn -Pcloud -Psingle` 编译与单测（P0 的 security/quartz/upms、Seata 模块与其测试） | 环境无 `java` / `mvn`。原 patch 自带的测试结论见 `docs/plans/patches/0001-p0-security.patch` 与 `0002-seata-capability.patch` 的 `Evidence:` trailer，不能当作本仓库的验证结果 |
| `make architecture-check` 的 reactor 校验、`make backend-cloud-ci` / `backend-single-ci` | 同上 |
| Flyway 真实执行 `V1`–`V5`（MySQL 8.0.16+） | 环境无 `docker` / `mysql`。`V5` 只有 `CREATE TABLE`，未做语法实测；`CREATE TABLE` 后无 `DROP`，不会破坏已有数据 |
| `make start-cloud-acceptance && make verify-cloud`、single 同理 | 环境无 `docker` |
| Seata demo 的 `examples/seata-demo/verify.sh` 实跑 | 需要 Docker 与 Seata Server；脚本只做语法核对 |
| 前端构建（`VITE_REGISTER_ENABLE=false` 后的登录页行为） | 无 `bixi-ui/node_modules` |

## 9. 剩余风险与未完成项

1. **Seata 的 `undo_log` 只在全新库自动生效**：已有库若历史上手工建过 `undo_log`，`V5` 会失败并阻断启动（有意为之），需要人工比对结构后登记版本。这条路径未实测。
2. **`V5` 与 Flyway 的 MySQL 解析**：`V5` 是纯 DDL，风险低，但没有在真实 MySQL 上跑过；若未来需要在迁移里加结构校验，必须用 Flyway 兼容写法而不是 `DELIMITER` 存储过程。
3. **两份 patch 的原始测试结论不可迁移**：P0 声称的 80/84/74/482 个测试、Seata 的模块测试，都是在原树跑的；本仓库尚未编译，`Reviewed-By: pending` 保持不动。
4. **`docs/modules/bixi-common/bixi-common-seata/README.md` 与 `test-evidence/seata-ready-20261228/` 仍保留原树的历史叙述**：前者已改写为 Flyway 流程；后者作为历史证据保留原文（其中 SQL 路径按原树记录），不作为本仓库的验收依据。
5. **示例模块 `examples/seata-demo` 不在 reactor**：不会被任何 CI 编译；如果要长期保留，需要单独 job 或明确标注"仅文档示例"。
6. **P0 的 `.docs/PHASE_1B_DESIGN.md` hunk 已映射到 `docs/PHASE_1B_DESIGN.md`**，但该文件属于历史设计稿，未逐句校对与现状的一致性。

## 10. 复现步骤

```bash
git switch -c ai/final-integration 0b33fe4

# 逐文件应用（与本次一致的做法）
node scripts/apply-split-patches.mjs \
  docs/plans/patches/0001-p0-security.patch \
  docs/plans/patches/0002-seata-capability.patch
# 预期：67 段 → APPLIED 61、CONFLICT 3、SKIP 3

# 按 §4/§5 手工解决 3 处冲突，并新增 sql/migrations/V5__seata_undo_log.sql
node scripts/check-schema-docs.mjs
node scripts/generate-feature-inventory.mjs --check
PATH=/tmp/fakebin:$PATH sh scripts/verify-architecture.sh
```

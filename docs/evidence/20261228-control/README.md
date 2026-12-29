# 掌控机制 — 功能台账 / 证据索引 / 变更政策

## 1. 基线

- 分支：`ai/control`（从 `ai/s4-structure` 的 `89c7750` 切出）
- 工作树：开始前干净
- 范围：新增 `docs/control/` 三个机制文档 + `scripts/generate-feature-inventory.mjs`（含 `--check` 门禁）；修正 `bixi-common-seata` 的处置结论（保留为能力就绪模块，不删）
- 明确不做：不改业务代码、不改 SQL、不改前端；不删除任何模块；不合并 common 模块

## 2. 交付物

| 文件 | 内容 |
| --- | --- |
| `docs/control/FEATURE-INVENTORY.md` | 功能台账：§1 口径、§2 自动生成的两张表（7 域 + 35 功能）、§3 能力就绪模块（seata 登记）、§4 使用方式 |
| `docs/control/EVIDENCE-INDEX.md` | 证据索引：三类证据源、按 10 个功能域的索引、全量清单（时间倒序）、证据缺口、维护规则 |
| `docs/control/CHANGE-POLICY.md` | 变更政策：分支/trailer、四段改动包、审批角色、8 条"必须停下"、未验证标记、7 项合并门槛、10 条 review 清单、回滚、P0 通道 |
| `docs/control/README.md` | 机制总览：组成、当前状态、7 条已知风险、下一步优先级、三种使用场景、维护频率、边界 |
| `scripts/generate-feature-inventory.mjs` | 零依赖生成器：`node ...` 重写台账，`--check` 比对磁盘内容（过期退出 1） |
| `Makefile`、`.gitlab-ci.yml` | 把 `--check` 接进 `make guardrails` 与 CI 的 `guardrails` job |
| `docs/plans/2026-12-28-common-module-consolidation.md` | §2 改写为「保留为能力就绪模块，默认关闭」+ 4 条就绪条件；§5 执行顺序同步 |
| `docs/1_ARCHITECTURE.md` | 分层图与职责表标注 seata「能力就绪」并指向台账 §3 |
| `AGENTS.md` | Start Here 增加一条：改代码前读变更政策 |
| `docs/README.md` | 目录表增加 `control/` |
| `docs/audits/2026-12-28-s4-demo-extraction.md`、`docs/evidence/20261228-s4-structure/README.md` | seata 结论同步，避免与本轮决策矛盾 |

## 3. 生成器口径（决定台账可信度的地方）

| 环节 | 规则 | 为什么这样定 |
| --- | --- | --- |
| 功能来源 | `V2__seed.sql` 有效菜单，顶层菜单=功能域，带 `path` 的叶子=功能 | 菜单是产品视角唯一权威入口，且已有 `check-menu-pages` 兜底 |
| 后端匹配 | 页面 → import 的 `api/**` → `url:` 路径（剥 `/admin`、`/gen`、`/job`）→ Controller 端点；失败再用菜单路径前缀匹配类级 `@RequestMapping` | 纯路径猜测会把 `/demo/task` 与 `/workflow/task` 搞混；走前端真实请求最可靠 |
| 模板字符串 | 支持 `url: \`${base}/page\``（`base` 为文件内字符串常量） | `api/demo/leave.ts` 这类写法否则完全匹配不到 |
| 测试命中 | Controller 名按**词边界**匹配 + 端点 + 页面请求路径 + 菜单入口 | 早期版本 `TaskController` 会命中 `DemoTaskControllerTest`，造成假阳性 |
| 证据命中 | 只用对外请求路径与菜单入口，**不用内部类名** | 否则"同一个模块里提过"就算证据，`可用` 会虚高 |
| 状态 | 缺失 / 半成品 / 待验收 / 可用 四档，见文档 §1 | 把"能跑但没记录"与"没做完"分开 |

## 4. 本轮实测值

| 指标 | 数值 |
| --- | --- |
| 带页面功能 / 功能域 | 35 / 7 |
| 可用 | 10 |
| 待验收 | 25 |
| 半成品 | 0 |
| 缺失 | 0 |
| 域分布（可用/待验收） | 权限管理 1/4、系统管理 1/7、系统监控 0/1、示例业务 2/0、开发平台 0/6、工作流 2/7、AI 4/0 |

结论：**没有点不开的菜单，但有 25 个功能拿不出验收证据**。这是"掌控"的真正缺口，已写入 `docs/control/README.md` §2/§3。

## 5. 命令与退出码

工具链：`node v22.23.4`、`bash`、`git`、`python3`；**无 `make` / `java` / `mvn` / `docker`**，无 `bixi-ui/node_modules`。

| 命令 | 退出码 | 结果 |
| --- | --- | --- |
| `node --check scripts/generate-feature-inventory.mjs` | 0 | 语法通过 |
| `node scripts/generate-feature-inventory.mjs` | 0 | 写入台账：35 功能 / 7 域 / 可用 10 / 待验收 25 / 半成品 0 / 缺失 0 |
| `node scripts/generate-feature-inventory.mjs --check` | 0 | 与磁盘一致 |
| `node scripts/check-permission-consistency.mjs` | 0 | 权限串全部可授予 |
| `node scripts/check-menu-pages.mjs` | 0 | 43 条带路径菜单全部落地 |
| `node scripts/check-schema-docs.mjs` | 0 | 13 条文档数字断言一致 |
| `node scripts/acceptance-controller-contract.test.mjs` | 0 | pass 4 / fail 0 |
| `node scripts/acceptance-menu-contract.test.mjs` | 0 | pass 4 / fail 0 |
| `node scripts/acceptance-isolation.test.mjs` | 0 | pass 6 / fail 0 / skipped 1 |
| `git diff --check` | 0 | 无空白错误 |

### 5.1 反例：台账过期会被拦住

把台账中「岗位管理」的状态由 `待验收` 手改为 `可用`，执行 `--check`：

```
功能台账已过期：菜单 / Controller / 页面 / 测试 / 证据与文档不一致。
修复：node scripts/generate-feature-inventory.mjs，然后复核 git diff。
首个差异在第 26 行：
  文档：| 岗位管理 | ... | 可用 |
  实测：| 岗位管理 | ... | 待验收 |
exit=1
```

还原后重新 `--check` 回到 0。

## 6. seata 措辞修正

| 位置 | 改动 |
| --- | --- |
| `docs/plans/2026-12-28-common-module-consolidation.md` | §1 表格与 §2 由"删除候选（P0）"改为"保留（能力就绪，默认关闭）"；新增 §2.2 四条就绪条件（BOM 登记、默认 `seata.enabled=false` + 条件装配、客户端兼容性实测、跨服务事务用例）与 §2.3 保留理由；§5 执行顺序改为"保留 + 补就绪条件，不做删除" |
| `docs/1_ARCHITECTURE.md` | 分层图 `(分布式事务·能力就绪)`；职责表补"默认不接入，接入前须满足台账 §3 就绪条件" |
| `docs/control/FEATURE-INVENTORY.md` §3 | 新增"能力就绪模块"登记表：当前状态、默认行为、就绪标准、维护文档 |
| S4 证据与审计 | 原"确认的文档失真/应删除"表述改为"保留 + 默认不接入"，并注明 `docs/modules/bixi-common/**` 的旧描述仍待同步 |

## 7. 未执行项

| 项 | 原因 |
| --- | --- |
| `make guardrails` | 环境无 `make`；已逐条执行其 4 个 node 命令 + 3 个契约测试，并按 Tab 缩进核对 Makefile |
| GitLab CI `guardrails` job | 无 Runner；只做 YAML 缩进核对（本机无 PyYAML 可解析校验） |
| `mvn` / `make backend-*-ci` / `make architecture-check` 的 reactor 段 | 环境无 `java` / `mvn` |
| `make verify-cloud` / `verify-single`、docker 全栈 | 环境无 `docker` / `mysql` / `redis` |
| 前端测试（含 `bixi-ui/tests/*`） | 无 `node_modules`，4 个既有测试在基线即失败 |
| 给 25 个 `待验收` 功能补证据 | 需要运行环境，属于下一阶段工作（已进 `docs/control/README.md` §4 的 P0） |

## 8. 已知限制与剩余风险

1. **台账是"引用面"不是"覆盖率"**：`可用` 只说明有页面、有接口、有测试引用、有证据文档提到该入口；结论强度取决于证据文档本身。这一点写在 `FEATURE-INVENTORY.md` §1，不要当成质量证明。
2. **只覆盖有菜单入口的 35 个功能**：`/internal/**`、可靠投递内部端点、纯后台能力不在台账内；新增功能如果没配菜单，台账不会出现（但 `check-menu-pages` 也不会提醒你"漏了菜单"）。
3. **匹配是启发式**：模板字符串里含函数调用（如 `recoveryBase(owner)`）的 API 无法解析，会退化为菜单路径匹配；极少数功能可能因此少列一个 Controller。
4. **`seata` 仍未真正"默认关闭"**：当前靠"没有消费者"达成等价效果；`seata.enabled: true` 与无条件自动配置是隐患，就绪条件 ② 未完成前不允许接入。
5. **`docs/modules/bixi-common/**` 仍把 seata 描述为可用能力**：本轮只同步了 `1_ARCHITECTURE.md` 与台账，模块文档未改（未完成项）。
6. **证据索引是人工维护**：新增证据如果忘记补索引行，`--check` 不会报错（生成器只校验台账）。下一轮可考虑把"证据目录是否被索引引用"也做成脚本检查。

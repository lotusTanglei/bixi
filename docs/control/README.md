# 掌控机制（Control）

> 这套东西解决一个具体问题：**项目里 AI 生成的功能太多，没人能说清"哪些能用、凭什么说能用、谁批准改的"。**
> 三个文档 + 一个生成器 + 一条门禁，把这个问题变成可以每天用 30 秒检查的状态。

## 1. 组成

| 文件 | 回答什么问题 | 谁维护 |
| --- | --- | --- |
| [FEATURE-INVENTORY.md](FEATURE-INVENTORY.md) | 有哪些功能？每个功能做到哪一步（可用/待验收/半成品/缺失）？ | 表格由 `scripts/generate-feature-inventory.mjs` 生成，其余人工 |
| [EVIDENCE-INDEX.md](EVIDENCE-INDEX.md) | 这个功能验证过吗？证据在哪？没验证的部分是什么？ | 人工，新增证据必须补行 |
| [CHANGE-POLICY.md](CHANGE-POLICY.md) | 改动怎么走？谁批准？什么情况必须先停？没验证怎么标？ | 人工，规则变更需用户确认 |
| `scripts/generate-feature-inventory.mjs` | 从 V2 菜单、Controller、views、tests、evidence 生成台账；`--check` 供门禁使用 | 代码 |
| `make guardrails` | 台账过期直接失败（连同权限/菜单/文档数字/acceptance 契约） | Makefile |

设计原则：**能用脚本算的绝不手写**。台账里每一行都来自仓库现状，所以"文档说做了、代码里没有"这种漂移会在 `make guardrails` 时暴露。

## 2. 当前状态（2026-12-28）

| 指标 | 数值 | 来源 |
| --- | --- | --- |
| 有菜单入口的功能 | 35 个，分布在 7 个功能域 | `FEATURE-INVENTORY.md` §2.1 |
| 状态：可用 | 10 个 | 同上 |
| 状态：待验收 | 25 个 | 同上 |
| 状态：半成品 / 缺失 | 0 / 0 | 同上 |
| 证据文档 | 8 个工程切片 + 3 个历史目录 + 3 份审计（非证据）+ 14 份工作流证据 + 3 份安全文档 | `EVIDENCE-INDEX.md` §3 |
| 能力就绪但未接入的模块 | 1 个（`bixi-common-seata`） | `FEATURE-INVENTORY.md` §3 |

**一句话结论**：没有"点了没反应"的菜单，但有 **25 个功能拿不出验收证据**——它们有页面、有接口、有测试引用，缺的是"跑过、结论是什么"的记录。这是当前最大的掌控缺口，不是功能缺口。

## 3. 已知风险（按严重度）

| # | 风险 | 证据 | 影响 |
| --- | --- | --- | --- |
| 1 | 25/35 功能处于 `待验收`，没有可追溯的验收记录 | `FEATURE-INVENTORY.md` §2.2 | 出问题时无法判断"是回归还是本来就没通" |
| 2 | 当前环境无 JDK / Maven / Docker / MySQL，所有 Java、SQL、装配类改动只能静态核对 | 各 `docs/evidence/*/README.md` 的「未执行项」 | `make verify-cloud`/`verify-single` 长期未跑，双模结论停留在 S0–S3 之前 |
| 3 | `bixi-ui/node_modules` 缺失，4 个前端测试在基线即失败 | `docs/evidence/20261228-s3-guardrails/README.md` §5 | 前端回归无自动化兜底 |
| 4 | 工作流阶段二（可靠协作、生产级恢复、DB 高可用、容灾）未完成 | `docs/workflow/EVIDENCE-2C/2E/2F/2G` 的「未完成」段 | 不能对外宣称"工作流可用于生产" |
| 5 | `bixi-common-seata` 是能力就绪模块，但 `seata.enabled: true` 且自动配置无条件 | `FEATURE-INVENTORY.md` §3 | 一旦有人直接引入该 jar，会在无 TC 环境下失败 |
| 6 | `demo/leave` 与 UPMS owner 强耦合，示例域无法拆出 | `docs/audits/2026-12-28-s4-demo-extraction.md` | 示例代码随产品模块发布；未来拆分需先解耦 |
| 7 | 历史证据 `test-evidence/verify-20261111` 不能作为当前 PASS | 该文档自述 | 引用历史结论会得出错误判断 |

## 4. 下一步（建议顺序）

| 优先级 | 动作 | 完成标准 |
| --- | --- | --- |
| P0 | 补 `待验收` 功能证据，先从能脚本化的开始：开发平台 6 个（代码生成/数据源/模板/模板分组/字段/生成页面）、工作流表单 3 个（表单管理/设计器/版本）、权限管理 4 个（菜单/部门/岗位/文件） | 每条有 `docs/evidence/<scope>/README.md` + 索引行，台账状态变为 `可用` |
| P0 | 恢复运行环境（JDK 17 + Docker + MySQL/Redis），把 S1–S4、P1 的「未执行项」一次性补验 | `make verify-cloud` 与 `make verify-single` 各有一份新证据 |
| P1 | 按 `FEATURE-INVENTORY.md` §3 的就绪清单处理 Seata（用户已决定保留，不删除） | 开关默认关闭 + BOM 登记 + 一份"何时可接入"的结论 |
| P2 | 前端依赖恢复，修掉 4 个基线失败测试，接进 `make frontend-ci` | `make frontend-ci` 全绿 |
| P3 | `demo/leave` 与 `demo` 语义分离，为将来拆分铺路 | 拆分评估文档里的前置条件全部满足 |

## 5. 怎么用

**接手一个功能域**（新人 / 新任务）：

1. 打开 `FEATURE-INVENTORY.md` §2.1，找到对应域；
2. 看 §2.2 里该域功能的状态列：`待验收` 表示能跑但没证据，`半成品`/`缺失` 表示有断点；
3. 打开 `EVIDENCE-INDEX.md` §2 找该域的既有证据与"不能证明什么"。

**改完一个功能**：

```bash
node scripts/generate-feature-inventory.mjs      # 更新台账
node scripts/generate-feature-inventory.mjs --check  # 确认没有遗漏
make guardrails                                  # 一条命令跑完所有静态门禁
```

`git diff` 里如果看到台账行变化，说明改动被正确识别；如果改了功能但台账没变，通常意味着新增的接口没被页面引用、或新页面没有菜单入口——都值得复核。

**评审一次改动**：直接对照 `CHANGE-POLICY.md` §8 的清单，10 条里任何一条打不上勾就不能合并。

## 6. 维护责任与频率

| 频率 | 动作 | 负责人 |
| --- | --- | --- |
| 每次改动 | 跑生成器 + `make guardrails`；台账/索引有变化就一起提交 | 改动发起人 |
| 每次验收 | 写 `docs/evidence/<scope>/README.md` 并补索引行 | 测试验收工程师 |
| 每周 | 扫一遍 `待验收` 列表，挑 1–2 个补证据 | 仓库 owner |
| 每月 | 复核 §3 风险表：已消除的删掉，新出现的加上 | 架构审计师 |

## 7. 边界（这套机制不做什么）

- 不替代 `AGENTS.md` 的 DoD 与命令，只做汇总与索引；
- 不保证"台账里 `可用` 就真的没问题"——`可用` 只说明有页面、有接口、有测试引用、有证据文档；结论强度取决于证据文档本身；
- 不做运行时监控、不做覆盖率统计、不做性能基线；
- 不自动修改业务代码：生成器只写 `docs/control/FEATURE-INVENTORY.md` 的两个标记之间。

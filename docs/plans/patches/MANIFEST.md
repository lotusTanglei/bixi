# Patch 清单（MANIFEST）

> 本目录归档"从最早基线到当前 tip"的全部可重放补丁，以及本次总集成的两份外部输入。
> 规则：补丁只追加、不改写；任何重放都先在工作树或新分支上做，不直接推远端。

## 1. 外部输入（本次总集成）

| 顺序 | 文件 | 原始来源 | 文件数 | 说明 |
| --- | --- | --- | --- | --- |
| 1 | `0001-p0-security.patch` | `f11cd49`，`fix(security): 定时任务反射白名单与匿名租户/自助注册加固` | 21 | 基于旧 `.docs/` + `bixi-project-documents/sql/` 树；不能直接 `git am` |
| 2 | `0002-seata-capability.patch` | `b00f5b2`，`feat(seata): make bixi-common-seata capability-ready` | 46 | 同上；旧 SQL 脚本按 `docs/plans/INTEGRATION.md` §5 改写为 Flyway `V5` |

重放方式：`node scripts/apply-split-patches.mjs docs/plans/patches/000{1,2}-*.patch`，预期 67 段 → APPLIED 61、CONFLICT 3、SKIP 3，冲突按 `docs/plans/INTEGRATION.md` §4 手工合并。

## 2. 仓库内切片补丁（按提交顺序）

| 顺序 | 文件 | 对应提交 | 文件数 | 主题 |
| --- | --- | --- | --- | --- |
| 1 | `../2026-12-28-s0-cleanup.patch` | 仓库早期清理 | 4 | 删除死文件、修个人路径 |
| 2 | `../2026-12-28-s1-docs.patch` | `aeb9412` | 160 | 文档树迁到根 `docs/` |
| 3 | `../2026-12-28-s1b-sql-root.patch` | `9e3f4c3` | 143 | SQL 迁到根 `sql/` |
| 4 | `../2026-12-28-s2-flyway.patch` | `9296648` | 160 | Flyway 接管 `V1–V4` |
| 5 | `../2026-12-28-s3-guardrails.patch` | `16fc9ea` | 13 | 权限/菜单/文档数字三条门禁 |
| 6 | `../2026-12-28-p1-security.patch` | `dbe35d4` | 18 | 审计日志、短信限流、架构门禁扩展 |
| 7 | `../2026-12-28-p1-acceptance.patch` | `5fe0cd1` | 38 | 验收影子域默认关闭 |
| 8 | `../2026-12-28-s4-structure.patch` | `e03f258` | 4 | demo 迁出评估 + common 提案 |
| 9 | `../2026-12-28-control.patch` | `627c9ae` | 14 | 功能台账 / 证据索引 / 变更政策 |

切片补丁与提交并非一一对应：每个切片是"主改动"一个提交，随后还有一个只含补丁文件的归档提交（`docs: add ... patch artifact`），归档提交本身不再生成补丁。

## 3. 累计补丁

| 文件 | 范围 | 说明 |
| --- | --- | --- |
| `cumulative-a1a0aed-to-ed9fe02.patch` | `a1a0aed`（仓库最早提交）→ `ed9fe02`（`ai/final-integration` 的集成文档提交） | 417 个文件、+34420/−9901；`git apply` 在 `a1a0aed` 干净工作树上实应用后 `git write-tree` 与 `ed9fe02^{tree}` **一致**（`bae6e17b…`）；不含本补丁文件自身所在的提交 |

生成命令：

```bash
git diff a1a0aed..HEAD --binary > docs/plans/patches/cumulative-a1a0aed-to-$(git rev-parse --short HEAD).patch
```

## 4. 使用注意

1. **不要在有数据的库上重放含 `DROP TABLE` 的历史脚本**：`0001`/`0002` 里的 `bixi-project-documents/sql/*` 已被丢弃，库结构以 `sql/migrations/V1–V5` 为准。
2. 切片补丁按顺序应用会互相依赖（例如 S2 之后才存在 `sql/migrations/`）；跨切片重放请直接用累计补丁。
3. 累计补丁只代表"代码树的差异"，不含任何验证结论；验证结果见 `docs/evidence/**` 与 `docs/plans/INTEGRATION.md` §7。

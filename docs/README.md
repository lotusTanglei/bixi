# docs/ 文档树

> 本目录是 bixi 唯一文档根。规范见 [《编码与文档留存规范》](plans/2026-12-28-coding-and-documentation-standards-draft.md)，人读入口见根目录 [CONTRIBUTING.md](../CONTRIBUTING.md)。

## 目录

| 路径 | 放什么 | 维护方式 |
| --- | --- | --- |
| `adr/` | 架构决策记录，命名 `NNNN-<kebab-title>.md` | 人工；历史 ADR 暂存 `4_DECISIONS.md` |
| `plans/` | 计划、设计、规范草案；`plans/archive/` 存历史 spec 与实施计划 | 人工 |
| `audits/` | 审计报告，含文件行号与证据 | 人工 |
| `evidence/` | 验收证据，`<YYYYMMDD>-<scope>/README.md` | 执行者 |
| `control/` | 掌控机制：功能台账（生成）、证据索引、变更政策 | 台账由 `scripts/generate-feature-inventory.mjs` 生成；其余人工 |
| `modules/`、`workflow/`、`security/`、`generator/`、`quartz/`、`notification/` | 各领域设计、进度与运维文档 | 人工 |
| `0_INDEX.md`、`1_ARCHITECTURE.md`、`2_CAPABILITIES.md`、`5_CHANGELOG.md`、`.chiwen.state.json` | 工具生成的索引与架构快照 | 生成物，不手改；后续按规范清理 |
| `users/` | 个人空间 | 个人维护，不入库内容见 `.gitignore` |

## 规则

1. 一个事实一个家：文档只放这里，页面型说明放根 `README.md` 与 `CONTRIBUTING.md`。
2. 命名：计划/审计 `YYYY-MM-DD-<主题>.md`；ADR 四位序号；证据目录日期无横线。
3. 证据必须含基线 commit、命令、退出码、输出摘录、未执行项，不写"已通过"了事。
4. 数字与清单要可复查；发现与代码不一致就地修正。

## 尚未搬迁

- 历史证据仍在 `test-evidence/`，后续并入 `evidence/`。

# s1-docs 验收证据（2026-12-28）

## 基线

- 分支：`ai/s1-docs`（父提交 `a1a0aed`，环境重写历史后的快照；S0 的文件删除已包含在该树中）
- 工作树：开始前干净
- 范围：`.docs/` → `docs/`（原结构）、`bixi-project-documents/{plans,validation,tools}` 与 `docs/superpowers/` 搬迁、`docs/{adr,audits,evidence}` 占位、引用与 `.gitignore` 修正
- 明确不做：SQL 路径（该轮保留在原 `bixi-project-documents/sql/`，已于 S1b 迁至根 `sql/`）、生成器配置、pom、Java 测试、acceptance

## 搬迁结果

| 原路径 | 新路径 |
| --- | --- |
| `.docs/**`（115 个跟踪文件） | `docs/**`（原结构保留） |
| `bixi-project-documents/plans/*.md` | `docs/plans/` |
| `bixi-project-documents/validation/*.md` | `docs/audits/` |
| `bixi-project-documents/tools/start-tools.sh` | `scripts/start-tools.sh` |
| `docs/superpowers/{plans,specs}` | `docs/plans/archive/{plans,specs}` |
| `bixi-project-documents/README.md` | 删除（旧树说明失效） |

## 命令与结果

| 命令 | 退出码 | 结果 |
| --- | ---: | --- |
| `node scripts/validate-skills.mjs` | 0 | Skill package validation passed |
| `bash scripts/test-stage3-decision-contract.sh` | 0 | compatibility / extension gate passed |
| `bash scripts/test-stage3-observability-contract.sh` | 0 | observability / capacity contract passed |
| `node --test scripts/test-workflow-process-restart.test.mjs` | 0 | 7/7 通过 |
| `node --test scripts/validate-skills.test.mjs` | 0 | 21/21 通过 |
| `node --test scripts/test-generator-ui.mjs` | 0 | 6/6 通过 |
| `grep` 旧路径（`.docs/`、`bixi-project-documents/plans|validation|tools`、`docs/superpowers`） | 1（无匹配） | 仅 `docs/plans/archive/` 与历史 `.patch` 中保留原文 |
| `git check-ignore docs/README.md` | 1（未忽略） | `docs/` 已从 `.gitignore` 移除 |
| `make doctor` | 127 | 未执行：环境无 `make`（亦无 java/mvn/docker） |

## 未执行项

| 项 | 原因 |
| --- | --- |
| `make runtime-config-check` | 无 `make`、无 JDK/Maven；其引用的三个文档路径已存在并核对（`docs/1_ARCHITECTURE.md`、`docs/5_AI_DEVELOPMENT.md`、`docs/6_RELEASE_BASELINE.md`） |
| `make doctor` | 同上 |
| 后端/前端构建与双模验收 | 无 JDK、Maven、Docker、`node_modules` |

## 已知限制

- `docs/plans/2026-12-28-coding-and-documentation-standards-draft.md` 第 5、6 节仍是计划文本；其中映射表已按搬迁后状态改写，历史路径保留在"原路径"列。
- 生成文档（`0_INDEX`、`1_ARCHITECTURE` 等）按本轮约定保留内容，未删除；其与代码的漂移留到后续清理。
- 历史证据仍在 `test-evidence/`，未并入 `docs/evidence/`（不在本轮范围）。

# docs/evidence

验收证据目录。一次执行一个子目录：`<YYYYMMDD>-<scope>/`，主文件固定为 `README.md`。

## 必备四段

1. **基线**：分支、commit、工作树状态（`git status --short`）、环境（cloud / single、一次性库）。
2. **命令与结果**：命令、退出码、结果三列；不接受只写"已通过"。
3. **通过项与未执行项**：未执行项必须写原因。
4. **已知限制**：外部依赖、未覆盖矩阵、环境缺口。

## 约定

- 原始日志不入库，只贴关键输出摘录；需要完整日志时放 CI artifacts。
- 模板见 [../plans/2026-12-28-snippet-templates.md](../plans/2026-12-28-snippet-templates.md) 第 5.4 节。

## 现状

历史证据仍在仓库根 `test-evidence/`，按计划后续并入本目录；新证据直接写在这里。

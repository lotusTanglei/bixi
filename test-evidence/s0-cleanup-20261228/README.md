# s0-cleanup 验收证据（2026-12-28）

## 基线

- 仓库：`bixi`，分支 `ai/s0-cleanup`（基线 `main` 的 `9bda74b`）
- 工作树：开始前 `git status --short` 为空
- 范围：删除 `bixi-ui/src/main.js`、`bixi-ui/src/components/HelloWorld.vue`；新增 `CONTRIBUTING.md`
- 明确不做：`bixi-common-seata` 保留；`views/acceptance/*`、`acceptance_*_menu.sql`、验收脚本不动

## 命令与结果

| 命令 | 退出码 | 结果 |
| --- | ---: | --- |
| `grep -rn "src/main\.js"`（排除 `.docs/`、`node_modules/`） | 0 | 无匹配 |
| `grep -rn "HelloWorld"`（同上） | 0 | 无匹配 |
| `node --test scripts/acceptance-menu-contract.test.mjs` | 0 | 3/3 通过（确认未触碰的验收契约仍成立） |
| `node --test bixi-ui/tests/*.mjs` | 1 | 16 通过 / 4 失败，4 例均报 `Cannot find module 'typescript'`（`node_modules` 未安装，与本次删除无关） |
| `git diff --check` | 0 | 无空白错误 |
| `make architecture-check` | 未执行 | 环境无 `java` / `mvn` |
| `make backend-cloud-ci` | 未执行 | 同上 |
| `make backend-single-ci` | 未执行 | 同上 |
| `make frontend-ci` | 未执行 | `bixi-ui/node_modules` 缺失，无法 `npm ci` |
| `make start-cloud` / `verify-cloud` | 未执行 | 环境无 `docker` / `docker compose` |
| `make start-single` / `verify-single` | 未执行 | 同上 |

## 通过项

- 两个被删文件在 `.docs/` 之外无任何引用（`index.html:26` 加载的是 `/src/main.ts`；`components/index.ts` 为具名导出，不含 `HelloWorld`）。
- 验收菜单契约测试通过，说明本次删除没有波及 acceptance 链路。

## 未执行项

| 项 | 原因 |
| --- | --- |
| Maven 双模构建与架构门禁 | 沙箱无 JDK 17 与 Maven |
| 前端 lint 与生产构建 | 无 `node_modules`，离线环境无法安装 |
| 双模启动与黑盒验收 | 无 Docker 与 Docker Compose |
| 4 个前端单测 | 缺 `typescript` 依赖，属环境缺失 |

## 已知限制

- `.docs/modules/bixi-ui/src/README.md` 仍把 `main.js` 描述为"JavaScript 应用入口（兼容）"，属生成文档漂移；该目录在 S1 整体删除，本阶段不追改。
- `.docs/1_ARCHITECTURE.md` 等生成文档中的模块清单未同步，同理留到 S1。

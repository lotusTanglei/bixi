# 贡献指南（CONTRIBUTING）

> 人读入口。机器契约见 [AGENTS.md](AGENTS.md)；完整规范见 [《bixi 编码与文档留存规范（最终版）》](docs/plans/2026-12-28-coding-and-documentation-standards-draft.md)。
>
> 文档树已统一为 [`docs/`](docs/)（`adr / plans / audits / evidence` 等），SQL 已上提到根 [`sql/`](sql/)。Flyway 接管与 `V1–V4` 基线转换已随 S2 落地（见[迁移说明](sql/migrations/README.md)）。

## 1. 先读什么

1. [AGENTS.md](AGENTS.md)：模块地图、依赖方向、命令、AI 契约（机器优先）。
2. 本文件：硬性条款速查与提交要求。
3. 规范正文第 2 节：条款完整解释与理由。
4. 规范正文第 5 节：S0–S4 重构顺序（当前进度以此为准）。

## 2. 判断标准

1. **更简单、更正确、更可维护**。项目未上线、无真实用户，不为旧代码背包袱。
2. **约束优先于风格**：双模一套实现、依赖单向、权限边界在后端。
3. **机制优先于人肉**：能脚本判定的写进 CI，判不了的才写"请注意"。
4. **重写要有边界**：整体重写模块前先给提案（范围、不做什么、验收、回滚）。

编码条款总量上限 50 条；本文只是速查，冲突时以规范正文为准。

## 3. 硬性条款速查

### Java 后端

- 调用方向 `controller → service 接口 → impl → mapper`，controller 不碰 mapper（2.1.2）。
- 跨模块只依赖 `*-api` 的 `api.service`；禁止 `Remote*Service`；`bixi-single` 不放业务代码（2.1.3–2.1.4）。
- 事务在 service impl，controller 不加 `@Transactional`（2.1.6）。
- 命名 `XxxController / XxxService / XxxServiceImpl / XxxMapper`，模型 `XxxDTO / XxxQuery / XxxVO`，权限串用常量类（2.2.1–2.2.2）。
- 入参 `@Valid` + Jakarta Validation；查询独立 `XxxQuery`；实体不出 `-biz`，展示用 VO（2.4.1–2.4.3）。
- 统一 `R<T>`；业务异常只有 `BixiDeniedException` 与 `CheckedException`；错误码引用 `ErrorCodes`（2.3.1–2.3.3）。
- 写操作 `@SysLog("动作+资源")`；读操作 `@HasPermission("*_view")`（2.2.4 / AGENTS.md）。
- 禁止 `System.out` / `printStackTrace()`；日志不打密码、token、密钥、完整手机号邮箱（2.3.4–2.3.6）。
- 改 pom / 模块 / Feign / 契约后必须 `make architecture-check`（2.1.8）。

### 前端 Vue

- API 放 `src/api/<域>/<资源>.ts`，导出 `fetchList/getObj/addObj/putObj/delObj`；`/admin` 前缀只在这层（2.5.1）。
- 页面 `src/views/<域>/<资源>/{index,form}.vue`，弹窗 `defineAsyncComponent`（2.5.2）。
- 一律 `<script setup lang="ts" name>`；复用 `useTable / useMessage / useDict`，不重写 hook（2.5.5–2.5.6）。
- 表格有 loading / 分页 / 空态 / `min-width` / 操作列 `fixed="right"`；表单有 `rules`、提交禁用、失败提示（2.5.7–2.5.8）。
- 权限指令固定 `v-auth / v-auths / v-auth-all`；前端隐藏不是边界，后端注解才是（2.5.9–2.5.10）。

### SQL / Flyway

> 现状：Flyway 已接管数据库变更，基线为 `sql/migrations/V1__schema.sql`–`V4__indexes.sql`；结构与种子统一由 V1–V4 承担，不再有增量迁移文件。

- 唯一手写目录 `sql/migrations/`，命名 `V<n>__<snake_case>.sql`，序号连续不复用（2.6.1–2.6.2）。
- 只前滚，不改已执行版本；回滚靠备份或新增修复版本（2.6.3）。
- 单一执行者：cloud 仅 `bixi-upms`，single 由 `bixi-single`，其余服务关闭 Flyway（2.6.5）。
- 密钥不进 `V*.sql`；结构变更三处同步：版本文件、菜单/权限种子、`docs/` 记录（2.6.7–2.6.9）。
- 索引与约束各自独立版本文件；表清单由脚本生成，不手写数字（2.6.12 / S3）。

### AI 与提交

- 分支 `ai/<topic>` 或 `trae/<topic>`；禁止直接 push `main`、禁止 `--force`、禁止 `--no-verify`（4.2）。
- commit 末尾必须有 trailer（4.3）：

```text
AI-Assisted: <工具> (<模型>)   # 纯人工提交写 None
Reviewed-By: <Git 用户名>       # 合并人补，AI 不代填
Evidence: docs/evidence/<YYYYMMDD>-<scope>/
```

- 改动包四段：变更说明、关键 diff（≤200 行）、验证证据（命令 + 退出码，共享行为给 cloud 与 single 两份）、未完成项（4.1）。
- 缺 trailer 视为 review 未完成（4.3）。

### 文档

- 四类记录必须留：决策（`docs/adr/NNNN-*.md`）、变更（commit body）、验收证据（`docs/evidence/`）、审计报告（`docs/audits/`）（3.3）。
- 证据不许只写"已通过"：必须有 commit、命令、退出码、输出摘录、未执行项（3.3）。
- 文档数字与路径必须可复查；发现漂移就地修正（3.4）。
- 不入库：`.env`、构建产物、本地卷、密钥、个人绝对路径、完整运行日志、一次性调试脚本（3.5）。

## 4. 常用命令

```bash
make init-env          # 生成随机本地凭据到 .env
make doctor            # 环境体检
make architecture-check
make runtime-config-check
make guardrails        # 权限串 / 菜单页面 / 文档数字防漂移
make backend-cloud-ci
make backend-single-ci
make frontend-ci
make start-cloud && make verify-cloud
make start-single && make verify-single
```

## 5. 提交前自查

- [ ] 权限串三处一致：后端常量 = 菜单种子 = 前端 `v-auth`（`make guardrails` 会拦）
- [ ] 写接口都有 `@SysLog`，标题可被验收脚本断言
- [ ] SQL 版本号连续、只增不改
- [ ] 证据文件已写入 `docs/evidence/`，未执行项写明原因
- [ ] 无密钥、无个人绝对路径、无范围外改动
- [ ] `git diff --check` 通过

## 6. 当前阶段

S0（止血）→ S1（`docs/` + `sql/` 搬迁）→ S2（Flyway 接管）→ S3（防漂移脚本）→ S4（结构优化）。
每一步的验收命令与依赖关系见规范第 5 节；未完成的项不要写成已完成。

# 代码生成「表单设计」已下线（FRONTEND-02）

本目录原先的 `index.vue`（表单设计器）和 `form.vue`（设计历史抽屉）依赖以下后端接口：

- `/gen/generator/vform`、`/gen/generator/vform/sfc`
- `/gen/form`、`/gen/form/page`、`/gen/form/{id}`（查询/保存/删除设计历史）

历史核查（2026-12-27）：这些前端调用由提交 `1a669d2`（整合前端）引入；`git log --all -S` 未发现任何后端 Controller 实现，`1f4e864` 中只有 `VFormConfigConsts` / `VFormTypeEnum` 等工具类，没有可复用的数据模型，因此无法用最小改动补齐后端。

当前处理：

- 菜单 9006（`/gen/design/index`，父菜单 9000）及角色授权已下线：全新库不再播种（`bixi-project-documents/sql/02_data.sql` 已移除对应两行），既有库执行 `bixi-project-documents/sql/migrations/20261227_remove_gen_design_menu.sql`（可重复执行；菜单 ID 被改作他用或仍有子菜单时停止）。原始补丁与背景说明保留在 `.audit/sql-patches/remove_gen_design_menu.sql` / `.md`。
- 已删除仅被设计器使用的 API 封装（`useGeneratorVFormApi`、`useGeneratorVFormSfcApi`、`useFormConfSaveApi`、`fetchFormList`、`fetchFormById`、`delFormObj`）以及 `form.vue`。
- `index.vue` 保留为纯静态下线提示页：旧库尚未清菜单缓存时访问旧路由不会报空白/404，也不发起任何网络请求。
- 归入 `bixi-ui/tests/gen-design-removed.test.mjs` 的合同测试，禁止前端再引用这些缺失接口或设计器。

用户可见变化：全新库不再有该入口；既有库应用迁移并清菜单缓存（菜单管理「刷新缓存」、`DELETE /admin/menu/cache` 或重启）后，菜单/路由中不再出现表单设计入口；直接访问 `/gen/design/index`（旧路由或缓存）看到下线提示。

恢复条件：先设计并实现后端表单配置模型/接口（至少覆盖上面五个接口及 R 响应契约、权限校验与版本/租户语义），再恢复菜单 9006、角色授权、本目录设计器（可从提交 `1a669d2` 恢复）与相应 API 封装。注意 `v-form-designer` 组件仍被工作流表单设计器使用，因此 VForm3 依赖保留。

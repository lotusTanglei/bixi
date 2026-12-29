-- 开发/验收专用种子：acceptance 影子域的按钮权限。
--
-- 只在黑盒验收环境加载，不进入 Flyway 迁移（V1–V4 是生产基线，必须保持干净）：
--   make start-cloud / start-single 在 BIXI_ACCEPTANCE_ENABLED=true 时自动执行
--   ./scripts/bixi.sh acceptance-seed
-- 手工重放同样安全：语句幂等，重复执行只刷新名称与排序。
--
-- 这里只放权限行（sys_menu.type='1'、不可见、无 path），不建菜单、不建页面：
-- 验收套件是纯 HTTP 黑盒（scripts/acceptance*.mjs），不需要产品 UI 入口，
-- 也就不该在菜单树里留下点进去白屏的节点。
-- 权限行挂在「系统管理」(2000) 下，仅用于给管理员角色授权调用
-- /dictAggregate 与 /publicParam。
INSERT INTO sys_menu
    (id, name, permission, parent_id, visible, sn, keep_alive, embedded, type,
     create_time, del_flag, status, data_status, tenant_id)
VALUES
    (7201, '验收-查看字典聚合', 'acceptance_dict_aggregate_view', 2000, '0', 1, '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1),
    (7202, '验收-新增字典聚合', 'acceptance_dict_aggregate_add', 2000, '0', 2, '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1),
    (7203, '验收-修改字典聚合', 'acceptance_dict_aggregate_edit', 2000, '0', 3, '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1),
    (7204, '验收-删除字典聚合', 'acceptance_dict_aggregate_del', 2000, '0', 4, '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1),
    (7205, '验收-导入字典聚合', 'acceptance_dict_aggregate_import', 2000, '0', 5, '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1),
    (7206, '验收-导出字典聚合', 'acceptance_dict_aggregate_export', 2000, '0', 6, '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1),
    (7207, '验收-新增字典项', 'acceptance_sys_dict_item_add', 2000, '0', 7, '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1),
    (7208, '验收-修改字典项', 'acceptance_sys_dict_item_edit', 2000, '0', 8, '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1),
    (7209, '验收-删除字典项', 'acceptance_sys_dict_item_del', 2000, '0', 9, '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1),
    (7211, '验收-查看公共参数', 'acceptance_public_param_view', 2000, '0', 10, '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1),
    (7212, '验收-新增公共参数', 'acceptance_public_param_add', 2000, '0', 11, '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1),
    (7213, '验收-修改公共参数', 'acceptance_public_param_edit', 2000, '0', 12, '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1),
    (7214, '验收-删除公共参数', 'acceptance_public_param_del', 2000, '0', 13, '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1),
    (7215, '验收-导入公共参数', 'acceptance_public_param_import', 2000, '0', 14, '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1),
    (7216, '验收-导出公共参数', 'acceptance_public_param_export', 2000, '0', 15, '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1)
ON DUPLICATE KEY UPDATE
    name = VALUES(name), permission = VALUES(permission), parent_id = VALUES(parent_id),
    visible = VALUES(visible), sn = VALUES(sn), type = VALUES(type),
    del_flag = '0', status = '0', data_status = '0', tenant_id = VALUES(tenant_id);

INSERT IGNORE INTO sys_role_menu (role_id, menu_id, create_time)
VALUES
    (1, 7201, CURRENT_TIMESTAMP), (1, 7202, CURRENT_TIMESTAMP),
    (1, 7203, CURRENT_TIMESTAMP), (1, 7204, CURRENT_TIMESTAMP),
    (1, 7205, CURRENT_TIMESTAMP), (1, 7206, CURRENT_TIMESTAMP),
    (1, 7207, CURRENT_TIMESTAMP), (1, 7208, CURRENT_TIMESTAMP),
    (1, 7209, CURRENT_TIMESTAMP), (1, 7211, CURRENT_TIMESTAMP),
    (1, 7212, CURRENT_TIMESTAMP), (1, 7213, CURRENT_TIMESTAMP),
    (1, 7214, CURRENT_TIMESTAMP), (1, 7215, CURRENT_TIMESTAMP),
    (1, 7216, CURRENT_TIMESTAMP);

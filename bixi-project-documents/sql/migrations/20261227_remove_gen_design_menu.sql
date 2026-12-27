-- FRONTEND-02: retire the codegen "Form Design" entry (menu id 9006, path /gen/design/index).
-- The designer called /gen/generator/vform* and /gen/form* endpoints that never had a backend
-- implementation; the frontend page is now a static retirement notice.
-- Repeatable: a database without the entry is left untouched. The migration only deletes rows that
-- still match the original seed identity and stops when menu 9006 was repurposed or has child menus.
-- After applying, refresh the menu cache (menu management "刷新缓存", DELETE /admin/menu/cache, or restart).
SET NAMES utf8mb4;
DROP PROCEDURE IF EXISTS bixi_migrate_remove_gen_design_menu_20261227;
DELIMITER $$
CREATE PROCEDURE bixi_migrate_remove_gen_design_menu_20261227()
BEGIN
    DECLARE table_count BIGINT DEFAULT 0;
    DECLARE menu_count BIGINT DEFAULT 0;
    DECLARE child_count BIGINT DEFAULT 0;

    SELECT COUNT(*) INTO table_count
      FROM information_schema.tables
     WHERE table_schema = DATABASE()
       AND table_name IN ('sys_menu', 'sys_role_menu')
       AND table_type = 'BASE TABLE';
    IF table_count <> 2 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Required sys_menu/sys_role_menu tables are missing';
    END IF;

    SELECT COUNT(*) INTO menu_count
      FROM sys_menu
     WHERE id = 9006
       AND NOT (path <=> '/gen/design/index'
            AND parent_id <=> 9000
            AND name <=> '表单设计');
    IF menu_count > 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Menu 9006 no longer matches the retired form-design entry; review manually';
    END IF;

    SELECT COUNT(*) INTO child_count
      FROM sys_menu
     WHERE parent_id = 9006;
    IF child_count > 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Menu 9006 still has child menus; review manually before retiring it';
    END IF;

    DELETE FROM sys_role_menu WHERE menu_id = 9006;

    DELETE FROM sys_menu WHERE id = 9006 AND path = '/gen/design/index';
END$$
DELIMITER ;
CALL bixi_migrate_remove_gen_design_menu_20261227();
DROP PROCEDURE bixi_migrate_remove_gen_design_menu_20261227;

-- Verification after applying: both counts must be 0.
SELECT COUNT(*) AS remaining_menu FROM sys_menu WHERE id = 9006 OR path = '/gen/design/index';
SELECT COUNT(*) AS remaining_grants FROM sys_role_menu WHERE menu_id = 9006;

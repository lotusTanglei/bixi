-- Restore the legacy public-parameter read permission for databases initialized
-- before the permission was added to the canonical seed.
-- Run while menu and role-grant writes are paused; this migration never changes
-- an existing menu row or broadens a non-administrator role.
SET NAMES utf8mb4;
DROP PROCEDURE IF EXISTS bixi_migrate_legacy_public_param_permission_20261115;
DELIMITER $$
CREATE PROCEDURE bixi_migrate_legacy_public_param_permission_20261115()
BEGIN
    DECLARE object_count BIGINT DEFAULT 0;
    DECLARE conflict_count BIGINT DEFAULT 0;

    SELECT COUNT(*) INTO object_count
      FROM information_schema.tables
     WHERE table_schema = DATABASE()
       AND table_name IN ('sys_menu', 'sys_role', 'sys_role_menu')
       AND table_type = 'BASE TABLE';
    IF object_count <> 3 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Required menu and role tables are missing';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM sys_role WHERE id = 1 AND del_flag = '0') THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Legacy public parameter permission requires administrator role 1';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM sys_menu
                    WHERE id = 2210
                      AND path = '/admin/param/index'
                      AND parent_id = 2000
                      AND type = '0') THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Legacy public parameter permission requires parent menu 2210';
    END IF;

    SELECT COUNT(*) INTO conflict_count
      FROM sys_menu
     WHERE id = 2214
       AND NOT (permission <=> 'sys_syspublicparam_view'
            AND parent_id <=> 2210
            AND type <=> '1');
    IF conflict_count <> 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Legacy public parameter permission ID 2214 is conflicting';
    END IF;
    SELECT COUNT(*) INTO conflict_count
      FROM sys_menu
     WHERE permission = 'sys_syspublicparam_view'
       AND id <> 2214;
    IF conflict_count <> 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Legacy public parameter permission is already used by another ID';
    END IF;

    INSERT INTO sys_menu
        (id, name, permission, parent_id, visible, sn, keep_alive, embedded, type,
         create_time, del_flag, status, data_status, tenant_id)
    SELECT 2214, '参数查看', 'sys_syspublicparam_view', 2210, '0', 0,
           '0', '0', '1', CURRENT_TIMESTAMP, '0', '0', '0', 1
      FROM DUAL
     WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE id = 2214);

    INSERT IGNORE INTO sys_role_menu (role_id, menu_id, create_time)
    VALUES (1, 2214, CURRENT_TIMESTAMP);
END$$
DELIMITER ;
CALL bixi_migrate_legacy_public_param_permission_20261115();
DROP PROCEDURE bixi_migrate_legacy_public_param_permission_20261115;

-- Align existing tenant-local natural-key constraints with the canonical schema.
-- Older databases used (tenant_id, type) or had no public-parameter unique key,
-- which blocked soft-delete reuse and allowed duplicate active parameters.
-- Resolve duplicate active rows before running this migration.
SET NAMES utf8mb4;
DROP PROCEDURE IF EXISTS bixi_migrate_active_natural_key_constraints_20261115;
DELIMITER $$
CREATE PROCEDURE bixi_migrate_active_natural_key_constraints_20261115()
BEGIN
    DECLARE object_count BIGINT DEFAULT 0;
    DECLARE duplicate_count BIGINT DEFAULT 0;
    DECLARE column_count BIGINT DEFAULT 0;
    DECLARE index_count BIGINT DEFAULT 0;

    SELECT COUNT(*) INTO object_count
      FROM information_schema.tables
     WHERE table_schema = DATABASE()
       AND table_name IN ('sys_dict', 'sys_public_param')
       AND table_type = 'BASE TABLE';
    IF object_count <> 2 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Required dictionary and public parameter tables are missing';
    END IF;

    SELECT COUNT(*) INTO duplicate_count FROM (
        SELECT tenant_id, type
          FROM sys_dict
         WHERE del_flag = '0'
         GROUP BY tenant_id, type
        HAVING COUNT(*) > 1
    ) duplicates;
    IF duplicate_count <> 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Duplicate active dictionary types require manual resolution';
    END IF;
    SELECT COUNT(*) INTO duplicate_count FROM (
        SELECT tenant_id, `key`
          FROM sys_public_param
         WHERE del_flag = '0'
         GROUP BY tenant_id, `key`
        HAVING COUNT(*) > 1
    ) duplicates;
    IF duplicate_count <> 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Duplicate active public parameter keys require manual resolution';
    END IF;

    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'sys_dict' AND column_name = 'active_type';
    IF column_count = 0 THEN
        ALTER TABLE sys_dict
            ADD COLUMN active_type VARCHAR(100)
            GENERATED ALWAYS AS (IF(`del_flag` = '0', `type`, NULL)) STORED
            COMMENT '未删除字典唯一类型' AFTER `type`;
    END IF;
    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'sys_public_param' AND column_name = 'active_key';
    IF column_count = 0 THEN
        ALTER TABLE sys_public_param
            ADD COLUMN active_key VARCHAR(128)
            GENERATED ALWAYS AS (IF(`del_flag` = '0', `key`, NULL)) STORED
            COMMENT '未删除参数唯一键' AFTER `key`;
    END IF;

    SELECT COUNT(*) INTO index_count
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = 'sys_dict' AND index_name = 'uk_dict_tenant_type';
    IF index_count <> 0 THEN
        ALTER TABLE sys_dict DROP INDEX uk_dict_tenant_type;
    END IF;
    SELECT COUNT(*) INTO index_count
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = 'sys_dict' AND index_name = 'uk_dict_tenant_active_type';
    IF index_count = 0 THEN
        ALTER TABLE sys_dict ADD CONSTRAINT uk_dict_tenant_active_type
            UNIQUE (tenant_id, active_type);
    END IF;

    SELECT COUNT(*) INTO index_count
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = 'sys_public_param' AND index_name = 'uk_public_param_tenant_key';
    IF index_count <> 0 THEN
        ALTER TABLE sys_public_param DROP INDEX uk_public_param_tenant_key;
    END IF;
    SELECT COUNT(*) INTO index_count
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = 'sys_public_param' AND index_name = 'uk_public_param_tenant_active_key';
    IF index_count = 0 THEN
        ALTER TABLE sys_public_param ADD CONSTRAINT uk_public_param_tenant_active_key
            UNIQUE (tenant_id, active_key);
    END IF;
END$$
DELIMITER ;
CALL bixi_migrate_active_natural_key_constraints_20261115();
DROP PROCEDURE bixi_migrate_active_natural_key_constraints_20261115;

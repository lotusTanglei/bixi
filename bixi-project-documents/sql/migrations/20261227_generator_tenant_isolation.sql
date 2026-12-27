-- Generator metadata tenant isolation.
-- Run after 01_schema.sql / 02_data.sql and after 20260921_phase1b_tenant_backfill.sql,
-- with generator writes paused. The migration is deliberately fail-closed: tenant-local
-- duplicates must be resolved by an operator before the unique keys are changed.
--
-- 1. Rows without an owner are assigned to the default tenant (1). gen_template_group has
--    no tenant_id column and stays exempt from tenant filtering; the generator module gates
--    every access through a tenant-filtered gen_group / gen_template lookup.
-- 2. Natural keys become tenant-local:
--      gen_table       -> (tenant_id, table_name, ds_name)
--      gen_group       -> (tenant_id, active_group_name)
--      gen_field_type  -> (tenant_id, column_type)
-- 3. Every existing tenant without a field-type dictionary receives the default tenant
--    dictionary, because gen_field_type is now tenant scoped.
-- The script is re-runnable: every step checks information_schema before changing anything.
SET NAMES utf8mb4;
DROP PROCEDURE IF EXISTS bixi_migrate_generator_tenant_isolation_20261227;
DELIMITER $$
CREATE PROCEDURE bixi_migrate_generator_tenant_isolation_20261227()
BEGIN
    DECLARE table_count BIGINT DEFAULT 0;
    DECLARE duplicate_count BIGINT DEFAULT 0;
    DECLARE index_count BIGINT DEFAULT 0;
    DECLARE legacy_index_count BIGINT DEFAULT 0;
    DECLARE index_part_count BIGINT DEFAULT 0;

    SELECT COUNT(*) INTO table_count
      FROM information_schema.tables
     WHERE table_schema = DATABASE()
       AND table_type = 'BASE TABLE'
       AND table_name IN ('gen_table', 'gen_table_column', 'gen_group', 'gen_template',
                          'gen_field_type', 'gen_datasource_config', 'gen_template_group');
    IF table_count <> 7 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Required generator tables are missing';
    END IF;

    -- 1. Backfill ownerless rows to the default tenant.
    UPDATE gen_datasource_config SET tenant_id = 1 WHERE tenant_id IS NULL;
    UPDATE gen_field_type SET tenant_id = 1 WHERE tenant_id IS NULL;
    UPDATE gen_group SET tenant_id = 1 WHERE tenant_id IS NULL;
    UPDATE gen_table SET tenant_id = 1 WHERE tenant_id IS NULL;
    UPDATE gen_table_column SET tenant_id = 1 WHERE tenant_id IS NULL;
    UPDATE gen_template SET tenant_id = 1 WHERE tenant_id IS NULL;

    -- 2. Fail closed on tenant-local duplicates before any constraint changes.
    SELECT COUNT(*) INTO duplicate_count FROM (
        SELECT tenant_id, table_name, ds_name FROM gen_table
         WHERE tenant_id IS NOT NULL AND table_name IS NOT NULL AND ds_name IS NOT NULL
         GROUP BY tenant_id, table_name, ds_name
        HAVING COUNT(*) > 1
    ) duplicates;
    IF duplicate_count > 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Duplicate tenant-local generator tables require manual resolution';
    END IF;

    SELECT COUNT(*) INTO duplicate_count FROM (
        SELECT tenant_id, active_group_name FROM gen_group
         WHERE tenant_id IS NOT NULL AND active_group_name IS NOT NULL
         GROUP BY tenant_id, active_group_name
        HAVING COUNT(*) > 1
    ) duplicates;
    IF duplicate_count > 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Duplicate tenant-local generator group names require manual resolution';
    END IF;

    SELECT COUNT(*) INTO duplicate_count FROM (
        SELECT tenant_id, column_type FROM gen_field_type
         WHERE tenant_id IS NOT NULL AND column_type IS NOT NULL
         GROUP BY tenant_id, column_type
        HAVING COUNT(*) > 1
    ) duplicates;
    IF duplicate_count > 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Duplicate tenant-local generator field types require manual resolution';
    END IF;

    -- 3. gen_table: (table_name, ds_name) -> (tenant_id, table_name, ds_name)
    SELECT COUNT(DISTINCT index_name) INTO index_count
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = 'gen_table' AND index_name = 'table_name';
    IF index_count > 0 THEN
        ALTER TABLE gen_table DROP INDEX `table_name`;
    END IF;

    SELECT COUNT(DISTINCT index_name) INTO legacy_index_count
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = 'gen_table' AND non_unique = 0
       AND index_name <> 'uk_gen_table_tenant_name_ds'
       AND index_name IN (
            SELECT index_name FROM information_schema.statistics
             WHERE table_schema = DATABASE() AND table_name = 'gen_table' AND non_unique = 0
             GROUP BY index_name
            HAVING GROUP_CONCAT(column_name ORDER BY seq_in_index) = 'table_name,ds_name');
    IF legacy_index_count > 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'gen_table still has an unexpected unique index on (table_name, ds_name)';
    END IF;

    SELECT COUNT(*) INTO index_part_count
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = 'gen_table'
       AND index_name = 'uk_gen_table_tenant_name_ds' AND non_unique = 0
       AND column_name IN ('tenant_id', 'table_name', 'ds_name');
    IF index_part_count = 0 THEN
        ALTER TABLE gen_table
            ADD CONSTRAINT uk_gen_table_tenant_name_ds UNIQUE (tenant_id, table_name, ds_name);
    ELSEIF index_part_count <> 3 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Existing uk_gen_table_tenant_name_ds is incompatible';
    END IF;

    -- 4. gen_group: (active_group_name) -> (tenant_id, active_group_name)
    SELECT COUNT(DISTINCT index_name) INTO index_count
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = 'gen_group'
       AND index_name = 'uk_gen_group_active_name';
    IF index_count > 0 THEN
        ALTER TABLE gen_group DROP INDEX uk_gen_group_active_name;
    END IF;

    SELECT COUNT(DISTINCT index_name) INTO legacy_index_count
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = 'gen_group' AND non_unique = 0
       AND index_name <> 'uk_gen_group_tenant_active_name'
       AND index_name IN (
            SELECT index_name FROM information_schema.statistics
             WHERE table_schema = DATABASE() AND table_name = 'gen_group' AND non_unique = 0
             GROUP BY index_name
            HAVING GROUP_CONCAT(column_name ORDER BY seq_in_index) = 'active_group_name');
    IF legacy_index_count > 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'gen_group still has an unexpected unique index on (active_group_name)';
    END IF;

    SELECT COUNT(*) INTO index_part_count
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = 'gen_group'
       AND index_name = 'uk_gen_group_tenant_active_name' AND non_unique = 0
       AND column_name IN ('tenant_id', 'active_group_name');
    IF index_part_count = 0 THEN
        ALTER TABLE gen_group
            ADD CONSTRAINT uk_gen_group_tenant_active_name UNIQUE (tenant_id, active_group_name);
    ELSEIF index_part_count <> 2 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Existing uk_gen_group_tenant_active_name is incompatible';
    END IF;

    -- 5. gen_field_type: (column_type) -> (tenant_id, column_type)
    SELECT COUNT(DISTINCT index_name) INTO index_count
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = 'gen_field_type' AND index_name = 'column_type';
    IF index_count > 0 THEN
        ALTER TABLE gen_field_type DROP INDEX `column_type`;
    END IF;

    SELECT COUNT(DISTINCT index_name) INTO legacy_index_count
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = 'gen_field_type' AND non_unique = 0
       AND index_name <> 'uk_gen_field_type_tenant_column'
       AND index_name IN (
            SELECT index_name FROM information_schema.statistics
             WHERE table_schema = DATABASE() AND table_name = 'gen_field_type' AND non_unique = 0
             GROUP BY index_name
            HAVING GROUP_CONCAT(column_name ORDER BY seq_in_index) = 'column_type');
    IF legacy_index_count > 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'gen_field_type still has an unexpected unique index on (column_type)';
    END IF;

    SELECT COUNT(*) INTO index_part_count
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = 'gen_field_type'
       AND index_name = 'uk_gen_field_type_tenant_column' AND non_unique = 0
       AND column_name IN ('tenant_id', 'column_type');
    IF index_part_count = 0 THEN
        ALTER TABLE gen_field_type
            ADD CONSTRAINT uk_gen_field_type_tenant_column UNIQUE (tenant_id, column_type);
    ELSEIF index_part_count <> 2 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Existing uk_gen_field_type_tenant_column is incompatible';
    END IF;

    -- 6. Tenants without a field-type dictionary receive the default tenant dictionary.
    --    gen_field_type is tenant scoped from now on, so a tenant without rows would import
    --    every column as Object and generate code without the required imports.
    INSERT INTO gen_field_type
        (column_type, attr_type, package_name, create_by, update_by, create_time, update_time,
         del_flag, status, data_status, tenant_id, remark)
    SELECT source.column_type, source.attr_type, source.package_name, source.create_by,
           source.update_by, NOW(), NULL, '0', '0', '0', tenant.id, source.remark
      FROM gen_field_type source
      CROSS JOIN sys_tenant tenant
     WHERE source.tenant_id = 1
       AND source.del_flag = '0'
       AND tenant.del_flag = '0'
       AND NOT EXISTS (
            SELECT 1 FROM gen_field_type existing
             WHERE existing.tenant_id = tenant.id);
END$$
DELIMITER ;
CALL bixi_migrate_generator_tenant_isolation_20261227();
DROP PROCEDURE bixi_migrate_generator_tenant_isolation_20261227;

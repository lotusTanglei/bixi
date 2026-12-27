-- Add a nullable source event key used for idempotent MQ notice creation.
-- New notices created from a trusted message without noticeId must carry a
-- non-empty sourceEventId; retries and fan-out copies then converge on one
-- sys_notice row via the unique (tenant_id, source_event_id) key.
-- MySQL unique indexes allow multiple rows with source_event_id IS NULL, so
-- ordinary notices and existing rows are unaffected.
-- Repeatable: checks and reuses an existing compatible column/index, and stops
-- on conflicts or pre-existing duplicate (tenant_id, source_event_id) values.
SET NAMES utf8mb4;
DROP PROCEDURE IF EXISTS bixi_migrate_notice_source_event_20261227;
DELIMITER $$
CREATE PROCEDURE bixi_migrate_notice_source_event_20261227()
BEGIN
    DECLARE table_count BIGINT DEFAULT 0;
    DECLARE column_count BIGINT DEFAULT 0;
    DECLARE definition_count BIGINT DEFAULT 0;
    DECLARE index_count BIGINT DEFAULT 0;
    DECLARE index_columns VARCHAR(255) DEFAULT NULL;
    DECLARE index_unique BIGINT DEFAULT NULL;
    DECLARE duplicate_count BIGINT DEFAULT 0;

    SELECT COUNT(*) INTO table_count
      FROM information_schema.tables
     WHERE table_schema = DATABASE()
       AND table_name = 'sys_notice'
       AND table_type = 'BASE TABLE';
    IF table_count <> 1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Required sys_notice table is missing';
    END IF;

    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'sys_notice'
       AND column_name = 'source_event_id';
    SELECT COUNT(*) INTO definition_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'sys_notice'
       AND column_name = 'source_event_id'
       AND column_type = 'varchar(128)'
       AND is_nullable = 'YES'
       AND column_default IS NULL
       AND character_set_name = 'utf8mb4'
       AND collation_name = 'utf8mb4_bin';
    IF column_count > 0 AND definition_count <> 1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Conflicting sys_notice.source_event_id definition';
    END IF;

    SELECT COUNT(*) INTO index_count
      FROM information_schema.statistics
     WHERE table_schema = DATABASE()
       AND table_name = 'sys_notice'
       AND index_name = 'uk_sys_notice_source_event';
    IF index_count > 0 THEN
        SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index), MAX(non_unique)
          INTO index_columns, index_unique
          FROM information_schema.statistics
         WHERE table_schema = DATABASE()
           AND table_name = 'sys_notice'
           AND index_name = 'uk_sys_notice_source_event';
        IF index_columns IS NULL OR index_columns <> 'tenant_id,source_event_id' OR index_unique <> 0 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Conflicting uk_sys_notice_source_event definition';
        END IF;
    END IF;

    IF column_count = 0 THEN
        ALTER TABLE sys_notice
            ADD COLUMN source_event_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin
                NULL COMMENT '源事件幂等键' AFTER delivery_channel;
    END IF;

    SELECT COUNT(*) INTO duplicate_count
      FROM (
          SELECT tenant_id, source_event_id
            FROM sys_notice
           WHERE source_event_id IS NOT NULL
           GROUP BY tenant_id, source_event_id
          HAVING COUNT(*) > 1
      ) duplicate_keys;
    IF duplicate_count > 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Duplicate sys_notice (tenant_id, source_event_id) values require manual cleanup';
    END IF;

    IF index_count = 0 THEN
        CREATE UNIQUE INDEX uk_sys_notice_source_event
            ON sys_notice (tenant_id, source_event_id);
    END IF;
END$$
DELIMITER ;
CALL bixi_migrate_notice_source_event_20261227();
DROP PROCEDURE bixi_migrate_notice_source_event_20261227;

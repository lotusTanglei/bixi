-- Durable outbound notice event ledger for A3.
-- Run with notice publishers/consumers paused.  This migration is repeatable and
-- never drops or rewrites existing notification rows.  Rollback: stop writers,
-- archive the ledger and transition history, then DROP the two new tables only
-- after the application is downgraded and the archive is verified; existing
-- sys_notice and sys_user_notice data is untouched.
SET NAMES utf8mb4;
DROP PROCEDURE IF EXISTS bixi_migrate_notice_delivery_ledger_20261113;
DELIMITER $$
CREATE PROCEDURE bixi_migrate_notice_delivery_ledger_20261113()
BEGIN
    DECLARE table_count BIGINT DEFAULT 0;
    DECLARE definition_count BIGINT DEFAULT 0;
    DECLARE index_count BIGINT DEFAULT 0;
    DECLARE transition_table_count BIGINT DEFAULT 0;
    DECLARE table_engine VARCHAR(64) DEFAULT NULL;
    DECLARE table_collation VARCHAR(64) DEFAULT NULL;

    SELECT COUNT(*) INTO table_count FROM information_schema.tables
     WHERE table_schema = DATABASE() AND table_name = 'sys_notice_delivery_ledger'
       AND table_type = 'BASE TABLE';
    IF table_count = 0 THEN
        CREATE TABLE sys_notice_delivery_ledger (
            id BIGINT NOT NULL,
            tenant_id BIGINT NOT NULL,
            notice_id BIGINT NOT NULL,
            channel VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
            recipient_id BIGINT NOT NULL,
            recipient_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
            event_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
            payload_sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
            state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
            attempt_count INT NOT NULL DEFAULT 0,
            first_attempt_at DATETIME DEFAULT NULL,
            last_attempt_at DATETIME DEFAULT NULL,
            error_category VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
            last_error VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL,
            reconciled_at DATETIME DEFAULT NULL,
            reconciled_by BIGINT DEFAULT NULL,
            reconciliation_reason VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL,
            create_by BIGINT DEFAULT NULL,
            update_by BIGINT DEFAULT NULL,
            create_time DATETIME DEFAULT NULL,
            update_time DATETIME DEFAULT NULL,
            del_flag CHAR(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT '0',
            status CHAR(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT '0',
            data_status CHAR(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT '0',
            remark VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL,
            PRIMARY KEY (id),
            UNIQUE KEY uk_notice_delivery_ledger_event (event_id),
            KEY idx_notice_delivery_ledger_tenant_state (tenant_id, state, last_attempt_at),
            KEY idx_notice_delivery_ledger_notice (tenant_id, notice_id, channel, recipient_id),
            CONSTRAINT chk_notice_delivery_ledger_state CHECK (state IN ('PENDING','SENT','FAILED','UNKNOWN')),
            CONSTRAINT chk_notice_delivery_ledger_attempts CHECK (attempt_count >= 0 AND attempt_count <= 3)
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
          COMMENT='通知外部投递台账';
    ELSE
        SELECT engine, table_collation INTO table_engine, table_collation
          FROM information_schema.tables
         WHERE table_schema = DATABASE() AND table_name = 'sys_notice_delivery_ledger'
           AND table_type = 'BASE TABLE';
        IF table_engine <> 'InnoDB' OR table_collation <> 'utf8mb4_general_ci' THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Conflicting notice delivery ledger engine or collation';
        END IF;
        SELECT COUNT(*) INTO definition_count FROM information_schema.columns
         WHERE table_schema = DATABASE() AND table_name = 'sys_notice_delivery_ledger'
           AND column_name IN ('id','tenant_id','notice_id','channel','recipient_id','recipient_hash',
             'event_id','payload_sha256','state','attempt_count','first_attempt_at','last_attempt_at',
             'error_category','last_error','reconciled_at','reconciled_by','reconciliation_reason',
             'create_by','update_by','create_time','update_time','del_flag','status','data_status','remark');
        IF definition_count <> 25 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Conflicting notice delivery ledger columns';
        END IF;
        SELECT COUNT(*) INTO definition_count FROM information_schema.columns
         WHERE table_schema = DATABASE() AND table_name = 'sys_notice_delivery_ledger'
           AND column_name = 'event_id' AND column_type = 'varchar(128)'
           AND is_nullable = 'NO' AND character_set_name = 'ascii' AND collation_name = 'ascii_bin';
        IF definition_count <> 1 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Conflicting sys_notice_delivery_ledger.event_id definition';
        END IF;
        SELECT COUNT(*) INTO index_count FROM information_schema.statistics
         WHERE table_schema = DATABASE() AND table_name = 'sys_notice_delivery_ledger'
           AND index_name = 'uk_notice_delivery_ledger_event';
        IF index_count <> 1 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Missing or conflicting notice ledger event unique key';
        END IF;
        SELECT COUNT(DISTINCT index_name) INTO index_count FROM information_schema.statistics
         WHERE table_schema = DATABASE() AND table_name = 'sys_notice_delivery_ledger'
           AND index_name IN ('uk_notice_delivery_ledger_event',
             'idx_notice_delivery_ledger_tenant_state', 'idx_notice_delivery_ledger_notice');
        IF index_count <> 3 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Missing or conflicting notice ledger indexes';
        END IF;
        SELECT COUNT(*) INTO definition_count FROM information_schema.table_constraints
         WHERE table_schema = DATABASE() AND table_name = 'sys_notice_delivery_ledger'
           AND constraint_type = 'CHECK'
           AND constraint_name IN ('chk_notice_delivery_ledger_state', 'chk_notice_delivery_ledger_attempts');
        IF definition_count <> 2 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Missing or conflicting notice ledger checks';
        END IF;
    END IF;
    SELECT COUNT(*) INTO transition_table_count FROM information_schema.tables
     WHERE table_schema = DATABASE() AND table_name = 'sys_notice_delivery_ledger_transition'
       AND table_type = 'BASE TABLE';
    IF transition_table_count > 0 THEN
        SELECT engine, table_collation INTO table_engine, table_collation
          FROM information_schema.tables
         WHERE table_schema = DATABASE() AND table_name = 'sys_notice_delivery_ledger_transition'
           AND table_type = 'BASE TABLE';
        IF table_engine <> 'InnoDB' OR table_collation <> 'utf8mb4_general_ci' THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Conflicting notice ledger transition engine or collation';
        END IF;
        SELECT COUNT(*) INTO definition_count FROM information_schema.columns
         WHERE table_schema = DATABASE() AND table_name = 'sys_notice_delivery_ledger_transition'
           AND column_name IN ('id','tenant_id','event_id','from_state','to_state',
             'attempt_count','actor_id','reason','created_at');
        IF definition_count <> 9 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Conflicting notice ledger transition columns';
        END IF;
    END IF;
    CREATE TABLE IF NOT EXISTS sys_notice_delivery_ledger_transition (
        id BIGINT NOT NULL,
        tenant_id BIGINT NOT NULL,
        event_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        from_state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
        to_state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        attempt_count INT NOT NULL DEFAULT 0,
        actor_id BIGINT DEFAULT NULL,
        reason VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL,
        created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
        PRIMARY KEY (id),
        KEY idx_notice_delivery_transition_event (tenant_id, event_id, created_at)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
      COMMENT='通知投递状态不可变转换审计';
END$$
DELIMITER ;
CALL bixi_migrate_notice_delivery_ledger_20261113();
DROP PROCEDURE bixi_migrate_notice_delivery_ledger_20261113;

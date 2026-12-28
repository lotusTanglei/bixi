-- Seata AT 模式回滚日志表（undo_log）。
--
-- 适用场景：准备启用 Seata 分布式事务的已有数据库。01_schema.sql 只用于
-- 全新空库初始化，禁止在有业务数据的库上重放；已有库请执行本迁移。
--
-- 每个参与全局事务的数据库都需要执行一次。当前 cloud/single 默认共用一个
-- 业务库，因此通常只需对 bixi 库执行；如果某个服务使用了独立数据源，
-- 必须在该独立库再执行一次。
--
-- 脚本可重复执行：表已存在且结构、唯一键兼容时不做任何修改；结构冲突时
-- 明确报错，交由人工确认，不会静默跳过或覆盖已有数据。
SET NAMES utf8mb4;
DROP PROCEDURE IF EXISTS bixi_migrate_seata_undo_log_20261228;
DELIMITER $$
CREATE PROCEDURE bixi_migrate_seata_undo_log_20261228()
BEGIN
    DECLARE table_count BIGINT DEFAULT 0;
    DECLARE column_count BIGINT DEFAULT 0;
    DECLARE index_count BIGINT DEFAULT 0;
    DECLARE index_columns VARCHAR(255) DEFAULT NULL;
    DECLARE index_unique BIGINT DEFAULT NULL;

    SELECT COUNT(*) INTO table_count
      FROM information_schema.tables
     WHERE table_schema = DATABASE()
       AND table_name = 'undo_log'
       AND table_type = 'BASE TABLE';

    IF table_count = 0 THEN
        CREATE TABLE `undo_log` (
          `branch_id` bigint NOT NULL COMMENT '分支事务ID',
          `xid` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '全局事务ID',
          `context` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '回滚上下文，如序列化方式',
          `rollback_info` longblob NOT NULL COMMENT '回滚信息',
          `log_status` int NOT NULL COMMENT '0正常 1防御状态',
          `log_created` datetime(6) NOT NULL COMMENT '创建时间',
          `log_modified` datetime(6) NOT NULL COMMENT '修改时间',
          UNIQUE KEY `ux_undo_log` (`xid`, `branch_id`)
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Seata AT 模式回滚日志表';
    ELSE
        SELECT COUNT(*) INTO column_count
          FROM information_schema.columns
         WHERE table_schema = DATABASE()
           AND table_name = 'undo_log'
           AND column_name IN ('branch_id', 'xid', 'context', 'rollback_info', 'log_status', 'log_created', 'log_modified');
        IF column_count <> 7 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Existing undo_log has an incompatible column set';
        END IF;

        SELECT COUNT(*) INTO column_count
          FROM information_schema.columns
         WHERE table_schema = DATABASE()
           AND table_name = 'undo_log'
           AND column_name = 'xid'
           AND column_type = 'varchar(128)'
           AND is_nullable = 'NO';
        IF column_count <> 1 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Existing undo_log.xid must be varchar(128) NOT NULL';
        END IF;

        SELECT COUNT(*) INTO index_count
          FROM information_schema.statistics
         WHERE table_schema = DATABASE()
           AND table_name = 'undo_log'
           AND index_name = 'ux_undo_log';
        IF index_count = 0 THEN
            CREATE UNIQUE INDEX `ux_undo_log` ON `undo_log` (`xid`, `branch_id`);
        ELSE
            SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index), MAX(non_unique)
              INTO index_columns, index_unique
              FROM information_schema.statistics
             WHERE table_schema = DATABASE()
               AND table_name = 'undo_log'
               AND index_name = 'ux_undo_log';
            IF index_columns IS NULL OR index_columns <> 'xid,branch_id' OR index_unique <> 0 THEN
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Conflicting ux_undo_log definition';
            END IF;
        END IF;
    END IF;
END$$
DELIMITER ;
CALL bixi_migrate_seata_undo_log_20261228();
DROP PROCEDURE bixi_migrate_seata_undo_log_20261228;

-- 验证：应有 7 个字段，且 ux_undo_log 为唯一索引。
SELECT COUNT(*) AS undo_log_columns
  FROM information_schema.columns
 WHERE table_schema = DATABASE()
   AND table_name = 'undo_log';
SELECT COUNT(*) AS undo_log_unique_index
  FROM information_schema.statistics
 WHERE table_schema = DATABASE()
   AND table_name = 'undo_log'
   AND index_name = 'ux_undo_log'
   AND non_unique = 0;

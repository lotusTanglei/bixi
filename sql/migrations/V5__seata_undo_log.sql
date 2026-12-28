-- V5: Seata AT 模式回滚日志表（undo_log）。
--
-- 背景：Seata 能力默认关闭（见 bixi-common-seata），只有显式启用分布式事务的服务
-- 才需要这张表。这里用独立版本前滚，避免改动 V1–V4 已发布基线。
--
-- 执行方式：由 Flyway 在迁移执行者（cloud 的 bixi-upms / single 的 bixi-single）
-- 启动时按版本顺序执行，只执行一次；不要手工重放，也不要对已有 undo_log 的库
-- 强行执行——表已存在时本迁移会失败，交由人工确认结构是否兼容。
--
-- 每个参与全局事务的物理库都需要一张 undo_log。当前 cloud/single 默认共用一个
-- 业务库，因此通常只需对 bixi 库执行；使用独立数据源的服务需在其数据库单独执行。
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

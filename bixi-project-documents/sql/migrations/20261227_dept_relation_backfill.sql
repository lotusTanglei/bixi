-- UPMS-DATA-02: rebuild the department closure table (self rows + every active ancestor chain).
-- sys_dept_relation is global (no tenant_id) and is keyed by department IDs, so the whole table is
-- rebuilt from sys_dept in one pass. Logically deleted departments (del_flag <> '0') are excluded, and
-- the parent walk stays inside one tenant, exactly like SysDeptServiceImpl.rebuildClosureForCurrentTenant().
-- Cycles and self parents are bounded by the depth limit and de-duplicated by DISTINCT.
-- Repeatable: every run deletes and re-inserts the same closure, and fails loudly instead of leaving
-- a partially rebuilt table. Pause department writes (UPMS) while it runs.
SET NAMES utf8mb4;
DROP PROCEDURE IF EXISTS bixi_migrate_dept_relation_backfill_20261227;
DELIMITER $$
CREATE PROCEDURE bixi_migrate_dept_relation_backfill_20261227()
BEGIN
    DECLARE table_count BIGINT DEFAULT 0;
    DECLARE missing_self BIGINT DEFAULT 0;

    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        ROLLBACK;
        RESIGNAL;
    END;

    SELECT COUNT(*) INTO table_count
      FROM information_schema.tables
     WHERE table_schema = DATABASE()
       AND table_name IN ('sys_dept', 'sys_dept_relation')
       AND table_type = 'BASE TABLE';
    IF table_count <> 2 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Required sys_dept/sys_dept_relation tables are missing';
    END IF;

    START TRANSACTION;

    DELETE FROM sys_dept_relation;

    INSERT INTO sys_dept_relation (ancestor, descendant)
    WITH RECURSIVE dept_closure AS (
        SELECT d.id AS ancestor, d.id AS descendant, d.parent_id AS next_parent, d.tenant_id AS tenant_id, 0 AS depth
          FROM sys_dept d
         WHERE d.del_flag = '0'
        UNION ALL
        SELECT p.id, c.descendant, p.parent_id, p.tenant_id, c.depth + 1
          FROM sys_dept p
          JOIN dept_closure c
            ON p.id = c.next_parent
           AND p.tenant_id <=> c.tenant_id
         WHERE p.del_flag = '0'
           AND p.id <> c.ancestor
           AND c.depth < 32
    )
    SELECT DISTINCT ancestor, descendant FROM dept_closure;

    SELECT COUNT(*) INTO missing_self
      FROM sys_dept d
     WHERE d.del_flag = '0'
       AND NOT EXISTS (SELECT 1 FROM sys_dept_relation r
                        WHERE r.ancestor = d.id AND r.descendant = d.id);
    IF missing_self > 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Department closure rebuild left active departments without a self row';
    END IF;

    COMMIT;
END$$
DELIMITER ;
CALL bixi_migrate_dept_relation_backfill_20261227();
DROP PROCEDURE bixi_migrate_dept_relation_backfill_20261227;

-- Verification after applying: every active department must have a self row and its ancestor chain.
SELECT COUNT(*) AS active_departments FROM sys_dept WHERE del_flag = '0';
SELECT COUNT(*) AS closure_rows FROM sys_dept_relation;

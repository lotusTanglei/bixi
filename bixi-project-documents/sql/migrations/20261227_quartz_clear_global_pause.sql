-- QUARTZ-MISC-01/02: clear the legacy global-pause marker left behind by the old shutdown-jobs
-- implementation, which called scheduler.pauseAll() and therefore wrote the
-- '_ALL_GROUPS_PAUSED_' row into QRTZ_PAUSED_TRIGGER_GRPS.
-- While that marker exists Quartz keeps every trigger group paused, so newly registered triggers
-- (including the one-off trigger created by run-job) are born paused and 'run-job' silently does nothing.
-- This migration deletes ONLY the marker row. Trigger states in QRTZ_TRIGGERS are not touched, so jobs
-- an operator paused on purpose stay paused; the application now pauses/resumes per job and per tenant.
-- Repeatable: a database without the marker is left untouched.
-- Recovery of triggers paused by the legacy global pause is a deliberate operator action: use the
-- per-job "启动" action (POST /sys-job/start-job/{id}) or, if no job should stay paused, resume in a
-- maintenance window after stopping all scheduler nodes.
SET NAMES utf8mb4;
DROP PROCEDURE IF EXISTS bixi_migrate_quartz_clear_global_pause_20261227;
DELIMITER $$
CREATE PROCEDURE bixi_migrate_quartz_clear_global_pause_20261227()
BEGIN
    DECLARE table_count BIGINT DEFAULT 0;

    SELECT COUNT(*) INTO table_count
      FROM information_schema.tables
     WHERE table_schema = DATABASE()
       AND table_name = 'QRTZ_PAUSED_TRIGGER_GRPS'
       AND table_type = 'BASE TABLE';
    IF table_count <> 1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Required QRTZ_PAUSED_TRIGGER_GRPS table is missing';
    END IF;

    DELETE FROM QRTZ_PAUSED_TRIGGER_GRPS WHERE TRIGGER_GROUP = '_ALL_GROUPS_PAUSED_';
END$$
DELIMITER ;
CALL bixi_migrate_quartz_clear_global_pause_20261227();
DROP PROCEDURE bixi_migrate_quartz_clear_global_pause_20261227;

-- Verification after applying: the marker must be gone, per-group pauses are preserved.
SELECT COUNT(*) AS remaining_global_pause_markers
  FROM QRTZ_PAUSED_TRIGGER_GRPS
 WHERE TRIGGER_GROUP = '_ALL_GROUPS_PAUSED_';
SELECT TRIGGER_GROUP AS remaining_paused_groups FROM QRTZ_PAUSED_TRIGGER_GRPS;

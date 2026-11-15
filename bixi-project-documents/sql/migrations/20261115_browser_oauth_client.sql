-- Ensure existing databases contain the managed browser OAuth client.
-- Run during a maintenance window before starting cloud or single authentication.
-- The runtime-secrets bootstrap owns the actual secret; this migration never
-- overwrites a present row or stores a deployment secret.
SET NAMES utf8mb4;
DROP PROCEDURE IF EXISTS bixi_migrate_browser_oauth_client_20261115;
DELIMITER $$
CREATE PROCEDURE bixi_migrate_browser_oauth_client_20261115()
BEGIN
    DECLARE object_count BIGINT DEFAULT 0;
    DECLARE active_count BIGINT DEFAULT 0;
    DECLARE any_count BIGINT DEFAULT 0;
    DECLARE conflict_count BIGINT DEFAULT 0;

    SELECT COUNT(*) INTO object_count
      FROM information_schema.tables
     WHERE table_schema = DATABASE()
       AND table_name = 'sys_oauth_client_details'
       AND table_type = 'BASE TABLE';
    IF object_count <> 1 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Required sys_oauth_client_details table is missing';
    END IF;

    SELECT COUNT(*) INTO any_count
      FROM sys_oauth_client_details
     WHERE client_id = 'bixi-browser';
    SELECT COUNT(*) INTO active_count
      FROM sys_oauth_client_details
     WHERE client_id = 'bixi-browser'
       AND del_flag = '0';
    IF any_count > 1 OR active_count > 1 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Managed browser OAuth client is duplicated';
    END IF;
    IF any_count = 1 AND active_count = 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Managed browser OAuth client exists only as deleted data';
    END IF;

    IF active_count = 1 THEN
        SELECT COUNT(*) INTO conflict_count
          FROM sys_oauth_client_details
         WHERE client_id = 'bixi-browser'
           AND (NOT (authorized_grant_types <=> 'password,mobile,refresh_token')
             OR NOT (scope <=> 'server')
             OR NOT (autoapprove <=> 'false')
             OR NOT (del_flag <=> '0')
             OR NOT (status <=> '0')
             OR NOT (data_status <=> '0'));
        IF conflict_count <> 0 THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT = 'Managed browser OAuth client has an incompatible identity';
        END IF;
    ELSE
        SELECT COUNT(*) INTO conflict_count
          FROM sys_oauth_client_details
         WHERE id = 8;
        IF conflict_count <> 0 THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT = 'Managed browser OAuth client ID 8 is already occupied';
        END IF;

        INSERT INTO sys_oauth_client_details
            (id, client_id, resource_ids, client_secret, scope,
             authorized_grant_types, web_server_redirect_uri, authorities,
             access_token_validity, refresh_token_validity, additional_information,
             autoapprove, create_by, update_by, create_time, update_time,
             del_flag, status, data_status, tenant_id, remark)
        VALUES
            (8, 'bixi-browser', NULL, 'RUNTIME_SECRET_REQUIRED', 'server',
             'password,mobile,refresh_token', NULL, NULL,
             43200, 2592001, '{"enc_flag":"0","captcha_flag":"1","online_quantity":"1"}',
             'false', NULL, NULL, CURRENT_TIMESTAMP, NULL,
             '0', '0', '0', 1, NULL);
    END IF;
END$$
DELIMITER ;
CALL bixi_migrate_browser_oauth_client_20261115();
DROP PROCEDURE bixi_migrate_browser_oauth_client_20261115;

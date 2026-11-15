import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const migration = await readFile(new URL('../bixi-project-documents/sql/migrations/20261115_browser_oauth_client.sql', import.meta.url), 'utf8');

test('browser OAuth migration is guarded, repeatable, and secret-neutral', () => {
	assert.match(migration, /information_schema\.tables/);
	assert.match(migration, /sys_oauth_client_details/);
	assert.match(migration, /SIGNAL SQLSTATE '45000'/);
	assert.match(migration, /bixi-browser/);
	assert.match(migration, /RUNTIME_SECRET_REQUIRED/);
	assert.match(migration, /authorized_grant_types <=> 'password,mobile,refresh_token'/);
	assert.match(migration, /id = 8/);
	assert.match(migration, /INSERT INTO sys_oauth_client_details/);
	assert.match(migration, /DROP PROCEDURE IF EXISTS bixi_migrate_browser_oauth_client_20261115/);
	assert.doesNotMatch(migration, /UPDATE\s+sys_oauth_client_details/iu,
		'migration must not overwrite an existing client or its deployment secret');
	assert.doesNotMatch(migration, /DELETE\s+FROM\s+sys_oauth_client_details/iu,
		'migration must not delete existing client data');
});

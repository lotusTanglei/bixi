import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const migration = await readFile(new URL('../bixi-project-documents/sql/migrations/20261115_legacy_public_param_permission.sql', import.meta.url), 'utf8');

test('legacy public parameter permission migration guards identity and administrator grant', () => {
	assert.match(migration, /information_schema\.tables/);
	assert.match(migration, /id = 2210/);
	assert.match(migration, /id = 2214/);
	assert.match(migration, /sys_syspublicparam_view/);
	assert.match(migration, /sys_role_menu/);
	assert.match(migration, /SIGNAL SQLSTATE '45000'/);
	assert.match(migration, /INSERT INTO sys_menu/);
	assert.match(migration, /INSERT IGNORE INTO sys_role_menu/);
	assert.doesNotMatch(migration, /UPDATE\s+sys_menu/iu,
		'migration must preserve compatible existing menu metadata');
	assert.doesNotMatch(migration, /DELETE\s+FROM\s+sys_menu/iu,
		'migration must not delete customized menu data');
});

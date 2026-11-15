import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const migration = await readFile(new URL('../bixi-project-documents/sql/migrations/20261115_active_natural_key_constraints.sql', import.meta.url), 'utf8');

test('active natural-key migration rejects duplicate live rows and preserves soft deletes', () => {
	assert.match(migration, /Duplicate active dictionary types/);
	assert.match(migration, /Duplicate active public parameter keys/);
	assert.match(migration, /active_type/);
	assert.match(migration, /active_key/);
	assert.match(migration, /uk_dict_tenant_active_type/);
	assert.match(migration, /uk_public_param_tenant_active_key/);
	assert.match(migration, /DROP INDEX uk_dict_tenant_type/);
	assert.match(migration, /SIGNAL SQLSTATE '45000'/);
	assert.doesNotMatch(migration, /DELETE\s+FROM\s+sys_(dict|public_param)/iu,
		'migration must not delete duplicate or historical business rows');
});

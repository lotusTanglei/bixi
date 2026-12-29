import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const schema = readFileSync(new URL('../sql/migrations/V1__schema.sql', import.meta.url), 'utf8');

test('canonical workflow occurrence identity is source-owner scoped', () => {
	const table = schema.match(/CREATE TABLE `wf_process_instance` \([\s\S]*?\n\) ENGINE/iu)?.[0] ?? '';
	assert.match(table, /`business_owner` VARCHAR\(64\) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL/iu);
	assert.match(
		table,
		/UNIQUE KEY `uk_wf_process_business_round` \(`business_owner`,`business_table`,`business_id`,`business_round`\)/u
	);
	assert.doesNotMatch(table, /uk_wf_process_business_round[^\n]*tenant_id/u);
});

#!/usr/bin/env node
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const rootSchema = readFileSync(new URL('../sql/migrations/V1__schema.sql', import.meta.url), 'utf8');
const indexes = readFileSync(new URL('../sql/migrations/V4__indexes.sql', import.meta.url), 'utf8');

const assertColumns = source => {
	assert.match(source, /`retry_count`\s+int\s+NOT NULL\s+DEFAULT\s+0/i);
	assert.match(source, /`retry_interval_seconds`\s+int\s+NOT NULL\s+DEFAULT\s+5/i);
	assert.match(source, /`execution_id`\s+varchar\(128\)/i);
	assert.match(source, /`attempt`\s+int\s+NOT NULL\s+DEFAULT\s+1/i);
	assert.match(source, /`max_attempts`\s+int\s+NOT NULL\s+DEFAULT\s+1/i);
	assert.match(source, /`trigger_type`\s+varchar\(16\)\s+NOT NULL\s+DEFAULT\s+'LEGACY'/i);
	assert.match(source, /`recovered`\s+tinyint\(1\)\s+NOT NULL\s+DEFAULT\s+0/i);
};

test('clean database schemas persist retry and recovery history', () => {
	assertColumns(rootSchema);
	assert.match(indexes, /idx_job_record_job_created[^\n]+sys_job_record/i);
	assert.match(indexes, /idx_job_record_execution[^\n]+sys_job_record/i);
});

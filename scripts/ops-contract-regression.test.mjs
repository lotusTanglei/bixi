import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const read = (path) => readFileSync(join(root, path), 'utf8');
const dataSql = read('bixi-project-documents/sql/02_data.sql');
const ciYaml = read('.gitlab-ci.yml');
const dockerfile = read('deploy/docker/frontend.Dockerfile');

const menuSql = [...dataSql.matchAll(/INSERT\s+(?:IGNORE\s+)?INTO\s+sys_menu\b[\s\S]*?;/g)]
	.map((match) => match[0]).join('\n');
const roleMenuSql = [...dataSql.matchAll(/INSERT\s+(?:IGNORE\s+)?INTO\s+sys_role_menu\b[\s\S]*?;/g)]
	.map((match) => match[0]).join('\n');

const addedMenus = [
	[2220, 'sensitive_word_view', 2000], [2221, 'sensitive_word_add', 2000],
	[2222, 'sensitive_word_edit', 2000], [2223, 'sensitive_word_del', 2000],
	[2230, 'tenant_view', 2000], [2231, 'tenant_add', 2000],
	[2232, 'tenant_edit', 2000], [2233, 'tenant_del', 2000],
	[9008, 'codegen_datasource_view', 9005], [9009, 'codegen_datasource_add', 9005],
	[9010, 'codegen_datasource_edit', 9005], [9011, 'codegen_datasource_del', 9005],
	[9066, 'codegen_field_type_view', 9065], [9067, 'codegen_field_type_add', 9065],
	[9068, 'codegen_field_type_edit', 9065], [9069, 'codegen_field_type_del', 9065],
	[9070, 'codegen_field_type_export', 9065], [9071, 'codegen_template_group_view', 9059],
	[9072, 'codegen_template_group_add', 9059], [9073, 'codegen_template_group_edit', 9059],
	[9074, 'codegen_template_group_del', 9059], [9075, 'codegen_template_group_export', 9059],
];

function staticPermissions() {
	const permissions = new Set();
	const visit = (dir) => {
		for (const entry of readdirSync(dir, { withFileTypes: true })) {
			const path = join(dir, entry.name);
			if (entry.isDirectory()) visit(path);
			else if (entry.name.endsWith('.java') && path.includes('/src/main/java/')) {
				const source = readFileSync(path, 'utf8');
				for (const match of source.matchAll(/@HasPermission\("([^"]+)"\)/g)) {
					if (!match[1].includes('${')) permissions.add(match[1]);
				}
			}
		}
	};
	for (const moduleDir of ['bixi-common', 'bixi-module', 'bixi-auth', 'bixi-gateway', 'bixi-single']) {
		visit(join(root, moduleDir));
	}
	return permissions;
}

function jobBlock(name) {
	const marker = `\n${name}:\n`;
	const start = ciYaml.indexOf(marker);
	assert.notEqual(start, -1, `missing GitLab job ${name}`);
	const rest = ciYaml.slice(start + marker.length);
	const next = rest.search(/^\S[^\n]*:\s*$/m);
	return next < 0 ? rest : rest.slice(0, next);
}

test('seed contains every statically annotated @HasPermission and grants the added rows to role 1', () => {
	const missing = [...staticPermissions()].filter((permission) => !menuSql.includes(`'${permission}'`));
	assert.deepEqual(missing, [], `permissions missing from sys_menu seed: ${missing.join(', ')}`);
	const ids = new Set(addedMenus.map(([id]) => id));
	assert.equal(ids.size, addedMenus.length, 'added menu IDs must be unique');
	const allMenuIds = new Set([...menuSql.matchAll(/(?:^\s*\(|VALUES\s*\()(\d+),\s*'/gm)].map((match) => Number(match[1])));
	for (const [id, permission, parent] of addedMenus) {
		assert.match(menuSql, new RegExp(`\\(${id}, '[^']+', '${permission}', ${parent}, '0', \\d+, '1', '0', '0', CURRENT_TIMESTAMP, '0', '0', '0', 1\\)`), `missing permission row ${permission}`);
		assert.match(menuSql, new RegExp(`\\(${id}, '[^']+', '${permission}', ${parent},`), `menu ${id} has the wrong parent or permission`);
		assert.ok(allMenuIds.has(parent), `parent menu ${parent} is missing for ${permission}`);
		assert.match(roleMenuSql, new RegExp(`\\(1, ${id}, CURRENT_TIMESTAMP\\)`), `administrator is missing menu ${id}`);
	}
});

test('dual-mode CI installs redis-cli and backend CI installs Node for runtime-config-check', () => {
	const acceptance = jobBlock('accept_dual_mode');
	assert.match(acceptance, /apk add[^\n]*\bredis(?:-cli)?\b/, 'accept_dual_mode must install redis-cli');
	assert.match(acceptance, /make verify-cloud/, 'accept_dual_mode must keep verify-cloud');
	assert.match(acceptance, /make verify-single/, 'accept_dual_mode must keep verify-single');
	for (const name of ['test_backend_cloud', 'test_backend_single']) {
		const block = jobBlock(name);
		assert.match(block, /deb\.nodesource\.com\/setup_22\.x/, `${name} must install a Node.js that supports node --test`);
		assert.match(block, /install -y[^\n]*\bnodejs\b/, `${name} must install nodejs`);
		assert.match(block, /make backend-(cloud|single)-ci/, `${name} must keep the backend CI gate`);
	}
});

test('generator CI job runs the documented generator gate and the frontend Docker build keeps its micro-mode ARG in scope', () => {
	const generator = jobBlock('generator_ci');
	assert.match(generator, /make generator-ci/, 'GitLab must run make generator-ci');
	const buildStage = dockerfile.split(/^FROM /m)[1];
	assert.ok(buildStage, 'frontend Dockerfile must have a build stage');
	const argIndex = buildStage.search(/^\s*ARG\s+PUBLIC_MICRO_MODE\b/m);
	const runIndex = buildStage.indexOf('RUN sh ./docker-build.sh');
	assert.ok(argIndex >= 0 && runIndex > argIndex, 'PUBLIC_MICRO_MODE must be declared inside the build stage before docker-build.sh');
});

test('UPMS-DATA-02 department closure is seeded for new databases and rebuildable for existing ones', () => {
	assert.match(
		dataSql,
		/INSERT INTO sys_dept_relation \(ancestor, descendant\)\s+WITH RECURSIVE dept_closure AS \(/,
		'02_data.sql must seed the department closure'
	);
	assert.match(dataSql, /FROM sys_dept d\s+WHERE d\.del_flag = '0'/, 'closure seed must only cover active departments');
	const migration = read('bixi-project-documents/sql/migrations/20261227_dept_relation_backfill.sql');
	assert.match(migration, /CREATE PROCEDURE bixi_migrate_dept_relation_backfill_20261227/);
	assert.match(migration, /START TRANSACTION;/);
	assert.match(migration, /COMMIT;/);
	assert.match(migration, /DELETE FROM sys_dept_relation;/);
	assert.match(migration, /SIGNAL SQLSTATE '45000'/, 'the backfill must fail loudly instead of leaving a partial closure');
});

test('NOTICE-03 sys_notice carries a tenant-scoped source event key in schema and migration', () => {
	const schema = read('bixi-project-documents/sql/01_schema.sql');
	const notice = schema.slice(schema.indexOf('CREATE TABLE `sys_notice`'), schema.indexOf('CREATE TABLE `sys_user_notice`'));
	assert.match(notice, /`source_event_id` varchar\(128\) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL/);
	assert.match(notice, /UNIQUE KEY `uk_sys_notice_source_event` \(`tenant_id`, `source_event_id`\)/);
	const migration = read('bixi-project-documents/sql/migrations/20261227_notice_source_event.sql');
	assert.match(migration, /CREATE PROCEDURE bixi_migrate_notice_source_event_20261227/);
	assert.match(migration, /information_schema\.columns/);
	assert.match(migration, /CREATE UNIQUE INDEX uk_sys_notice_source_event/);
	assert.match(migration, /SIGNAL SQLSTATE '45000'/);
});

test('FRONTEND-02 the retired form-design entry is neither seeded nor left behind for existing databases', () => {
	assert.doesNotMatch(menuSql, /\(9006,/);
	assert.doesNotMatch(menuSql, /'\/gen\/design\/index'/);
	assert.doesNotMatch(roleMenuSql, /\(1,\s*9006,/);
	const migration = read('bixi-project-documents/sql/migrations/20261227_remove_gen_design_menu.sql');
	assert.match(migration, /CREATE PROCEDURE bixi_migrate_remove_gen_design_menu_20261227/);
	assert.match(migration, /SIGNAL SQLSTATE '45000'/);
});

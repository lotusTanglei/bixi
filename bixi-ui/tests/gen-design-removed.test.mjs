import assert from 'node:assert/strict';
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';

const uiRoot = fileURLToPath(new URL('..', import.meta.url));
const repoRoot = join(uiRoot, '..');
const srcRoot = join(uiRoot, 'src');

function sourceFilesUnder(dir) {
	const out = [];
	for (const entry of readdirSync(dir, { withFileTypes: true })) {
		const full = join(dir, entry.name);
		if (entry.isDirectory()) out.push(...sourceFilesUnder(full));
		else if (entry.name.endsWith('.ts') || entry.name.endsWith('.vue')) out.push(full);
	}
	return out;
}

test('FRONTEND-02 frontend no longer calls the non-existent gen form/vform endpoints', () => {
	const forbidden = [
		'/gen/form',
		'/gen/generator/vform',
		'useGeneratorVFormApi',
		'useGeneratorVFormSfcApi',
		'useFormConfSaveApi',
		'fetchFormList',
		'fetchFormById',
		'delFormObj',
	];
	const offenders = [];
	for (const file of sourceFilesUnder(srcRoot)) {
		const text = readFileSync(file, 'utf8');
		for (const token of forbidden) {
			if (text.includes(token)) offenders.push(`${file}: ${token}`);
		}
	}
	assert.deepEqual(offenders, []);
});

test('FRONTEND-02 design page is an offline notice with no designer/api imports; legacy drawer removed', () => {
	const page = readFileSync(join(srcRoot, 'views/gen/design/index.vue'), 'utf8');
	assert.match(page, /表单设计功能已下线/);
	assert.doesNotMatch(page, /<v-form-designer/);
	assert.doesNotMatch(page, /\/@\/api\/gen\/table/);
	assert.equal(existsSync(join(srcRoot, 'views/gen/design/form.vue')), false);
	const readme = readFileSync(join(srcRoot, 'views/gen/design/README.md'), 'utf8');
	assert.match(readme, /FRONTEND-02/);
	assert.match(readme, /remove_gen_design_menu\.sql/);
	assert.match(readme, /恢复条件/);
});

test('FRONTEND-02 SQL patch retires menu 9006 and its role grants idempotently', () => {
	const sql = readFileSync(join(repoRoot, '.audit/sql-patches/remove_gen_design_menu.sql'), 'utf8');
	assert.match(sql, /START TRANSACTION;/);
	assert.match(sql, /COMMIT;/);
	assert.match(sql, /DELETE\s+FROM\s+sys_role_menu\s+WHERE\s+menu_id\s*=\s*9006;/);
	assert.match(sql, /DELETE\s+FROM\s+sys_menu\s+WHERE\s+id\s*=\s*9006\s+AND\s+path\s*=\s*'\/gen\/design\/index';/);
	assert.match(sql, /remaining_menu/);
	assert.match(sql, /remaining_grants/);
	const md = readFileSync(join(repoRoot, '.audit/sql-patches/remove_gen_design_menu.md'), 'utf8');
	assert.match(md, /02_data\.sql/);
	assert.match(md, /9006/);
	assert.match(md, /刷新缓存|\/admin\/menu\/cache/);
	assert.match(md, /回滚/);
});

test('FRONTEND-02 generator preview/code APIs remain available', () => {
	const api = readFileSync(join(srcRoot, 'api/gen/table.ts'), 'utf8');
	assert.match(api, /\/gen\/generator\/preview/);
	assert.match(api, /\/gen\/generator\/code/);
	assert.match(api, /useGeneratorPreviewApi/);
});

test('FRONTEND-02 new database seed no longer ships the retired menu entry', () => {
	const dataSql = readFileSync(join(repoRoot, 'bixi-project-documents/sql/02_data.sql'), 'utf8');
	const statements = (table) =>
		[...dataSql.matchAll(new RegExp(`INSERT\\s+(?:IGNORE\\s+)?INTO\\s+${table}\\b[\\s\\S]*?;`, 'g'))]
			.map((match) => match[0])
			.join('\n');
	const menuInserts = statements('sys_menu');
	const roleMenuInserts = statements('sys_role_menu');
	assert.doesNotMatch(menuInserts, /\(9006,/);
	assert.doesNotMatch(menuInserts, /'\/gen\/design\/index'/);
	assert.doesNotMatch(roleMenuInserts, /\(1,\s*9006,/);
});

test('FRONTEND-02 existing databases get a guarded, repeatable retirement migration', () => {
	const migration = readFileSync(
		join(repoRoot, 'bixi-project-documents/sql/migrations/20261227_remove_gen_design_menu.sql'),
		'utf8'
	);
	assert.match(migration, /CREATE PROCEDURE bixi_migrate_remove_gen_design_menu_20261227/);
	assert.match(migration, /SIGNAL SQLSTATE '45000'/);
	assert.match(migration, /DELETE\s+FROM\s+sys_role_menu\s+WHERE\s+menu_id\s*=\s*9006;/);
	assert.match(migration, /DELETE\s+FROM\s+sys_menu\s+WHERE\s+id\s*=\s*9006\s+AND\s+path\s*=\s*'\/gen\/design\/index';/);
	assert.match(migration, /remaining_menu/);
	assert.match(migration, /remaining_grants/);
});

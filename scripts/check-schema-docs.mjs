#!/usr/bin/env node
/**
 * 结构与文档一致性检查：从 `sql/migrations/V1–V5` 实测表数、索引/约束数、权限数，
 * 再与文档里写死的数字断言比对。
 *
 * 覆盖的断言（任一断言缺失或数值不一致都失败）：
 * - `sql/README.md`、`sql/DATABASE.md` 的「总表数 100（68 个项目表 + 32 个 Flowable 引擎表）」。
 * - `sql/DATABASE.md`「基线统计」表格中的表数、索引/约束数、权限数。
 *
 * 数字只允许出现在上述断言位；改迁移后必须同步文档，否则本检查失败。
 *
 * 用法：node scripts/check-schema-docs.mjs [--print-metrics]
 */
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseInserts, rowsOf } from './lib/sql-insert-parser.mjs';

const ROOT = fileURLToPath(new URL('..', import.meta.url));
const MIGRATIONS = join(ROOT, 'sql/migrations');

const read = (name) => readFileSync(join(MIGRATIONS, name), 'utf8');
const v1 = read('V1__schema.sql');
const v2 = read('V2__seed.sql');
const v3 = read('V3__constraints.sql');
const v4 = read('V4__indexes.sql');
const v5 = read('V5__seata_undo_log.sql');

const count = (text, pattern) => (text.match(pattern) ?? []).length;

/** V1 与 V5 里每张表的建表语句，按是否是 Flowable 引擎表分组。 */
const tables = [v1, v5].flatMap((sql) =>
	[...sql.matchAll(/^\s*CREATE TABLE\s+`?([A-Za-z0-9_]+)`?/gim)].map((match) => match[1]),
);
const flowableTables = tables.filter((table) => /^(ACT_|FLW_)/i.test(table)).length;
const projectTables = tables.length - flowableTables;
const menuPermissions = new Set(
	rowsOf(parseInserts(v2), 'sys_menu')
		.filter((menu) => (menu.del_flag ?? '0') === '0' && menu.permission)
		.map((menu) => menu.permission),
);

const metrics = {
	总表数: tables.length,
	项目表: projectTables,
	'Flowable 引擎表': flowableTables,
	'V1–V5 表内索引':
		count(v1, /^\s*(?:UNIQUE )?KEY `[A-Za-z0-9_]+`/gim) + count(v5, /^\s*(?:UNIQUE )?KEY `[A-Za-z0-9_]+`/gim),
	'V3 唯一约束': count(v3, /\bADD CONSTRAINT\b/gi),
	'V4 性能索引': count(v4, /^\s*CREATE INDEX /gim),
	'有效菜单权限': menuPermissions.size,
};

const docs = {
	'sql/DATABASE.md': readFileSync(join(ROOT, 'sql/DATABASE.md'), 'utf8'),
	'sql/README.md': readFileSync(join(ROOT, 'sql/README.md'), 'utf8'),
};

/** 文档中的断言位：说明文档位置、提取方式、对应指标。 */
const assertions = [
	{ file: 'sql/README.md', regex: /\*\*总表数\*\*[:：]\s*(\d+)\s*个/, metric: '总表数' },
	{ file: 'sql/README.md', regex: /(\d+)\s*个项目表/, metric: '项目表' },
	{ file: 'sql/README.md', regex: /(\d+)\s*个 Flowable/, metric: 'Flowable 引擎表' },
	{ file: 'sql/DATABASE.md', regex: /\*\*总表数\*\*[:：]\s*(\d+)\s*个/, metric: '总表数' },
	{ file: 'sql/DATABASE.md', regex: /(\d+)\s*个项目表/, metric: '项目表' },
	{ file: 'sql/DATABASE.md', regex: /(\d+)\s*个 Flowable/, metric: 'Flowable 引擎表' },
];

for (const metric of Object.keys(metrics)) {
	assertions.push({ file: 'sql/DATABASE.md', regex: new RegExp(`\\|\\s*${metric}\\s*\\|\\s*(\\d+)\\s*\\|`), metric });
}

const failures = [];
const rows = [];
for (const assertion of assertions) {
	const text = docs[assertion.file];
	const match = text.match(assertion.regex);
	if (!match) {
		failures.push(`${assertion.file} 缺少断言「${assertion.metric}」`);
		continue;
	}
	const documented = Number(match[1]);
	const measured = metrics[assertion.metric];
	const ok = documented === measured;
	rows.push({ file: assertion.file, metric: assertion.metric, documented, measured, ok });
	if (!ok) failures.push(`${assertion.file} 的「${assertion.metric}」写成 ${documented}，实测 ${measured}`);
}

console.log('结构与文档一致性检查');
console.log('  实测：');
for (const [metric, value] of Object.entries(metrics)) console.log(`    ${metric.padEnd(16)} ${value}`);
if (process.argv.includes('--print-metrics')) {
	console.log(JSON.stringify(metrics, null, 2));
}
console.log('  文档断言：');
for (const row of rows) {
	console.log(`    ${row.ok ? 'OK  ' : '差异'} ${row.file.padEnd(17)} ${row.metric.padEnd(16)} 文档 ${row.documented} / 实测 ${row.measured}`);
}

if (failures.length > 0) {
	console.error(`\n结论：失败（${failures.length} 项）`);
	for (const failure of failures) console.error(`  - ${failure}`);
	console.error('\n处理方式：以迁移文件为准修正文档数字；不要为了迁就文档改迁移。');
	process.exit(1);
}

console.log('\n结论：通过 —— 文档数字与 V1–V5 实测一致。');

#!/usr/bin/env node
/**
 * 权限一致性检查：后端 `@HasPermission` 与前端 `v-auth` 引用的权限串，
 * 必须都能在 `sql/migrations/V2__seed.sql` 的菜单/按钮行里找到，否则用户无法被授权，
 * 请求会稳定 403。
 *
 * 规则：
 * 1. `缺失`：代码引用了权限串，种子没有对应 `sys_menu.permission` —— 检查失败（退出码 1）。
 * 2. `多余`：种子有权限行，但后端与前端都没有引用 —— 只提示，不失败；这类行可能服务于
 *    `v-auth` 之外的按钮或在后续版本接入，是否删除需人工判断。
 * 3. 注解里写常量（`@HasPermission(Permissions.USER_ADD)`）时必须能在 Java 源码里解析到
 *    字符串字面量，解析不到按 `缺失` 处理，避免静默漏检。
 *
 * 用法：node scripts/check-permission-consistency.mjs [--verbose]
 */
import { readFileSync, readdirSync } from 'node:fs';
import { join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseInserts, rowsOf } from './lib/sql-insert-parser.mjs';

const ROOT = fileURLToPath(new URL('..', import.meta.url));
const SEED = join(ROOT, 'sql/migrations/V2__seed.sql');
const DEV_SEED_DIR = join(ROOT, 'sql/dev');
const SKIP_DIRS = new Set(['.git', '.codegraph', 'node_modules', 'target', 'dist', 'build', '.idea', '.vscode']);
const verbose = process.argv.includes('--verbose');

/** 只扫描实现的 Java 主源码：测试与生成物不参与种子权限比对。 */
function javaMainSources() {
	return walk(ROOT, (path) => path.endsWith('.java') && path.includes('/src/main/java/'));
}

function frontendSources() {
	return walk(join(ROOT, 'bixi-ui/src'), (path) => path.endsWith('.vue') || path.endsWith('.ts'));
}

function walk(directory, accept) {
	const found = [];
	for (const entry of readdirSync(directory, { withFileTypes: true })) {
		if (entry.isDirectory()) {
			if (SKIP_DIRS.has(entry.name)) continue;
			found.push(...walk(join(directory, entry.name), accept));
		} else if (entry.isFile()) {
			const path = join(directory, entry.name);
			if (accept(path.replaceAll('\\', '/'))) found.push(path);
		}
	}
	return found;
}

/** `static final String NAME = "value";` → { NAME: value, ClassName.NAME: value } */
function collectStringConstants(files) {
	const constants = new Map();
	const pattern = /static\s+final\s+String\s+([A-Z0-9_]+)\s*=\s*"([^"]+)"/g;
	for (const file of files) {
		const text = readFileSync(file, 'utf8');
		const className = file.split('/').pop().replace(/\.java$/, '');
		for (const match of text.matchAll(pattern)) {
			const [, name, value] = match;
			constants.set(name, value);
			constants.set(`${className}.${name}`, value);
		}
	}
	return constants;
}

/** 解析 @HasPermission 的实参：支持字符串、数组、`value =`、常量引用。 */
function annotationArguments(argumentText, constants) {
	const withoutKey = argumentText.replace(/^\s*value\s*=\s*/, '');
	const literals = [...withoutKey.matchAll(/"([^"]+)"/g)].map((match) => match[1]);
	if (literals.length > 0) return { permissions: literals, unresolved: [] };

	const references = withoutKey
		.replace(/[{}]/g, ' ')
		.split(',')
		.map((part) => part.trim())
		.filter(Boolean);
	const permissions = [];
	const unresolved = [];
	for (const reference of references) {
		const value = constants.get(reference) ?? constants.get(reference.split('.').pop());
		if (value) permissions.push(value);
		else unresolved.push(reference);
	}
	return { permissions, unresolved };
}

function backendUsages(javaFiles, constants) {
	const usages = [];
	const pattern = /@HasPermission\s*\(([^)]*)\)/g;
	for (const file of javaFiles) {
		const text = readFileSync(file, 'utf8');
		for (const match of text.matchAll(pattern)) {
			const line = text.slice(0, match.index).split('\n').length;
			const { permissions, unresolved } = annotationArguments(match[1], constants);
			for (const permission of permissions) {
				usages.push({ permission, file: relative(ROOT, file), line, source: 'backend' });
			}
			for (const reference of unresolved) {
				usages.push({
					permission: `无法解析的常量 ${reference}`,
					file: relative(ROOT, file),
					line,
					source: 'backend',
					unresolved: true,
				});
			}
		}
	}
	return usages;
}

/** `v-auth="'sys_user_add'"` 与 `v-auth="sys_user_add"` 两种写法都接受；注释里的示例不算引用。 */
function frontendUsages(files) {
	const usages = [];
	const pattern = /v-auth\s*=\s*"([^"]+)"/g;
	for (const file of files) {
		const text = stripComments(readFileSync(file, 'utf8'));
		for (const match of text.matchAll(pattern)) {
			const line = text.slice(0, match.index).split('\n').length;
			const permission = match[1].replace(/^['"]|['"]$/g, '').trim();
			if (!permission || permission.includes('${')) continue;
			usages.push({ permission, file: relative(ROOT, file), line, source: 'frontend' });
		}
	}
	return usages;
}

/** 去掉块注释与整行 `//` 注释，避免把文档示例（`v-auth="xxx"`）当成真实权限串。 */
function stripComments(text) {
	return text
		.replace(/\/\*[\s\S]*?\*\//g, '')
		.replace(/^\s*\/\/.*$/gm, '');
}

const seedPermissions = new Map();
for (const menu of rowsOf(parseInserts(readFileSync(SEED, 'utf8')), 'sys_menu')) {
	if ((menu.del_flag ?? '0') !== '0') continue;
	const permission = menu.permission;
	if (!permission || permission === 'NULL') continue;
	if (!seedPermissions.has(permission)) {
		seedPermissions.set(permission, { id: menu.id, name: menu.name, path: menu.path });
	}
}

// 开发/验收专用种子（sql/dev/*.sql）不进 Flyway 基线，但里面的权限仍是可授予的：
// acceptance 影子域默认关闭，跑验收时由 scripts/bixi.sh acceptance-seed 加载。
const devPermissions = new Map();
for (const name of readdirSync(DEV_SEED_DIR).filter((entry) => entry.endsWith('.sql')).sort()) {
	const text = readFileSync(join(DEV_SEED_DIR, name), 'utf8');
	for (const menu of rowsOf(parseInserts(text), 'sys_menu')) {
		if ((menu.del_flag ?? '0') !== '0') continue;
		const permission = menu.permission;
		if (!permission || permission === 'NULL') continue;
		if (!devPermissions.has(permission)) {
			devPermissions.set(permission, { file: `sql/dev/${name}`, id: menu.id, name: menu.name });
		}
	}
}

// 反向约束：dev 专用的权限与路由不得出现在 V1–V4 基线里，否则又被带进生产种子。
const prodSeedText = readFileSync(SEED, 'utf8');
const leakedDevPermissions = [...devPermissions.keys()].filter((permission) =>
	[...seedPermissions.keys()].includes(permission)
		|| new RegExp(`'${permission.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}'`).test(prodSeedText));
const leakedDevRoutes = [...prodSeedText.matchAll(/'(\/acceptance\/[^']*)'/g)].map((match) => match[1]);

const usages = [...backendUsages(javaMainSources(), collectStringConstants(javaMainSources())), ...frontendUsages(frontendSources())];

const grantable = (permission) => seedPermissions.has(permission) || devPermissions.has(permission);
const missing = usages.filter((usage) => !grantable(usage.permission));
const referenced = new Set(usages.map((usage) => usage.permission));
const extra = [...seedPermissions.keys()].filter((permission) => !referenced.has(permission)).sort();
const devOnlyReferenced = [...devPermissions.keys()].filter((permission) => referenced.has(permission)).sort();

console.log('权限一致性检查');
console.log(`  种子权限行（V2__seed.sql 有效菜单）：${seedPermissions.size}`);
console.log(`  dev 专用权限行（sql/dev/*.sql）：${devPermissions.size}，其中被代码引用 ${devOnlyReferenced.length} 个`);
console.log(`  代码引用：后端 ${usages.filter((u) => u.source === 'backend').length} 处，前端 ${usages.filter((u) => u.source === 'frontend').length} 处`);

if (leakedDevPermissions.length > 0 || leakedDevRoutes.length > 0) {
	console.error('\n越界：dev 专用权限/路由出现在生产基线里');
	for (const permission of leakedDevPermissions) {
		console.error(`  权限串 ${permission}（应只存在于 sql/dev/*.sql）`);
	}
	for (const route of leakedDevRoutes) {
		console.error(`  路由 ${route}（验收影子域不建菜单、不进产品 UI）`);
	}
}

if (missing.length > 0) {
	console.error(`\n缺失 ${missing.length} 处：代码引用但种子没有权限行（这些接口对任何角色都是 403）`);
	console.error('  位置                                                 权限串');
	for (const usage of [...missing].sort((a, b) => `${a.permission}`.localeCompare(`${b.permission}`))) {
		console.error(`  ${`${usage.file}:${usage.line}`.padEnd(52)} ${usage.permission}`);
	}
}

if (extra.length > 0) {
	console.log(`\n提示：种子中有 ${extra.length} 个权限行未被后端 @HasPermission 或前端 v-auth 引用（不视为失败）`);
	for (const permission of extra) {
		const row = seedPermissions.get(permission);
		console.log(`  ${permission.padEnd(40)} menu_id=${row.id} ${row.name ?? ''}`);
	}
}

if (missing.length > 0 || leakedDevPermissions.length > 0 || leakedDevRoutes.length > 0) {
	console.error('\n结论：失败 —— 补种子菜单/按钮权限行，或把 dev 专用权限与路由移回 sql/dev/。');
	process.exit(1);
}

console.log('\n结论：通过 —— 所有代码引用的权限串都能在种子或 dev 种子中授予。');

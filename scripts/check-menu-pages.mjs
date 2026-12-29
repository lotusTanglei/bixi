#!/usr/bin/env node
/**
 * 菜单页面检查：`sql/migrations/V2__seed.sql` 里的有效菜单路径必须能在
 * `bixi-ui/src/views/**` 找到页面组件，否则用户点击菜单会进入空路由（左侧菜单还在，
 * 页面白屏），这类「未完成菜单」不允许进入基线。
 *
 * 判定规则（按顺序）：
 * 1. `del_flag != '0'` 的软删除行跳过。
 * 2. `path` 为空：按钮/纯分组，跳过。
 * 3. `path` 以 `http://`、`https://` 开头：外部链接或 iframe 菜单，跳过。
 * 4. 存在有效子行且子行带 `path`：目录行，前端按 `redirect` 到首个子路由渲染，跳过。
 * 5. `path` 命中 `bixi-ui/src/views/<path>.vue|.tsx`，或命中静态路由
 *    `bixi-ui/src/router/**` 的 `path: '...'`，通过。
 * 6. 其余一律失败。
 *
 * 已知未覆盖：目录行自身携带的 `path`（如历史 `/system`）不做校验，因为项目约定
 * 分组目录可携带与子路由不同前缀的路径，前端依靠 `redirect` 跳转；要收紧该约定需
 * 先统一目录语义。
 *
 * 用法：node scripts/check-menu-pages.mjs
 */
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseInserts, rowsOf } from './lib/sql-insert-parser.mjs';

const ROOT = fileURLToPath(new URL('..', import.meta.url));
const SEED = join(ROOT, 'sql/migrations/V2__seed.sql');
const VIEWS = join(ROOT, 'bixi-ui/src/views');
const ROUTER = join(ROOT, 'bixi-ui/src/router');

function viewExists(path) {
	for (const extension of ['.vue', '.tsx']) {
		if (existsSync(join(VIEWS, `${path}${extension}`))) return true;
	}
	return false;
}

/** 静态路由（`route.ts` 与 `router/modules/*`）同样能让菜单落地，视为有页面。 */
function staticRoutePaths() {
	const paths = new Set();
	const files = readdirSync(ROUTER, { recursive: true, withFileTypes: true })
		.filter((entry) => entry.isFile() && /\.(ts|tsx)$/.test(entry.name))
		.map((entry) => join(entry.parentPath ?? entry.path, entry.name));
	for (const file of files) {
		for (const match of readFileSync(file, 'utf8').matchAll(/path:\s*'([^']+)'/g)) {
			paths.add(match[1]);
		}
	}
	return paths;
}

const menus = rowsOf(parseInserts(readFileSync(SEED, 'utf8')), 'sys_menu');
const live = menus.filter((menu) => (menu.del_flag ?? '0') === '0');
const liveIds = new Set(live.map((menu) => menu.id));
const childPaths = new Map();
for (const menu of live) {
	if (!menu.parent_id || !liveIds.has(menu.parent_id) || !menu.path) continue;
	if (!childPaths.has(menu.parent_id)) childPaths.set(menu.parent_id, []);
	childPaths.get(menu.parent_id).push(menu.path);
}

const staticPaths = staticRoutePaths();
const violations = [];
const passed = [];

for (const menu of live) {
	if (!menu.path) continue;
	const path = String(menu.path).split('?')[0].split('/:')[0].replace(/\/$/, '');
	if (/^https?:\/\//.test(path)) {
		passed.push({ menu, reason: '外部链接' });
		continue;
	}
	if ((childPaths.get(menu.id) ?? []).length > 0) {
		passed.push({ menu, reason: '目录，跳转子路由' });
		continue;
	}
	if (viewExists(path)) {
		passed.push({ menu, reason: 'views 命中' });
		continue;
	}
	if (staticPaths.has(path)) {
		passed.push({ menu, reason: '静态路由命中' });
		continue;
	}
	violations.push(menu);
}

console.log('菜单页面检查');
console.log(`  有效菜单行：${live.length}（其中带 path：${live.filter((menu) => menu.path).length}）`);
console.log(`  通过：${passed.length}（外部链接 ${passed.filter((p) => p.reason === '外部链接').length}、目录 ${passed.filter((p) => p.reason === '目录，跳转子路由').length}、视图 ${passed.filter((p) => p.reason === 'views 命中' || p.reason === '静态路由命中').length}）`);

if (violations.length > 0) {
	console.error(`\n无页面菜单 ${violations.length} 条：菜单有路径但 bixi-ui 没有对应页面组件`);
	console.error('  menu_id              类型 可见 路径')
	for (const menu of violations) {
		console.error(`  ${String(menu.id).padEnd(20)} ${String(menu.type).padEnd(4)} ${String(menu.visible).padEnd(4)} ${menu.path}  (${menu.name})`);
	}
	console.error('\n处理方式：删除未完成的菜单行（含其权限/角色授权行），或在 bixi-ui 补齐页面。不要新建空页面占位。');
	console.error('\n结论：失败。');
	process.exit(1);
}

console.log('\n结论：通过 —— 所有叶子菜单都能落到页面或外部链接。');

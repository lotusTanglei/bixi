#!/usr/bin/env node
/**
 * 功能台账生成器：把「菜单 → 页面 → 后端接口 → 测试 → 证据」串成一张可核对的表。
 *
 * 输入（全部来自仓库现状，不引入人工清单）：
 * 1. `sql/migrations/V2__seed.sql` 的有效菜单行（`del_flag='0'`），顶层菜单定义功能域；
 * 2. `bixi-ui/src/views/**` 页面组件，以及页面 import 的 `bixi-ui/src/api/**` 请求路径；
 * 3. `bixi-module/**\/controller/**\/*Controller.java` 的类级与方法级映射、`@HasPermission`；
 * 4. 后端 `src/test/java`、`scripts/*.test.mjs`、`scripts/acceptance*.mjs`、`bixi-ui/tests/*.mjs`；
 * 5. `docs/evidence/**`、`test-evidence/**`、`docs/workflow/EVIDENCE-*.md`、`docs/security/**`。
 *    审计（`docs/audits/**`）与提案（`docs/plans/**`）**不算证据**：它们说明问题与打算，不构成验证记录。
 *
 * 输出：`docs/control/FEATURE-INVENTORY.md` 中 `<!-- BEGIN/END GENERATED -->` 之间的表格。
 *
 * 用法：
 *   node scripts/generate-feature-inventory.mjs          # 重新生成台账
 *   node scripts/generate-feature-inventory.mjs --check  # 与磁盘内容比对，过期则退出 1（供 make guardrails）
 *
 * 口径（与 `docs/control/FEATURE-INVENTORY.md` §1 一致）：
 * - 后端匹配优先用「页面 → api 模块 → 请求路径 → Controller 端点」，其次用「菜单路径前缀 → Controller
 *   类级映射」；两者都失败时后端列显示 `—`，状态降级为 `缺失`。
 * - `com.lotus.bixi.acceptance` 影子域是 dev-only，不参与台账。
 * - 状态规则：无页面或无后端 → `缺失`；页面与后端齐但无测试 → `半成品`；
 *   有测试但无证据 → `待验收`；四者齐 → `可用`。
 * - 「测试」「证据」列是**引用面**，不是覆盖率的证明：命中即列出，最多 2 条 + 计数。
 */
import { existsSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseInserts, rowsOf } from './lib/sql-insert-parser.mjs';

const ROOT = fileURLToPath(new URL('..', import.meta.url));
const SEED = join(ROOT, 'sql/migrations/V2__seed.sql');
const VIEWS = join(ROOT, 'bixi-ui/src/views');
const API = join(ROOT, 'bixi-ui/src/api');
const ROUTER = join(ROOT, 'bixi-ui/src/router');
const TARGET = join(ROOT, 'docs/control/FEATURE-INVENTORY.md');
const BEGIN = '<!-- BEGIN GENERATED: feature-inventory -->';
const END = '<!-- END GENERATED: feature-inventory -->';
/** 网关前缀在 Controller 上不存在，匹配前需要剥掉一层。 */
const GATEWAY_PREFIXES = ['/admin', '/gen', '/job'];

const checkOnly = process.argv.includes('--check');

/* ------------------------------------------------------------------ 菜单 */

function loadMenus() {
	const rows = rowsOf(parseInserts(readFileSync(SEED, 'utf8')), 'sys_menu').filter(
		(menu) => (menu.del_flag ?? '0') === '0',
	);
	const byId = new Map(rows.map((menu) => [menu.id, menu]));
	const roots = rows.filter((menu) => !menu.parent_id || menu.parent_id === '-1' || !byId.has(menu.parent_id));
	return { rows, byId, roots };
}

/** 叶子菜单：自身带 path，且没有带 path 的有效子行（与 check-menu-pages 同口径）。 */
function leavesWithPath({ rows }) {
	return rows
		.filter((menu) => menu.path && !rows.some((child) => child.parent_id === menu.id && child.path))
		.sort((a, b) => Number(a.id) - Number(b.id));
}

/* ------------------------------------------------------------------ 前端 */

function viewFile(path) {
	for (const extension of ['.vue', '.tsx']) {
		const file = join(VIEWS, `${path}${extension}`);
		if (existsSync(file)) return file;
	}
	return null;
}

function staticRoutePaths() {
	const paths = new Set();
	if (!existsSync(ROUTER)) return paths;
	for (const entry of readdirSync(ROUTER, { recursive: true, withFileTypes: true })) {
		if (!entry.isFile() || !/\.(ts|tsx)$/.test(entry.name)) continue;
		const file = join(entry.parentPath ?? entry.path, entry.name);
		for (const match of readFileSync(file, 'utf8').matchAll(/path:\s*'([^']+)'/g)) paths.add(match[1]);
	}
	return paths;
}

/**
 * 页面 import 的 `/@/api/**` 模块 → 其中的请求路径。
 * 支持 `url: '/x'`、`url: \`/x\``、以及 `url: \`${base}/page\``（`base` 为文件内的字符串常量）。
 */
function apiEndpointsOf(viewFile) {
	const endpoints = new Set();
	if (!viewFile) return endpoints;
	const source = readFileSync(viewFile, 'utf8');
	for (const match of source.matchAll(/from\s+['"]\/@\/api\/([^'"]+)['"]/g)) {
		const module = match[1].replace(/\/$/, '');
		const apiFile = [`${module}.ts`, `${module}/index.ts`].map((candidate) => join(API, candidate)).find(existsSync);
		if (!apiFile) continue;
		const api = readFileSync(apiFile, 'utf8');
		const constants = new Map();
		for (const constant of api.matchAll(/const\s+([A-Za-z_$][\w$]*)\s*=\s*['"`]([^'"`]+)['"`]/g)) {
			constants.set(constant[1], constant[2]);
		}
		for (const url of api.matchAll(/url:\s*[`'"]([^`'"]+)[`'"]/g)) {
			let value = url[1];
			for (const [name, literal] of constants) value = value.replaceAll(`\${${name}}`, literal);
			if (value.includes('${')) continue;
			value = value.split('?')[0].replace(/\/+$/, '');
			if (value.startsWith('/')) endpoints.add(value);
		}
	}
	return endpoints;
}

/** 菜单路径的全部前缀，作为「接口基路径」的候选（`/admin/user/index` → `/admin`、`/admin/user`、…）。 */
function pathCandidates(path) {
	const segments = path.split('/').filter(Boolean);
	const candidates = [];
	for (let index = 1; index <= segments.length; index += 1) {
		candidates.push(`/${segments.slice(0, index).join('/')}`);
	}
	return candidates;
}

/* ------------------------------------------------------------------ 后端 */

function javaFiles(directory, suffix) {
	if (!existsSync(directory)) return [];
	const found = [];
	for (const entry of readdirSync(directory, { recursive: true, withFileTypes: true })) {
		if (!entry.isFile() || !entry.name.endsWith(suffix)) continue;
		found.push(join(entry.parentPath ?? entry.path, entry.name));
	}
	return found;
}

function controllers() {
	return javaFiles(join(ROOT, 'bixi-module'), 'Controller.java')
		.filter((file) => !file.includes('/com/lotus/bixi/acceptance/'))
		.map((file) => {
			const source = readFileSync(file, 'utf8');
			const name = file.split('/').pop().replace('.java', '');
			const base = normalizeEndpoint(source.match(/@RequestMapping\(\s*(?:value\s*=\s*)?"([^"]*)"\s*\)/)?.[1] ?? '/');
			const endpoints = new Set([base]);
			for (const match of source.matchAll(
				/@(?:Get|Post|Put|Delete|Patch)Mapping\(\s*(?:value\s*=\s*)?"([^"]*)"/g,
			)) {
				endpoints.add(joinPath(base, match[1]));
			}
			const permissions = [];
			for (const match of source.matchAll(/@HasPermission\(\s*(\{[^}]*\}|"[^"]*")/g)) {
				for (const value of match[1].matchAll(/"([^"]+)"/g)) permissions.push(value[1]);
			}
			return { name, file, base, endpoints: [...endpoints], permissions };
		});
}

function joinPath(base, path) {
	return normalizeEndpoint(`${base ?? ''}/${path ?? ''}`);
}

function normalizeEndpoint(value) {
	return `/${String(value ?? '')
		.replace(/\/+/g, '/')
		.replace(/^\/|\/$/g, '')}`;
}

/** 剥掉一层网关前缀；没有前缀则原样返回。 */
function stripGateway(url) {
	const list = [url];
	for (const prefix of GATEWAY_PREFIXES) {
		if (url === prefix || url.startsWith(`${prefix}/`)) list.push(normalizeEndpoint(url.slice(prefix.length)));
	}
	return [...new Set(list)];
}

/**
 * 打分：3 = api 路径与某个端点完全一致；2 = api 路径落在某个端点之下；
 * 1 = 菜单路径是某个 Controller 基路径的上级（仅在没有任何 2/3 分命中时采用）。
 */
function scoreControllers({ endpoints, paths }, allControllers) {
	const scores = new Map();
	const bump = (controller, score) => {
		if (!scores.has(controller)) scores.set(controller, { controller, score: 0, hits: 0 });
		const entry = scores.get(controller);
		entry.score = Math.max(entry.score, score);
		entry.hits += 1;
	};
	for (const url of endpoints) {
		for (const candidate of stripGateway(url)) {
			for (const controller of allControllers) {
				for (const endpoint of controller.endpoints) {
					if (candidate === endpoint) bump(controller, 3);
					else if (candidate.startsWith(`${endpoint}/`)) bump(controller, 2);
				}
			}
		}
	}
	for (const path of paths) {
		for (const candidate of stripGateway(path)) {
			for (const controller of allControllers) {
				if (candidate === controller.base) bump(controller, 3);
				else if (candidate.startsWith(`${controller.base}/`)) bump(controller, 2);
				else if (candidate.length > controller.base.length && controller.base.startsWith(`${candidate}/`))
					bump(controller, 1);
			}
		}
	}
	const best = Math.max(0, ...[...scores.values()].map((entry) => entry.score));
	return [...scores.values()]
		.filter((entry) => entry.score === best && best >= 2)
		.sort((a, b) => b.hits - a.hits || a.controller.name.localeCompare(b.controller.name))
		.map((entry) => entry.controller);
}

/* ------------------------------------------------------------------ 测试与证据 */

function scriptTests() {
	const find = (directory) =>
		existsSync(directory)
			? readdirSync(directory, { withFileTypes: true })
					.filter((entry) => entry.isFile() && /\.(mjs|js|sh|py)$/.test(entry.name))
					.filter((entry) => /(test|acceptance|blackbox|contract)/.test(entry.name))
					.map((entry) => join(directory, entry.name))
			: [];
	return [...find(join(ROOT, 'scripts')), ...find(join(ROOT, 'bixi-ui/tests'))].map((file) => ({
		file,
		text: readFileSync(file, 'utf8'),
	}));
}

function backendTests() {
	return javaFiles(join(ROOT, 'bixi-module'), '.java')
		.filter((file) => file.includes('/src/test/'))
		.map((file) => ({ file, text: readFileSync(file, 'utf8') }));
}

function evidenceFiles() {
	const files = [];
	const collect = (directory, filter) => {
		if (!existsSync(directory)) return;
		for (const entry of readdirSync(directory, { recursive: true, withFileTypes: true })) {
			if (!entry.isFile() || !filter(entry.name)) continue;
			files.push(join(entry.parentPath ?? entry.path, entry.name));
		}
	};
	collect(join(ROOT, 'docs/evidence'), (name) => name.endsWith('.md'));
	collect(join(ROOT, 'test-evidence'), (name) => name.endsWith('.md'));
	collect(join(ROOT, 'docs/workflow'), (name) => /^EVIDENCE-.*\.md$/.test(name));
	collect(join(ROOT, 'docs/security'), (name) => name.endsWith('.md'));
	return files.map((file) => ({ file, text: readFileSync(file, 'utf8') }));
}

/* ------------------------------------------------------------------ 组装 */

const { rows, roots } = loadMenus();
const leaves = leavesWithPath({ rows });
const staticRoutes = staticRoutePaths();
const allControllers = controllers();
const tests = [...backendTests(), ...scriptTests()];
const evidence = evidenceFiles();

function permissionsOf(menu) {
	return rows.filter((row) => row.parent_id === menu.id && row.permission).map((row) => row.permission);
}

function featureOf(menu) {
	const file = viewFile(menu.path);
	const endpoints = apiEndpointsOf(file);
	const matched = scoreControllers({ endpoints, paths: pathCandidates(menu.path) }, allControllers);
	const menuBase = menu.path.replace(/\/index$/, '');

	// 测试：Controller 名（按词边界，避免 `TaskController` 命中 `DemoTaskControllerTest`）、
	// 端点、页面实际请求路径、菜单入口。
	const testNeedles = new Set([...endpoints, menu.path, menuBase]);
	for (const controller of matched) {
		testNeedles.add(controller.name);
		for (const endpoint of controller.endpoints) if (endpoint.length >= 6) testNeedles.add(endpoint);
	}
	// 证据：只用对外的请求路径与菜单入口，不用内部类名，避免"提到同模块"就算证据。
	const evidenceNeedles = [...new Set([...endpoints, menu.path, menuBase])].filter((needle) => needle.length >= 6);

	const isControllerName = (needle) => needle.endsWith('Controller');
	const mentions = (text, needle) =>
		isControllerName(needle) ? new RegExp(`\\b${needle}\\b`).test(text) : text.includes(needle);

	const matchedTests = [];
	for (const test of tests) {
		if (![...testNeedles].some((needle) => mentions(test.text, needle))) continue;
		const named = matched.some((controller) => test.file.includes(controller.name.replace(/Controller$/, '')));
		matchedTests.push({ file: relative(ROOT, test.file), named });
	}
	matchedTests.sort((a, b) => Number(b.named) - Number(a.named) || a.file.localeCompare(b.file));

	const matchedEvidence = evidence
		.filter((item) => evidenceNeedles.some((needle) => item.text.includes(needle)))
		.map((item) => {
			const path = relative(ROOT, item.file);
			const weight = path.startsWith('docs/evidence/')
				? 0
				: path.startsWith('test-evidence/')
					? 1
					: path.startsWith('docs/audits/')
						? 2
						: 3;
			return { path, weight };
		});
	matchedEvidence.sort((a, b) => a.weight - b.weight || a.path.localeCompare(b.path));

	const hasView = Boolean(file) || staticRoutes.has(menu.path);
	const hasBackend = matched.length > 0;
	const status = !hasView || !hasBackend ? '缺失' : !matchedTests.length ? '半成品' : !matchedEvidence.length ? '待验收' : '可用';
	return {
		menu,
		view: file ? relative(ROOT, file) : staticRoutes.has(menu.path) ? '静态路由' : '',
		controllers: matched.map((controller) => controller.name),
		tests: matchedTests.map((item) => item.file),
		evidence: matchedEvidence.map((item) => item.path),
		status,
	};
}

const features = leaves.map(featureOf);

function domainOf(menu) {
	let current = menu;
	while (current.parent_id && current.parent_id !== '-1') {
		const parent = rows.find((row) => row.id === current.parent_id);
		if (!parent) break;
		current = parent;
	}
	return current;
}

const domains = roots.map((root) => {
	const members = features.filter((feature) => domainOf(feature.menu).id === root.id);
	const permissionCount = members.reduce((total, feature) => total + permissionsOf(feature.menu).length, 0);
	const count = (status) => members.filter((feature) => feature.status === status).length;
	return { root, members, permissionCount, count };
});

const short = (path) => path.replace(/^(docs|test-evidence)\//, '').replace(/^bixi-ui\//, '');
const list = (values, limit = 2) => {
	if (!values.length) return '—';
	const shown = values.slice(0, limit);
	return values.length > limit ? `${shown.join('<br>')} +${values.length - limit}` : shown.join('<br>');
};

const summary = [
	'| 功能域 | 带页面功能 | 按钮权限 | 可用 | 待验收 | 半成品 | 缺失 |',
	'| --- | --- | --- | --- | --- | --- | --- |',
	...domains.map(
		(domain) =>
			`| ${domain.root.name}（\`${domain.root.path ?? ''}\`） | ${domain.members.length} | ${domain.permissionCount} | ${domain.count(
				'可用',
			)} | ${domain.count('待验收')} | ${domain.count('半成品')} | ${domain.count('缺失')} |`,
	),
];

const detail = [
	'| 功能 | 菜单 ID | 入口 | 后端 Controller | 前端页面 | 测试 | 证据 | 状态 |',
	'| --- | --- | --- | --- | --- | --- | --- | --- |',
	...features.map(
		(feature) =>
			`| ${feature.menu.name} | ${feature.menu.id} | \`${feature.menu.path}\` | ${list(feature.controllers)} | ${
				feature.view ? `\`${short(feature.view)}\`` : '—'
			} | ${list(feature.tests.map((file) => file.split('/').pop()))} | ${list(feature.evidence.map(short))} | ${feature.status} |`,
	),
];

const totals = { 可用: 0, 待验收: 0, 半成品: 0, 缺失: 0 };
for (const feature of features) totals[feature.status] += 1;

const block = [
	BEGIN,
	'<!-- 由 scripts/generate-feature-inventory.mjs 生成，勿手改；口径见本文 §1。 -->',
	'',
	`**汇总**：${features.length} 个带页面功能、${domains.length} 个功能域；可用 ${totals.可用}、待验收 ${totals.待验收}、半成品 ${totals.半成品}、缺失 ${totals.缺失}。`,
	'',
	'### 2.1 功能域汇总',
	'',
	...summary,
	'',
	'### 2.2 功能明细',
	'',
	...detail,
	'',
	END,
].join('\n');

if (checkOnly) {
	if (!existsSync(TARGET)) {
		console.error(`缺少 ${relative(ROOT, TARGET)}，请先运行 node scripts/generate-feature-inventory.mjs`);
		process.exit(1);
	}
	const current = readFileSync(TARGET, 'utf8');
	const start = current.indexOf(BEGIN);
	const end = current.indexOf(END);
	if (start === -1 || end === -1) {
		console.error('FEATURE-INVENTORY.md 缺少 BEGIN/END GENERATED 标记，无法比对。');
		process.exit(1);
	}
	const existing = current.slice(start, end + END.length).trim();
	if (existing !== block.trim()) {
		const existingLines = existing.split('\n');
		const blockLines = block.trim().split('\n');
		const index = blockLines.findIndex((line, position) => line !== existingLines[position]);
		console.error('功能台账已过期：菜单 / Controller / 页面 / 测试 / 证据与文档不一致。');
		console.error('修复：node scripts/generate-feature-inventory.mjs，然后复核 git diff。');
		console.error(`首个差异在第 ${index + 1} 行：`);
		console.error(`  文档：${existingLines[index] ?? '(缺行)'}`);
		console.error(`  实测：${blockLines[index] ?? '(缺行)'}`);
		process.exit(1);
	}
	console.log(
		`功能台账检查通过：${features.length} 个功能、${domains.length} 个域（可用 ${totals.可用} / 待验收 ${totals.待验收} / 半成品 ${totals.半成品} / 缺失 ${totals.缺失}）。`,
	);
	process.exit(0);
}

const current = existsSync(TARGET) ? readFileSync(TARGET, 'utf8') : `${BEGIN}\n${END}\n`;
const start = current.indexOf(BEGIN);
const end = current.indexOf(END);
if (start === -1 || end === -1) {
	console.error('FEATURE-INVENTORY.md 缺少 BEGIN/END GENERATED 标记，请先修复文档再生成。');
	process.exit(1);
}
writeFileSync(TARGET, `${current.slice(0, start)}${block}${current.slice(end + END.length)}`);
console.log(
	`已更新 ${relative(ROOT, TARGET)}：${features.length} 个功能、${domains.length} 个域（可用 ${totals.可用} / 待验收 ${totals.待验收} / 半成品 ${totals.半成品} / 缺失 ${totals.缺失}）。`,
);

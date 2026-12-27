import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import test from 'node:test';

const require = createRequire(import.meta.url);
const ts = require('typescript');
const source = readFileSync(new URL('../src/router/index.ts', import.meta.url), 'utf8');

function loadRouter() {
	const compiled = ts.transpileModule(source, {
		compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022, esModuleInterop: true },
	}).outputText;
	const state = {
		routesRef: { value: [] },
		session: {
			token: 'token',
			clearCalls: 0,
			getToken() { return this.token; },
			clear() { this.clearCalls += 1; this.token = null; },
		},
		initCalls: 0,
		init: async () => true,
	};
	const guards = [];
	const nprogress = { configure() {}, start() {}, done() {} };
	const router = {
		beforeEach(fn) { guards.push(fn); },
		afterEach() {},
	};
	const modules = {
		'vue-router': { createRouter: () => router, createWebHashHistory: () => ({}) },
		'nprogress': { __esModule: true, default: nprogress },
		'nprogress/nprogress.css': {},
		'pinia': { storeToRefs: (store) => store },
		'/@/stores/index': { __esModule: true, default: {} },
		'/@/stores/keepAliveNames': { useKeepALiveNames: () => ({ setCacheKeepAlive() {} }) },
		'/@/stores/routesList': { useRoutesList: () => ({ routesList: state.routesRef }) },
		'/@/utils/storage': { Session: state.session },
		'/@/router/route': { staticRoutes: [], notFoundAndNoPower: [], dynamicRoutes: [] },
		'/@/router/backEnd': {
			initBackEndControlRoutes: async () => {
				state.initCalls += 1;
				return await state.init();
			},
		},
	};
	const module = { exports: {} };
	const req = (name) => {
		if (!(name in modules)) throw new Error('Unexpected import in router/index.ts: ' + name);
		return modules[name];
	};
	new Function('require', 'module', 'exports', compiled)(req, module, module.exports);
	return { state, guards };
}

test('LEAD-03 empty menu initialization redirects to login instead of re-entering the guard loop', async () => {
	const { state, guards } = loadRouter();
	assert.equal(guards.length, 1);
	state.session.token = 'token';
	state.init = async () => true;
	const nextCalls = [];
	await guards[0]({ name: 'router.home', path: '/home', query: {}, meta: {} }, {}, (arg) => nextCalls.push(arg));
	assert.deepEqual(nextCalls, ['/login']);
	assert.equal(state.initCalls, 1);
	assert.equal(state.session.clearCalls, 1);
	assert.equal(state.session.getToken(), null);
	// The redirected login route is public and must not initialize routes again.
	const loginNext = [];
	await guards[0]({ name: 'staticRoutes.login', path: '/login', query: {}, meta: { isAuth: false } }, {}, (arg) => loginNext.push(arg));
	assert.deepEqual(loginNext, [undefined]);
	assert.equal(state.initCalls, 1);
});

test('LEAD-03 session loss during route initialization also exits to login', async () => {
	const { state, guards } = loadRouter();
	state.init = async () => false;
	const nextCalls = [];
	await guards[0]({ name: 'router.home', path: '/home', query: {}, meta: {} }, {}, (arg) => nextCalls.push(arg));
	assert.deepEqual(nextCalls, ['/login']);
	assert.equal(state.initCalls, 1);
	assert.equal(state.session.clearCalls, 1);
});

test('LEAD-03 successful initialization retries the original destination', async () => {
	const { state, guards } = loadRouter();
	state.init = async () => {
		state.routesRef.value = [{ path: '/home' }];
		return undefined;
	};
	const nextCalls = [];
	const to = { name: 'router.home', path: '/home', query: { tab: '1' }, meta: {} };
	await guards[0](to, {}, (arg) => nextCalls.push(arg));
	assert.deepEqual(nextCalls, [{ path: '/home', query: { tab: '1' } }]);
	assert.equal(state.session.clearCalls, 0);
});

test('LEAD-03 already loaded routes pass through without initialization', async () => {
	const { state, guards } = loadRouter();
	state.routesRef.value = [{ path: '/home' }];
	state.init = async () => { throw new Error('init must not run when routes are loaded'); };
	const nextCalls = [];
	await guards[0]({ name: 'router.home', path: '/home', query: {}, meta: {} }, {}, (arg) => nextCalls.push(arg));
	assert.deepEqual(nextCalls, [undefined]);
	assert.equal(state.initCalls, 0);
});

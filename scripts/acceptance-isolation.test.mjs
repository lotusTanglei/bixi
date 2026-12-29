import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import test from 'node:test';

/**
 * 验收影子域隔离契约：默认关闭 → 生产启动不装配 → 端点 404。
 *
 * 前 6 个用例是静态约束，任何环境都会跑；最后一个是运行期探针，只有显式设置
 * BIXI_ACCEPTANCE_PROBE_ORIGIN 时才执行（CI 里没有部署时自动跳过）。
 */

const root = new URL('../', import.meta.url);
const read = (path) => readFile(new URL(path, root), 'utf8');

const upmsYml = await read('bixi-module/bixi-upms-biz/src/main/resources/application.yml');
const singleYml = await read('bixi-single/src/main/resources/application.yml');
const compose = await read('compose.yaml');
const envExample = await read('.env.example');
const bixiSh = await read('scripts/bixi.sh');
const makefile = await read('Makefile');
const app = await read('bixi-module/bixi-upms-biz/src/main/java/com/lotus/bixi/upms/BixiUPMSApplication.java');
const autoConfig = await read('bixi-module/bixi-upms-biz/src/main/java/com/lotus/bixi/acceptance/config/AcceptanceAutoConfiguration.java');
const autoConfigImports = await read(
	'bixi-module/bixi-upms-biz/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports');

const FLAG = /@ConditionalOnProperty\(name = "bixi\.acceptance\.enabled", havingValue = "true"\)/;

test('both deployment modes default the switch to false', () => {
	for (const [name, yml] of [['bixi-upms-biz', upmsYml], ['bixi-single', singleYml]]) {
		assert.match(yml, /acceptance:\n(?:\s*#.*\n)*\s*enabled: \$\{BIXI_ACCEPTANCE_ENABLED:false\}/,
			`${name} must default bixi.acceptance.enabled to false`);
	}
	assert.match(envExample, /^BIXI_ACCEPTANCE_ENABLED=false$/m, '.env.example must document the false default');
});

test('compose passes the switch explicitly and never enables it by default', () => {
	const matches = [...compose.matchAll(/BIXI_ACCEPTANCE_ENABLED: \$\{BIXI_ACCEPTANCE_ENABLED:-false\}/g)];
	assert.equal(matches.length, 2, 'upms and single services must both receive the switch with a false default');
});

test('release startup forces the shadow domain off', () => {
	for (const functionName of ['start_cloud', 'start_single']) {
		const body = bixiSh.slice(bixiSh.indexOf(`${functionName}() {`));
		const head = body.slice(0, body.indexOf('\n}\n'));
		assert.match(head, /RELEASE_START/, `${functionName} must branch on release mode`);
		assert.match(head, /BIXI_ACCEPTANCE_ENABLED=false/, `${functionName} must force the switch off for release starts`);
	}
});

test('the acceptance package is wired by an opt-in auto-configuration, not the composition root', () => {
	assert.match(autoConfig, /@AutoConfiguration/, 'acceptance wiring must be an auto-configuration');
	assert.match(autoConfig, FLAG, 'auto-configuration must be conditional on the switch');
	assert.match(autoConfig, /@ComponentScan\(basePackages = \{ "com\.lotus\.bixi\.acceptance\.controller", "com\.lotus\.bixi\.acceptance\.service" \}\)/);
	assert.match(autoConfig, /@MapperScan\("com\.lotus\.bixi\.acceptance\.mapper"\)/);
	assert.match(autoConfigImports, /^com\.lotus\.bixi\.acceptance\.config\.AcceptanceAutoConfiguration$/m,
		'auto-configuration must be registered for auto-discovery');
	assert.doesNotMatch(app, /com\.lotus\.bixi\.acceptance/,
		'BixiUPMSApplication must not reference the acceptance shadow domain any more');
});

test('dev seed is applied only by the guarded deployment command', () => {
	assert.match(bixiSh, /apply_acceptance_seed\(\) \{[\s\S]*?BIXI_ACCEPTANCE_ENABLED:-false[\s\S]*?acceptance_seed\.sql/,
		'apply_acceptance_seed must bail out when the switch is off');
	assert.match(bixiSh, /acceptance-seed\) load_env; require_docker; apply_acceptance_seed/,
		'the acceptance-seed command must reuse the guarded function');
	for (const target of ['start-cloud-acceptance', 'start-single-acceptance', 'acceptance-seed']) {
		assert.match(makefile, new RegExp(`^${target}:`, 'm'), `missing make target ${target}`);
	}
});

test('acceptance harness refuses to run against a deployment without the switch', async () => {
	for (const script of ['scripts/acceptance.mjs', 'scripts/acceptance-negative.mjs']) {
		const source = await read(script);
		assert.match(source, /BIXI_ACCEPTANCE_ENABLED/, `${script} must check the switch before calling acceptance endpoints`);
		assert.match(source, /start-cloud-acceptance/, `${script} must tell the operator how to enable it`);
	}
});

test('runtime probe: acceptance endpoints answer 404 unless the switch is on', { skip: !process.env.BIXI_ACCEPTANCE_PROBE_ORIGIN }, async () => {
	const origin = process.env.BIXI_ACCEPTANCE_PROBE_ORIGIN.replace(/\/$/, '');
	const path = process.env.BIXI_ACCEPTANCE_PROBE_PATH || '/api/admin/dictAggregate/page';
	const enabled = String(process.env.BIXI_ACCEPTANCE_PROBE_ENABLED || 'false').toLowerCase() === 'true';
	const response = await fetch(`${origin}${path}`, { method: 'GET' });
	if (enabled) {
		assert.notEqual(response.status, 404, `${path} returned 404 although the acceptance switch is on`);
		return;
	}
	assert.equal(response.status, 404, `${path} must be 404 when the acceptance switch is off (got ${response.status})`);
});

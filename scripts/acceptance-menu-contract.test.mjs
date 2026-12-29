import assert from 'node:assert/strict';
import { readFile, stat } from 'node:fs/promises';
import test from 'node:test';

const root = new URL('../', import.meta.url);
const read = (path) => readFile(new URL(path, root), 'utf8');

const devSeed = await read('sql/dev/acceptance_seed.sql');
const productionSeed = await read('sql/migrations/V2__seed.sql');

const permissionIds = [
	[7201, 'acceptance_dict_aggregate_view'],
	[7202, 'acceptance_dict_aggregate_add'],
	[7203, 'acceptance_dict_aggregate_edit'],
	[7204, 'acceptance_dict_aggregate_del'],
	[7205, 'acceptance_dict_aggregate_import'],
	[7206, 'acceptance_dict_aggregate_export'],
	[7207, 'acceptance_sys_dict_item_add'],
	[7208, 'acceptance_sys_dict_item_edit'],
	[7209, 'acceptance_sys_dict_item_del'],
	[7211, 'acceptance_public_param_view'],
	[7212, 'acceptance_public_param_add'],
	[7213, 'acceptance_public_param_edit'],
	[7214, 'acceptance_public_param_del'],
	[7215, 'acceptance_public_param_import'],
	[7216, 'acceptance_public_param_export'],
];

async function missing(path) {
	try {
		await stat(new URL(path, root));
		return false;
	} catch {
		return true;
	}
}

test('dev seed carries the stable Acceptance permission rows and administrator grants', () => {
	for (const [id, permission] of permissionIds) {
		assert.match(devSeed, new RegExp(`\\(${id}, '[^']*', '${permission}', 2000,`), `missing dev permission row ${id}`);
		assert.match(devSeed, new RegExp(`\\(1, ${id}, CURRENT_TIMESTAMP\\)`), `administrator is missing grant ${id}`);
	}
	assert.match(devSeed, /ON DUPLICATE KEY UPDATE/, 'dev seed must stay idempotent');
	assert.doesNotMatch(devSeed, /'\/acceptance\//, 'dev seed must not create product routes');
});

test('production baseline no longer contains Acceptance permissions or routes', () => {
	for (const [, permission] of permissionIds) {
		assert.doesNotMatch(productionSeed, new RegExp(permission), `V2 still grants ${permission}`);
	}
	assert.doesNotMatch(productionSeed, /'\/acceptance\//, 'V2 still ships an /acceptance route');
	assert.doesNotMatch(productionSeed, /INSERT INTO sys_menu[\s\S]*?\(72[0-2][0-9],/, 'V2 still ships acceptance menu ids');
});

test('product UI carries no Acceptance pages, API clients, or generated menu SQL', async () => {
	assert.equal(await missing('bixi-ui/src/views/acceptance'), true, 'product UI must not ship acceptance pages');
	assert.equal(await missing('bixi-ui/src/api/acceptance'), true, 'product UI must not ship acceptance API clients');
	assert.equal(await missing('sql/generated/acceptance_dictAggregate_menu.sql'), true,
		'generated acceptance menu SQL must be replaced by sql/dev/acceptance_seed.sql');
	assert.equal(await missing('sql/generated/acceptance_publicParam_menu.sql'), true,
		'generated acceptance menu SQL must be replaced by sql/dev/acceptance_seed.sql');
});

test('every permission enforced by the Acceptance controllers exists in the dev seed', async () => {
	for (const controller of [
		'bixi-module/bixi-upms-biz/src/main/java/com/lotus/bixi/acceptance/controller/SysDictController.java',
		'bixi-module/bixi-upms-biz/src/main/java/com/lotus/bixi/acceptance/controller/SysPublicParamController.java',
	]) {
		const source = await read(controller);
		for (const match of source.matchAll(/@HasPermission\("([^"]+)"\)/g)) {
			assert.match(devSeed, new RegExp(`'${match[1]}'`), `${controller} enforces ${match[1]} without a dev grant`);
			assert.doesNotMatch(productionSeed, new RegExp(`'${match[1]}'`), `${match[1]} leaked into the production seed`);
		}
	}
});

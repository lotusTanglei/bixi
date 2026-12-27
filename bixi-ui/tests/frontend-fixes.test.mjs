import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const source = (path) => readFileSync(new URL(`../src/${path}`, import.meta.url), 'utf8');

test('FRONTEND-01 password change sends backend field newpassword and keeps confirmation validation', () => {
	const personal = source('views/admin/user/personal.vue');
	assert.match(personal, /password\(\{\s*password:\s*passwordFormData\.password,\s*newpassword:\s*passwordFormData\.newpassword1,?\s*\}\)/s);
	assert.doesNotMatch(personal, /password\(passwordFormData\)/);
	assert.match(personal, /value !== passwordFormData\.newpassword1/);
	assert.match(personal, /newpassword2:/);
});

test('FRONTEND-04 file download builds the URL from the listed bucket/name fields', () => {
	const fileIndex = source('views/admin/file/index.vue');
	const downloadLine = fileIndex.split('\n').find((line) => line.includes("downBlobFile('/admin/file/'"));
	assert.ok(downloadLine, 'download call is missing');
	assert.match(downloadLine, /row\.bucket/);
	assert.match(downloadLine, /row\.name/);
	assert.doesNotMatch(downloadLine, /bucketName|fileName/);
});

test('FRONTEND-05 dictionary validation keys match the registered type/name form props', () => {
	const dictForm = source('views/admin/dict/form.vue');
	const rulesStart = dictForm.indexOf('const dataRules = reactive({');
	const rulesEnd = dictForm.indexOf('\n});', rulesStart);
	assert.notEqual(rulesStart, -1);
	const rules = dictForm.slice(rulesStart, rulesEnd);
	assert.match(dictForm, /prop="type"/);
	assert.match(dictForm, /prop="name"/);
	assert.match(rules, /\n\s*type:\s*\[/);
	assert.match(rules, /\n\s*name:\s*\[/);
	assert.doesNotMatch(rules, /\bdictType\s*:|\bdictName\s*:/);
});

test('FRONTEND-03 user form defaults are only applied for create and cannot overwrite detail data', () => {
	const userForm = source('views/admin/user/form.vue');
	const dialogStart = userForm.indexOf('const openDialog = async (id: string) => {');
	const dialogEnd = userForm.indexOf('// 提交', dialogStart);
	assert.ok(dialogStart >= 0 && dialogEnd > dialogStart);
	const dialog = userForm.slice(dialogStart, dialogEnd);
	assert.match(dialog, /dataForm\.id = id \|\| '';/);
	assert.doesNotMatch(dialog, /dataForm\.id = id;/);
	const loaders = userForm.slice(userForm.indexOf('// 初始化部门数据'), userForm.indexOf('// 暴露变量'));
	for (const [label, field] of [['deptData', 'deptId'], ['postData', 'post'], ['roleData', 'role']]) {
		assert.match(loaders, new RegExp(`if \\(!dataForm\\.id && ${label}\\.value\\.length > 0\\)`), `${field} default is not create-only`);
		assert.match(loaders, new RegExp(`dataForm\\.${field} = [\\[\\{]?${label}\\.value\\[0\\]\\.id`), `${field} default not using loaded list`);
		assert.doesNotMatch(loaders, new RegExp(`dataForm\\.${field} = [^;]*res\\.data\\[0\\]\\.id`), `${field} still reads raw response`);
	}
});

test('FRONTEND-06 notice target-type switch clears targets and openDialog resets all target state', () => {
	const noticeForm = source('views/admin/notice/form.vue');
	assert.match(noticeForm, /<el-radio-group v-model="dataForm\.targetType" :disabled="!!dataForm\.id" @change="handleTargetTypeChange">/);
	const emptyFormStart = noticeForm.indexOf('const emptyNoticeForm = () => ({');
	const dataFormStart = noticeForm.indexOf('const dataForm = reactive(emptyNoticeForm())');
	assert.ok(emptyFormStart >= 0 && dataFormStart > emptyFormStart);
	const emptyForm = noticeForm.slice(emptyFormStart, dataFormStart);
	assert.match(emptyForm, /targetType: '0'/);
	assert.match(emptyForm, /targetIds: ''/);
	const dialogStart = noticeForm.indexOf('const openDialog = async (id: string) => {');
	const handlerStart = noticeForm.indexOf('const handleTargetTypeChange');
	assert.ok(dialogStart >= 0 && handlerStart > dialogStart);
	const dialog = noticeForm.slice(dialogStart, handlerStart);
	assert.match(dialog, /Object\.assign\(dataForm, emptyNoticeForm\(\)\)/);
	const handler = noticeForm.slice(handlerStart, handlerStart + 220);
	assert.match(handler, /targetIdsArray\.value = \[\]/);
	assert.match(handler, /dataForm\.targetIds = ''/);
	assert.match(noticeForm, /发送范围在创建后不可修改/);
	// 编辑态不提交 target 字段，避免被后端重新解释为“全体成员”而覆盖原有收件人
	assert.match(noticeForm, /if \(dataForm\.id\) \{\s*dataForm\.targetType = '';\s*dataForm\.targetIds = '';/);
});

test('AI-GENERATOR-02 preview API normalizes raw array and R.data; UI tolerates empty previews', () => {
	const api = source('api/gen/table.ts');
	const previewApi = api.slice(api.indexOf('export const useGeneratorPreviewApi'), api.indexOf('export function fetchDictList'));
	assert.match(previewApi, /Array\.isArray\(response\) \? response : Array\.isArray\(response\?\.data\) \? response\.data : \[\]/);
	const generator = source('views/gen/gener/index.vue');
	assert.match(generator, /const previewFiles = \(await useGeneratorPreviewApi\(tableId\.value\)\) as unknown as Array<\{ templateVersion\?: string \}>;/);
	assert.match(generator, /const templateVersion = previewFiles\[0\]\?\.templateVersion;/);
	const preview = source('views/gen/table/preview.vue');
	assert.match(preview, /const files = Array\.isArray\(res\) \? res : Array\.isArray\(res\?\.data\) \? res\.data : \[\];/);
	assert.doesNotMatch(preview, /previewCodegen\.value = res;/);
	assert.match(preview, /if \(files\.length > 0\)/);
	assert.match(preview, /useMessage\(\)\.error\(/);
});

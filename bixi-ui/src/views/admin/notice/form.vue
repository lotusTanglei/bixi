<template>
	<div class="sys-notice-dialog-container">
		<el-dialog :close-on-click-modal="false" :title="dataForm.id ? t('common.editBtn') : t('common.addBtn')" draggable v-model="visible">
			<el-form :model="dataForm" :rules="dataRules" label-width="90px" ref="dataFormRef" v-loading="loading">
				<el-row :gutter="20">
					<el-col :span="24" class="mb20">
						<el-form-item :label="t('notice.title')" prop="title">
							<el-input v-model="dataForm.title" :placeholder="t('notice.inputTitleTip')" clearable />
						</el-form-item>
					</el-col>
					<el-col :span="12" class="mb20">
						<el-form-item :label="t('notice.type')" prop="type">
							<el-select v-model="dataForm.type" :placeholder="t('notice.inputTypeTip')" clearable class="w100">
								<el-option label="通知" value="0" />
								<el-option label="公告" value="1" />
								<el-option label="私信" value="2" />
							</el-select>
						</el-form-item>
					</el-col>
					<el-col :span="12" class="mb20">
						<el-form-item :label="t('notice.priority')" prop="priority">
							<el-select v-model="dataForm.priority" :placeholder="t('notice.inputPriorityTip')" clearable class="w100">
								<el-option label="普通" value="0" />
								<el-option label="重要" value="1" />
								<el-option label="紧急" value="2" />
							</el-select>
						</el-form-item>
					</el-col>
					<el-col :span="12" class="mb20">
						<el-form-item label="投递渠道" prop="deliveryChannel">
							<el-select v-model="dataForm.deliveryChannel" class="w100">
								<el-option label="站内实时提醒" value="IN_APP" />
								<el-option label="邮件（HTTP provider）" value="EMAIL" />
								<el-option label="Webhook" value="WEBHOOK" />
								<el-option label="短信（未配置时失败关闭）" value="SMS" />
								<el-option label="微信（未配置时失败关闭）" value="WECHAT" />
							</el-select>
						</el-form-item>
					</el-col>
					<el-col :span="24" class="mb20">
						<el-form-item label="发送范围" prop="targetType">
							<el-radio-group v-model="dataForm.targetType" :disabled="!!dataForm.id" @change="handleTargetTypeChange">
								<el-radio label="0">全体成员</el-radio>
								<el-radio label="1">按部门</el-radio>
								<el-radio label="2">按角色</el-radio>
								<el-radio label="3">指定用户</el-radio>
							</el-radio-group>
							<span v-if="dataForm.id" class="ml10" style="font-size: 12px; color: var(--el-text-color-secondary)">发送范围在创建后不可修改</span>
						</el-form-item>
					</el-col>
					<el-col :span="24" class="mb20" v-if="dataForm.targetType && dataForm.targetType != '0'">
						<el-form-item label="选择对象" prop="targetIds">
							<el-tree-select
								v-if="dataForm.targetType == '1'"
								v-model="targetIdsArray"
								:data="deptData"
								:props="{ label: 'name', value: 'id', children: 'children' }"
								multiple
								show-checkbox
								check-strictly
								class="w100"
							/>
							<el-select
								v-if="dataForm.targetType == '2'"
								v-model="targetIdsArray"
								multiple
								class="w100"
							>
								<el-option
									v-for="item in roleData"
									:key="item.id"
									:label="item.name"
									:value="item.id"
								/>
							</el-select>
							<el-select
								v-if="dataForm.targetType == '3'"
								v-model="targetIdsArray"
								multiple
								filterable
								class="w100"
							>
								<el-option
									v-for="item in userData"
									:key="item.id"
									:label="item.username"
									:value="item.id"
								/>
							</el-select>
						</el-form-item>
					</el-col>
					<el-col :span="24" class="mb20">
						<el-form-item :label="t('notice.content')" prop="content">
							<el-input type="textarea" v-model="dataForm.content" :placeholder="t('notice.inputContentTip')" :rows="5" />
						</el-form-item>
					</el-col>
					<el-col :span="24" class="mb20">
						<el-form-item :label="t('notice.remark')" prop="remark">
							<el-input type="textarea" v-model="dataForm.remark" placeholder="请输入备注" :rows="3" />
						</el-form-item>
					</el-col>
				</el-row>
			</el-form>
			<template #footer>
				<span class="dialog-footer">
					<el-button @click="visible = false">{{ t('common.cancelButtonText') }}</el-button>
					<el-button @click="onSubmit" type="primary" :disabled="loading">{{ t('common.confirmButtonText') }}</el-button>
				</span>
			</template>
		</el-dialog>
	</div>
</template>

<script lang="ts" setup name="sysNoticeDialog">
import { addObj, getObj, putObj } from '/@/api/admin/notice';
import { deptTree } from '/@/api/admin/dept';
import { list as getRoleList } from '/@/api/admin/role';
import { userOptions } from '/@/api/admin/user';
import { useMessage } from '/@/hooks/message';
import { useI18n } from 'vue-i18n';

const { t } = useI18n();
const emit = defineEmits(['refresh']);

const dataFormRef = ref();
const visible = ref(false);
const loading = ref(false);

const targetIdsArray = ref<string[]>([]);
const deptData = ref<any[]>([]);
const roleData = ref<any[]>([]);
const userData = ref<any[]>([]);

const emptyNoticeForm = () => ({
	id: '',
	title: '',
	content: '',
	type: '0',
	priority: '0',
	deliveryChannel: 'IN_APP',
	status: '0',
	remark: '',
	targetType: '0',
	targetIds: '',
});
const dataForm = reactive(emptyNoticeForm());

const dataRules = ref({
	title: [{ required: true, message: '请输入标题', trigger: 'blur' }],
	type: [{ required: true, message: '请选择类型', trigger: 'change' }],
});

// 获取部门数据
const getDeptData = async () => {
	try {
		const { data } = await deptTree();
		deptData.value = data;
	} catch (err: any) {
		// ignore
	}
};

// 获取角色数据
const getRoleData = async () => {
	try {
		const { data } = await getRoleList();
		roleData.value = data;
	} catch (err: any) {
		// ignore
	}
};

// 获取用户数据
const getUserData = async () => {
	try {
		const { data } = await userOptions();
		userData.value = data;
	} catch (err: any) {
		userData.value = [];
		useMessage().error(err.msg || '加载用户选项失败');
	}
};

const openDialog = async (id: string) => {
	visible.value = true;
	Object.assign(dataForm, emptyNoticeForm());
	targetIdsArray.value = [];

	// 加载基础数据
	getDeptData();
	getRoleData();
	getUserData();

	nextTick(() => {
		dataFormRef.value?.resetFields();
	});

	if (id) {
		dataForm.id = id;
		// 收件人是按创建时的目标解析生成的，不保留原始 targetType/targetIds；
		// 编辑时仅修改正文，提交前清空目标字段，避免被误当成“全体成员”重建收件人。
		dataForm.targetType = '';
		await getDetail(id);
	}
};

// 切换发送范围时清空上一种类型的已选目标，避免把旧 ID 按新类型提交
const handleTargetTypeChange = () => {
	targetIdsArray.value = [];
	dataForm.targetIds = '';
};

const getDetail = async (id: string) => {
	loading.value = true;
	try {
		const { data } = await getObj(id);
		Object.assign(dataForm, data);
		if (dataForm.targetIds) {
			targetIdsArray.value = dataForm.targetIds.split(',');
		} else {
			targetIdsArray.value = [];
		}
	} catch (err: any) {
		useMessage().error(err.msg);
	} finally {
		loading.value = false;
	}
};

const onSubmit = async () => {
	const valid = await dataFormRef.value.validate().catch(() => {});
	if (!valid) return;

	// 处理targetIds
	if (dataForm.id) {
		dataForm.targetType = '';
		dataForm.targetIds = '';
	} else if (dataForm.targetType !== '0') {
		dataForm.targetIds = targetIdsArray.value.join(',');
	} else {
		dataForm.targetIds = '';
	}

	loading.value = true;
	try {
		if (dataForm.id) {
			await putObj(dataForm);
			useMessage().success(t('common.editSuccessText'));
		} else {
			await addObj(dataForm);
			useMessage().success(t('common.addSuccessText'));
		}
		visible.value = false;
		emit('refresh');
	} catch (err: any) {
		useMessage().error(err.msg);
	} finally {
		loading.value = false;
	}
};

defineExpose({
	openDialog,
});
</script>

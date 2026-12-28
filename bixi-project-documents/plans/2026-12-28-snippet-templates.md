# bixi 片段模板（对应《编码与文档留存规范》2026-12-28 最终版）

> 用途：写新功能时直接复制片段，替换占位符，按注释补齐。不是示例工程，不保证可直接编译。
>
> 占位符：`Xxx` = 类名（大驼峰）、`xxx` = 小写片段（路径/表名/权限前缀）、`<域>` = 业务域名（如 `upms`）。
>
> 路径为 S1 重构后的目标路径；当前仓库中对应位置见每节「现状路径」。规范条款号指最终版第 2 节。

---

## 1. 后端一屏示例

对应条款：2.1.2 / 2.1.6 / 2.2.1 / 2.2.2 / 2.2.4 / 2.3.1–2.3.4 / 2.4.1–2.4.5。

文件清单（以 `bixi-module/bixi-<域>-biz` 为例，现状路径 `bixi-module/bixi-upms-biz/src/main/java/com/lotus/bixi/upms/demo/`）：

```text
com/lotus/bixi/<域>/xxx/
├── constant/XxxPermissions.java
├── controller/XxxController.java
├── service/XxxService.java
├── service/impl/XxxServiceImpl.java
├── mapper/XxxMapper.java
├── entity/Xxx.java
├── dto/XxxDTO.java
├── dto/XxxQuery.java
└── dto/XxxVO.java
```

### 1.1 权限常量（2.2.2：不写裸字符串）

```java
package com.lotus.bixi.upms.xxx.constant;

/**
 * Xxx 权限串，必须与 sql/migrations 中的菜单种子、前端 v-auth 完全一致。
 */
public final class XxxPermissions {

    public static final String VIEW = "xxx_record_view";
    public static final String ADD = "xxx_record_add";
    public static final String EDIT = "xxx_record_edit";
    public static final String DEL = "xxx_record_del";

    private XxxPermissions() {
    }
}
```

### 1.2 Controller（`controller/XxxController.java`）

```java
package com.lotus.bixi.upms.xxx.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lotus.bixi.common.core.util.R;
import com.lotus.bixi.common.log.annotation.SysLog;
import com.lotus.bixi.common.security.annotation.HasPermission;
import com.lotus.bixi.upms.xxx.constant.XxxPermissions;
import com.lotus.bixi.upms.xxx.dto.XxxDTO;
import com.lotus.bixi.upms.xxx.dto.XxxQuery;
import com.lotus.bixi.upms.xxx.dto.XxxVO;
import com.lotus.bixi.upms.xxx.entity.Xxx;
import com.lotus.bixi.upms.xxx.service.XxxService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/xxx/record")
@Tag(description = "xxxRecord", name = "Xxx 记录管理")
@SecurityRequirement(name = HttpHeaders.AUTHORIZATION)
public class XxxController {

    private final XxxService xxxService;

    @GetMapping("/page")
    @Operation(summary = "分页查询 Xxx 记录")
    @HasPermission(XxxPermissions.VIEW)
    public R<Page<XxxVO>> page(@ParameterObject Page<Xxx> page,
                               @ParameterObject XxxQuery query) {
        return R.ok(xxxService.pageRecords(page, query));
    }

    @GetMapping("/details/{id}")
    @Operation(summary = "查询 Xxx 记录详情")
    @HasPermission(XxxPermissions.VIEW)
    public R<XxxVO> details(@PathVariable Long id) {
        return R.ok(xxxService.details(id));
    }

    @PostMapping
    @Operation(summary = "新增 Xxx 记录")
    @SysLog("新增Xxx记录")
    @HasPermission(XxxPermissions.ADD)
    public R<Boolean> save(@Valid @RequestBody XxxDTO dto) {
        return R.ok(xxxService.create(dto));
    }

    @PutMapping
    @Operation(summary = "修改 Xxx 记录")
    @SysLog("修改Xxx记录")
    @HasPermission(XxxPermissions.EDIT)
    public R<Boolean> update(@Valid @RequestBody XxxDTO dto) {
        return R.ok(xxxService.update(dto));
    }

    @DeleteMapping
    @Operation(summary = "删除 Xxx 记录")
    @SysLog("删除Xxx记录")
    @HasPermission(XxxPermissions.DEL)
    public R<Boolean> delete(@RequestBody List<Long> ids) {
        return R.ok(xxxService.removeByIds(ids));
    }

}
```

要点：读接口 `@HasPermission(VIEW)`，写接口额外 `@SysLog("动作+资源")`；标题不拼变量（2.2.4）。Controller 不写 `try-catch`（2.3.4）。

### 1.3 Service 接口（`service/XxxService.java`）

```java
package com.lotus.bixi.upms.xxx.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import com.lotus.bixi.upms.xxx.dto.XxxDTO;
import com.lotus.bixi.upms.xxx.dto.XxxQuery;
import com.lotus.bixi.upms.xxx.dto.XxxVO;
import com.lotus.bixi.upms.xxx.entity.Xxx;

public interface XxxService extends IService<Xxx> {

    Page<XxxVO> pageRecords(Page<Xxx> page, XxxQuery query);

    XxxVO details(Long id);

    boolean create(XxxDTO dto);

    boolean update(XxxDTO dto);

}
```

### 1.4 Impl（`service/impl/XxxServiceImpl.java`）

```java
package com.lotus.bixi.upms.xxx.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.lotus.bixi.upms.xxx.dto.XxxDTO;
import com.lotus.bixi.upms.xxx.dto.XxxQuery;
import com.lotus.bixi.upms.xxx.dto.XxxVO;
import com.lotus.bixi.upms.xxx.entity.Xxx;
import com.lotus.bixi.upms.xxx.mapper.XxxMapper;
import com.lotus.bixi.upms.xxx.service.XxxService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class XxxServiceImpl extends ServiceImpl<XxxMapper, Xxx> implements XxxService {

    @Override
    public Page<XxxVO> pageRecords(Page<Xxx> page, XxxQuery query) {
        LambdaQueryWrapper<Xxx> wrapper = Wrappers.lambdaQuery();
        wrapper.like(StrUtil.isNotBlank(query.getTitle()), Xxx::getTitle, query.getTitle())
                .eq(StrUtil.isNotBlank(query.getStatus()), Xxx::getStatus, query.getStatus())
                .orderByDesc(Xxx::getCreateTime);
        Page<Xxx> result = page(page, wrapper);
        Page<XxxVO> voPage = new Page<>(result.getCurrent(), result.getSize(), result.getTotal());
        voPage.setRecords(result.getRecords().stream().map(this::toVo).toList());
        return voPage;
    }

    @Override
    public XxxVO details(Long id) {
        return toVo(getById(id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean create(XxxDTO dto) {
        Xxx entity = new Xxx();
        BeanUtil.copyProperties(dto, entity);
        return save(entity);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean update(XxxDTO dto) {
        Xxx entity = new Xxx();
        BeanUtil.copyProperties(dto, entity);
        return updateById(entity);
    }

    private XxxVO toVo(Xxx entity) {
        if (entity == null) {
            return null;
        }
        XxxVO vo = new XxxVO();
        BeanUtil.copyProperties(entity, vo);
        return vo;
    }

}
```

要点：事务在 impl（2.1.6）；可选条件用条件重载，禁止恒真/恒假（2.4.2）；实体不外泄，出参走 VO（2.4.3）。

### 1.5 Mapper（`mapper/XxxMapper.java`）

```java
package com.lotus.bixi.upms.xxx.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lotus.bixi.upms.xxx.entity.Xxx;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface XxxMapper extends BaseMapper<Xxx> {
}
```

复杂查询才加方法，SQL 写 XML（`src/main/resources/mapper/XxxMapper.xml`）或 `@Select`；不在 Service 里拼字符串 SQL。

### 1.6 Entity（`entity/Xxx.java`）

```java
package com.lotus.bixi.upms.xxx.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lotus.bixi.common.mybatis.base.BaseEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@TableName("biz_xxx_record")
@EqualsAndHashCode(callSuper = true)
@Schema(description = "Xxx 记录")
public class Xxx extends BaseEntity<Xxx> {

    @NotBlank(message = "标题不能为空")
    @Size(max = 120, message = "标题不能超过120个字符")
    @Schema(description = "标题")
    private String title;

    @NotBlank(message = "状态不能为空")
    @Pattern(regexp = "TODO|DONE", message = "状态必须是TODO或DONE")
    @Schema(description = "状态：TODO、DONE")
    private String status;

}
```

要点：`BaseEntity` 已含 `id / create_* / update_* / del_flag / tenant_id`，不重复声明；校验消息中文（2.4.1）。

### 1.7 DTO / Query / VO（`dto/`）

```java
// dto/XxxDTO.java —— 写操作入参
@Data
@Schema(description = "Xxx 记录写入参数")
public class XxxDTO {

    @Schema(description = "主键，修改时必填")
    private Long id;

    @NotBlank(message = "标题不能为空")
    @Size(max = 120, message = "标题不能超过120个字符")
    private String title;

    @NotBlank(message = "状态不能为空")
    @Pattern(regexp = "TODO|DONE", message = "状态必须是TODO或DONE")
    private String status;

}
```

```java
// dto/XxxQuery.java —— 查询条件，不复用 Entity
@Data
@Schema(description = "Xxx 记录查询条件")
public class XxxQuery {

    @Schema(description = "标题")
    private String title;

    @Schema(description = "状态")
    private String status;

}
```

```java
// dto/XxxVO.java —— 出参，只读
@Data
@Schema(description = "Xxx 记录")
public class XxxVO {

    @Schema(description = "主键")
    private Long id;

    @Schema(description = "标题")
    private String title;

    @Schema(description = "状态")
    private String status;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

}
```

---

## 2. 前端最小闭环

对应条款：2.5.1–2.5.10。

文件清单（现状参考 `bixi-ui/src/{api/demo/task.ts,views/demo/task/{index.vue,form.vue},hooks/table.ts}`）：

```text
src/api/<域>/xxx.ts
src/views/<域>/xxx/index.vue
src/views/<域>/xxx/form.vue
src/hooks/useXxx.ts
bixi-ui/tests/xxx-hook.test.mjs
```

### 2.1 API 模块（`src/api/<域>/xxx.ts`）

```ts
import request from '/@/utils/request';

export interface XxxForm {
	id?: string;
	title: string;
	status: 'TODO' | 'DONE';
}

export function fetchList(query?: Record<string, unknown>) {
	return request({
		url: '/admin/xxx/record/page',
		method: 'get',
		params: query,
	});
}

export function getObj(id: string) {
	return request({
		url: `/admin/xxx/record/details/${id}`,
		method: 'get',
	});
}

export function addObj(data: XxxForm) {
	return request({
		url: '/admin/xxx/record',
		method: 'post',
		data,
	});
}

export function putObj(data: XxxForm) {
	return request({
		url: '/admin/xxx/record',
		method: 'put',
		data,
	});
}

export function delObj(ids: string[]) {
	return request({
		url: '/admin/xxx/record',
		method: 'delete',
		data: ids,
	});
}
```

`/admin` 前缀只出现在这里，部署差异由网关/Nginx 负责（2.5.1）。

### 2.2 列表页（`src/views/<域>/xxx/index.vue`）

```vue
<template>
	<div class="layout-padding">
		<div class="layout-padding-auto layout-padding-view">
			<el-form v-show="showSearch" ref="queryRef" :inline="true" :model="state.queryForm" @keyup.enter="getDataList">
				<el-form-item label="标题" prop="title">
					<el-input v-model="state.queryForm.title" clearable placeholder="输入标题" />
				</el-form-item>
				<el-form-item label="状态" prop="status">
					<el-select v-model="state.queryForm.status" clearable placeholder="全部" style="width: 140px">
						<el-option label="待处理" value="TODO" />
						<el-option label="已完成" value="DONE" />
					</el-select>
				</el-form-item>
				<el-form-item>
					<el-button icon="Search" type="primary" @click="getDataList">查询</el-button>
					<el-button icon="Refresh" @click="resetQuery">重置</el-button>
				</el-form-item>
			</el-form>

			<el-row class="mb8">
				<el-button v-auth="'xxx_record_add'" icon="FolderAdd" type="primary" @click="formDialogRef.openDialog()">新增</el-button>
				<el-button v-auth="'xxx_record_del'" :disabled="multiple" icon="Delete" plain type="danger" @click="handleDelete(selectIds)">删除</el-button>
				<right-toolbar v-model:showSearch="showSearch" style="margin-left: auto" @queryTable="getDataList" />
			</el-row>

			<el-table
				v-loading="state.loading"
				:data="state.dataList"
				border
				:cell-style="tableStyle?.cellStyle"
				:header-cell-style="tableStyle?.headerCellStyle"
				@selection-change="handleSelectionChange"
			>
				<el-table-column align="center" type="selection" width="44" />
				<el-table-column label="标题" min-width="190" prop="title" show-overflow-tooltip />
				<el-table-column align="center" label="状态" width="110" prop="status" />
				<el-table-column align="center" label="创建时间" width="170" prop="createTime" />
				<el-table-column align="center" fixed="right" label="操作" width="170">
					<template #default="scope">
						<el-button v-auth="'xxx_record_edit'" icon="EditPen" text type="primary" @click="formDialogRef.openDialog(scope.row.id)">编辑</el-button>
						<el-button v-auth="'xxx_record_del'" icon="Delete" text type="danger" @click="handleDelete([scope.row.id])">删除</el-button>
					</template>
				</el-table-column>
			</el-table>

			<pagination v-bind="state.pagination" @current-change="currentChangeHandle" @size-change="sizeChangeHandle" />
		</div>

		<form-dialog ref="formDialogRef" @refresh="getDataList" />
	</div>
</template>

<script lang="ts" name="xxxRecord" setup>
import { delObj, fetchList } from '/@/api/<域>/xxx';
import { BasicTableProps, useTable } from '/@/hooks/table';
import { useMessage, useMessageBox } from '/@/hooks/message';

const FormDialog = defineAsyncComponent(() => import('./form.vue'));

const formDialogRef = ref();
const queryRef = ref();
const showSearch = ref(true);
const selectIds = ref<string[]>([]);
const multiple = computed(() => selectIds.value.length === 0);

const state = reactive<BasicTableProps>({
	queryForm: {},
	pageList: fetchList,
});

const { getDataList, currentChangeHandle, sizeChangeHandle, tableStyle } = useTable(state);

const resetQuery = () => {
	queryRef.value?.resetFields();
	getDataList();
};

const handleSelectionChange = (rows: Array<{ id: string }>) => {
	selectIds.value = rows.map(({ id }) => id);
};

const handleDelete = async (ids: string[]) => {
	try {
		await useMessageBox().confirm('确认删除选中的记录吗？');
		await delObj(ids);
		useMessage().success('删除成功');
		selectIds.value = [];
		getDataList();
	} catch (error: any) {
		if (error?.msg) useMessage().error(error.msg);
	}
};
</script>
```

要点：`useTable` 统一分页与 loading（2.5.6）；表格列 `min-width`、操作列 `fixed="right"`（2.5.7）；按钮 `v-auth` 值与后端常量逐字一致（2.5.9）。

### 2.3 表单弹窗（`src/views/<域>/xxx/form.vue`）

```vue
<template>
	<el-dialog v-model="visible" :close-on-click-modal="false" :title="form.id ? '编辑记录' : '新增记录'" width="min(560px, 92vw)">
		<el-form ref="dataFormRef" v-loading="loading" :model="form" :rules="dataRules" label-width="90px">
			<el-form-item label="标题" prop="title">
				<el-input v-model="form.title" maxlength="120" placeholder="输入标题" show-word-limit />
			</el-form-item>
			<el-form-item label="状态" prop="status">
				<el-select v-model="form.status" style="width: 100%">
					<el-option label="待处理" value="TODO" />
					<el-option label="已完成" value="DONE" />
				</el-select>
			</el-form-item>
		</el-form>

		<template #footer>
			<el-button @click="visible = false">取消</el-button>
			<el-button :loading="loading" type="primary" @click="onSubmit">确认</el-button>
		</template>
	</el-dialog>
</template>

<script lang="ts" name="xxxRecordDialog" setup>
import { addObj, getObj, putObj, XxxForm } from '/@/api/<域>/xxx';
import { useMessage } from '/@/hooks/message';
import { buildXxxPayload } from '/@/hooks/useXxx';

const emit = defineEmits(['refresh']);

const dataFormRef = ref();
const visible = ref(false);
const loading = ref(false);

const emptyForm = (): XxxForm => ({ id: '', title: '', status: 'TODO' });
const form = reactive<XxxForm>(emptyForm());

const dataRules = {
	title: [{ required: true, message: '标题不能为空', trigger: 'blur' }],
	status: [{ required: true, message: '请选择状态', trigger: 'change' }],
};

const openDialog = async (id?: string) => {
	Object.assign(form, emptyForm());
	visible.value = true;
	await nextTick();
	dataFormRef.value?.clearValidate();
	if (!id) return;
	try {
		loading.value = true;
		const response = await getObj(id);
		Object.assign(form, response.data);
	} catch (error: any) {
		useMessage().error(error.msg || '加载记录失败');
	} finally {
		loading.value = false;
	}
};

const onSubmit = async () => {
	const valid = await dataFormRef.value?.validate().catch(() => false);
	if (!valid) return;
	try {
		loading.value = true;
		if (form.id) {
			await putObj({ ...form });
		} else {
			await addObj(buildXxxPayload(form));
		}
		useMessage().success(form.id ? '修改成功' : '新增成功');
		visible.value = false;
		emit('refresh');
	} catch (error: any) {
		useMessage().error(error.msg || '保存失败');
	} finally {
		loading.value = false;
	}
};

defineExpose({ openDialog });
</script>
```

要点：`rules` + 提交中禁用 + 失败提示（2.5.8）；弹窗由列表页 `defineAsyncComponent` 懒加载（2.5.2）。

### 2.4 Hook（`src/hooks/useXxx.ts`）

```ts
import { XxxForm } from '/@/api/<域>/xxx';

/**
 * 组装新增入参：去掉空主键，避免后端把新增当更新。
 * 纯函数，便于 bixi-ui/tests 直接断言。
 */
export function buildXxxPayload(form: XxxForm): Omit<XxxForm, 'id'> {
	const { id, ...payload } = form;
	return payload;
}
```

跨页面复用的逻辑才进 `src/hooks`，并补测试（2.5.4）；单页面私有逻辑留在页面内。

### 2.5 测试（`bixi-ui/tests/xxx-hook.test.mjs`）

```js
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { resolve } from 'node:path';
import { runInNewContext } from 'node:vm';
import test from 'node:test';

const require = createRequire(import.meta.url);
const ts = require('typescript');
const source = readFileSync(resolve(import.meta.dirname, '../src/hooks/useXxx.ts'), 'utf8');
const compiled = ts.transpileModule(source, { compilerOptions: { module: ts.ModuleKind.CommonJS } }).outputText;

function loadHook() {
	const exports = {};
	runInNewContext(compiled, { exports, require: () => ({}) });
	return exports;
}

test('新增时剔除空主键', () => {
	const { buildXxxPayload } = loadHook();
	const payload = buildXxxPayload({ id: '', title: '示例', status: 'TODO' });
	assert.equal('id' in payload, false);
	assert.equal(payload.title, '示例');
});

test('保留合法字段', () => {
	const { buildXxxPayload } = loadHook();
	const payload = buildXxxPayload({ id: '1', title: '示例', status: 'DONE' });
	assert.deepEqual(payload, { title: '示例', status: 'DONE' });
});
```

运行：`cd bixi-ui && node --test tests/xxx-hook.test.mjs`；随 `make frontend-ci` 一起跑（该目标已包含 `bixi-ui/tests/*.mjs`）。

---

## 3. SQL / Flyway 变更示例

对应条款：2.6.1–2.6.12。目录 `sql/migrations/`，命名 `V<n>__<snake_case>.sql`，序号连续不复用。

> 说明：Flyway 每个版本只执行一次，不需要 `information_schema` 守卫；需要先修数据再改结构时，顺序语句写在同一版本文件内。已经在任何库执行过的文件不得再改（checksum 会失败）。

### 3.1 加字段（`V5__add_xxx_record_audit_remark.sql`）

```sql
-- V5：Xxx 记录增加审批备注
SET NAMES utf8mb4;

ALTER TABLE biz_xxx_record
    ADD COLUMN audit_remark VARCHAR(500) DEFAULT NULL COMMENT '审批备注' AFTER status;
```

只新增版本，不回改 `V1__schema.sql`：新库同样从 V1 顺序执行到 V5，最终结构一致；回改已执行文件会让 checksum 校验失败（2.6.3）。同步改 Entity 与 VO，表清单由脚本从迁移生成（S3 落地后）。

### 3.2 加索引（`V6__add_xxx_record_tenant_status_index.sql`）

```sql
-- V6：Xxx 记录按租户 + 状态过滤
SET NAMES utf8mb4;

CREATE INDEX idx_xxx_record_tenant_status ON biz_xxx_record (tenant_id, status, del_flag);
```

索引单独版本文件（2.6.12），不塞进建表或业务迁移；唯一键/外键/CHECK 另起版本，不在索引文件里混。

### 3.3 加种子（`V7__seed_xxx_record_menu.sql`）

```sql
-- V7：Xxx 记录菜单与四个按钮权限
-- id 段按模块预留（示例 5100–5105），新增前先确认基线未占用。
SET NAMES utf8mb4;

INSERT INTO sys_menu (id, name, en_name, permission, path, parent_id, icon, visible, sn, keep_alive, embedded, type, create_by, update_by, create_time, update_time, del_flag, status, data_status, tenant_id, remark)
VALUES (5100, 'Xxx记录', 'xxxRecord', NULL, '/xxx/record/index', 5000, 'ele-Checked', '1', 10, '1', '0', '0', NULL, NULL, '2026-12-28 00:00:00', NULL, '0', '0', '0', NULL, 'Xxx 记录管理');

INSERT INTO sys_menu (id, name, en_name, permission, path, parent_id, icon, visible, sn, keep_alive, embedded, type, create_by, update_by, create_time, update_time, del_flag, status, data_status, tenant_id, remark)
VALUES (5101, '记录查看', NULL, 'xxx_record_view', NULL, 5100, NULL, '0', 1, '0', '0', '1', NULL, NULL, '2026-12-28 00:00:00', NULL, '0', '0', '0', NULL, NULL);

INSERT INTO sys_menu (id, name, en_name, permission, path, parent_id, icon, visible, sn, keep_alive, embedded, type, create_by, update_by, create_time, update_time, del_flag, status, data_status, tenant_id, remark)
VALUES (5102, '记录新增', NULL, 'xxx_record_add', NULL, 5100, NULL, '0', 2, '0', '0', '1', NULL, NULL, '2026-12-28 00:00:00', NULL, '0', '0', '0', NULL, NULL);

INSERT INTO sys_menu (id, name, en_name, permission, path, parent_id, icon, visible, sn, keep_alive, embedded, type, create_by, update_by, create_time, update_time, del_flag, status, data_status, tenant_id, remark)
VALUES (5103, '记录修改', NULL, 'xxx_record_edit', NULL, 5100, NULL, '0', 3, '0', '0', '1', NULL, NULL, '2026-12-28 00:00:00', NULL, '0', '0', '0', NULL, NULL);

INSERT INTO sys_menu (id, name, en_name, permission, path, parent_id, icon, visible, sn, keep_alive, embedded, type, create_by, update_by, create_time, update_time, del_flag, status, data_status, tenant_id, remark)
VALUES (5104, '记录删除', NULL, 'xxx_record_del', NULL, 5100, NULL, '0', 4, '0', '0', '1', NULL, NULL, '2026-12-28 00:00:00', NULL, '0', '0', '0', NULL, NULL);

INSERT INTO sys_role_menu (role_id, menu_id, create_time) VALUES (1, 5100, '2026-12-28 00:00:00');
INSERT INTO sys_role_menu (role_id, menu_id, create_time) VALUES (1, 5101, '2026-12-28 00:00:00');
INSERT INTO sys_role_menu (role_id, menu_id, create_time) VALUES (1, 5102, '2026-12-28 00:00:00');
INSERT INTO sys_role_menu (role_id, menu_id, create_time) VALUES (1, 5103, '2026-12-28 00:00:00');
INSERT INTO sys_role_menu (role_id, menu_id, create_time) VALUES (1, 5104, '2026-12-28 00:00:00');
```

三个一致性检查点：权限串 = 后端 `XxxPermissions` = 前端 `v-auth`（2.2.2 / 2.5.9）；`path` = 前端 `src/views/<域>/xxx/index.vue`；同一批菜单也要进 `V2__seed.sql`，保证新库与增量结果一致（2.6.9）。

### 3.4 新增表（单独版本，`V8__create_xxx_record.sql`）

```sql
-- V8：Xxx 记录主表
SET NAMES utf8mb4;

CREATE TABLE `biz_xxx_record` (
    `id`          BIGINT       NOT NULL COMMENT '主键ID',
    `title`       VARCHAR(120) NOT NULL COMMENT '标题',
    `status`      CHAR(1)      NOT NULL DEFAULT '0' COMMENT '状态',
    `tenant_id`   BIGINT       DEFAULT NULL COMMENT '租户ID',
    `create_by`   BIGINT       DEFAULT NULL COMMENT '创建人',
    `update_by`   BIGINT       DEFAULT NULL COMMENT '修改人',
    `create_time` DATETIME     DEFAULT NULL COMMENT '创建时间',
    `update_time` DATETIME     DEFAULT NULL COMMENT '更新时间',
    `del_flag`    CHAR(1)      DEFAULT '0' COMMENT '删除标志（0正常 1删除）',
    `remark`      VARCHAR(500) DEFAULT NULL COMMENT '备注',
    PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = 'Xxx 记录表';
```

---

## 4. AI 协作

对应条款：4.1–4.4。

### 4.1 分支与 commit trailer（4.2 / 4.3）

```text
分支：ai/<topic>  或  trae/<topic>        例：ai/xxx-record-crud
禁止：直接 push main、--force、--no-verify
```

```text
feat(upms): add xxx record crud endpoint

Why: 补齐 Xxx 记录的新增/修改/删除与菜单权限。
Scope: bixi-upms-biz/xxx/*、bixi-ui/src/{api,views}/xxx/*、sql/migrations/V5–V7。
Contract: 新增 /xxx/record 相关接口，无破坏性变更。
SQL: V5 加字段、V6 加索引、V7 菜单种子。
Evidence: docs/evidence/20261228-xxx-record/

AI-Assisted: Trae (DeepSeek-V4.1-Flash)
Reviewed-By: <Git 用户名>
```

### 4.2 改动包模板（4.1，四段缺一不算完成）

```markdown
## 变更说明
- 意图：<一句话>
- 范围：<模块 / 文件清单>
- 影响面：契约 [有/无]、SQL [V5–V7]、权限 [xxx_record_*]、前端路由 [有/无]
- 回滚：<revert 后是否需要回滚 SQL / 数据修复>

## 关键 diff
<只贴逻辑相关片段，≤200 行；格式化与生成代码给路径>

## 验证证据
| 命令 | 退出码 | 结果 |
| --- | ---: | --- |
| `make architecture-check` | 0 | passed |
| `make backend-cloud-ci` | 0 | BUILD SUCCESS |
| `make backend-single-ci` | 0 | BUILD SUCCESS |
| `make frontend-ci` | 0 | lint + build 通过 |
| `make verify-cloud` | 0 | 登录 / CRUD / 审计断言通过 |
| `make verify-single` | 0 | 同上 |

证据目录：`docs/evidence/20261228-xxx-record/`

## 未完成项
- [ ] <未验证的路径 / 依赖的环境 / 需人工判断的点>
```

### 4.3 Review 最低清单（4.2）

- 权限串三处一致：后端常量 = 菜单种子 = 前端 `v-auth`。
- 写接口都有 `@SysLog`，标题可断言。
- SQL 版本号连续、只增不改、`V1__schema.sql` 与迁移同步。
- cloud 与 single 证据都在；未跑项写明原因。
- 无密钥、无个人绝对路径、无范围外改动。

---

## 5. 文档模板

对应条款：3.2 / 3.3。

### 5.1 ADR（`docs/adr/0003-<标题>.md`）

```markdown
# ADR-0003：<决策标题>

## 状态

Accepted（2026-12-28）

## 背景

<问题是什么、为什么现在必须决定、有哪些约束>

## 决策

<一句话结论，然后 2–5 条具体做法>

## 后果

### 正面

- ...

### 负面

- ...

## 替代方案

- <方案 B>：不选的原因

## 参考

- 相关代码：`<文件路径>`
- 相关证据：`docs/evidence/<date>-<scope>/`
```

只记难回退的选择；实现细节不放 ADR。

### 5.2 计划（`docs/plans/YYYY-MM-DD-<主题>.md`）

```markdown
# <主题> 实施计划（YYYY-MM-DD）

> 状态：进行中 / 已完成 / 已废弃（写明被谁取代）

## 目标

<可验证的一句话结果>

## 范围

- 做：<模块 / 文件>
- 不做：<明确排除项，防止范围蔓延>

## 步骤

- [ ] 1. <步骤> — 验收：`<命令>`
- [ ] 2. <步骤> — 验收：`<命令>`

## 验收

| 命令 | 期望 |
| --- | --- |
| `make architecture-check` | 0 |
| `make verify-cloud` / `make verify-single` | 0，业务断言通过 |

## 风险与回滚

- 风险：<...>
- 回滚：<...>

## 证据

`docs/evidence/<YYYYMMDD>-<scope>/`
```

### 5.3 审计报告（`docs/audits/YYYY-MM-DD-<主题>-audit.md`）

````markdown
# <主题> 审计报告（YYYY-MM-DD）

## 审计范围

- 基线：分支 `<branch>`，commit `<sha>`，工作树 <clean / 有未提交改动>
- 输入：`<文件或目录列表>`

## 结论分级

| 编号 | 结论 | 文件:行号 | 证据 | 影响面 | 建议 | 责任角色 |
| --- | --- | --- | --- | --- | --- | --- |
| A-01 | 确认 | `path/File.java:42` | <命令输出 / 代码摘录> | 所有租户 | <修复方式> | 后端 |
| A-02 | 疑似 | `path/file.vue:88` | <依据> | 仅前端展示 | 待验证 | 前端 |
| A-03 | 待验证 | `sql/V5__x.sql` | <依据> | 存量库 | 需在一次性库复现 | 测试 |

## 未覆盖

- <未审计的部分与原因>

## 复现命令

```bash
<命令与退出码>
```
````

分级只能是「确认 / 疑似 / 待验证」三者之一；没有文件路径与证据的条目不进报告。

### 5.4 验收证据（`docs/evidence/<YYYYMMDD>-<scope>/README.md`）

```markdown
# <scope> 验收证据（YYYY-MM-DD）

## 基线

- 仓库：`bixi`，分支 `<branch>`，commit `<sha>`
- 工作树：`git status --short` 为 <空 / 列出文件>
- 环境：<cloud / single>，数据库 <一次性新库 / 卷名>

## 命令与结果

| 命令 | 退出码 | 结果 |
| --- | ---: | --- |
| `make architecture-check` | 0 | passed |
| `make backend-cloud-ci` | 0 | BUILD SUCCESS |
| `make backend-single-ci` | 0 | BUILD SUCCESS |
| `make frontend-ci` | 0 | passed |
| `make start-cloud && make verify-cloud` | 0 | 通过项见下 |
| `make start-single && make verify-single` | 0 | 通过项见下 |

## 通过项

- 登录 / token 刷新
- `<业务>` CRUD + 分页 + 详情
- 权限：`xxx_record_view/add/edit/del` 四个按钮
- 审计：`@SysLog` 写入 `sys_log`

## 未执行项

| 项 | 原因 |
| --- | --- |
| <浏览器尺寸矩阵> | <本轮不含> |

## 已知限制

- <例如：外部供应商未真实送达；某环境未覆盖>

## 原始输出

- `cloud-verify.txt`（关键输出摘录，全文不入库）
```

底线：不许只写"已通过"；必须有 commit、命令、退出码、输出摘录；未执行项显式列出（3.3）。

---

## 6. 片段与条款对照

| 片段 | 规范条款 |
| --- | --- |
| 1.1 权限常量 / 1.2 Controller | 2.1.2、2.2.1、2.2.2、2.2.4、2.3.4 |
| 1.3–1.4 Service / Impl | 2.1.6、2.4.2、2.4.3 |
| 1.5 Mapper / 1.6 Entity | 2.2.1、2.2.5、2.4.1 |
| 1.7 DTO / Query / VO | 2.4.1、2.4.3 |
| 2.1 API 模块 | 2.5.1 |
| 2.2 列表页 | 2.5.6、2.5.7、2.5.9 |
| 2.3 表单弹窗 | 2.5.2、2.5.8 |
| 2.4 Hook / 2.5 测试 | 2.5.4 |
| 3.x SQL 示例 | 2.6.1–2.6.12 |
| 4.x AI 协作 | 4.1–4.4 |
| 5.x 文档模板 | 3.2、3.3 |

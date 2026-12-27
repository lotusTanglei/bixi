package com.lotus.bixi.generator.service.impl;

import cn.hutool.core.text.NamingCase;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.conditions.query.LambdaQueryChainWrapper;
import com.lotus.bixi.common.mybatis.base.BaseEntity;
import com.lotus.bixi.generator.config.BixiGeneratorDefaultProperties;
import com.lotus.bixi.generator.entity.GenTable;
import com.lotus.bixi.generator.entity.GenTableColumn;
import com.lotus.bixi.generator.service.GenFieldTypeService;
import com.lotus.bixi.generator.service.GenGroupService;
import com.lotus.bixi.generator.service.GenTableColumnService;
import com.lotus.bixi.generator.service.GenTableService;
import com.lotus.bixi.generator.template.BuiltInTemplateCatalog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 生成入口必须拒绝缺少 BaseEntity 平台列的表，否则产物运行时会 Unknown column。
 */
class GeneratorPlatformColumnValidationTest {

	@TempDir
	Path projectRoot;

	@Test
	void everyBaseEntityColumnIsRequiredByTheGenerationEntryPoint() {
		List<String> platformColumns = Arrays.stream(BaseEntity.class.getDeclaredFields())
			.filter(field -> !Modifier.isStatic(field.getModifiers()))
			.map(field -> NamingCase.toUnderlineCase(field.getName()))
			.toList();

		assertThat(platformColumns).containsExactlyInAnyOrder("id", "create_by", "update_by",
			"create_time", "update_time", "del_flag", "status", "data_status", "tenant_id", "remark");

		for (String missing : platformColumns) {
			assertThatThrownBy(() -> generator(fieldsWithout(missing)).preview(1L))
				.as("缺少平台列 %s 必须被拒绝", missing)
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("平台必需列")
				.hasMessageContaining(missing)
				.hasMessageContaining("biz_inventory_item");
		}
	}

	@Test
	void aTableWithoutAnyColumnIsRejectedWithEveryMissingColumn() {
		assertThatThrownBy(() -> generator(List.of()).preview(1L))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("id, create_by, update_by, create_time, update_time, del_flag, status, "
				+ "data_status, tenant_id, remark");
	}

	@Test
	void aChildTableMissingPlatformColumnsIsRejectedWithItsOwnTableName() {
		GenTable table = table();
		table.setChildTableName("biz_inventory_item_detail");
		table.setMainField("id");
		table.setChildField("item_id");

		List<GenTableColumn> parent = platformAndBusinessFields();
		List<GenTableColumn> child = fieldsWithout("tenant_id", "remark");
		child.add(field("item_id", "itemId", "Long", false));

		assertThatThrownBy(() -> generator(table, parent, child).preview(1L))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("tenant_id, remark")
			.hasMessageContaining("biz_inventory_item_detail");
	}

	@Test
	void aTableWithEveryPlatformColumnGeneratesNormally() {
		List<Map<String, String>> preview = generator(platformAndBusinessFields()).preview(1L);

		assertThat(preview).isNotEmpty();
		assertThat(preview).extracting(entry -> entry.get("codePath"))
			.anyMatch(path -> path.startsWith("api/"))
			.anyMatch(path -> path.startsWith("biz/"))
			.anyMatch(path -> path.startsWith("ui/"));
	}

	@Test
	void parentChildTablesWithEveryPlatformColumnGenerateNormally() {
		GenTable table = table();
		table.setChildTableName("biz_inventory_item_detail");
		table.setMainField("id");
		table.setChildField("item_id");

		List<GenTableColumn> parent = platformAndBusinessFields();
		List<GenTableColumn> child = fieldsWithout("none");
		child.add(field("item_id", "itemId", "Long", false));

		assertThat(generator(table, parent, child).preview(1L)).isNotEmpty();
	}

	@SuppressWarnings("unchecked")
	private GeneratorServiceImpl generator(List<GenTableColumn> fields) {
		return generator(table(), fields, fields);
	}

	@SuppressWarnings("unchecked")
	private GeneratorServiceImpl generator(GenTable table, List<GenTableColumn> parentFields,
			List<GenTableColumn> childFields) {
		BixiGeneratorDefaultProperties properties = new BixiGeneratorDefaultProperties();
		properties.setProjectRoot(projectRoot.toString());
		properties.setApiPath("api");
		properties.setBackendPath("biz");
		properties.setFrontendPath("ui");
		properties.setAllowedOutputRoots(List.of("api", "biz", "ui", "bixi-project-documents/sql"));

		GenTableColumnService columns = mock(GenTableColumnService.class);
		LambdaQueryChainWrapper<GenTableColumn> query = mock(LambdaQueryChainWrapper.class, RETURNS_SELF);
		when(columns.lambdaQuery()).thenReturn(query);
		when(query.eq(any(SFunction.class), any())).thenReturn(query);
		when(query.orderByAsc(any(SFunction.class))).thenReturn(query);
		AtomicInteger calls = new AtomicInteger();
		when(query.list()).thenAnswer(ignored -> calls.getAndIncrement() == 0 ? parentFields : childFields);

		GenFieldTypeService fieldTypes = mock(GenFieldTypeService.class);
		when(fieldTypes.getPackageByTableId(any(), any())).thenReturn(Set.of());
		GenTableService tables = mock(GenTableService.class);
		when(tables.getById(1L)).thenReturn(table);

		return new GeneratorServiceImpl(properties, columns, fieldTypes, tables,
			mock(GenGroupService.class), new BuiltInTemplateCatalog());
	}

	private static GenTable table() {
		GenTable table = new GenTable();
		table.setId(1L);
		table.setDsName("master");
		table.setDbType("MySQL");
		table.setTableName("biz_inventory_item");
		table.setClassName("InventoryItem");
		table.setTableComment("库存物料");
		table.setPackageName("com.lotus.bixi");
		table.setVersion("1.0.0");
		table.setModuleName("inventory");
		table.setFunctionName("inventoryItem");
		table.setFormLayout(2);
		table.setStyle(BuiltInTemplateCatalog.DEFAULT_GROUP_ID);
		table.setAuthor("bixi");
		return table;
	}

	private static List<GenTableColumn> platformAndBusinessFields() {
		List<GenTableColumn> fields = fieldsWithout("none");
		fields.add(field("item_name", "itemName", "String", false));
		return fields;
	}

	private static List<GenTableColumn> fieldsWithout(String... excluded) {
		Set<String> skip = Set.of(excluded);
		List<GenTableColumn> fields = new ArrayList<>();
		if (!skip.contains("id")) fields.add(field("id", "id", "Long", true));
		if (!skip.contains("create_by")) fields.add(field("create_by", "createBy", "Long", false));
		if (!skip.contains("update_by")) fields.add(field("update_by", "updateBy", "Long", false));
		if (!skip.contains("create_time")) fields.add(field("create_time", "createTime", "LocalDateTime", false));
		if (!skip.contains("update_time")) fields.add(field("update_time", "updateTime", "LocalDateTime", false));
		if (!skip.contains("del_flag")) fields.add(field("del_flag", "delFlag", "String", false));
		if (!skip.contains("status")) fields.add(field("status", "status", "String", false));
		if (!skip.contains("data_status")) fields.add(field("data_status", "dataStatus", "String", false));
		if (!skip.contains("tenant_id")) fields.add(field("tenant_id", "tenantId", "Long", false));
		if (!skip.contains("remark")) fields.add(field("remark", "remark", "String", false));
		return fields;
	}

	private static GenTableColumn field(String name, String attrName, String attrType, boolean primary) {
		GenTableColumn field = new GenTableColumn();
		field.setFieldName(name);
		field.setAttrName(attrName);
		field.setAttrType(attrType);
		field.setFieldComment(name);
		field.setPrimaryPk(primary ? "1" : "0");
		field.setFormItem("0");
		field.setGridItem("0");
		field.setQueryItem("0");
		field.setQueryType("=");
		field.setFormType("text");
		return field;
	}

}

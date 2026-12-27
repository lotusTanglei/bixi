package com.lotus.bixi.common.mybatis.plugins;

import com.lotus.bixi.common.core.context.TenantContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BixiTenantLineHandlerTest {

	private final BixiTenantLineHandler handler = new BixiTenantLineHandler();

	@AfterEach
	void clear() {
		TenantContextHolder.clear();
	}

	@Test
	void requiresTenantForBusinessTables() {
		assertThatThrownBy(handler::getTenantId).isInstanceOf(RuntimeException.class);
		assertThat(handler.ignoreTable("sys_tenant")).isTrue();
		assertThat(handler.ignoreTable("sys_user")).isFalse();
	}

	@Test
	void generatorMetadataTablesAreTenantScoped() {
		assertThat(handler.ignoreTable("gen_table")).isFalse();
		assertThat(handler.ignoreTable("gen_table_column")).isFalse();
		assertThat(handler.ignoreTable("gen_group")).isFalse();
		assertThat(handler.ignoreTable("gen_template")).isFalse();
		assertThat(handler.ignoreTable("gen_field_type")).isFalse();
		assertThat(handler.ignoreTable("gen_datasource_config")).isFalse();
	}

	@Test
	void generatorRelationTableWithoutTenantColumnStaysExempt() {
		// gen_template_group 没有 tenant_id 列：拦截器必须跳过它，
		// 由生成器模块在访问前经租户过滤的 gen_group / gen_template 校验归属。
		assertThat(handler.ignoreTable("gen_template_group")).isTrue();
	}

	@Test
	void returnsCurrentTenantExpression() {
		TenantContextHolder.set(42L);
		assertThat(handler.getTenantId().toString()).isEqualTo("42");
	}

	@Test
	void allTenantReadOnlyScopeBypassesRowPredicate() throws ReflectiveOperationException {
		TenantContextHolder.set(1L);
		TenantContextHolder.class.getMethod("setAllTenantsReadOnly", boolean.class).invoke(null, true);

		assertThat(handler.ignoreTable("sys_user")).isTrue();
	}

}

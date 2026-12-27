package com.lotus.bixi.common.mybatis.plugins;

import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.common.core.exception.TenantNotSetException;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.LongValue;
import java.util.Set;

/**
 * MyBatis-Plus tenant line handler. Filters rows by tenant_id and auto-fills on INSERT.
 *
 * @author bixi
 * @date 2026-09-21
 */
public class BixiTenantLineHandler implements TenantLineHandler {

	private static final Set<String> IGNORE_TABLES = Set.of(
			"sys_tenant",
			"sys_user_role",
			"sys_role_menu",
			"sys_user_post",
			"sys_dept_relation",
			"sys_group_menu",
			"reliable_outbox",
			"reliable_inbox",
			// 关联表没有 tenant_id 列，租户过滤由生成器模块在访问前经 gen_group / gen_template
			// 的租户过滤查询完成（见 GenTemplateGroupServiceImpl 的归属校验）。
			"gen_template_group"
	);

	@Override
	public Expression getTenantId() {
		Long tenantId = TenantContextHolder.get();
		if (tenantId == null) {
			throw new TenantNotSetException();
		}
		return new LongValue(tenantId);
	}

	@Override
	public boolean ignoreTable(String tableName) {
		if (TenantContextHolder.isAllTenantsReadOnly()) {
			return true;
		}
		if (IGNORE_TABLES.contains(tableName)) {
			return true;
		}
		// 生成器元数据表（gen_table、gen_table_column、gen_group、gen_template、gen_field_type、
		// gen_datasource_config）都带 tenant_id，必须按租户过滤；只有上面的白名单表例外。
		return tableName != null && tableName.startsWith("QRTZ_");
	}

}

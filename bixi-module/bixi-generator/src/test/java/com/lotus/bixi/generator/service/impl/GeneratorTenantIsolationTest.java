package com.lotus.bixi.generator.service.impl;

import com.baomidou.dynamic.datasource.DynamicRoutingDataSource;
import com.baomidou.dynamic.datasource.creator.DataSourceCreator;
import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.common.core.util.SpringContextHolder;
import com.lotus.bixi.common.mybatis.plugins.BixiTenantLineHandler;
import com.lotus.bixi.common.mybatis.plugins.BixiTenantLineInnerInterceptor;
import com.lotus.bixi.generator.config.BixiGeneratorDefaultProperties;
import com.lotus.bixi.generator.entity.GenDatasourceConfig;
import com.lotus.bixi.generator.entity.GenFieldType;
import com.lotus.bixi.generator.entity.GenGroup;
import com.lotus.bixi.generator.entity.GenTable;
import com.lotus.bixi.generator.entity.GenTableColumn;
import com.lotus.bixi.generator.entity.GenTemplate;
import com.lotus.bixi.generator.entity.GenTemplateGroup;
import com.lotus.bixi.generator.mapper.GenDatasourceConfigMapper;
import com.lotus.bixi.generator.mapper.GenFieldTypeMapper;
import com.lotus.bixi.generator.mapper.GenGroupMapper;
import com.lotus.bixi.generator.mapper.GenTableColumnMapper;
import com.lotus.bixi.generator.mapper.GenTableMapper;
import com.lotus.bixi.generator.mapper.GenTemplateGroupMapper;
import com.lotus.bixi.generator.mapper.GenTemplateMapper;
import com.lotus.bixi.generator.service.GenDatasourceConfigService;
import com.lotus.bixi.generator.service.GenFieldTypeService;
import com.lotus.bixi.generator.service.GenGroupService;
import com.lotus.bixi.generator.service.GenTableColumnService;
import com.lotus.bixi.generator.service.GenTableService;
import com.lotus.bixi.generator.service.GenTemplateGroupService;
import org.jasypt.encryption.StringEncryptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sql.DataSource;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * 生成器元数据表的租户隔离契约：真实 MyBatis-Plus + 租户拦截器 + H2。
 *
 * <p>gen_template_group 没有 tenant_id 列且被拦截器豁免，因此每个访问入口都必须先经
 * 租户过滤的 gen_group / gen_template 归属校验。</p>
 */
@SpringJUnitConfig(GeneratorTenantIsolationTest.Config.class)
class GeneratorTenantIsolationTest {

	private static final long TENANT_A = 101L;
	private static final long TENANT_B = 202L;

	@Autowired GenTableMapper tableMapper;
	@Autowired GenTableService tableService;
	@Autowired GenTableColumnService columnService;
	@Autowired GenDatasourceConfigMapper dsConfigMapper;
	@Autowired GenDatasourceConfigService dsConfigService;
	@Autowired GenGroupMapper groupMapper;
	@Autowired GenGroupService groupService;
	@Autowired GenTemplateMapper templateMapper;
	@Autowired GenTemplateGroupMapper templateGroupMapper;
	@Autowired GenTemplateGroupService templateGroupService;
	@Autowired GenFieldTypeMapper fieldTypeMapper;
	@Autowired JdbcTemplate jdbc;
	@Autowired ApplicationContext applicationContext;

	@BeforeEach
	void createSchema() {
		new SpringContextHolder().setApplicationContext(applicationContext);
		jdbc.execute("DROP TABLE IF EXISTS gen_template_group");
		jdbc.execute("DROP TABLE IF EXISTS gen_template");
		jdbc.execute("DROP TABLE IF EXISTS gen_group");
		jdbc.execute("DROP TABLE IF EXISTS gen_field_type");
		jdbc.execute("DROP TABLE IF EXISTS gen_table_column");
		jdbc.execute("DROP TABLE IF EXISTS gen_table");
		jdbc.execute("DROP TABLE IF EXISTS gen_datasource_config");
		jdbc.execute("""
				CREATE TABLE gen_table (
				  id BIGINT PRIMARY KEY, ds_name VARCHAR(200), db_type VARCHAR(200), table_name VARCHAR(200),
				  class_name VARCHAR(200), table_comment VARCHAR(200), author VARCHAR(200), email VARCHAR(200),
				  package_name VARCHAR(200), version VARCHAR(200), generator_type CHAR(1),
				  backend_path VARCHAR(500), frontend_path VARCHAR(500), module_name VARCHAR(200),
				  function_name VARCHAR(200), form_layout TINYINT, baseclass_id BIGINT, style BIGINT,
				  child_table_name VARCHAR(200), main_field VARCHAR(200), child_field VARCHAR(200),
				  create_by BIGINT, update_by BIGINT, create_time TIMESTAMP, update_time TIMESTAMP,
				  del_flag CHAR(1) DEFAULT '0', status CHAR(1), data_status CHAR(1), tenant_id BIGINT,
				  remark VARCHAR(500),
				  CONSTRAINT uk_gen_table_tenant_name_ds UNIQUE (tenant_id, table_name, ds_name)
				)
				""");
		jdbc.execute("""
				CREATE TABLE gen_table_column (
				  id BIGINT PRIMARY KEY, ds_name VARCHAR(200), table_name VARCHAR(200), field_name VARCHAR(200),
				  sn INT, field_type VARCHAR(200), field_comment VARCHAR(200), attr_name VARCHAR(200),
				  attr_type VARCHAR(200), package_name VARCHAR(500), auto_fill VARCHAR(20),
				  primary_pk CHAR(1), base_field CHAR(1), form_item CHAR(1), form_required CHAR(1),
				  form_type VARCHAR(200), form_validator VARCHAR(200), grid_item CHAR(1), grid_sort CHAR(1),
				  query_item CHAR(1), query_type VARCHAR(200), query_form_type VARCHAR(200),
				  field_dict VARCHAR(200), create_by BIGINT, update_by BIGINT, create_time TIMESTAMP,
				  update_time TIMESTAMP, del_flag CHAR(1) DEFAULT '0', status CHAR(1), data_status CHAR(1),
				  tenant_id BIGINT, remark VARCHAR(500)
				)
				""");
		jdbc.execute("""
				CREATE TABLE gen_datasource_config (
				  id BIGINT PRIMARY KEY, name VARCHAR(64), ds_type VARCHAR(64), config_type CHAR(1),
				  host VARCHAR(128), port INT, url VARCHAR(255), instance VARCHAR(64), ds_name VARCHAR(64),
				  username VARCHAR(64), password VARCHAR(64), create_by BIGINT, update_by BIGINT,
				  create_time TIMESTAMP, update_time TIMESTAMP, del_flag CHAR(1) DEFAULT '0',
				  status CHAR(1), data_status CHAR(1), tenant_id BIGINT, remark VARCHAR(500)
				)
				""");
		jdbc.execute("""
				CREATE TABLE gen_group (
				  id BIGINT PRIMARY KEY, group_name VARCHAR(255), group_desc VARCHAR(255),
				  active_group_name VARCHAR(255), create_by BIGINT, update_by BIGINT,
				  create_time TIMESTAMP, update_time TIMESTAMP, del_flag CHAR(1) DEFAULT '0',
				  status CHAR(1), data_status CHAR(1), tenant_id BIGINT, remark VARCHAR(500),
				  CONSTRAINT uk_gen_group_tenant_active UNIQUE (tenant_id, active_group_name)
				)
				""");
		jdbc.execute("""
				CREATE TABLE gen_template (
				  id BIGINT PRIMARY KEY, template_name VARCHAR(255) NOT NULL, generator_path VARCHAR(255) NOT NULL,
				  template_desc VARCHAR(255) NOT NULL, template_code CLOB NOT NULL, create_by BIGINT,
				  update_by BIGINT, create_time TIMESTAMP, update_time TIMESTAMP,
				  del_flag CHAR(1) DEFAULT '0', status CHAR(1), data_status CHAR(1), tenant_id BIGINT,
				  remark VARCHAR(500)
				)
				""");
		// 关联表刻意没有 tenant_id：证明拦截器必须豁免它，归属由服务层校验
		jdbc.execute("""
				CREATE TABLE gen_template_group (
				  group_id BIGINT NOT NULL, template_id BIGINT NOT NULL, create_time TIMESTAMP,
				  PRIMARY KEY (group_id, template_id)
				)
				""");
		jdbc.execute("""
				CREATE TABLE gen_field_type (
				  id BIGINT PRIMARY KEY, column_type VARCHAR(200), attr_type VARCHAR(200),
				  package_name VARCHAR(200), create_by BIGINT, update_by BIGINT, create_time TIMESTAMP,
				  update_time TIMESTAMP, del_flag CHAR(1) DEFAULT '0', status CHAR(1), data_status CHAR(1),
				  tenant_id BIGINT, remark VARCHAR(500),
				  CONSTRAINT uk_gen_field_type_tenant_column UNIQUE (tenant_id, column_type)
				)
				""");
	}

	@AfterEach
	void clearTenant() {
		TenantContextHolder.clear();
		SpringContextHolder.clearHolder();
	}

	@Test
	void generationTablesAreInvisibleToAnotherTenantByPrimaryAndNaturalKey() {
		TenantContextHolder.set(TENANT_A);
		GenTable owned = table("purchase_order", "master");
		tableMapper.insert(owned);
		Long ownedId = owned.getId();
		assertThat(ownedId).isNotNull();

		TenantContextHolder.set(TENANT_B);
		assertThat(tableMapper.selectById(ownedId)).isNull();
		assertThat(tableService.findConfiguredTable("master", "purchase_order")).isNull();
		assertThat(tableService.getById(ownedId)).isNull();

		TenantContextHolder.set(TENANT_A);
		assertThat(tableMapper.selectById(ownedId)).isNotNull();
		assertThat(tableService.findConfiguredTable("master", "purchase_order")).isNotNull();
	}

	@Test
	void bothTenantsMayOwnTheSameTableNameWhileOneTenantCannotDuplicateIt() {
		TenantContextHolder.set(TENANT_A);
		GenTable first = table("purchase_order", "master");
		tableMapper.insert(first);

		TenantContextHolder.set(TENANT_B);
		GenTable second = table("purchase_order", "master");
		tableMapper.insert(second);
		assertThat(second.getId()).isNotNull().isNotEqualTo(first.getId());
		assertThat(tableMapper.selectCount(Wrappers.emptyWrapper())).isEqualTo(1);

		TenantContextHolder.set(TENANT_A);
		assertThat(tableMapper.selectCount(Wrappers.emptyWrapper())).isEqualTo(1);
		assertThatThrownBy(() -> tableMapper.insert(table("purchase_order", "master")))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void tenantBCannotUpdateOrDeleteTenantADataSource() {
		TenantContextHolder.set(TENANT_A);
		GenDatasourceConfig owned = dataSource(9001L, "tenant-a-ds");
		dsConfigMapper.insert(owned);

		TenantContextHolder.set(TENANT_B);
		GenDatasourceConfig attack = dataSource(9001L, "hijacked");
		assertThatThrownBy(() -> dsConfigService.updateDsByEnc(attack))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("不存在或不属于当前租户");
		assertThatThrownBy(() -> dsConfigService.removeByDsId(new Long[] { 9001L }))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("不存在或不属于当前租户");
		assertThat(dsConfigMapper.selectById(9001L)).isNull();

		TenantContextHolder.set(TENANT_A);
		assertThat(dsConfigMapper.selectById(9001L).getName()).isEqualTo("tenant-a-ds");
		assertThat(dsConfigService.removeByDsId(new Long[] { 9001L })).isTrue();
		assertThat(dsConfigMapper.selectById(9001L)).isNull();
	}

	@Test
	void tenantBCannotUpdateOrDeleteTenantATemplate() {
		TenantContextHolder.set(TENANT_A);
		GenTemplate owned = template("entity.java");
		templateMapper.insert(owned);
		Long ownedId = owned.getId();

		TenantContextHolder.set(TENANT_B);
		GenTemplate attack = new GenTemplate();
		attack.setId(ownedId);
		attack.setTemplateName("hijacked");
		assertThat(templateMapper.updateById(attack)).isZero();
		assertThat(templateMapper.deleteById(ownedId)).isZero();
		assertThat(templateMapper.selectById(ownedId)).isNull();

		TenantContextHolder.set(TENANT_A);
		assertThat(templateMapper.selectById(ownedId).getTemplateName()).isEqualTo("entity.java");
	}

	@Test
	void templateRelationsRequireTenantOwnedGroupAndTemplate() {
		TenantContextHolder.set(TENANT_A);
		GenGroup groupA = group("single-table");
		groupMapper.insert(groupA);
		GenTemplate templateA = template("entity.java");
		templateMapper.insert(templateA);
		templateGroupMapper.insert(new GenTemplateGroup()
			.setGroupId(groupA.getId()).setTemplateId(templateA.getId()));

		TenantContextHolder.set(TENANT_B);
		assertThat(templateGroupService.ownedGroupIds()).isEmpty();
		assertThatThrownBy(() -> templateGroupService.assertOwnedGroup(groupA.getId()))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("不属于当前租户");
		assertThatThrownBy(() -> templateGroupService.assertOwnedTemplate(templateA.getId()))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("不属于当前租户");
		assertThatThrownBy(() -> groupService.delGroupAndTemplate(new Long[] { groupA.getId() }))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("不属于当前租户");
		assertThatThrownBy(() -> groupService.updateGroupAndTemplateById(groupVo(groupA.getId(),
			new Long[] { templateA.getId() })))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("不属于当前租户");
		// 关系行没有被跨租户删除
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM gen_template_group WHERE group_id = ?",
			Integer.class, groupA.getId())).isEqualTo(1);

		// 租户 B 可以创建同名分组，但只能看到自己的分组
		GenGroup groupB = group("single-table");
		groupMapper.insert(groupB);
		assertThat(groupB.getId()).isNotNull().isNotEqualTo(groupA.getId());
		assertThat(templateGroupService.ownedGroupIds()).containsExactly(groupB.getId());
		assertThatThrownBy(() -> templateGroupService.assertOwnedGroup(groupA.getId()))
			.isInstanceOf(IllegalArgumentException.class);

		// 租户 B 不能把自己的模板绑到租户 A 的分组
		GenTemplate templateB = template("entity-b.java");
		templateMapper.insert(templateB);
		assertThatThrownBy(() -> groupService.updateGroupAndTemplateById(groupVo(groupA.getId(),
			new Long[] { templateB.getId() })))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("不属于当前租户");
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM gen_template_group WHERE group_id = ?",
			Integer.class, groupA.getId())).isEqualTo(1);
	}

	@Test
	void bothTenantsMayOwnTheSameActiveGroupName() {
		jdbc.update("""
				INSERT INTO gen_group (id, group_name, active_group_name, del_flag, tenant_id)
				VALUES (9101, 'shared', 'shared', '0', 101)
				""");
		jdbc.update("""
				INSERT INTO gen_group (id, group_name, active_group_name, del_flag, tenant_id)
				VALUES (9102, 'shared', 'shared', '0', 202)
				""");
		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO gen_group (id, group_name, active_group_name, del_flag, tenant_id)
				VALUES (9103, 'shared', 'shared', '0', 101)
				"""))
			.isInstanceOf(DataIntegrityViolationException.class);

		TenantContextHolder.set(TENANT_B);
		assertThat(templateGroupService.ownedGroupIds()).containsExactly(9102L);
		TenantContextHolder.set(TENANT_A);
		assertThat(templateGroupService.ownedGroupIds()).containsExactly(9101L);
	}

	@Test
	void fieldTypeDictionaryIsTenantScopedAndMissingDictionaryFailsFast() {
		TenantContextHolder.set(TENANT_A);
		GenFieldType mapping = new GenFieldType();
		mapping.setColumnType("varchar");
		mapping.setAttrType("String");
		fieldTypeMapper.insert(mapping);

		GenTableColumn column = new GenTableColumn();
		column.setFieldName("item_name");
		column.setFieldType("VARCHAR");
		columnService.initFieldList(List.of(column));
		assertThat(column.getAttrType()).isEqualTo("String");

		TenantContextHolder.set(TENANT_B);
		assertThat(fieldTypeMapper.selectList(Wrappers.emptyWrapper())).isEmpty();
		GenTableColumn other = new GenTableColumn();
		other.setFieldName("item_name");
		other.setFieldType("VARCHAR");
		assertThatThrownBy(() -> columnService.initFieldList(List.of(other)))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("字段类型字典");
	}

	@Test
	void newTenantCopiesTheDefaultTenantDictionaryOnFirstUse() {
		// 默认租户 1 的字典是新租户初始化来源；gen_field_type 自身仍按租户隔离。
		jdbc.update("INSERT INTO gen_field_type (id, column_type, attr_type, package_name, del_flag, tenant_id) "
			+ "VALUES (5001, 'varchar', 'String', 'java.lang.String', '0', 1)");
		jdbc.update("INSERT INTO gen_field_type (id, column_type, attr_type, package_name, del_flag, tenant_id) "
			+ "VALUES (5002, 'bigint', 'Long', NULL, '0', 1)");

		TenantContextHolder.set(TENANT_B);
		assertThat(fieldTypeMapper.selectList(Wrappers.emptyWrapper())).isEmpty();
		GenTableColumn column = new GenTableColumn();
		column.setFieldName("item_name");
		column.setFieldType("VARCHAR");
		columnService.initFieldList(List.of(column));

		assertThat(column.getAttrType()).isEqualTo("String");
		assertThat(fieldTypeMapper.selectList(Wrappers.emptyWrapper()))
			.extracting(GenFieldType::getColumnType)
			.containsExactlyInAnyOrder("varchar", "bigint");
		// 复制出的字典归属新租户，不覆盖默认租户行
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM gen_field_type WHERE tenant_id = 1", Integer.class))
			.isEqualTo(2);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM gen_field_type WHERE tenant_id = ?", Integer.class,
			TENANT_B)).isEqualTo(2);
	}

	@Test
	void missingTenantContextFailsClosed() {
		TenantContextHolder.clear();
		assertThatThrownBy(() -> tableMapper.selectById(1L))
			.isInstanceOf(RuntimeException.class);
		assertThatThrownBy(() -> templateGroupService.ownedGroupIds())
			.isInstanceOf(RuntimeException.class);
	}

	private static GenTable table(String tableName, String dsName) {
		GenTable table = new GenTable();
		table.setTableName(tableName);
		table.setDsName(dsName);
		table.setClassName("PurchaseOrder");
		table.setPackageName("com.lotus.bixi");
		table.setModuleName("orders");
		table.setFunctionName("purchaseOrder");
		return table;
	}

	private static GenDatasourceConfig dataSource(Long id, String name) {
		GenDatasourceConfig config = new GenDatasourceConfig();
		config.setId(id);
		config.setName(name);
		config.setUrl("jdbc:mysql://127.0.0.1:3306/demo");
		config.setUsername("root");
		config.setPassword("secret");
		return config;
	}

	private static GenGroup group(String name) {
		GenGroup group = new GenGroup();
		group.setGroupName(name);
		group.setGroupDesc("desc");
		return group;
	}

	private static GenTemplate template(String name) {
		GenTemplate template = new GenTemplate();
		template.setTemplateName(name);
		template.setGeneratorPath(name);
		template.setTemplateDesc("desc");
		template.setTemplateCode("template body");
		return template;
	}

	private static com.lotus.bixi.generator.util.vo.GroupVO groupVo(Long id, Long[] templateIds) {
		com.lotus.bixi.generator.util.vo.GroupVO groupVo = new com.lotus.bixi.generator.util.vo.GroupVO();
		groupVo.setId(id);
		groupVo.setGroupName("hijacked");
		groupVo.setTemplateId(templateIds);
		return groupVo;
	}

	@Configuration(proxyBeanMethods = false)
	@MapperScan(basePackageClasses = GenTableMapper.class)
	@ImportAutoConfiguration(MybatisPlusAutoConfiguration.class)
	static class Config {

		// DynamicRoutingDataSource 也是一个 DataSource：标记主数据源，
		// 否则 MybatisPlusAutoConfiguration 的 @ConditionalOnSingleCandidate 不会生效。
		@Primary
		@Bean DataSource dataSource() {
			return new DriverManagerDataSource("jdbc:h2:mem:generator-tenant-isolation-" + UUID.randomUUID()
				+ ";MODE=MYSQL;DB_CLOSE_DELAY=-1", "sa", "");
		}

		@Bean JdbcTemplate jdbcTemplate(DataSource dataSource) {
			return new JdbcTemplate(dataSource);
		}

		@Bean com.lotus.bixi.common.mybatis.config.MybatisPlusMetaObjectHandler metaObjectHandler() {
			return new com.lotus.bixi.common.mybatis.config.MybatisPlusMetaObjectHandler();
		}

		@Bean MybatisPlusInterceptor mybatisPlusInterceptor() {
			MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
			interceptor.addInnerInterceptor(new BixiTenantLineInnerInterceptor(new BixiTenantLineHandler()));
			return interceptor;
		}

		@Bean DynamicRoutingDataSource dynamicRoutingDataSource() {
			return mock(DynamicRoutingDataSource.class);
		}

		@Bean GenTableService tableService(GenTableMapper mapper, GenTableColumnService columnService,
				GenGroupService groupService) {
			GenTableServiceImpl service = new GenTableServiceImpl(new BixiGeneratorDefaultProperties(),
				columnService, groupService);
			ReflectionTestUtils.setField(service, "baseMapper", mapper);
			return service;
		}

		@Bean GenFieldTypeService fieldTypeService(GenFieldTypeMapper mapper) {
			GenFieldTypeServiceImpl service = new GenFieldTypeServiceImpl();
			ReflectionTestUtils.setField(service, "baseMapper", mapper);
			return service;
		}

		@Bean GenTableColumnService columnService(GenTableColumnMapper mapper, GenFieldTypeService fieldTypeService) {
			GenTableColumnServiceImpl service = new GenTableColumnServiceImpl(fieldTypeService);
			ReflectionTestUtils.setField(service, "baseMapper", mapper);
			return service;
		}

		@Bean GenGroupService groupService(GenGroupMapper mapper, GenTemplateGroupService templateGroupService) {
			GenGroupServiceImpl service = new GenGroupServiceImpl(templateGroupService);
			ReflectionTestUtils.setField(service, "baseMapper", mapper);
			return service;
		}

		@Bean GenTemplateGroupService templateGroupService(GenTemplateGroupMapper mapper,
				GenGroupMapper groupMapper, GenTemplateMapper templateMapper) {
			GenTemplateGroupServiceImpl service = new GenTemplateGroupServiceImpl(groupMapper, templateMapper);
			ReflectionTestUtils.setField(service, "baseMapper", mapper);
			return service;
		}

		@Bean GenDatasourceConfigService dsConfigService(GenDatasourceConfigMapper mapper) {
			GenDatasourceConfigServiceImpl service = new GenDatasourceConfigServiceImpl(
				mock(StringEncryptor.class), mock(DataSourceCreator.class));
			ReflectionTestUtils.setField(service, "baseMapper", mapper);
			return service;
		}

	}

}

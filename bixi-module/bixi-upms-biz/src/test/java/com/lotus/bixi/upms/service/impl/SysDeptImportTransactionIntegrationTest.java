package com.lotus.bixi.upms.service.impl;

import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.common.core.util.R;
import com.lotus.bixi.common.mybatis.MybatisAutoConfiguration;
import com.lotus.bixi.upms.api.vo.DeptExcelVo;
import com.lotus.bixi.upms.service.SysDeptService;
import com.pig4cloud.plugin.excel.vo.ErrorMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * UPMS-DATA-05 / UPMS-DATA-02: real Spring transaction + H2 regression for department import.
 * A rejected file must not leave rows or closure rows behind, a valid file commits, and a failure in the
 * write phase must roll back every row of the same file.
 */
@SpringJUnitConfig(SysDeptImportTransactionIntegrationTest.Config.class)
@TestPropertySource(properties = "mybatis-plus.global-config.banner=false")
class SysDeptImportTransactionIntegrationTest {

    @Autowired
    SysDeptService deptService;
    @Autowired
    DataSource source;

    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() throws Exception {
        TenantContextHolder.set(1L);
        jdbc = new JdbcTemplate(source);
        recreateCanonicalTable("sys_dept");
        recreateCanonicalTable("sys_dept_relation");
    }

    @AfterEach
    void cleanup() {
        TenantContextHolder.clear();
    }

    @Test
    void unknownParentLeavesNoDepartmentAndNoClosureRows() {
        R result = deptService.importDept(
                List.of(row("部门A", "根部门", 1), row("部门B", "不存在的上级", 2)),
                bindingResult(new ArrayList<ErrorMessage>()));

        assertThat(result.getCode()).isNotZero();
        assertThat(count("sys_dept")).isZero();
        assertThat(count("sys_dept_relation")).isZero();
    }

    @Test
    void inFileDuplicateNamesLeaveNoDepartmentRows() {
        R result = deptService.importDept(
                List.of(row("部门A", "根部门", 1), row("部门A", "根部门", 2)),
                bindingResult(new ArrayList<ErrorMessage>()));

        assertThat(result.getCode()).isNotZero();
        assertThat(count("sys_dept")).isZero();
        assertThat(count("sys_dept_relation")).isZero();
    }

    @Test
    void validFileCommitsDepartmentsAndClosureSelfRows() {
        R result = deptService.importDept(
                List.of(row("部门A", "根部门", 1), row("部门B", "根部门", 2)),
                bindingResult(new ArrayList<ErrorMessage>()));

        assertThat(result.getCode()).isZero();
        assertThat(count("sys_dept")).isEqualTo(2);
        assertThat(count("sys_dept_relation")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys_dept_relation WHERE ancestor = descendant",
                Long.class)).isEqualTo(2L);
    }

    @Test
    void writePhaseFailureRollsBackEveryRowOfTheFile() {
        // The import never validates the sort column, so a unique index on it fails the second insert.
        jdbc.execute("CREATE UNIQUE INDEX uk_dept_sn_test ON sys_dept(sn)");

        assertThatThrownBy(() -> deptService.importDept(
                List.of(row("部门A", "根部门", 1), row("部门B", "根部门", 1)),
                bindingResult(new ArrayList<ErrorMessage>())))
                .isInstanceOf(RuntimeException.class);

        assertThat(count("sys_dept")).isZero();
        assertThat(count("sys_dept_relation")).isZero();
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }

    private static BindingResult bindingResult(List<ErrorMessage> errors) {
        return new WebDataBinder(errors, "excel").getBindingResult();
    }

    private static DeptExcelVo row(String name, String parentName, Integer sn) {
        DeptExcelVo row = new DeptExcelVo();
        row.setLineNum(1L);
        row.setName(name);
        row.setParentName(parentName);
        row.setSn(sn);
        return row;
    }

    private void recreateCanonicalTable(String table) throws Exception {
        String schema = new ClassPathResource("sql/migrations/V1__schema.sql").getContentAsString(StandardCharsets.UTF_8);
        var matcher = Pattern.compile("CREATE TABLE `" + table + "` \\([\\s\\S]*?\\) ENGINE[^;]*;")
                .matcher(schema);
        assertThat(matcher.find()).as("canonical schema for %s", table).isTrue();
        String ddl = matcher.group().replaceFirst("\\) ENGINE[^;]*;", ")")
                .replaceAll(" CHARACTER SET [a-zA-Z0-9_]+ COLLATE [a-zA-Z0-9_]+", "")
                .replace(" USING BTREE", "");
        jdbc.execute("DROP TABLE IF EXISTS " + table);
        jdbc.execute(ddl);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @Import({SysDeptServiceImpl.class, MybatisAutoConfiguration.class})
    @MapperScan("com.lotus.bixi.upms.mapper")
    @ImportAutoConfiguration(MybatisPlusAutoConfiguration.class)
    static class Config {
        @Bean
        DataSource dataSource() {
            return new DriverManagerDataSource("jdbc:h2:mem:dept-import-" + UUID.randomUUID()
                    + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        }

        @Bean
        DataSourceTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }
    }
}

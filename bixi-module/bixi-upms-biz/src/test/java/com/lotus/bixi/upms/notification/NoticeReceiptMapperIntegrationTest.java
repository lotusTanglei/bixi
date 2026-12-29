package com.lotus.bixi.upms.notification;

import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.common.mybatis.MybatisAutoConfiguration;
import com.lotus.bixi.upms.api.entity.SysUserNotice;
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

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Real SQL regression for provider receipt idempotency and monotonic transitions. */
@SpringJUnitConfig(NoticeReceiptMapperIntegrationTest.Config.class)
@TestPropertySource(properties = "mybatis-plus.global-config.banner=false")
class NoticeReceiptMapperIntegrationTest {

    @Autowired NoticeReceiptService receiptService;
    @Autowired DataSource source;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() throws Exception {
        TenantContextHolder.set(1L);
        jdbc = new JdbcTemplate(source);
        recreateCanonicalTable();
        jdbc.update("INSERT INTO sys_user_notice(id,notice_id,user_id,is_read,delivery_status,"
                + "delivery_attempts,tenant_id,del_flag) VALUES (88,99,22,'0','DELIVERED',1,1,'0')");
    }

    @AfterEach
    void cleanup() {
        TenantContextHolder.clear();
    }

    @Test
    void repeatedDeliveredReceiptIsIdempotentAndDoesNotMoveReceiptTime() {
        NoticeReceiptResult first = receiptService.apply(receipt(SysUserNotice.RECEIPT_DELIVERED, "OK"));
        assertThat(first.accepted()).isTrue();
        assertThat(first.updated()).isTrue();
        Timestamp firstReceiptAt = receiptAt();
        assertThat(firstReceiptAt).isNotNull();
        jdbc.update("UPDATE sys_user_notice SET delivery_receipt_at='2020-01-01 00:00:00' WHERE id=88");

        NoticeReceiptResult duplicate = receiptService.apply(receipt(SysUserNotice.RECEIPT_DELIVERED, "OK"));

        assertThat(duplicate.accepted()).isTrue();
        assertThat(duplicate.updated()).isFalse();
        assertThat(receiptAt()).isEqualTo(Timestamp.valueOf("2020-01-01 00:00:00"));
        assertThat(receiptStatus()).isEqualTo(SysUserNotice.RECEIPT_DELIVERED);

        NoticeReceiptResult lateFailure = receiptService.apply(receipt(SysUserNotice.RECEIPT_FAILED, "E_TEMP"));
        assertThat(lateFailure.accepted()).isTrue();
        assertThat(lateFailure.updated()).isFalse();
        assertThat(receiptStatus()).isEqualTo(SysUserNotice.RECEIPT_DELIVERED);
        assertThat(receiptAt()).isEqualTo(Timestamp.valueOf("2020-01-01 00:00:00"));
    }

    @Test
    void pendingAndFailureReceiptsAdvanceOnlyOnceUntilDelivered() {
        NoticeReceiptResult pending = receiptService.apply(receipt(SysUserNotice.RECEIPT_PENDING, "QUEUED"));
        assertThat(pending.updated()).isTrue();
        jdbc.update("UPDATE sys_user_notice SET delivery_receipt_at='2020-01-01 00:00:00' WHERE id=88");
        assertThat(receiptService.apply(receipt(SysUserNotice.RECEIPT_PENDING, "QUEUED")).updated()).isFalse();
        assertThat(receiptAt()).isEqualTo(Timestamp.valueOf("2020-01-01 00:00:00"));

        NoticeReceiptResult failed = receiptService.apply(receipt(SysUserNotice.RECEIPT_FAILED, "E_TEMP"));
        assertThat(failed.updated()).isTrue();
        assertThat(receiptStatus()).isEqualTo(SysUserNotice.RECEIPT_FAILED);
        jdbc.update("UPDATE sys_user_notice SET delivery_receipt_at='2020-01-01 00:00:00' WHERE id=88");
        assertThat(receiptService.apply(receipt(SysUserNotice.RECEIPT_FAILED, "E_OTHER")).updated()).isFalse();
        assertThat(receiptAt()).isEqualTo(Timestamp.valueOf("2020-01-01 00:00:00"));

        NoticeReceiptResult delivered = receiptService.apply(receipt(SysUserNotice.RECEIPT_DELIVERED, "OK"));
        assertThat(delivered.updated()).isTrue();
        assertThat(receiptStatus()).isEqualTo(SysUserNotice.RECEIPT_DELIVERED);
    }

    private NoticeDeliveryReceipt receipt(String status, String code) {
        NoticeDeliveryReceipt receipt = new NoticeDeliveryReceipt();
        receipt.setTenantId(1L);
        receipt.setNoticeId(99L);
        receipt.setUserNoticeId(88L);
        receipt.setRecipientId(22L);
        receipt.setStatus(status);
        receipt.setCode(code);
        return receipt;
    }

    private Timestamp receiptAt() {
        return jdbc.queryForObject("SELECT delivery_receipt_at FROM sys_user_notice WHERE id=88", Timestamp.class);
    }

    private String receiptStatus() {
        return jdbc.queryForObject("SELECT delivery_receipt_status FROM sys_user_notice WHERE id=88", String.class);
    }

    private void recreateCanonicalTable() throws Exception {
        String schema = new ClassPathResource("sql/migrations/V1__schema.sql").getContentAsString(StandardCharsets.UTF_8);
        var matcher = Pattern.compile("CREATE TABLE `sys_user_notice` \\([\\s\\S]*?\\) ENGINE[^;]*;")
                .matcher(schema);
        assertThat(matcher.find()).as("canonical schema for sys_user_notice").isTrue();
        String ddl = matcher.group().replaceFirst("\\) ENGINE[^;]*;", ")")
                .replaceAll(" CHARACTER SET [a-zA-Z0-9_]+ COLLATE [a-zA-Z0-9_]+", "")
                .replace(" USING BTREE", "");
        jdbc.execute("DROP TABLE IF EXISTS sys_user_notice");
        jdbc.execute(ddl);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @Import({NoticeReceiptService.class, MybatisAutoConfiguration.class})
    @MapperScan("com.lotus.bixi.upms.mapper")
    @ImportAutoConfiguration(MybatisPlusAutoConfiguration.class)
    static class Config {
        @Bean
        DataSource dataSource() {
            return new DriverManagerDataSource("jdbc:h2:mem:notice-receipt-" + UUID.randomUUID()
                    + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        }

        @Bean
        DataSourceTransactionManager transactionManager(DataSource source) {
            return new DataSourceTransactionManager(source);
        }
    }
}

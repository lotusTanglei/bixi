package com.lotus.bixi.upms.service;

import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.common.mybatis.MybatisAutoConfiguration;
import com.lotus.bixi.common.security.service.BixiUser;
import com.lotus.bixi.upms.api.dto.NoticeChannelResult;
import com.lotus.bixi.upms.mq.PublishedNoticeNotifier;
import com.lotus.bixi.upms.notification.NoticeChannelDispatcher;
import com.lotus.bixi.upms.service.impl.NoticeDeliveryLedgerServiceImpl;
import com.lotus.bixi.upms.service.impl.NoticeDeliveryReconciliationServiceImpl;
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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/**
 * Real Spring transactions/H2 regression for operator retry bookkeeping.
 * A provider failure must persist its attempt, state and transition rows instead
 * of being rolled back together with the rejected HTTP call.
 */
@SpringJUnitConfig(NoticeDeliveryRetryTransactionIntegrationTest.Config.class)
@TestPropertySource(properties = "mybatis-plus.global-config.banner=false")
class NoticeDeliveryRetryTransactionIntegrationTest {

    private static final String EVENT_ID = "bixi-notice-v1-1-99-22";

    @Autowired PublishedNoticeNotifier notifier;
    @Autowired NoticeDeliveryReconciliationService reconciliation;
    @Autowired NoticeChannelDispatcher dispatcher;
    @Autowired DataSource source;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() throws Exception {
        TenantContextHolder.set(1L);
        jdbc = new JdbcTemplate(source);
        for (String table : new String[]{"sys_notice", "sys_user_notice",
                "sys_notice_delivery_ledger", "sys_notice_delivery_ledger_transition"}) {
            recreateCanonicalTable(table);
        }
        jdbc.update("INSERT INTO sys_notice(id,title,content,type,priority,delivery_channel,status,tenant_id,del_flag) "
                + "VALUES (99,'retry title','retry body','0','0','WEBHOOK','1',1,'0')");
        jdbc.update("INSERT INTO sys_user_notice(id,notice_id,user_id,is_read,delivery_status,delivery_attempts,tenant_id,del_flag) "
                + "VALUES (100,99,22,'0','PENDING',0,1,'0')");
        reset(dispatcher);
        when(dispatcher.dispatch(any(), eq(22L)))
                .thenReturn(NoticeChannelResult.failed("HTTP_ERROR", "provider down"));
        loginOperator();
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        TenantContextHolder.clear();
    }

    @Test
    void failedRetryPersistsAttemptOutcomeAndReconciliationInsteadOfRollingBack() {
        assertThatThrownBy(() -> notifier.notifyRecipients(99L)).isInstanceOf(IllegalStateException.class);
        Map<String, Object> first = ledger();
        assertThat(first.get("STATE")).isEqualTo("UNKNOWN");
        assertThat(((Number) first.get("ATTEMPT_COUNT")).intValue()).isEqualTo(1);
        long transitionsBefore = transitionCount();

        assertThatThrownBy(() -> reconciliation.retry(EVENT_ID, "operator retry"))
                .isInstanceOf(IllegalStateException.class);

        Map<String, Object> afterRetry = ledger();
        assertThat(afterRetry.get("STATE")).isEqualTo("UNKNOWN");
        assertThat(((Number) afterRetry.get("ATTEMPT_COUNT")).intValue()).isEqualTo(2);
        assertThat(afterRetry.get("RECONCILED_AT")).isNotNull();
        assertThat(((Number) afterRetry.get("RECONCILED_BY")).longValue()).isEqualTo(42L);
        assertThat(transitionCount()).isEqualTo(transitionsBefore + 2);

        // Attempts must accrue across failed retries and stop at MAX_ATTEMPTS.
        assertThatThrownBy(() -> reconciliation.retry(EVENT_ID, "second operator retry"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(((Number) ledger().get("ATTEMPT_COUNT")).intValue()).isEqualTo(3);
        assertThatThrownBy(() -> reconciliation.retry(EVENT_ID, "third operator retry"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("delivery retry is unavailable or exhausted");
    }

    @Test
    void withdrawnNoticeRetryFailsWithoutMarkingReconciled() {
        assertThatThrownBy(() -> notifier.notifyRecipients(99L)).isInstanceOf(IllegalStateException.class);
        jdbc.update("UPDATE sys_notice SET status='2' WHERE id=99");
        long transitionsBefore = transitionCount();

        assertThatThrownBy(() -> reconciliation.retry(EVENT_ID, "retry withdrawn notice"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("notice is unavailable for retry");

        Map<String, Object> afterRetry = ledger();
        assertThat(afterRetry.get("STATE")).isEqualTo("UNKNOWN");
        assertThat(((Number) afterRetry.get("ATTEMPT_COUNT")).intValue()).isEqualTo(1);
        assertThat(afterRetry.get("RECONCILED_AT")).isNull();
        assertThat(transitionCount()).isEqualTo(transitionsBefore);
    }

    @Test
    void deletedNoticeRetryFailsWithoutMarkingReconciled() {
        assertThatThrownBy(() -> notifier.notifyRecipients(99L)).isInstanceOf(IllegalStateException.class);
        jdbc.update("UPDATE sys_notice SET del_flag='1' WHERE id=99");

        assertThatThrownBy(() -> reconciliation.retry(EVENT_ID, "retry deleted notice"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("notice is unavailable for retry");

        Map<String, Object> afterRetry = ledger();
        assertThat(afterRetry.get("STATE")).isEqualTo("UNKNOWN");
        assertThat(((Number) afterRetry.get("ATTEMPT_COUNT")).intValue()).isEqualTo(1);
        assertThat(afterRetry.get("RECONCILED_AT")).isNull();
    }

    private Map<String, Object> ledger() {
        return jdbc.queryForMap("SELECT state, attempt_count, reconciled_at, reconciled_by "
                + "FROM sys_notice_delivery_ledger WHERE event_id=?", EVENT_ID);
    }

    private long transitionCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM sys_notice_delivery_ledger_transition "
                + "WHERE event_id=?", Long.class, EVENT_ID);
    }

    private static void loginOperator() {
        BixiUser operator = new BixiUser(42L, 1L, 1L, "operator", "N/A", null,
                true, true, true, true, List.of(new SimpleGrantedAuthority("sys_notice_send")));
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(operator, null, operator.getAuthorities()));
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
    @Import({PublishedNoticeNotifier.class, NoticeDeliveryLedgerServiceImpl.class,
            NoticeDeliveryReconciliationServiceImpl.class, MybatisAutoConfiguration.class})
    @MapperScan("com.lotus.bixi.upms.mapper")
    @ImportAutoConfiguration(MybatisPlusAutoConfiguration.class)
    static class Config {
        @Bean
        DataSource dataSource() {
            return new DriverManagerDataSource("jdbc:h2:mem:notice-retry-" + UUID.randomUUID()
                    + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        }

        @Bean
        DataSourceTransactionManager transactionManager(DataSource source) {
            return new DataSourceTransactionManager(source);
        }

        @Bean
        NoticeChannelDispatcher channelDispatcher() {
            return mock(NoticeChannelDispatcher.class);
        }

        @Bean
        SysUserNoticeSseService sseService() {
            return mock(SysUserNoticeSseService.class);
        }
    }
}

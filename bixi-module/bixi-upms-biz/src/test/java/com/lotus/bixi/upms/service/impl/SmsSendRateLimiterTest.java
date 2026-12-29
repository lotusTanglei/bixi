package com.lotus.bixi.upms.service.impl;

import com.lotus.bixi.common.core.constant.CacheConstants;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.upms.config.SmsRateLimitProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SmsSendRateLimiterTest {

    @Mock
    RedisTemplate<String, Object> redisTemplate;

    SmsRateLimitProperties properties;

    SmsSendRateLimiter limiter;

    @BeforeEach
    void setUp() {
        TenantContextHolder.set(1L);
        properties = new SmsRateLimitProperties();
        limiter = new SmsSendRateLimiter(redisTemplate, properties);
    }

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    @Test
    void allowsWhenWindowCountersAreWithinQuota() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString(), anyString())).thenReturn(1L);

        assertThat(limiter.allow("203.0.113.9")).isTrue();

        verify(redisTemplate, times(2)).execute(any(RedisScript.class), anyList(), anyString(), anyString());
    }

    @Test
    void deniesWhenAnyCounterExceedsQuota() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString(), anyString())).thenReturn(0L);

        assertThat(limiter.allow("203.0.113.9")).isFalse();
    }

    @Test
    void failsClosedWhenCounterIsUnavailable() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString(), anyString())).thenReturn(null);

        assertThat(limiter.allow("203.0.113.9")).isFalse();
    }

    @Test
    void failsClosedWhenRedisThrows() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString(), anyString()))
                .thenThrow(new IllegalStateException("redis down"));

        assertThat(limiter.allow("203.0.113.9")).isFalse();
    }

    @Test
    void countsTenantScopedIpThenGlobalWithConfiguredWindows() {
        properties.setIpMaxPerWindow(3);
        properties.setIpWindowSeconds(120);
        properties.setGlobalMaxPerWindow(30);
        properties.setGlobalWindowSeconds(900);
        SmsSendRateLimiter configured = new SmsSendRateLimiter(redisTemplate, properties);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString(), anyString())).thenReturn(1L);

        configured.allow("203.0.113.9");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> ipKeys = ArgumentCaptor.forClass(List.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> globalKeys = ArgumentCaptor.forClass(List.class);
        verify(redisTemplate).execute(any(RedisScript.class), ipKeys.capture(), eq("3"), eq("120000"));
        verify(redisTemplate).execute(any(RedisScript.class), globalKeys.capture(), eq("30"), eq("900000"));
        assertThat(ipKeys.getValue())
                .containsExactly(CacheConstants.tenantKey(CacheConstants.SMS_IP_RATE_LIMIT_KEY, 1L) + "203.0.113.9");
        assertThat(globalKeys.getValue())
                .containsExactly(CacheConstants.tenantKey(CacheConstants.SMS_GLOBAL_RATE_LIMIT_KEY, 1L));
    }

    @Test
    void skipsIpDimensionWhenClientAddressIsNotTrusted() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString(), anyString())).thenReturn(1L);

        assertThat(limiter.allow(null)).isTrue();
        assertThat(limiter.allow("  ")).isTrue();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> keys = ArgumentCaptor.forClass(List.class);
        verify(redisTemplate, times(2)).execute(any(RedisScript.class), keys.capture(), eq("300"), eq("600000"));
        assertThat(keys.getAllValues()).allSatisfy(captured -> assertThat(captured)
                .containsExactly(CacheConstants.tenantKey(CacheConstants.SMS_GLOBAL_RATE_LIMIT_KEY, 1L)));
    }

    @Test
    void rejectsNonPositiveThresholds() {
        SmsRateLimitProperties invalid = new SmsRateLimitProperties();
        invalid.setIpMaxPerWindow(0);

        assertThatThrownBy(() -> new SmsSendRateLimiter(redisTemplate, invalid))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ipMaxPerWindow");
    }

    @Test
    void rejectsNonPositiveWindows() {
        SmsRateLimitProperties invalid = new SmsRateLimitProperties();
        invalid.setGlobalWindowSeconds(-1);

        assertThatThrownBy(() -> new SmsSendRateLimiter(redisTemplate, invalid))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("globalWindowSeconds");
    }

}

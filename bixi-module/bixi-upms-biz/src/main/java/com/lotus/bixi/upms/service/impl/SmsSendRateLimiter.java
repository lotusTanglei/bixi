package com.lotus.bixi.upms.service.impl;

import com.lotus.bixi.common.core.constant.CacheConstants;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.upms.config.SmsRateLimitProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 匿名短信的来源 IP 与租户全局窗口限流。
 *
 * <p>
 * 与按手机号的 60 秒冷却互补：手机号冷却保护单个号码不被反复打扰，本类保护短信配额
 * 与供应商调用成本。两个维度各自用单键 Lua 完成「自增 + 首次设置过期 + 比阈值」，
 * 避免并发下的先查后写；超过 IP 上限时不再消耗全局预算。
 * </p>
 *
 * <p>
 * {@code clientIp} 为 {@code null} 表示入口无法识别可信的直连客户端（例如经网关或
 * 反向代理转发、对端是私网地址），此时跳过 IP 维度、只保留租户全局维度——否则整个
 * 部署会共用同一个 IP 桶，正常登录会互相挤占。
 * </p>
 *
 * <p>
 * 计数不可用（Redis 异常或脚本返回空）时按拒绝处理：短信验证码本身依赖 Redis 存储，
 * 计数失败说明基础依赖已不可用，放行只会把失败推到更贵的环节。
 * </p>
 */
@Slf4j
public class SmsSendRateLimiter {

    private static final RedisScript<Long> WINDOW_LIMIT = new DefaultRedisScript<>(
            "local current = redis.call('incr', KEYS[1]) "
                    + "if current == 1 then redis.call('pexpire', KEYS[1], ARGV[2]) end "
                    + "if current > tonumber(ARGV[1]) then return 0 end "
                    + "return 1",
            Long.class);

    private final RedisTemplate<String, Object> redisTemplate;

    private final SmsRateLimitProperties properties;

    public SmsSendRateLimiter(RedisTemplate<String, Object> redisTemplate, SmsRateLimitProperties properties) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
        requirePositive(properties.getIpMaxPerWindow(), "ipMaxPerWindow");
        requirePositive(properties.getIpWindowSeconds(), "ipWindowSeconds");
        requirePositive(properties.getGlobalMaxPerWindow(), "globalMaxPerWindow");
        requirePositive(properties.getGlobalWindowSeconds(), "globalWindowSeconds");
    }

    /**
     * 判断本次匿名短信请求是否仍在配额内，并消耗对应计数。
     * @param clientIp 可信的直连客户端 IP；null 表示无法识别，只应用全局维度
     * @return true 表示允许继续发送
     */
    public boolean allow(String clientIp) {
        Long tenantId = TenantContextHolder.get();
        if (clientIp != null && !clientIp.isBlank()) {
            String ipKey = CacheConstants.tenantKey(CacheConstants.SMS_IP_RATE_LIMIT_KEY, tenantId) + clientIp.trim();
            if (!withinWindow(ipKey, properties.getIpMaxPerWindow(), properties.getIpWindowSeconds())) {
                return false;
            }
        }
        String globalKey = CacheConstants.tenantKey(CacheConstants.SMS_GLOBAL_RATE_LIMIT_KEY, tenantId);
        return withinWindow(globalKey, properties.getGlobalMaxPerWindow(), properties.getGlobalWindowSeconds());
    }

    private boolean withinWindow(String key, int maxPerWindow, long windowSeconds) {
        try {
            Long allowed = redisTemplate.execute(WINDOW_LIMIT, List.of(key), String.valueOf(maxPerWindow),
                    String.valueOf(TimeUnit.SECONDS.toMillis(windowSeconds)));
            return Long.valueOf(1L).equals(allowed);
        } catch (RuntimeException unavailable) {
            log.warn("SMS rate limit counter unavailable, denying request");
            return false;
        }
    }

    private static void requirePositive(long value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException("bixi.sms.rate-limit." + name + " must be positive");
        }
    }

}

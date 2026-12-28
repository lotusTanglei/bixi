package com.lotus.bixi.upms.config;

import com.lotus.bixi.upms.service.impl.SmsSendRateLimiter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.RedisTemplate;

/**
 * 匿名短信限流装配：阈值来自 {@code bixi.sms.rate-limit.*}，默认值见
 * {@link SmsRateLimitProperties}。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SmsRateLimitProperties.class)
public class SmsRateLimitConfiguration {

    @Bean
    public SmsSendRateLimiter smsSendRateLimiter(RedisTemplate<String, Object> redisTemplate,
            SmsRateLimitProperties properties) {
        return new SmsSendRateLimiter(redisTemplate, properties);
    }

}

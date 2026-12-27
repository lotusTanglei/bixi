package com.lotus.bixi.upms.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lotus.bixi.upms.config.NoticeSseRedisConfiguration;
import com.lotus.bixi.upms.service.impl.NoticeSseEmitterRegistry;
import com.lotus.bixi.upms.service.impl.NoticeSseRedisBroadcaster;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Verifies the SSE Redis fan-out is wired only when Redis auto-configuration is present. */
class NoticeSseRedisConfigurationTest {

    @Test
    void redisBackedContextRegistersBroadcasterAndListenerAfterRedisAutoConfiguration() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(NoticeSseRedisConfiguration.class,
                        RedisAutoConfiguration.class))
                .withPropertyValues("spring.data.redis.host=127.0.0.1", "spring.data.redis.port=1",
                        "spring.data.redis.timeout=100ms", "spring.data.redis.connect-timeout=100ms")
                .withBean(NoticeSseEmitterRegistry.class, NoticeSseEmitterRegistry::new)
                .withBean(ObjectMapper.class, ObjectMapper::new)
                // Do not open a real Redis subscription during the context test.
                .withBean(BeanPostProcessor.class, () -> new BeanPostProcessor() {
                    @Override
                    public Object postProcessAfterInitialization(Object bean, String beanName) {
                        if (bean instanceof RedisMessageListenerContainer) {
                            return mock(RedisMessageListenerContainer.class);
                        }
                        return bean;
                    }
                })
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(NoticeSseRedisBroadcaster.class);
                    assertThat(context).hasSingleBean(RedisMessageListenerContainer.class);
                });
    }

    @Test
    void contextWithoutRedisBeansKeepsLocalOnlyBehaviour() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(NoticeSseRedisConfiguration.class))
                .withBean(NoticeSseEmitterRegistry.class, NoticeSseEmitterRegistry::new)
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(NoticeSseRedisBroadcaster.class);
                    assertThat(context).doesNotHaveBean(RedisMessageListenerContainer.class);
                });
    }

    @Test
    void configurationClassIsNotComponentScannable() {
        assertThat(NoticeSseRedisConfiguration.class.isAnnotationPresent(
                org.springframework.context.annotation.Configuration.class)).isFalse();
    }

    @Test
    void autoConfigurationImportsFileListsTheSseRedisConfiguration() {
        ImportCandidates candidates = ImportCandidates.load(AutoConfiguration.class,
                NoticeSseRedisConfiguration.class.getClassLoader());
        assertThat(candidates.getCandidates())
                .contains("com.lotus.bixi.upms.config.NoticeSseRedisConfiguration");
    }
}

package com.lotus.bixi.common.seata;

import com.lotus.bixi.common.core.factory.YamlPropertySourceFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.PropertySource;

/**
 * Seata 配置类。
 *
 * <p>该配置只在 {@code seata.enabled=true} 时加载，默认关闭，避免未部署
 * Seata Server 的服务在启动阶段建立事务通道。数据源代理由
 * {@code seata-spring-boot-starter} 的自动配置完成，本类只负责加载 bixi 的
 * 默认参数模板。</p>
 *
 * @author 唐磊
 * @date 2025-01-01
 */
@ConditionalOnProperty(prefix = "seata", name = "enabled", havingValue = "true")
@PropertySource(value = "classpath:seata-config.yml", factory = YamlPropertySourceFactory.class)
@Configuration(proxyBeanMethods = false)
public class SeataAutoConfiguration {
}

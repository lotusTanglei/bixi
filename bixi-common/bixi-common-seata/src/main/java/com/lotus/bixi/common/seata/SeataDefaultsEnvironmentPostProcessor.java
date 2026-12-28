package com.lotus.bixi.common.seata;

import java.util.Collections;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * 为引入本模块的应用补充 {@code seata.enabled=false} 默认值。
 *
 * <p>Seata 官方 starter 的自动配置默认开启（{@code matchIfMissing=true}）。
 * 如果某个服务只添加依赖而没有显式配置，启动时就会尝试连接 Seata Server。
 * 这里把关闭状态作为最低优先级的默认值，显式配置（Nacos、application.yml、
 * 环境变量或启动参数）仍然可以覆盖。</p>
 *
 * @author 唐磊
 * @date 2026-12-28
 */
public class SeataDefaultsEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

	static final String DEFAULT_PROPERTY_SOURCE_NAME = "bixi-seata-defaults";

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		environment.getPropertySources()
			.addLast(new MapPropertySource(DEFAULT_PROPERTY_SOURCE_NAME,
					Collections.singletonMap("seata.enabled", Boolean.FALSE)));
	}

	@Override
	public int getOrder() {
		return Ordered.LOWEST_PRECEDENCE;
	}

}

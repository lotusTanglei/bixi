package com.lotus.bixi.common.seata;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class SeataDefaultsEnvironmentPostProcessorTest {

	private final SeataDefaultsEnvironmentPostProcessor postProcessor = new SeataDefaultsEnvironmentPostProcessor();

	@Test
	void disablesSeataWhenNoExplicitConfigurationExists() {
		MockEnvironment environment = new MockEnvironment();

		postProcessor.postProcessEnvironment(environment, new SpringApplication());

		assertThat(environment.getProperty("seata.enabled", Boolean.class)).isFalse();
	}

	@Test
	void keepsExplicitlyEnabledSeata() {
		MockEnvironment environment = new MockEnvironment();
		environment.setProperty("seata.enabled", "true");

		postProcessor.postProcessEnvironment(environment, new SpringApplication());

		assertThat(environment.getProperty("seata.enabled", Boolean.class)).isTrue();
	}

}

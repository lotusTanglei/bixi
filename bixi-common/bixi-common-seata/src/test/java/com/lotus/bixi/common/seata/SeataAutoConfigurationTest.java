package com.lotus.bixi.common.seata;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class SeataAutoConfigurationTest {

	private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
		.withConfiguration(AutoConfigurations.of(SeataAutoConfiguration.class));

	@Test
	void staysDisabledByDefault() {
		contextRunner.run(context -> assertThat(context).doesNotHaveBean(SeataAutoConfiguration.class));
	}

	@Test
	void loadsUndoLogTemplateWhenEnabled() {
		contextRunner.withPropertyValues("seata.enabled=true").run(context -> {
			assertThat(context).hasSingleBean(SeataAutoConfiguration.class);
			assertThat(context.getEnvironment().getProperty("seata.client.undo.log-table")).isEqualTo("undo_log");
			assertThat(context.getEnvironment().getProperty("seata.data-source-proxy-mode")).isEqualTo("AT");
		});
	}

	@Test
	void explicitPropertyCanDisableSeata() {
		contextRunner.withPropertyValues("seata.enabled=false")
			.run(context -> assertThat(context).doesNotHaveBean(SeataAutoConfiguration.class));
	}

}

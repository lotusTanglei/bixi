package com.lotus.bixi;

import com.lotus.bixi.generator.BixiGeneratorApplication;
import com.lotus.bixi.generator.config.BixiGeneratorDefaultProperties;
import com.lotus.bixi.generator.util.VelocityKit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the single-process composition uses the shared generator renderer.
 * This test deliberately avoids starting Spring, a datasource, or any service.
 */
class OfflineTemplateSingleAssemblyTest {

	@Test
	void singleCompositionExposesTheSharedGeneratorAndKeepsCloudEntrypointCloudOnly() {
		assertThat(BixiSingleApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
		assertThat(BixiGeneratorApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
		ConditionalOnProperty condition = BixiGeneratorApplication.class.getAnnotation(ConditionalOnProperty.class);
		assertThat(condition).isNotNull();
		assertThat(condition.name()).containsExactly("bixi.deployment.mode");
		assertThat(condition.havingValue()).isEqualTo("cloud");
		assertThat(new BixiGeneratorDefaultProperties().isEnabled()).isTrue();
		assertThat(VelocityKit.class.getName())
				.isEqualTo("com.lotus.bixi.generator.util.VelocityKit");
	}

	@Test
	void singleClasspathRendersTheContributionWithTheSameVelocityImplementation() throws Exception {
		Path repository = Path.of(System.getProperty("user.dir")).toAbsolutePath();
		while (repository != null && !Files.isDirectory(repository.resolve("examples/template-contribution"))) {
			repository = repository.getParent();
		}
		assertThat(repository).as("repository root").isNotNull();
		Path template = repository.resolve("examples/template-contribution/templates/example.java.vm");
		String source = Files.readString(template, StandardCharsets.UTF_8);
		Map<String, Object> model = new LinkedHashMap<>();
		model.put("packageName", "com.example.generated");
		model.put("packagePath", "com/example/generated");
		model.put("className", "OfflineContribution");
		String first = VelocityKit.renderStr(source, model);
		String second = VelocityKit.renderStr(source, model);

		assertThat(first).isEqualTo(second)
				.startsWith("package com.example.generated.api.dto;")
				.contains("record OfflineContributionContribution(String name)")
				.doesNotContain("${", "$className", "$packageName");
		assertThat(sha256(first.getBytes(StandardCharsets.UTF_8)))
				.isEqualTo(sha256(second.getBytes(StandardCharsets.UTF_8)));
	}

	private static String sha256(byte[] bytes) throws Exception {
		return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
	}
}

package com.lotus.bixi.generator.template;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lotus.bixi.generator.config.BixiGeneratorDefaultProperties;
import com.lotus.bixi.generator.template.remote.TemplateUpdatePackage;
import com.lotus.bixi.generator.template.remote.TemplateUpdatePackageLoader;
import com.lotus.bixi.generator.util.VelocityKit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Offline proof that the B1 contribution uses the production Velocity renderer and Java 17. */
class OfflineTemplateContributionRenderTest {

	private static final ObjectMapper JSON = new ObjectMapper();

	@TempDir
	Path temporary;

	@Test
	void rendersTheContributionTwiceToTheSameJava17CompilableBytes() throws Exception {
		TemplateUpdatePackage.TemplateFile template = contribution().templates().get(0);
		Map<String, Object> model = model("Customer");

		Rendered first = render(template, model);
		Rendered second = render(template, model);
		assertThat(first.path()).isEqualTo(
				"bixi-module/bixi-upms-api/src/main/java/com/example/generated/api/dto/CustomerContribution.java");
		assertThat(first.source()).isEqualTo(second.source());
		assertThat(first.bytes()).isEqualTo(second.bytes());
		assertThat(sha256(first.bytes())).isEqualTo(sha256(second.bytes()));
		assertThat(first.source())
				.contains("package com.example.generated.api.dto;")
				.contains("public record CustomerContribution(String name)")
				.doesNotContain("${", "$!", "#set(", "#if(");

		Path configuredOutput = Path.of(System.getProperty("bixi.template.contribution.output",
				temporary.resolve("formal").toString()));
		Path formalOutput = configuredOutput.resolve(first.path());
		Files.createDirectories(formalOutput.getParent());
		Files.write(formalOutput, first.bytes());
		assertThat(Files.readAllBytes(formalOutput)).isEqualTo(second.bytes());

		Path classes = configuredOutput.resolve("classes");
		compile(formalOutput, classes);
		try (URLClassLoader loader = new URLClassLoader(new URL[] { classes.toUri().toURL() }, null)) {
			Class<?> generated = loader.loadClass("com.example.generated.api.dto.CustomerContribution");
			assertThat(generated.isRecord()).isTrue();
			RecordComponent[] components = generated.getRecordComponents();
			assertThat(components).hasSize(1);
			assertThat(components[0].getName()).isEqualTo("name");
			Object instance = generated.getConstructor(String.class).newInstance("offline");
			assertThat(generated.getMethod("name").invoke(instance)).isEqualTo("offline");
		}
	}

	@Test
	void rejectsIllegalModelBeforeWritingFormalOutput() throws Exception {
		TemplateUpdatePackage.TemplateFile template = contribution().templates().get(0);
		Path formalOutput = temporary.resolve("formal");
		assertThatThrownBy(() -> renderValidated(template, model("../Escape"), formalOutput))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("className");
		assertThat(Files.exists(formalOutput)).isFalse();

		assertThatThrownBy(() -> renderValidated(template, model("Customer"), formalOutput,
				Map.of("packageName", "com.example.bad;delete")))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("packageName");
		assertThat(Files.exists(formalOutput)).isFalse();
	}

	@Test
	void rejectsUnresolvedVariablesBeforeWritingFormalOutput() throws Exception {
		TemplateUpdatePackage.TemplateFile template = contribution().templates().get(0);
		Map<String, Object> incomplete = model("Customer");
		incomplete.remove("packageName");
		Path formalOutput = temporary.resolve("formal");
		assertThatThrownBy(() -> renderValidated(template, incomplete, formalOutput))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("packageName");
		assertThat(Files.exists(formalOutput)).isFalse();
	}

	private static Rendered render(TemplateUpdatePackage.TemplateFile template, Map<String, Object> model) {
		String path = VelocityKit.renderStr(template.generatorPath(), model);
		String source = VelocityKit.renderStr(template.content(), model);
		return new Rendered(path, source, source.getBytes(StandardCharsets.UTF_8));
	}

	private static void renderValidated(TemplateUpdatePackage.TemplateFile template,
			Map<String, Object> original, Path formalOutput) throws IOException {
		renderValidated(template, original, formalOutput, Map.of());
	}

	private static void renderValidated(TemplateUpdatePackage.TemplateFile template,
			Map<String, Object> original, Path formalOutput, Map<String, Object> overrides) throws IOException {
		Map<String, Object> model = new LinkedHashMap<>(original);
		model.putAll(overrides);
		String packageName = required(model, "packageName");
		String packagePath = required(model, "packagePath");
		String className = required(model, "className");
		if (!packageName.matches("[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)*")) {
			throw new IllegalArgumentException("packageName is not a Java package");
		}
		if (!className.matches("[A-Z][A-Za-z0-9_$]*")) {
			throw new IllegalArgumentException("className is not a Java type name");
		}
		if (!packageName.replace('.', '/').equals(packagePath)) {
			throw new IllegalArgumentException("packagePath does not match packageName");
		}
		Rendered rendered = render(template, model);
		if (rendered.path().contains("${") || rendered.source().contains("${")
				|| rendered.source().contains("$!")) {
			throw new IllegalArgumentException("rendered template contains unresolved variables");
		}
		Files.createDirectories(formalOutput.getParent());
		Files.write(formalOutput, rendered.bytes());
	}

	private static String required(Map<String, Object> model, String field) {
		Object value = model.get(field);
		if (!(value instanceof String text) || text.isBlank()) {
			throw new IllegalArgumentException(field + " is required");
		}
		return text;
	}

	private static Map<String, Object> model(String className) {
		Map<String, Object> model = new LinkedHashMap<>();
		model.put("packageName", "com.example.generated");
		model.put("packagePath", "com/example/generated");
		model.put("className", className);
		model.put("apiPath", "bixi-module/bixi-upms-api");
		return model;
	}

	private static void compile(Path source, Path classes) throws IOException {
		JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
		if (compiler == null) throw new IllegalStateException("JDK compiler is unavailable");
		Files.createDirectories(classes);
		try (StandardJavaFileManager files = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
			var units = files.getJavaFileObjects(source.toFile());
			boolean success = compiler.getTask(null, files, null,
				List.of("--release", "17", "-d", classes.toString()), null, units).call();
			if (!success) throw new AssertionError("generated Java source did not compile");
		}
	}

	private static TemplateUpdatePackage contribution() throws IOException {
		Path root = Path.of(System.getProperty("bixi.template.contribution.root",
			repositoryRoot().resolve("examples/template-contribution").toString()));
		JsonNode sidecar = JSON.readTree(Files.readAllBytes(root.resolve("contribution.json")));
		JsonNode source = sidecar.path("source");
		BixiGeneratorDefaultProperties properties = new BixiGeneratorDefaultProperties();
		properties.setOnlineUrl(source.path("baseUrl").asText());
			List<String> allowedHosts = new java.util.ArrayList<>();
			source.path("allowedHosts").forEach(host -> allowedHosts.add(host.asText()));
		properties.setOnlineAllowedHosts(allowedHosts);
		properties.setOnlineRevision(source.path("revision").asText());
		properties.setOnlineManifestPath(source.path("manifestPath").asText());
		properties.setOnlineManifestSha256(source.path("manifestSha256").asText());
		byte[] manifest = Files.readAllBytes(root.resolve(properties.getOnlineManifestPath()));
		URI base = URI.create(properties.getOnlineUrl().replaceAll("/+$", "") + "/"
				+ properties.getOnlineRevision() + "/");
		Map<URI, byte[]> responses = new HashMap<>();
		responses.put(base.resolve(properties.getOnlineManifestPath()), manifest);
		JsonNode entries = JSON.readTree(manifest).path("templates");
		for (JsonNode entry : entries) {
			responses.put(base.resolve(entry.path("sourcePath").asText()),
					Files.readAllBytes(root.resolve(entry.path("sourcePath").asText())));
		}
		TemplateUpdatePackageLoader loader = new TemplateUpdatePackageLoader(properties,
				(uri, maximum) -> {
					byte[] bytes = responses.get(uri);
					if (bytes == null || bytes.length > maximum) throw new IllegalArgumentException("missing local fixture");
					return bytes;
				});
		return loader.load();
	}

	private static Path repositoryRoot() {
		for (Path candidate = Path.of("").toAbsolutePath(); candidate != null; candidate = candidate.getParent()) {
			if (Files.isDirectory(candidate.resolve("bixi-module/bixi-generator"))) return candidate;
		}
		throw new IllegalStateException("Cannot locate repository root");
	}

	private static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		}
		catch (Exception impossible) {
			throw new IllegalStateException(impossible);
		}
	}

	private record Rendered(String path, String source, byte[] bytes) {
	}
}

package com.lotus.bixi.generator.template.remote;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lotus.bixi.generator.config.BixiGeneratorDefaultProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The offline author example must remain consumable by the existing runtime verifier. */
class TemplateContributionCompatibilityTest {

	private static final ObjectMapper JSON = new ObjectMapper();

	@Test
	void existingLoaderVerifiesTheExactContributionExampleWithoutRenderingOrNetwork() throws IOException {
		Fixture fixture = example();
		TemplateUpdatePackageLoader.VerifiedManifest verified = fixture.loader().inspect();
		TemplateUpdatePackage result = fixture.loader().load(verified);

		assertThat(result.revision()).isEqualTo(fixture.properties().getOnlineRevision());
		assertThat(result.manifestDigest()).isEqualTo(fixture.properties().getOnlineManifestSha256());
		assertThat(result.groupName()).isEqualTo(fixture.manifest().path("groupName").asText());
		assertThat(result.templates()).hasSize(1);
		JsonNode entry = fixture.manifest().path("templates").get(0);
		TemplateUpdatePackage.TemplateFile template = result.templates().get(0);
		assertThat(template.templateName()).isEqualTo(entry.path("templateName").asText());
		assertThat(template.sourcePath()).isEqualTo(entry.path("sourcePath").asText());
		assertThat(template.generatorPath()).isEqualTo(entry.path("generatorPath").asText());
		assertThat(template.sha256()).isEqualTo(entry.path("sha256").asText());
		assertThat(template.content().getBytes(StandardCharsets.UTF_8))
				.isEqualTo(fixture.templateBytes().get(template.sourcePath()));
		assertThat(template.content()).contains("${className}");
		assertThat(fixture.requests()).containsExactly(
				fixture.root().resolve(fixture.properties().getOnlineManifestPath()),
				fixture.root().resolve(template.sourcePath()));
	}

	@ParameterizedTest
	@MethodSource("invalidManifests")
	void existingLoaderRejectsTheSameInvalidManifestRules(Consumer<ObjectNode> mutation, String reason)
			throws IOException {
		Fixture fixture = example();
		mutation.accept(fixture.manifest());
		fixture.replaceManifest(JSON.writeValueAsBytes(fixture.manifest()));

		assertThatThrownBy(() -> fixture.loader().load())
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining(reason);
	}

	static Stream<Arguments> invalidManifests() {
		Stream<Arguments> invalidFields = Stream.of(
				Arguments.of((Consumer<ObjectNode>) manifest -> manifest.put("revision", "f".repeat(40)), "revision"),
				Arguments.of((Consumer<ObjectNode>) manifest -> firstTemplate(manifest).put("sha256", "0".repeat(64)),
						"SHA-256"),
				Arguments.of((Consumer<ObjectNode>) manifest -> manifest.put("license", "MIT"), "manifest无效"),
				Arguments.of((Consumer<ObjectNode>) manifest -> firstTemplate(manifest).put("sourcePath", "../secret"),
						"来源路径"),
				Arguments.of((Consumer<ObjectNode>) manifest -> firstTemplate(manifest).put("generatorPath", "../outside.java"),
						"生成路径"),
				Arguments.of((Consumer<ObjectNode>) manifest -> manifest.put("schemaVersion", 2), "版本"));
		Stream<Arguments> javaBlankFields = IntStream.rangeClosed(0x1c, 0x1f).boxed().flatMap(codePoint -> {
			String blank = Character.toString(codePoint);
			return Stream.of(
					Arguments.of((Consumer<ObjectNode>) manifest -> manifest.put("groupName", blank), "模板组名称"),
					Arguments.of((Consumer<ObjectNode>) manifest -> firstTemplate(manifest).put("templateName", blank),
							"模板名称"),
					Arguments.of((Consumer<ObjectNode>) manifest -> firstTemplate(manifest).put("generatorPath", blank),
							"生成路径"));
		});
		return Stream.concat(invalidFields, javaBlankFields);
	}

	@ParameterizedTest
	@MethodSource("invalidSourceHosts")
	void existingLoaderRejectsInvalidOrNormalizedSourceHostsBeforeDownloading(String url, List<String> allowedHosts)
			throws IOException {
		Fixture fixture = example();
		fixture.properties().setOnlineUrl(url);
		fixture.properties().setOnlineAllowedHosts(allowedHosts);

		assertThatThrownBy(() -> fixture.loader().load()).isInstanceOf(IllegalArgumentException.class);
		assertThat(fixture.requests()).isEmpty();
	}

	static Stream<Arguments> invalidSourceHosts() {
		return Stream.of(
				Arguments.of("https://127.1/bixi", List.of("127.0.0.1")),
				Arguments.of("https://-bad.example/bixi", List.of("-bad.example")),
				Arguments.of("https://foo..bar/bixi", List.of("foo..bar")),
				Arguments.of("https://example.1com/bixi", List.of("example.1com")));
	}

	@Test
	void existingLoaderRejectsDuplicateJsonKeysInsteadOfSilentlyReplacingThem() throws IOException {
		Fixture fixture = example();
		String json = JSON.writeValueAsString(fixture.manifest());
		fixture.replaceManifest(("{\"schemaVersion\":1," + json.substring(1)).getBytes(StandardCharsets.UTF_8));

		assertThatThrownBy(() -> fixture.loader().load())
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("manifest无效");
	}

	@Test
	void existingLoaderRequiresTheIndependentManifestDigestPin() throws IOException {
		Fixture fixture = example();
		fixture.properties().setOnlineManifestSha256("0".repeat(64));

		assertThatThrownBy(() -> fixture.loader().load())
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("manifest SHA-256");
	}

	private static ObjectNode firstTemplate(ObjectNode manifest) {
		return (ObjectNode) manifest.path("templates").get(0);
	}

	private static Fixture example() throws IOException {
		Path example = repositoryRoot().resolve("examples/template-contribution");
		JsonNode source = JSON.readTree(Files.readAllBytes(example.resolve("contribution.json"))).path("source");
		BixiGeneratorDefaultProperties properties = new BixiGeneratorDefaultProperties();
		properties.setOnlineUrl(source.path("baseUrl").asText());
		List<String> allowedHosts = new ArrayList<>();
		source.path("allowedHosts").forEach(host -> allowedHosts.add(host.asText()));
		properties.setOnlineAllowedHosts(allowedHosts);
		properties.setOnlineRevision(source.path("revision").asText());
		properties.setOnlineManifestPath(source.path("manifestPath").asText());
		properties.setOnlineManifestSha256(source.path("manifestSha256").asText());
		byte[] manifestBytes = Files.readAllBytes(example.resolve(properties.getOnlineManifestPath()));
		ObjectNode manifest = (ObjectNode) JSON.readTree(manifestBytes);
		URI root = URI.create(properties.getOnlineUrl().replaceAll("/+$", "")
				+ "/" + properties.getOnlineRevision() + "/");
		Map<String, byte[]> templateBytes = new HashMap<>();
		Map<URI, byte[]> responses = new HashMap<>();
		responses.put(root.resolve(properties.getOnlineManifestPath()), manifestBytes);
		for (JsonNode entry : manifest.path("templates")) {
			String sourcePath = entry.path("sourcePath").asText();
			byte[] content = Files.readAllBytes(example.resolve(sourcePath));
			templateBytes.put(sourcePath, content);
			responses.put(root.resolve(sourcePath), content);
		}
		return new Fixture(properties, root, manifest, templateBytes, responses, new ArrayList<>());
	}

	private static Path repositoryRoot() {
		for (Path candidate = Path.of("").toAbsolutePath(); candidate != null; candidate = candidate.getParent()) {
			if (Files.isDirectory(candidate.resolve("bixi-module/bixi-generator"))) return candidate;
		}
		throw new IllegalStateException("Cannot locate repository contribution example");
	}

	private static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException(impossible);
		}
	}

	private record Fixture(BixiGeneratorDefaultProperties properties, URI root, ObjectNode manifest,
			Map<String, byte[]> templateBytes, Map<URI, byte[]> responses, List<URI> requests) {

		TemplateUpdatePackageLoader loader() {
			return new TemplateUpdatePackageLoader(properties, (uri, maximumBytes) -> {
				requests.add(uri);
				byte[] bytes = responses.get(uri);
				if (bytes == null) throw new IllegalArgumentException("Unexpected local fixture URI: " + uri);
				if (bytes.length > maximumBytes) throw new IllegalArgumentException("Local fixture exceeds loader limit");
				return bytes;
			});
		}

		void replaceManifest(byte[] bytes) {
			responses.put(root.resolve(properties.getOnlineManifestPath()), bytes);
			properties.setOnlineManifestSha256(sha256(bytes));
		}
	}
}

package com.lotus.bixi.common.oss.local;

import com.amazonaws.services.s3.model.S3Object;
import com.lotus.bixi.common.oss.core.FileProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalFileTemplateTest {

	@TempDir
	Path tempDir;

	private LocalFileTemplate template;

	@BeforeEach
	void setUp() {
		LocalFileProperties local = new LocalFileProperties();
		local.setEnable(true);
		local.setBasePath(tempDir.resolve("files").toString());
		FileProperties properties = new FileProperties();
		properties.setLocal(local);
		template = new LocalFileTemplate(properties);
	}

	@Test
	void roundTripUnderBasePathStillWorks() throws Exception {
		template.putObject("bixi", "a/b.txt", stream("hello"), "text/plain");
		Path written = tempDir.resolve("files/bixi/a/b.txt");
		assertThat(Files.readString(written)).isEqualTo("hello");

		try (S3Object object = template.getObject("bixi", "a/b.txt")) {
			assertThat(new String(object.getObjectContent().readAllBytes(), StandardCharsets.UTF_8))
				.isEqualTo("hello");
		}

		template.removeObject("bixi", "a/b.txt");
		assertThat(written).doesNotExist();
	}

	@Test
	void rejectsObjectTraversalOutsideTheBucket() throws Exception {
		Path outside = tempDir.resolve("outside.txt");
		Files.writeString(outside, "keep");

		assertThatThrownBy(() -> template.putObject("bixi", "../../outside.txt", stream("pwn"), null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(Files.readString(outside)).isEqualTo("keep");

		assertThatThrownBy(() -> template.getObject("bixi", "../outside.txt"))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> template.removeObject("bixi", "../outside.txt"))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(outside).exists();
	}

	@Test
	void rejectsBucketTraversalAndAbsolutePaths() throws Exception {
		assertThatThrownBy(() -> template.createBucket("../escape"))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(tempDir.resolve("escape")).doesNotExist();

		Path absolute = tempDir.resolve("absolute.txt").toAbsolutePath();
		assertThatThrownBy(() -> template.putObject("bixi", absolute.toString(), stream("pwn"), null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(absolute).doesNotExist();

		assertThatThrownBy(() -> template.putObject("", "a.txt", stream("pwn"), null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> template.putObject("..", "a.txt", stream("pwn"), null))
			.isInstanceOf(IllegalArgumentException.class);
	}

	private static InputStream stream(String value) {
		return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
	}
}

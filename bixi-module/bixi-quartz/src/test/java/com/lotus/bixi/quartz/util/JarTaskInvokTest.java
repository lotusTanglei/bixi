package com.lotus.bixi.quartz.util;

import com.lotus.bixi.quartz.entity.SysJob;
import com.lotus.bixi.quartz.exception.TaskException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JarTaskInvokTest {

	@TempDir
	Path tempDirectory;

	@Test
	void rejectsANonZeroJavaProcessExit() throws Exception {
		Path invalidJar = tempDirectory.resolve("invalid.jar");
		Files.writeString(invalidJar, "not a jar");
		SysJob job = SysJob.builder().name("jar-job").executePath(invalidJar.toString()).build();

		assertThatThrownBy(() -> new JarTaskInvok().invokMethod(job))
			.isInstanceOf(TaskException.class)
			.hasMessageContaining("非零状态");
	}

	@Test
	void doesNotExposeChildProcessOutputInTheFailureMessage() throws Exception {
		Path script = tempDirectory.resolve("secret.jar");
		// The file only needs to exist; the java launcher will reject it and may
		// produce a diagnostic containing the path. That path must stay server-side.
		Files.writeString(script, "not a jar");
		SysJob job = SysJob.builder().name("jar-output-job").executePath(script.toString()).build();

		assertThatThrownBy(() -> new JarTaskInvok().invokMethod(job))
			.isInstanceOf(TaskException.class)
			.hasMessageNotContaining(script.toString());
	}
}

package com.lotus.bixi.quartz.util;

import com.lotus.bixi.quartz.entity.SysJob;
import com.lotus.bixi.quartz.exception.TaskException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 反射型定时任务必须命中服务端白名单，否则保存和执行都要被拒绝。
 */
class JobInvokeTargetAllowlistTest {

	private static final String ARBITRARY_CLASS = "java.lang.Thread";

	@Test
	void emptyWhitelistRejectsEveryReflectiveTarget() {
		JobInvokeTargetAllowlist allowlist = new JobInvokeTargetAllowlist("");

		assertThat(allowlist.isAllowed(ARBITRARY_CLASS, "run")).isFalse();
		assertThat(allowlist.rejectionReason("1", ARBITRARY_CLASS, "run")).isNotNull();
		assertThat(allowlist.rejectionReason("2", "sysUserServiceImpl", "removeById")).isNotNull();
	}

	@Test
	void onlyExactClassAndMethodPairsAreAllowed() {
		JobInvokeTargetAllowlist allowlist = new JobInvokeTargetAllowlist(
				" com.example.task.BillingTask#run , com.example.task.ReportTask#collect ");

		assertThat(allowlist.isAllowed("com.example.task.BillingTask", "run")).isTrue();
		assertThat(allowlist.isAllowed("com.example.task.ReportTask", "collect")).isTrue();
		assertThat(allowlist.isAllowed("com.example.task.BillingTask", "deleteAll")).isFalse();
		assertThat(allowlist.isAllowed("java.lang.Thread", "run")).isFalse();
		assertThat(allowlist.isAllowed(null, "run")).isFalse();
		assertThat(allowlist.isAllowed("com.example.task.BillingTask", null)).isFalse();
	}

	@Test
	void methodWildcardAllowsEveryMethodOfARegisteredTargetOnly() {
		JobInvokeTargetAllowlist allowlist = new JobInvokeTargetAllowlist("demo#*");

		assertThat(allowlist.isAllowed("demo", "demoMethod")).isTrue();
		assertThat(allowlist.isAllowed("demo", "missingMethod")).isTrue();
		assertThat(allowlist.isAllowed("sysUserServiceImpl", "removeById")).isFalse();
		assertThat(allowlist.isAllowed("demo", null)).isFalse();
	}

	@Test
	void restAndJarTasksAreNotBoundToTheReflectiveWhitelist() {
		JobInvokeTargetAllowlist allowlist = new JobInvokeTargetAllowlist("");

		assertThat(allowlist.requiresAllowlist("1")).isTrue();
		assertThat(allowlist.requiresAllowlist("2")).isTrue();
		assertThat(allowlist.requiresAllowlist("3")).isFalse();
		assertThat(allowlist.requiresAllowlist("4")).isFalse();
		assertThat(allowlist.rejectionReason("3", null, null)).isNull();
	}

	@Test
	void javaClassInvokerRejectsUnlistedClassBeforeLoadingIt() {
		JavaClassTaskInvok invok = new JavaClassTaskInvok(new JobInvokeTargetAllowlist("com.example.task.BillingTask#run"));

		assertThatThrownBy(() -> invok.invokMethod(job("1", ARBITRARY_CLASS, "run")))
			.isInstanceOf(TaskException.class)
			.hasMessageContaining(JobInvokeTargetAllowlist.ALLOWED_TARGETS_PROPERTY);
	}

	@Test
	void springBeanInvokerRejectsUnlistedBeanBeforeLookup() {
		SpringBeanTaskInvok invok = new SpringBeanTaskInvok(new JobInvokeTargetAllowlist("com.example.task.BillingTask#run"));

		assertThatThrownBy(() -> invok.invokMethod(job("2", "sysUserServiceImpl", "removeById")))
			.isInstanceOf(TaskException.class)
			.hasMessageContaining(JobInvokeTargetAllowlist.ALLOWED_TARGETS_PROPERTY);
	}

	private SysJob job(String type, String className, String methodName) {
		SysJob job = SysJob.builder()
			.name("allowlist-test")
			.group("tests")
			.type(type)
			.className(className)
			.methodName(methodName)
			.build();
		job.setId(1L);
		job.setTenantId(1L);
		return job;
	}

}

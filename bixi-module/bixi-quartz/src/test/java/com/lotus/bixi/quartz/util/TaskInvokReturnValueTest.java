package com.lotus.bixi.quartz.util;

import com.lotus.bixi.common.core.util.SpringContextHolder;
import com.lotus.bixi.quartz.entity.SysJob;
import com.lotus.bixi.quartz.exception.TaskException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A task method with no return value must not be reported as a failed execution;
 * only an explicit failure marker is a business failure.
 */
class TaskInvokReturnValueTest {

	private static final String JAVA_TARGETS = JavaTasks.class.getName()
			+ "#voidRun," + JavaTasks.class.getName() + "#nullRun,"
			+ JavaTasks.class.getName() + "#successRun," + JavaTasks.class.getName() + "#failedRun,"
			+ JavaTasks.class.getName() + "#emptyRun";

	private static final String SPRING_TARGETS = "springTasks#voidRun,springTasks#nullRun,"
			+ "springTasks#successRun,springTasks#failedRun,springTasks#emptyRun";

	private final JavaClassTaskInvok javaClassInvok = new JavaClassTaskInvok(new JobInvokeTargetAllowlist(JAVA_TARGETS));

	@AfterEach
	void clearSpringContext() {
		SpringContextHolder.clearHolder();
	}

	@Test
	void javaClassVoidAndNullReturnsAreSuccessful() {
		assertThatCode(() -> javaClassInvok.invokMethod(job("1", JavaTasks.class.getName(), "voidRun")))
			.doesNotThrowAnyException();
		assertThatCode(() -> javaClassInvok.invokMethod(job("1", JavaTasks.class.getName(), "nullRun")))
			.doesNotThrowAnyException();
		assertThatCode(() -> javaClassInvok.invokMethod(job("1", JavaTasks.class.getName(), "successRun")))
			.doesNotThrowAnyException();
	}

	@Test
	void javaClassExplicitFailureMarkerStillFails() {
		assertThatThrownBy(() -> javaClassInvok.invokMethod(job("1", JavaTasks.class.getName(), "failedRun")))
			.isInstanceOf(TaskException.class);
		assertThatThrownBy(() -> javaClassInvok.invokMethod(job("1", JavaTasks.class.getName(), "emptyRun")))
			.isInstanceOf(TaskException.class);
	}

	@Test
	void springBeanVoidAndNullReturnsAreSuccessful() {
		ApplicationContext context = mock(ApplicationContext.class);
		SpringTasks bean = new SpringTasks();
		when(context.getBean("springTasks")).thenReturn(bean);
		new SpringContextHolder().setApplicationContext(context);
		SpringBeanTaskInvok invok = new SpringBeanTaskInvok(new JobInvokeTargetAllowlist(SPRING_TARGETS));

		assertThatCode(() -> invok.invokMethod(job("2", "springTasks", "voidRun")))
			.doesNotThrowAnyException();
		assertThatCode(() -> invok.invokMethod(job("2", "springTasks", "nullRun")))
			.doesNotThrowAnyException();
		assertThatCode(() -> invok.invokMethod(job("2", "springTasks", "successRun")))
			.doesNotThrowAnyException();
	}

	@Test
	void springBeanExplicitFailureMarkerStillFails() {
		ApplicationContext context = mock(ApplicationContext.class);
		SpringTasks bean = new SpringTasks();
		when(context.getBean("springTasks")).thenReturn(bean);
		new SpringContextHolder().setApplicationContext(context);
		SpringBeanTaskInvok invok = new SpringBeanTaskInvok(new JobInvokeTargetAllowlist(SPRING_TARGETS));

		assertThatThrownBy(() -> invok.invokMethod(job("2", "springTasks", "failedRun")))
			.isInstanceOf(TaskException.class);
		assertThatThrownBy(() -> invok.invokMethod(job("2", "springTasks", "emptyRun")))
			.isInstanceOf(TaskException.class);
	}

	private SysJob job(String type, String className, String methodName) {
		SysJob job = SysJob.builder()
			.name("return-value-test")
			.group("tests")
			.type(type)
			.className(className)
			.methodName(methodName)
			.build();
		job.setId(1L);
		job.setTenantId(1L);
		return job;
	}

	public static class JavaTasks {

		public void voidRun() {
		}

		public String nullRun() {
			return null;
		}

		public String successRun() {
			return "0";
		}

		public String failedRun() {
			return "1";
		}

		public String emptyRun() {
			return "";
		}
	}

	public static class SpringTasks {

		public void voidRun() {
		}

		public String nullRun() {
			return null;
		}

		public String successRun() {
			return "0";
		}

		public String failedRun() {
			return "1";
		}

		public String emptyRun() {
			return "";
		}
	}
}

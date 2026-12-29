package com.lotus.bixi.quartz.util;

import com.lotus.bixi.quartz.constants.JobTypeQuartzEnum;
import com.lotus.bixi.quartz.exception.TaskException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 定时任务反射调用白名单。
 * <p>
 * java class（type=1）与 spring bean（type=2）任务会按 className/methodName 反射执行代码，
 * 只有显式登记在服务端配置 {@code bixi.quartz.invoke.allowed-targets} 中的 class#method 才允许执行。
 * 默认空表示拒绝全部反射型任务，避免任意类/方法被调度器调用。
 *
 * @author bixi
 */
@Component
public class JobInvokeTargetAllowlist {

	/**
	 * 逗号分隔的白名单条目，格式为 {@code 全限定类名#方法名} 或 {@code spring bean 名称#方法名}；
	 * 方法名可用 {@code *} 表示该类的全部方法。
	 */
	static final String ALLOWED_TARGETS_PROPERTY = "bixi.quartz.invoke.allowed-targets";

	static final String METHOD_WILDCARD = "*";

	static final String NOT_ALLOWED_MESSAGE = "定时任务的类与方法未在服务端白名单中，请联系管理员在 "
			+ ALLOWED_TARGETS_PROPERTY + " 中登记";

	private final Set<String> allowedTargets;

	public JobInvokeTargetAllowlist() {
		this(System.getProperty(ALLOWED_TARGETS_PROPERTY));
	}

	@Autowired
	public JobInvokeTargetAllowlist(Environment environment) {
		this(environment.getProperty(ALLOWED_TARGETS_PROPERTY));
	}

	public JobInvokeTargetAllowlist(String configuredTargets) {
		this.allowedTargets = parse(configuredTargets);
	}

	/**
	 * java class 与 spring bean 任务需要白名单校验；rest、jar 任务不使用这两个字段反射执行。
	 * @param jobType 任务类型
	 * @return 是否需要白名单校验
	 */
	public boolean requiresAllowlist(String jobType) {
		return JobTypeQuartzEnum.JAVA.getType().equals(jobType)
				|| JobTypeQuartzEnum.SPRING_BEAN.getType().equals(jobType);
	}

	/**
	 * 判断 class/method 是否在白名单中。
	 * @param className 全限定类名或 spring bean 名称
	 * @param methodName 方法名
	 * @return 是否允许执行
	 */
	public boolean isAllowed(String className, String methodName) {
		if (className == null || methodName == null) {
			return false;
		}
		String targetClass = className.trim();
		return allowedTargets.contains(targetClass + "#" + methodName.trim())
				|| allowedTargets.contains(targetClass + "#" + METHOD_WILDCARD);
	}

	/**
	 * 保存/更新任务时的校验结果。
	 * @return 允许执行时返回 null，否则返回拒绝原因
	 */
	public String rejectionReason(String jobType, String className, String methodName) {
		if (!requiresAllowlist(jobType) || isAllowed(className, methodName)) {
			return null;
		}
		return NOT_ALLOWED_MESSAGE;
	}

	/**
	 * 执行任务前的强制校验，非白名单目标一律拒绝。
	 * @param className 全限定类名或 spring bean 名称
	 * @param methodName 方法名
	 * @throws TaskException 目标不在白名单中
	 */
	public void checkAllowed(String className, String methodName) throws TaskException {
		if (!isAllowed(className, methodName)) {
			throw new TaskException(NOT_ALLOWED_MESSAGE);
		}
	}

	private static Set<String> parse(String configuredTargets) {
		if (configuredTargets == null || configuredTargets.isBlank()) {
			return Collections.emptySet();
		}
		return Arrays.stream(configuredTargets.split(","))
			.map(String::trim)
			.filter(target -> target.contains("#"))
			.collect(Collectors.toUnmodifiableSet());
	}

}

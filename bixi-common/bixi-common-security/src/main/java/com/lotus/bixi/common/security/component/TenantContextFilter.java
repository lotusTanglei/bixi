package com.lotus.bixi.common.security.component;

import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.common.core.constant.SecurityConstants;
import com.lotus.bixi.common.security.service.BixiUser;
import com.lotus.bixi.upms.api.service.TenantStatusService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import cn.hutool.extra.spring.SpringUtil;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Extracts tenant ID from the authenticated BixiUser and sets it in TenantContextHolder.
 * Clears the context after the request completes.
 *
 * @author bixi
 * @date 2026-09-21
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class TenantContextFilter extends OncePerRequestFilter {

	/**
	 * 匿名请求允许用 TENANT-ID 选择租户的路径（逗号分隔，Ant 风格）。
	 * 默认只放行登录换发 Token 的端点，以及只发送租户内短信验证码、不读写租户业务数据的短信入口。
	 */
	static final String ANONYMOUS_TENANT_PATHS_PROPERTY = "bixi.security.tenant.anonymous-select-paths";

	/**
	 * 可选：匿名请求允许选择的租户 ID 白名单（逗号分隔）。未配置时不限制具体租户。
	 */
	static final String ANONYMOUS_TENANT_IDS_PROPERTY = "bixi.security.tenant.anonymous-select-tenant-ids";

	private static final List<String> DEFAULT_ANONYMOUS_TENANT_PATHS = List.of("/oauth2/token", "/mobile/*");

	private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
				throws ServletException, IOException {
		try {
			Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
			Long headerTenantId = parseTenant(request.getHeader(SecurityConstants.TENANT_HEADER));
			if (headerTenantId == null) {
				headerTenantId = parseTenant(request.getHeader("TENANT-ID"));
			}
			boolean unauthenticated = authentication == null || !authentication.isAuthenticated()
					|| authentication instanceof AnonymousAuthenticationToken;
			Long principalTenantId = null;
			boolean superAdmin = false;
			if (!unauthenticated && authentication.getPrincipal() instanceof BixiUser bixiUser) {
				principalTenantId = bixiUser.getTenantId();
				superAdmin = bixiUser.getId() != null && bixiUser.getId().equals(1L)
						|| authentication.getAuthorities().stream().anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
			}
			boolean allTenantsRequested = "ALL".equalsIgnoreCase(request.getHeader(SecurityConstants.TENANT_SCOPE_HEADER));
			if (allTenantsRequested) {
				if (!superAdmin || principalTenantId == null) {
					writeError(response, HttpServletResponse.SC_FORBIDDEN, "tenant_scope_forbidden");
					return;
				}
				if (headerTenantId != null) {
					writeError(response, HttpServletResponse.SC_BAD_REQUEST, "tenant_scope_conflict");
					return;
				}
				TenantContextHolder.set(principalTenantId);
				TenantContextHolder.setReadOnlySwitch(true);
				TenantContextHolder.setAllTenantsReadOnly(true);
			}
			else if (principalTenantId != null) {
				if (headerTenantId != null && !principalTenantId.equals(headerTenantId) && !superAdmin) {
					writeError(response, HttpServletResponse.SC_FORBIDDEN, "tenant_mismatch");
					return;
				}
				boolean switched = headerTenantId != null && superAdmin && !principalTenantId.equals(headerTenantId);
				TenantContextHolder.set(headerTenantId != null && superAdmin ? headerTenantId : principalTenantId);
				TenantContextHolder.setReadOnlySwitch(switched);
				TenantContextHolder.setAllTenantsReadOnly(false);
			}
			else if (headerTenantId != null) {
				// Only unauthenticated login flows may choose a tenant before identity exists.
				// Client-credentials and other non-BixiUser principals have no tenant identity.
				if (!unauthenticated) {
					writeError(response, HttpServletResponse.SC_FORBIDDEN, "tenant_identity_forbidden");
					return;
				}
				Long anonymousTenantId = trustedAnonymousTenantId(request, headerTenantId);
				if (anonymousTenantId == null) {
					// 匿名请求的 TENANT-ID 不可信：未在服务端白名单内的路径或租户一律忽略，
					// 回退到默认租户，避免匿名客户端读写任意租户数据。
					log.warn("匿名请求的租户头未被信任，已回退默认租户: path={}, tenantId={}",
							requestPath(request), headerTenantId);
					TenantContextHolder.set(SecurityConstants.DEFAULT_TENANT_ID);
				}
				else {
					TenantContextHolder.set(anonymousTenantId);
				}
				TenantContextHolder.setAllTenantsReadOnly(false);
			}
			else if (unauthenticated) {
				// Keep legacy login clients working while the tenant header is optional.
				TenantContextHolder.set(SecurityConstants.DEFAULT_TENANT_ID);
				TenantContextHolder.setAllTenantsReadOnly(false);
			}
			// Actuator probes are intentionally unauthenticated and must remain independent
			// of tenant data availability (otherwise /actuator/health can deadlock startup).
			if (!isActuatorRequest(request) && TenantContextHolder.get() != null && !checkTenantStatus(response)) {
				return;
			}
			filterChain.doFilter(request, response);
		}
		finally {
			TenantContextHolder.clear();
		}
	}

	/**
	 * 匿名请求只有在服务端放行的路径上、且满足可选租户白名单时才允许选择租户。
	 * 内部服务调用（Feign 携带 from=Y，网关会剥离外部请求的同名头）沿用上游已确定的租户。
	 * @return 允许使用的租户 ID；不允许时返回 null
	 */
	private Long trustedAnonymousTenantId(HttpServletRequest request, Long headerTenantId) {
		if (isInternalCall(request)) {
			return headerTenantId;
		}
		if (!isAnonymousTenantPathAllowed(requestPath(request))) {
			return null;
		}
		boolean whitelisted = anonymousTenantIdWhitelist()
			.map(allowedTenantIds -> allowedTenantIds.contains(headerTenantId))
			.orElse(true);
		return whitelisted ? headerTenantId : null;
	}

	private boolean isAnonymousTenantPathAllowed(String servletPath) {
		if (servletPath == null) {
			return false;
		}
		String configured = property(ANONYMOUS_TENANT_PATHS_PROPERTY);
		List<String> patterns;
		if (configured == null) {
			patterns = DEFAULT_ANONYMOUS_TENANT_PATHS;
		}
		else if (configured.isBlank()) {
			// 显式配置为空表示匿名请求一律不允许选择租户。
			patterns = List.of();
		}
		else {
			patterns = splitToList(configured);
		}
		return patterns.stream().anyMatch(pattern -> PATH_MATCHER.match(pattern, servletPath));
	}

	/**
	 * 未配置租户白名单时返回 empty（不限制具体租户）；配置了但无有效 ID 时返回空集合（全部拒绝）。
	 */
	private Optional<Set<Long>> anonymousTenantIdWhitelist() {
		String configured = property(ANONYMOUS_TENANT_IDS_PROPERTY);
		if (configured == null || configured.isBlank()) {
			return Optional.empty();
		}
		return Optional.of(splitToList(configured).stream()
			.map(this::parseTenant)
			.filter(Objects::nonNull)
			.collect(Collectors.toUnmodifiableSet()));
	}

	private List<String> splitToList(String configured) {
		return Arrays.stream(configured.split(",")).map(String::trim).filter(value -> !value.isEmpty()).toList();
	}

	/**
	 * 内部服务调用判定：Feign 请求带 from=Y，网关会移除外部请求的 from 头，
	 * 因此登录等匿名流程在 Auth→UPMS 之间传递的租户可以视为服务端上下文。
	 */
	private boolean isInternalCall(HttpServletRequest request) {
		return SecurityConstants.FROM_IN.equals(request.getHeader(SecurityConstants.FROM));
	}

	/**
	 * 取容器内路径（去掉 context-path），servletPath 为空时回退到 requestURI。
	 */
	private String requestPath(HttpServletRequest request) {
		String servletPath = request.getServletPath();
		if (servletPath != null && !servletPath.isEmpty()) {
			return servletPath;
		}
		String requestUri = request.getRequestURI();
		String contextPath = request.getContextPath();
		if (requestUri != null && contextPath != null && !contextPath.isEmpty() && requestUri.startsWith(contextPath)) {
			return requestUri.substring(contextPath.length());
		}
		return requestUri;
	}

	private String property(String name) {
		try {
			Environment environment = SpringUtil.getBean(Environment.class);
			return environment == null ? null : environment.getProperty(name);
		}
		catch (RuntimeException ex) {
			// 未启动 Spring 上下文（例如单元测试）时使用内置默认值。
			return null;
		}
	}

	private boolean isActuatorRequest(HttpServletRequest request) {
		String uri = request.getRequestURI();
		return uri != null && (uri.equals("/actuator") || uri.startsWith("/actuator/"));
	}

	private Long parseTenant(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			long tenantId = Long.parseLong(value);
			return tenantId > 0 ? tenantId : null;
		}
		catch (NumberFormatException ignored) {
			return null;
		}
	}

	private boolean checkTenantStatus(HttpServletResponse response) throws IOException {
		var services = SpringUtil.getBeansOfType(TenantStatusService.class);
		if (services.isEmpty()) {
			return true;
		}
		TenantStatusService service = services.values().stream()
				.filter(candidate -> candidate.getClass().getName().contains("SysTenantServiceImpl"))
				.findFirst().orElse(services.values().iterator().next());
		TenantStatusService.TenantStatus tenant = service.getStatus(TenantContextHolder.get());
		if (tenant == null) {
			writeError(response, HttpServletResponse.SC_FORBIDDEN, "tenant_not_found");
			return false;
		}
		if (tenant.disabled()) {
			writeError(response, HttpServletResponse.SC_FORBIDDEN, "tenant_disabled");
			return false;
		}
		if (tenant.expired(LocalDateTime.now())) {
			writeError(response, HttpServletResponse.SC_FORBIDDEN, "tenant_expired");
			return false;
		}
		return true;
	}

	private void writeError(HttpServletResponse response, int status, String code) throws IOException {
		response.setStatus(status);
		response.setContentType("application/json;charset=UTF-8");
		response.getWriter().write("{\"code\":\"" + code + "\"}");
	}

}

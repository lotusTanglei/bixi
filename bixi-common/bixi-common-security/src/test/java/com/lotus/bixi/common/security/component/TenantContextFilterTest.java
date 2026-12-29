package com.lotus.bixi.common.security.component;

import cn.hutool.extra.spring.SpringUtil;
import com.lotus.bixi.common.core.constant.SecurityConstants;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.upms.api.service.TenantStatusService;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.DefaultOAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;

class TenantContextFilterTest {

	@AfterEach
	void clearContext() {
		SecurityContextHolder.clearContext();
		TenantContextHolder.clear();
	}

	@Test
	void anonymousAuthenticationGetsDefaultTenantBeforeOAuthClientAuthentication()
			throws ServletException, IOException {
		SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
				"test-key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
		var seenTenant = new AtomicReference<Long>();
		var request = new MockHttpServletRequest();
		var response = new MockHttpServletResponse();

		try (MockedStatic<SpringUtil> spring = mockStatic(SpringUtil.class)) {
			spring.when(() -> SpringUtil.getBeansOfType(TenantStatusService.class)).thenReturn(Map.of());
			new TenantContextFilter().doFilter(request, response, (ignoredRequest, ignoredResponse) ->
					seenTenant.set(TenantContextHolder.get()));
		}

		assertThat(seenTenant).hasValue(1L);
		assertThat(TenantContextHolder.get()).isNull();
	}

	@Test
	void actuatorProbeSkipsTenantStatusLookup() throws ServletException, IOException {
		SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
				"test-key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
		var request = new MockHttpServletRequest("GET", "/actuator/health");
		var response = new MockHttpServletResponse();
		var invoked = new AtomicReference<Boolean>(false);

		try (MockedStatic<SpringUtil> spring = mockStatic(SpringUtil.class)) {
			spring.when(() -> SpringUtil.getBeansOfType(TenantStatusService.class))
				.thenAnswer(invocation -> {
					invoked.set(true);
					return Map.of();
				});
			new TenantContextFilter().doFilter(request, response, (ignoredRequest, ignoredResponse) -> {
				assertThat(TenantContextHolder.get()).isEqualTo(1L);
			});
		}

		assertThat(invoked).hasValue(false);
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(TenantContextHolder.get()).isNull();
	}

	@Test
	void ordinaryUserCannotRequestAllTenantScope() throws ServletException, IOException {
		var user = new com.lotus.bixi.common.security.service.BixiUser(
				42L, 7L, 42L, "tenant-user", "N/A", null, true, true, true, true,
				AuthorityUtils.createAuthorityList("ROLE_USER"));
		SecurityContextHolder.getContext().setAuthentication(
				new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
		var request = new MockHttpServletRequest();
		request.addHeader("X-Tenant-Scope", "ALL");
		var response = new MockHttpServletResponse();

		new TenantContextFilter().doFilter(request, response, (ignoredRequest, ignoredResponse) ->
				org.junit.jupiter.api.Assertions.fail("ordinary user must not enter all-tenant scope"));

		assertThat(response.getStatus()).isEqualTo(403);
		assertThat(response.getContentAsString()).contains("tenant_scope_forbidden");
		assertThat(TenantContextHolder.get()).isNull();
	}

	@Test
	void platformAdminGetsReadOnlyAllTenantScope() throws ServletException, IOException {
		var user = new com.lotus.bixi.common.security.service.BixiUser(
				1L, 7L, 1L, "admin", "N/A", null, true, true, true, true,
				AuthorityUtils.createAuthorityList("ROLE_SUPER_ADMIN"));
		SecurityContextHolder.getContext().setAuthentication(
				new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
		var request = new MockHttpServletRequest();
		request.addHeader("X-Tenant-Scope", "ALL");
		var response = new MockHttpServletResponse();
		var seen = new AtomicReference<Boolean>();

		try (MockedStatic<SpringUtil> spring = mockStatic(SpringUtil.class)) {
			spring.when(() -> SpringUtil.getBeansOfType(TenantStatusService.class)).thenReturn(Map.of());
			new TenantContextFilter().doFilter(request, response, (ignoredRequest, ignoredResponse) ->
					seen.set(allTenantsReadOnly()));
		}

		assertThat(seen).hasValue(true);
		assertThat(TenantContextHolder.get()).isNull();
	}

	@Test
	void authenticatedNonUserCannotSelectTenantWithHeader() throws ServletException, IOException {
		OAuth2AuthenticatedPrincipal client = new DefaultOAuth2AuthenticatedPrincipal(
				"service-client", Map.of("clientId", "bixi"), AuthorityUtils.NO_AUTHORITIES);
		SecurityContextHolder.getContext().setAuthentication(
				UsernamePasswordAuthenticationToken.authenticated(client, null, AuthorityUtils.NO_AUTHORITIES));
		var request = new MockHttpServletRequest("GET", "/admin/dict/page");
		request.addHeader("X-Tenant-Id", "42");
		var response = new MockHttpServletResponse();
		var reached = new AtomicReference<Boolean>(false);

		new TenantContextFilter().doFilter(request, response, (ignoredRequest, ignoredResponse) ->
				reached.set(true));

		assertThat(reached.get()).isFalse();
		assertThat(response.getStatus()).isEqualTo(403);
		assertThat(response.getContentAsString()).contains("tenant_identity_forbidden");
		assertThat(TenantContextHolder.get()).isNull();
	}

	@Test
	void unauthenticatedLoginCanStillSelectTenantWithHeader() throws ServletException, IOException {
		var request = new MockHttpServletRequest("POST", "/oauth2/token");
		request.addHeader("X-Tenant-Id", "42");
		var response = new MockHttpServletResponse();
		var seenTenant = new AtomicReference<Long>();

		try (MockedStatic<SpringUtil> spring = mockStatic(SpringUtil.class)) {
			spring.when(() -> SpringUtil.getBeansOfType(TenantStatusService.class)).thenReturn(Map.of());
			new TenantContextFilter().doFilter(request, response, (ignoredRequest, ignoredResponse) ->
					seenTenant.set(TenantContextHolder.get()));
		}

		assertThat(seenTenant).hasValue(42L);
		assertThat(response.getStatus()).isEqualTo(200);
	}

	@Test
	void anonymousSmsCodeRequestCanStillSelectTenant() throws ServletException, IOException {
		SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
				"test-key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
		var request = new MockHttpServletRequest("GET", "/mobile/13800000000");
		request.addHeader("X-Tenant-Id", "42");
		var response = new MockHttpServletResponse();
		var seenTenant = new AtomicReference<Long>();

		try (MockedStatic<SpringUtil> spring = mockStatic(SpringUtil.class)) {
			spring.when(() -> SpringUtil.getBeansOfType(TenantStatusService.class)).thenReturn(Map.of());
			new TenantContextFilter().doFilter(request, response, (ignoredRequest, ignoredResponse) ->
					seenTenant.set(TenantContextHolder.get()));
		}

		assertThat(seenTenant).hasValue(42L);
	}

	@Test
	void internalServiceCallKeepsTenantEstablishedUpstream() throws ServletException, IOException {
		var request = new MockHttpServletRequest("GET", "/user/info/query");
		request.addHeader("X-Tenant-Id", "42");
		request.addHeader(SecurityConstants.FROM, SecurityConstants.FROM_IN);
		var response = new MockHttpServletResponse();
		var seenTenant = new AtomicReference<Long>();

		try (MockedStatic<SpringUtil> spring = mockStatic(SpringUtil.class)) {
			spring.when(() -> SpringUtil.getBeansOfType(TenantStatusService.class)).thenReturn(Map.of());
			new TenantContextFilter().doFilter(request, response, (ignoredRequest, ignoredResponse) ->
					seenTenant.set(TenantContextHolder.get()));
		}

		assertThat(seenTenant).hasValue(42L);
	}

	@Test
	void anonymousRequestOutsideLoginEndpointsIgnoresTenantHeader() throws ServletException, IOException {
		SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
				"test-key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
		var request = new MockHttpServletRequest("POST", "/register/user");
		request.addHeader("X-Tenant-Id", "42");
		var response = new MockHttpServletResponse();
		var seenTenant = new AtomicReference<Long>();

		try (MockedStatic<SpringUtil> spring = mockStatic(SpringUtil.class)) {
			spring.when(() -> SpringUtil.getBeansOfType(TenantStatusService.class)).thenReturn(Map.of());
			new TenantContextFilter().doFilter(request, response, (ignoredRequest, ignoredResponse) ->
					seenTenant.set(TenantContextHolder.get()));
		}

		assertThat(seenTenant).hasValue(SecurityConstants.DEFAULT_TENANT_ID);
		assertThat(response.getStatus()).isEqualTo(200);
	}

	@Test
	void anonymousTenantSelectionIsLimitedByServerSideWhitelist() throws ServletException, IOException {
		var request = new MockHttpServletRequest("POST", "/oauth2/token");
		request.addHeader("X-Tenant-Id", "42");
		var response = new MockHttpServletResponse();
		var seenTenant = new AtomicReference<Long>();
		var environment = new MockEnvironment()
			.withProperty("bixi.security.tenant.anonymous-select-tenant-ids", "7");

		try (MockedStatic<SpringUtil> spring = mockStatic(SpringUtil.class)) {
			spring.when(() -> SpringUtil.getBeansOfType(TenantStatusService.class)).thenReturn(Map.of());
			spring.when(() -> SpringUtil.getBean(org.springframework.core.env.Environment.class))
				.thenReturn(environment);
			new TenantContextFilter().doFilter(request, response, (ignoredRequest, ignoredResponse) ->
					seenTenant.set(TenantContextHolder.get()));
		}

		assertThat(seenTenant).hasValue(SecurityConstants.DEFAULT_TENANT_ID);
	}

	@Test
	void anonymousTenantSelectionCanBeDisabledCompletely() throws ServletException, IOException {
		var request = new MockHttpServletRequest("POST", "/oauth2/token");
		request.addHeader("X-Tenant-Id", "42");
		var response = new MockHttpServletResponse();
		var seenTenant = new AtomicReference<Long>();
		var environment = new MockEnvironment().withProperty("bixi.security.tenant.anonymous-select-paths", "");

		try (MockedStatic<SpringUtil> spring = mockStatic(SpringUtil.class)) {
			spring.when(() -> SpringUtil.getBeansOfType(TenantStatusService.class)).thenReturn(Map.of());
			spring.when(() -> SpringUtil.getBean(org.springframework.core.env.Environment.class))
				.thenReturn(environment);
			new TenantContextFilter().doFilter(request, response, (ignoredRequest, ignoredResponse) ->
					seenTenant.set(TenantContextHolder.get()));
		}

		assertThat(seenTenant).hasValue(SecurityConstants.DEFAULT_TENANT_ID);
	}

	private static boolean allTenantsReadOnly() {
		try {
			return (Boolean) TenantContextHolder.class.getMethod("isAllTenantsReadOnly").invoke(null);
		}
		catch (ReflectiveOperationException error) {
			throw new AssertionError(error);
		}
	}
}

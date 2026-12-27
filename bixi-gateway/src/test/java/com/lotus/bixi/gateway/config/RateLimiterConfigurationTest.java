package com.lotus.bixi.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.security.Principal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimiterConfigurationTest {

    private final KeyResolver resolver = new RateLimiterConfiguration().trustedClientKeyResolver();

    @Test
    void authenticatedRequestUsesPrincipalNameInsteadOfSpoofableHeaders() {
        var authentication = UsernamePasswordAuthenticationToken.authenticated("alice", "n/a",
                AuthorityUtils.NO_AUTHORITIES);
        var exchange = exchange("10.0.0.7",
                Map.of("X-User-Id", "other-user", "X-Tenant-Id", "999"),
                Mono.<Principal>just(authentication));
        assertThat(resolver.resolve(exchange).block()).isEqualTo("user:alice");
    }

    @Test
    void unauthenticatedRequestFallsBackToPeerAddressNotHeaders() {
        var exchange = exchange("10.0.0.8",
                Map.of("X-User-Id", "spoofed", "X-Forwarded-For", "203.0.113.5"),
                Mono.empty());
        assertThat(resolver.resolve(exchange).block()).isEqualTo("ip:10.0.0.8");
    }

    @Test
    void anonymousAuthenticationIsTreatedAsPeerAddress() {
        var anonymous = new AnonymousAuthenticationToken("key", "anonymousUser",
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));
        var exchange = exchange("10.0.0.9", Map.of("X-Tenant-Id", "1"), Mono.<Principal>just(anonymous));
        assertThat(resolver.resolve(exchange).block()).isEqualTo("ip:10.0.0.9");
    }

    @Test
    void applicationYamlAppliesRequestRateLimiterToAllRoutes() throws Exception {
        var sources = new YamlPropertySourceLoader().load("gateway-application",
                new ClassPathResource("application.yml"));
        MutablePropertySources properties = new MutablePropertySources();
        sources.forEach(properties::addLast);
        var resolver = new PropertySourcesPropertyResolver(properties);

        assertThat(resolver.getProperty("spring.cloud.gateway.default-filters[0].name"))
                .isEqualTo("RequestRateLimiter");
        assertThat(resolver.getProperty("spring.cloud.gateway.default-filters[0].args.key-resolver"))
                .isEqualTo("#{@trustedClientKeyResolver}");
        assertThat(resolver.getProperty(
                "spring.cloud.gateway.default-filters[0].args.redis-rate-limiter.replenishRate")).isEqualTo("100");
        assertThat(resolver.getProperty(
                "spring.cloud.gateway.default-filters[0].args.redis-rate-limiter.burstCapacity")).isEqualTo("200");
        assertThat(resolver.getProperty(
                "spring.cloud.gateway.default-filters[0].args.redis-rate-limiter.requestedTokens")).isEqualTo("1");
        assertThat(RateLimiterConfiguration.class.getMethod("trustedClientKeyResolver")).isNotNull();
    }

    private static ServerWebExchange exchange(String address, Map<String, String> headers, Mono<Principal> principal) {
        var builder = MockServerHttpRequest.get("/admin/demo").remoteAddress(new InetSocketAddress(address, 12345));
        for (var header : headers.entrySet()) {
            builder.header(header.getKey(), header.getValue());
        }
        return MockServerWebExchange.from(builder.build()).mutate().principal(principal).build();
    }
}

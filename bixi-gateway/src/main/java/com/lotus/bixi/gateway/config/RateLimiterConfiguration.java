package com.lotus.bixi.gateway.config;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;

/**
 * Rate-limit keys from identities the gateway can trust, never from caller-supplied headers.
 */
@Configuration(proxyBeanMethods = false)
public class RateLimiterConfiguration {

	@Bean
	public KeyResolver trustedClientKeyResolver() {
		return exchange -> exchange.getPrincipal()
				.filter(Authentication.class::isInstance)
				.map(Authentication.class::cast)
				.filter(auth -> auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken))
				.filter(auth -> StringUtils.hasText(auth.getName()))
				.map(auth -> "user:" + auth.getName())
				.defaultIfEmpty("ip:" + remoteAddress(exchange));
	}

	private static String remoteAddress(ServerWebExchange exchange) {
		InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
		if (remote == null) {
			return "unknown";
		}
		if (remote.getAddress() != null) {
			return remote.getAddress().getHostAddress();
		}
		return StringUtils.hasText(remote.getHostString()) ? remote.getHostString() : "unknown";
	}
}

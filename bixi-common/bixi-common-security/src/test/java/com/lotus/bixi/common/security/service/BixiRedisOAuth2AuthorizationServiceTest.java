package com.lotus.bixi.common.security.service;

import com.lotus.bixi.common.core.util.RedisUtils;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

import java.time.Instant;
import java.util.concurrent.TimeUnit;

import static org.mockito.Mockito.mockStatic;

class BixiRedisOAuth2AuthorizationServiceTest {

    @Test
    void saveDeletesAccessTokenReplacedByRefresh() {
        Instant issuedAt = Instant.now();
        RegisteredClient client = RegisteredClient.withId("client-id")
                .clientId("browser-client")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.PASSWORD)
                .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                .build();
        OAuth2RefreshToken refresh = new OAuth2RefreshToken("refresh-token", issuedAt, issuedAt.plusSeconds(7200));
        OAuth2Authorization previous = OAuth2Authorization.withRegisteredClient(client)
                .id("old-access")
                .principalName("alice")
                .authorizationGrantType(AuthorizationGrantType.PASSWORD)
                .accessToken(new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "old-access",
                        issuedAt, issuedAt.plusSeconds(3600)))
                .refreshToken(refresh)
                .build();
        OAuth2Authorization refreshed = OAuth2Authorization.from(previous)
                .accessToken(new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "new-access",
                        issuedAt, issuedAt.plusSeconds(3600)))
                .build();

        try (MockedStatic<RedisUtils> redis = mockStatic(RedisUtils.class)) {
            redis.when(() -> RedisUtils.get("token::refresh_token::refresh-token")).thenReturn(previous);

            new BixiRedisOAuth2AuthorizationService().save(refreshed);

            redis.verify(() -> RedisUtils.del("token::access_token::old-access"));
            redis.verify(() -> RedisUtils.set("token::access_token::new-access", refreshed, 3600L,
                    TimeUnit.SECONDS));
        }
    }
}

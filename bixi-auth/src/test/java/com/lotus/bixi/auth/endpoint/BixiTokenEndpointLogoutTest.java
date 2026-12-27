package com.lotus.bixi.auth.endpoint;

import com.lotus.bixi.common.core.constant.CommonConstants;
import com.lotus.bixi.common.core.util.R;
import com.lotus.bixi.upms.api.service.ClientDetailsQueryService;
import com.lotus.bixi.upms.api.service.TokenManagementService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class BixiTokenEndpointLogoutTest {

    private TokenManagementService tokenManagementService;
    private BixiTokenEndpoint endpoint;

    @BeforeEach
    void setUp() {
        tokenManagementService = mock(TokenManagementService.class);
        when(tokenManagementService.removeTokenById(anyString())).thenReturn(R.ok(true));
        endpoint = new BixiTokenEndpoint(mock(OAuth2AuthorizationService.class),
                mock(ClientDetailsQueryService.class), tokenManagementService);
    }

    @Test
    void logoutParsesBearerSchemeCaseInsensitively() {
        for (String scheme : List.of("Bearer", "bearer", "BEARER")) {
            R<Boolean> result = endpoint.logout(scheme + " logout-token");
            assertThat(result.getCode()).isEqualTo(CommonConstants.SUCCESS);
        }
        verify(tokenManagementService, times(3)).removeTokenById("logout-token");
    }

    @Test
    void blankAuthorizationRemainsIdempotentNoOp() {
        R<Boolean> result = endpoint.logout(" ");
        assertThat(result.getCode()).isEqualTo(CommonConstants.SUCCESS);
        verifyNoInteractions(tokenManagementService);
    }

    @Test
    void malformedAuthorizationIsRejectedWithoutRevoking() {
        R<Boolean> result = endpoint.logout("Basic logout-token");
        assertThat(result.getCode()).isNotEqualTo(CommonConstants.SUCCESS);
        verifyNoInteractions(tokenManagementService);
    }
}

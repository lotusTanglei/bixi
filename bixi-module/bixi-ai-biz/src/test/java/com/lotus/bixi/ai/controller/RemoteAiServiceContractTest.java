package com.lotus.bixi.ai.controller;

import com.lotus.bixi.ai.api.dto.ChatDTO;
import com.lotus.bixi.ai.api.feign.RemoteAiService;
import com.lotus.bixi.common.feign.annotation.NoToken;
import com.lotus.bixi.common.security.annotation.HasPermission;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.SpringQueryMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;

import static org.assertj.core.api.Assertions.assertThat;

/** Keeps the Feign AI client and the served AI chat endpoint on the same HTTP contract. */
class RemoteAiServiceContractTest {

    @Test
    void remoteAiChatIsPostJsonAndMatchesThePermissionProtectedAiEndpoint() throws Exception {
        Method remote = RemoteAiService.class.getMethod("chat", ChatDTO.class);
        assertThat(remote.getAnnotation(GetMapping.class)).isNull();
        assertThat(remote.getAnnotation(NoToken.class)).isNull();
        PostMapping remotePost = remote.getAnnotation(PostMapping.class);
        assertThat(remotePost).isNotNull();
        assertThat(remotePost.value()).containsExactly("/ai/chat");
        Parameter remoteParameter = remote.getParameters()[0];
        assertThat(remoteParameter.isAnnotationPresent(RequestBody.class)).isTrue();
        assertThat(remoteParameter.isAnnotationPresent(SpringQueryMap.class)).isFalse();

        RequestMapping controllerMapping = AiController.class.getAnnotation(RequestMapping.class);
        assertThat(controllerMapping).isNotNull();
        assertThat(controllerMapping.value()).containsExactly("/ai");
        Method served = AiController.class.getMethod("chat", ChatDTO.class);
        PostMapping servedPost = served.getAnnotation(PostMapping.class);
        assertThat(servedPost).isNotNull();
        assertThat(servedPost.value()).containsExactly("/chat");
        assertThat(served.getParameters()[0].isAnnotationPresent(RequestBody.class)).isTrue();
        HasPermission permission = served.getAnnotation(HasPermission.class);
        assertThat(permission).isNotNull();
        assertThat(permission.value()).containsExactly("ai_chat_add");
    }
}

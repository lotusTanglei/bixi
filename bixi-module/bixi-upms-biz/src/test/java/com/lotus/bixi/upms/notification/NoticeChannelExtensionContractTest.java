package com.lotus.bixi.upms.notification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.upms.api.constant.NoticeChannel;
import com.lotus.bixi.upms.api.dto.NoticeChannelRequest;
import com.lotus.bixi.upms.api.dto.NoticeChannelResult;
import com.lotus.bixi.upms.api.entity.SysUser;
import com.lotus.bixi.upms.api.service.NoticeChannelSender;
import com.lotus.bixi.upms.service.SysUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.Arguments;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NoticeChannelExtensionContractTest {

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    @Test
    void providerCompilesWithOnlyTheApiArtifactAndJdk(@TempDir Path directory) throws Exception {
        Path source = directory.resolve("StandaloneProvider.java");
        Files.writeString(source, """
                import com.lotus.bixi.upms.api.constant.NoticeChannel;
                import com.lotus.bixi.upms.api.dto.NoticeChannelRequest;
                import com.lotus.bixi.upms.api.dto.NoticeChannelResult;
                import com.lotus.bixi.upms.api.service.NoticeChannelSender;
                public final class StandaloneProvider implements NoticeChannelSender {
                    public NoticeChannel channel() { return NoticeChannel.EMAIL; }
                    public NoticeChannelResult send(NoticeChannelRequest request) {
                        new NoticeChannelRequest(channel(), 7L, 99L, "title", "body");
                        new NoticeChannelRequest(channel(), 7L, 99L, 22L, "title", "body");
                        new NoticeChannelRequest(channel(), 7L, 99L, 22L, "title", "body", "to")
                            .withUserNoticeId(55L);
                        return request.tenantId() == null
                            ? NoticeChannelResult.failed("TENANT_NOT_SET", "required")
                            : NoticeChannelResult.success();
                    }
                }
                """);
        Path apiClasses = Path.of(NoticeChannelSender.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI());
        ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler).as("the contract test requires the project JDK").isNotNull();

        int exitCode = compiler.run(null, diagnostics, diagnostics, "--release", "17", "-proc:none",
                "-classpath", apiClasses.toString(), "-d", directory.toString(), source.toString());

        assertThat(exitCode).withFailMessage(diagnostics.toString(StandardCharsets.UTF_8)).isZero();
        assertThat(directory.resolve("StandaloneProvider.class")).exists();
    }

    @ParameterizedTest
    @ValueSource(strings = {"cloud", "single"})
    void bothModesAssembleTheSameDispatcherAndApiProvider(String mode) {
        RecordingProvider provider = new RecordingProvider(NoticeChannel.EMAIL);
        SysUserService users = users(user(7L));
        TenantContextHolder.set(7L);

        context(mode, users).withBean("emailProvider", NoticeChannelSender.class, () -> provider)
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(NoticeChannelDispatcher.class)
                            .hasSingleBean(NoticeChannelSender.class);
                    NoticeChannelResult result = context.getBean(NoticeChannelDispatcher.class)
                            .dispatch(request(NoticeChannel.EMAIL), 22L);
                    assertThat(result).isEqualTo(NoticeChannelResult.success());
                    assertThat(provider.calls).isEqualTo(1);
                });
    }

    @ParameterizedTest
    @CsvSource({"cloud,false", "cloud,true", "single,false", "single,true"})
    void existingProvidersBindConfigurationAndShareTheSameAssembly(String mode, boolean enabled)
            throws Exception {
        TenantContextHolder.set(7L);
        NoticeHttpClient http = mock(NoticeHttpClient.class);
        when(http.post(any(), anyString(), anyMap(), any())).thenReturn(new NoticeHttpResponse(204, ""));
        List<NoticeChannel> channels = List.of(NoticeChannel.EMAIL, NoticeChannel.SMS,
                NoticeChannel.WECHAT, NoticeChannel.WEBHOOK);
        String[] properties = channels.stream().flatMap(channel -> {
            String name = channel.name().toLowerCase(Locale.ROOT);
            String prefix = "bixi.notice.channels." + name;
            return Stream.of(prefix + ".enabled=" + enabled,
                    prefix + ".endpoint=https://provider.example.test/" + name);
        }).toArray(String[]::new);

        context(mode, users(user(7L)))
                .withUserConfiguration(NoticeChannelConfiguration.class, EmailNoticeChannelSender.class,
                        SmsNoticeChannelSender.class, WechatNoticeChannelSender.class,
                        WebhookNoticeChannelSender.class)
                .withBean(NoticeHttpClient.class, () -> http)
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withPropertyValues("bixi.notice.channels.webhook.signing-secret=webhook-test-signing-secret")
                .withPropertyValues(properties)
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(NoticeChannelDispatcher.class)
                            .hasSingleBean(EmailNoticeChannelSender.class)
                            .hasSingleBean(SmsNoticeChannelSender.class)
                            .hasSingleBean(WechatNoticeChannelSender.class)
                            .hasSingleBean(WebhookNoticeChannelSender.class);
                    assertThat(context.getBeansOfType(NoticeChannelSender.class)).hasSize(4);
                    NoticeChannelDispatcher dispatcher = context.getBean(NoticeChannelDispatcher.class);
                    for (NoticeChannel channel : channels) {
                        NoticeChannelResult result = dispatcher.dispatch(request(channel).withUserNoticeId(55L), 22L);
                        if (enabled) {
                            assertThat(result).isEqualTo(NoticeChannelResult.success());
                        } else {
                            assertFailure(result, "DISABLED");
                        }
                    }
                });

        if (!enabled) {
            verifyNoInteractions(http);
            return;
        }
        ArgumentCaptor<URI> endpoints = ArgumentCaptor.forClass(URI.class);
        ArgumentCaptor<String> bodies = ArgumentCaptor.forClass(String.class);
        verify(http, times(4)).post(endpoints.capture(), bodies.capture(), anyMap(), any());
        ObjectMapper mapper = new ObjectMapper();
        for (int index = 0; index < channels.size(); index++) {
            NoticeChannel channel = channels.get(index);
            assertThat(endpoints.getAllValues().get(index)).isEqualTo(
                    URI.create("https://provider.example.test/" + channel.name().toLowerCase(Locale.ROOT)));
            JsonNode payload = mapper.readTree(bodies.getAllValues().get(index));
            assertThat(payload.path("tenantId").asLong()).isEqualTo(7L);
            assertThat(payload.path("noticeId").asLong()).isEqualTo(99L);
            assertThat(payload.path("recipientId").asLong()).isEqualTo(22L);
            assertThat(payload.path("userNoticeId").asLong()).isEqualTo(55L);
            assertThat(payload.path("title").asText()).isEqualTo("title");
            assertThat(payload.path("content").asText()).isEqualTo("body");
            switch (channel) {
                case EMAIL -> assertThat(payload.path("to").asText()).isEqualTo("person@example.test");
                case SMS -> assertThat(payload.path("to").asText()).isEqualTo("13800138000");
                case WECHAT -> assertThat(payload.path("openid").asText()).isEqualTo("wx-openid");
                case WEBHOOK -> assertThat(payload.has("to")).isFalse();
                case IN_APP -> throw new AssertionError("SSE is outside the provider contract");
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"cloud,false", "cloud,true", "single,false", "single,true"})
    void duplicateProvidersFailStartupRegardlessOfOrderOrEnabledState(String mode, boolean reverse) {
        RecordingProvider enabled = new RecordingProvider(NoticeChannel.EMAIL);
        RecordingProvider disabled = new RecordingProvider(NoticeChannel.EMAIL);
        disabled.enabled = false;
        NoticeChannelSender first = reverse ? disabled : enabled;
        NoticeChannelSender second = reverse ? enabled : disabled;

        context(mode, users(user(7L)))
                .withBean("firstProvider", NoticeChannelSender.class, () -> first)
                .withBean("secondProvider", NoticeChannelSender.class, () -> second)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class)
                            .hasStackTraceContaining("EMAIL");
                    assertThat(enabled.calls + disabled.calls).isZero();
                });
    }

    @Test
    void invalidRegistrationsAreExplicitlyRejected() {
        SysUserService users = users(user(7L));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new NoticeChannelDispatcher(Arrays.asList((NoticeChannelSender) null), users));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new NoticeChannelDispatcher(List.of(new RecordingProvider(null)), users));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new NoticeChannelDispatcher(List.of(new RecordingProvider(NoticeChannel.IN_APP)), users));
    }

    @ParameterizedTest
    @ValueSource(strings = {"cloud", "single"})
    void providerFreeAssemblyFailsDeliveryWithoutFallback(String mode) {
        TenantContextHolder.set(7L);
        context(mode, users(user(7L))).run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(NoticeChannelDispatcher.class)
                    .doesNotHaveBean(NoticeChannelSender.class);
            assertFailure(context.getBean(NoticeChannelDispatcher.class)
                    .dispatch(request(NoticeChannel.EMAIL), 22L), "CHANNEL_UNAVAILABLE");
        });
    }

    @Test
    void missingProviderDoesNotInvokeAnotherChannel() {
        TenantContextHolder.set(7L);
        RecordingProvider sms = new RecordingProvider(NoticeChannel.SMS);
        assertFailure(dispatcher(sms, users(user(7L))).dispatch(request(NoticeChannel.EMAIL), 22L),
                "CHANNEL_UNAVAILABLE");
        assertThat(sms.calls).isZero();
    }

    @ParameterizedTest
    @EnumSource(value = NoticeChannel.class, names = "IN_APP", mode = EnumSource.Mode.EXCLUDE)
    void disabledProviderIsNeverInvokedEvenWhenItWouldClaimSuccess(NoticeChannel channel) {
        TenantContextHolder.set(7L);
        RecordingProvider provider = new RecordingProvider(channel);
        provider.enabled = false;
        SysUser recipient = new SysUser();
        recipient.setTenantId(7L);

        NoticeChannelResult result = dispatcher(provider, users(recipient)).dispatch(request(channel), 22L);

        assertFailure(result, "DISABLED");
        assertThat(result.message()).isEqualTo(channel + " delivery is disabled");
        assertThat(provider.calls).isZero();
    }

    @ParameterizedTest
    @MethodSource("invalidTenantContexts")
    void missingOrMismatchedTenantContextNeverResolvesRecipientOrSends(
            Long requestTenant, Long currentTenant, String code) {
        if (currentTenant != null) {
            TenantContextHolder.set(currentTenant);
        }
        SysUserService users = mock(SysUserService.class);
        RecordingProvider provider = new RecordingProvider(NoticeChannel.EMAIL);
        NoticeChannelRequest request = new NoticeChannelRequest(NoticeChannel.EMAIL, requestTenant,
                99L, "title", "body");

        assertFailure(dispatcher(provider, users).dispatch(request, 22L), code);
        verifyNoInteractions(users);
        assertThat(provider.calls).isZero();
    }

    static Stream<Arguments> invalidTenantContexts() {
        return Stream.of(Arguments.of(null, 7L, "TENANT_NOT_SET"),
                Arguments.of(0L, 7L, "TENANT_NOT_SET"),
                Arguments.of(-1L, 7L, "TENANT_NOT_SET"),
                Arguments.of(7L, null, "TENANT_MISMATCH"),
                Arguments.of(7L, 8L, "TENANT_MISMATCH"));
    }

    @ParameterizedTest
    @MethodSource("invalidRecipientTenants")
    void unprovenRecipientTenantNeverReachesProvider(Long recipientTenant) {
        TenantContextHolder.set(7L);
        RecordingProvider provider = new RecordingProvider(NoticeChannel.EMAIL);

        assertFailure(dispatcher(provider, users(user(recipientTenant)))
                .dispatch(request(NoticeChannel.EMAIL), 22L), "TENANT_MISMATCH");
        assertThat(provider.calls).isZero();
    }

    static Stream<Arguments> invalidRecipientTenants() {
        return Stream.of(Arguments.of((Long) null), Arguments.of(8L));
    }

    @ParameterizedTest
    @EnumSource(value = NoticeChannel.class, names = "IN_APP", mode = EnumSource.Mode.EXCLUDE)
    void existingChannelsReceiveOnlyResolvedRecipientAndPreserveCallerFields(NoticeChannel channel) {
        TenantContextHolder.set(7L);
        RecordingProvider provider = new RecordingProvider(channel);
        NoticeChannelRequest untrusted = new NoticeChannelRequest(channel, 7L, 99L, 999L,
                "title", "body", "untrusted-address", 55L);

        assertThat(dispatcher(provider, users(user(7L))).dispatch(untrusted, 22L).delivered()).isTrue();
        String address = switch (channel) {
            case EMAIL -> "person@example.test";
            case SMS -> "13800138000";
            case WECHAT -> "wx-openid";
            case WEBHOOK -> null;
            case IN_APP -> throw new AssertionError("SSE is outside the provider contract");
        };
        assertThat(provider.received).isEqualTo(new NoticeChannelRequest(channel, 7L, 99L, 22L,
                "title", "body", address, 55L));
        assertThat(provider.calls).isEqualTo(1);
    }

    @Test
    void wechatFallsBackToTheExistingMiniProgramOpenid() {
        TenantContextHolder.set(7L);
        RecordingProvider provider = new RecordingProvider(NoticeChannel.WECHAT);
        SysUser recipient = user(7L);
        recipient.setWxOpenid(" ");

        assertThat(dispatcher(provider, users(recipient)).dispatch(request(NoticeChannel.WECHAT), 22L)
                .delivered()).isTrue();
        assertThat(provider.received.address()).isEqualTo("mini-openid");
    }

    @ParameterizedTest
    @EnumSource(value = NoticeChannel.class, names = {"EMAIL", "SMS", "WECHAT"})
    void missingAddressIsRejectedBeforeInvokingProvider(NoticeChannel channel) {
        TenantContextHolder.set(7L);
        RecordingProvider provider = new RecordingProvider(channel);
        SysUser recipient = new SysUser();
        recipient.setTenantId(7L);

        assertFailure(dispatcher(provider, users(recipient)).dispatch(request(channel), 22L),
                "RECIPIENT_ADDRESS_MISSING");
        assertThat(provider.calls).isZero();
    }

    @Test
    void providerExceptionRemainsAnObservableSendFailure() {
        TenantContextHolder.set(7L);
        RecordingProvider provider = new RecordingProvider(NoticeChannel.EMAIL);
        provider.failure = new IllegalStateException("provider unavailable");

        NoticeChannelResult result = dispatcher(provider, users(user(7L)))
                .dispatch(request(NoticeChannel.EMAIL), 22L);

        assertFailure(result, "SEND_EXCEPTION");
        assertThat(result.message()).isEqualTo("provider unavailable");
        assertThat(provider.calls).isEqualTo(1);
    }

    @Test
    void inAppRemainsOnTheSsePath() {
        TenantContextHolder.set(7L);
        RecordingProvider provider = new RecordingProvider(NoticeChannel.EMAIL);
        SysUserService users = mock(SysUserService.class);

        assertFailure(dispatcher(provider, users).dispatch(request(NoticeChannel.IN_APP), 22L),
                "IN_APP_HANDLED_BY_SSE");
        verifyNoInteractions(users);
        assertThat(provider.calls).isZero();
    }

    private static ApplicationContextRunner context(String mode, SysUserService users) {
        return new ApplicationContextRunner().withPropertyValues("bixi.deployment.mode=" + mode)
                .withBean(SysUserService.class, () -> users).withBean(NoticeChannelDispatcher.class);
    }

    private static NoticeChannelDispatcher dispatcher(NoticeChannelSender provider, SysUserService users) {
        return new NoticeChannelDispatcher(List.of(provider), users);
    }

    private static NoticeChannelRequest request(NoticeChannel channel) {
        return new NoticeChannelRequest(channel, 7L, 99L, "title", "body");
    }

    private static SysUserService users(SysUser recipient) {
        SysUserService users = mock(SysUserService.class);
        when(users.getById(22L)).thenReturn(recipient);
        return users;
    }

    private static SysUser user(Long tenant) {
        SysUser user = new SysUser();
        user.setId(22L);
        user.setTenantId(tenant);
        user.setEmail("person@example.test");
        user.setPhone("13800138000");
        user.setWxOpenid("wx-openid");
        user.setMiniOpenid("mini-openid");
        return user;
    }

    private static void assertFailure(NoticeChannelResult result, String code) {
        assertThat(result.delivered()).isFalse();
        assertThat(result.code()).isEqualTo(code);
    }

    private static final class RecordingProvider implements NoticeChannelSender {
        private final NoticeChannel channel;
        private boolean enabled = true;
        private int calls;
        private NoticeChannelRequest received;
        private RuntimeException failure;

        private RecordingProvider(NoticeChannel channel) {
            this.channel = channel;
        }

        @Override
        public NoticeChannel channel() {
            return channel;
        }

        @Override
        public boolean enabled() {
            return enabled;
        }

        @Override
        public boolean requiresRecipientAddress() {
            return channel != NoticeChannel.WEBHOOK;
        }

        @Override
        public NoticeChannelResult send(NoticeChannelRequest request) {
            calls++;
            received = request;
            if (failure != null) {
                throw failure;
            }
            return NoticeChannelResult.success();
        }
    }
}

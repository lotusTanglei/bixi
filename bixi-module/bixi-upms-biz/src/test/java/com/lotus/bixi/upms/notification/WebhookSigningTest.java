package com.lotus.bixi.upms.notification;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.upms.api.constant.NoticeChannel;
import com.lotus.bixi.upms.api.dto.NoticeChannelRequest;
import com.lotus.bixi.upms.api.dto.NoticeChannelResult;
import com.lotus.bixi.upms.api.entity.SysUser;
import com.lotus.bixi.upms.api.service.NoticeChannelSender;
import com.lotus.bixi.upms.service.SysUserService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WebhookSigningTest {

    private static final String SECRET = "bixi-webhook-test-secret-0123456789";
    private static final long NOW = 1_700_000_000L;
    private static final String EVENT_ID = "bixi-notice-v1-7-99-22";
    private static final String ID_HEADER = "X-Bixi-Webhook-Id";
    private static final String TIMESTAMP_HEADER = "X-Bixi-Webhook-Timestamp";
    private static final String SIGNATURE_HEADER = "X-Bixi-Webhook-Signature";
    private static final String EXPECTED_BODY = "{\"tenantId\":7,\"noticeId\":99,\"recipientId\":22,"
            + "\"userNoticeId\":55,\"title\":\"通知\",\"content\":\"body\",\"channel\":\"WEBHOOK\"}";
    // Shared with the Node receiver tests; calculated independently of the Java sender.
    private static final String EXPECTED_SIGNATURE = "sha256="
            + "9906868c42c71c4da62d8b31f58995cb7f0c33a6145d48a7b795674ed5a6b128";

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    @Test
    void signsTheExactUtf8BytesSentToTheHttpReceiver() throws Exception {
        try (VerifyingReceiver receiver = new VerifyingReceiver(NOW, 300)) {
            NoticeChannelProperties properties = configured(receiver.endpoint());
            WebhookNoticeChannelSender sender = sender(properties, new JdkNoticeHttpClient(), NOW);

            assertThat(sender.send(request())).isEqualTo(NoticeChannelResult.success());

            assertThat(receiver.body).isEqualTo(EXPECTED_BODY);
            assertThat(receiver.headers).containsEntry(ID_HEADER, EVENT_ID)
                    .containsEntry(TIMESTAMP_HEADER, Long.toString(NOW))
                    .containsEntry(SIGNATURE_HEADER, EXPECTED_SIGNATURE);
            assertThat(receiver.sideEffects.get()).isEqualTo(1);
        }
    }

    @Test
    void retriesKeepTheEventIdWhileTimestampAndSignatureCanChange() {
        RecordingClient http = new RecordingClient();
        NoticeChannelProperties properties = configured(URI.create("https://receiver.example.test/notice"));

        assertThat(sender(properties, http, NOW).send(request()).delivered()).isTrue();
        assertThat(sender(properties, http, NOW + 1).send(request().withUserNoticeId(56L)).delivered()).isTrue();
        assertThat(sender(properties, http, NOW + 2).send(new NoticeChannelRequest(NoticeChannel.WEBHOOK,
                7L, 99L, 22L, "changed title", "changed body", null, 57L)).delivered()).isTrue();

        assertThat(http.headers).extracting(headers -> headers.get(ID_HEADER))
                .containsExactly(EVENT_ID, EVENT_ID, EVENT_ID);
        assertThat(http.headers).extracting(headers -> headers.get(TIMESTAMP_HEADER))
                .containsExactly(Long.toString(NOW), Long.toString(NOW + 1), Long.toString(NOW + 2));
        assertThat(http.headers).extracting(headers -> headers.get(SIGNATURE_HEADER)).doesNotHaveDuplicates();
    }

    @Test
    void tenantNoticeAndRecipientEachContributeToEventIdentity() {
        RecordingClient http = new RecordingClient();
        WebhookNoticeChannelSender sender = sender(configured(URI.create("https://receiver.example.test/notice")),
                http, NOW);
        List<NoticeChannelRequest> requests = List.of(request(),
                new NoticeChannelRequest(NoticeChannel.WEBHOOK, 8L, 99L, 22L, "通知", "body"),
                new NoticeChannelRequest(NoticeChannel.WEBHOOK, 7L, 100L, 22L, "通知", "body"),
                new NoticeChannelRequest(NoticeChannel.WEBHOOK, 7L, 99L, 23L, "通知", "body"));

        for (NoticeChannelRequest request : requests) {
            assertThat(sender.send(request).delivered()).isTrue();
        }

        assertThat(http.headers).extracting(headers -> headers.get(ID_HEADER)).containsExactly(
                EVENT_ID, "bixi-notice-v1-8-99-22", "bixi-notice-v1-7-100-22", "bixi-notice-v1-7-99-23");
    }

    @Test
    void disabledProviderNeverSendsDirectlyOrThroughTheDispatcher() {
        RecordingClient http = new RecordingClient();
        NoticeChannelProperties properties = configured(URI.create("https://receiver.example.test/notice"));
        properties.getChannels().getWebhook().setEnabled(false);
        properties.getChannels().getWebhook().setSigningSecret(null);
        WebhookNoticeChannelSender sender = sender(properties, http, NOW);
        TenantContextHolder.set(7L);

        assertFailure(sender.send(request()), "DISABLED");
        assertFailure(dispatcher(sender).dispatch(request(), 22L), "DISABLED");
        assertThat(http.headers).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t"})
    void signingIsRequiredAndMissingSecretsFailWithoutHttp(String secret) {
        RecordingClient http = new RecordingClient();
        NoticeChannelProperties properties = configured(URI.create("https://receiver.example.test/notice"));
        properties.getChannels().getWebhook().setSigningSecret(secret);

        assertFailure(sender(properties, http, NOW).send(request()), "SIGNING_NOT_CONFIGURED");
        assertThat(http.headers).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("invalidIdentities")
    void incompleteOrInvalidIdentityCannotCreateAnAmbiguousEvent(Long tenant, Long notice, Long recipient) {
        RecordingClient http = new RecordingClient();
        WebhookNoticeChannelSender sender = sender(configured(URI.create("https://receiver.example.test/notice")),
                http, NOW);

        assertFailure(sender.send(new NoticeChannelRequest(NoticeChannel.WEBHOOK, tenant, notice,
                recipient, "title", "body")), "INVALID_EVENT");
        assertThat(http.headers).isEmpty();
    }

    static Stream<Arguments> invalidIdentities() {
        return Stream.of(Arguments.of(null, 99L, 22L), Arguments.of(0L, 99L, 22L),
                Arguments.of(-1L, 99L, 22L), Arguments.of(7L, null, 22L),
                Arguments.of(7L, 0L, 22L), Arguments.of(7L, 99L, null),
                Arguments.of(7L, 99L, 0L));
    }

    @Test
    void bodyTamperingAndAnIncorrectSignatureAreRejectedByTheReceiver() throws Exception {
        try (VerifyingReceiver receiver = new VerifyingReceiver(NOW, 300)) {
            assertThat(sender(configured(receiver.endpoint()), new JdkNoticeHttpClient(), NOW)
                    .send(request()).delivered()).isTrue();
            Map<String, String> headers = new LinkedHashMap<>(receiver.headers);
            JdkNoticeHttpClient http = new JdkNoticeHttpClient();

            assertThat(http.post(receiver.endpoint(), EXPECTED_BODY.replace("body", "tampered"), headers,
                    Duration.ofSeconds(2)).statusCode()).isEqualTo(401);
            headers.put(SIGNATURE_HEADER, "sha256=" + "0".repeat(64));
            assertThat(http.post(receiver.endpoint(), EXPECTED_BODY, headers, Duration.ofSeconds(2))
                    .statusCode()).isEqualTo(401);
            assertThat(receiver.sideEffects.get()).isEqualTo(1);
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {-301, 1})
    void expiredAndFutureTimestampsAreRejectedEvenWithAValidSignature(long offset) throws Exception {
        try (VerifyingReceiver receiver = new VerifyingReceiver(NOW, 300)) {
            NoticeChannelResult result = sender(configured(receiver.endpoint()), new JdkNoticeHttpClient(),
                    NOW + offset).send(request());

            assertFailure(result, "HTTP_401");
            assertThat(receiver.sideEffects.get()).isZero();
        }
    }

    @Test
    void theConfiguredWindowAcceptsItsBoundaryAndRejectsOlderRequests() throws Exception {
        try (VerifyingReceiver receiver = new VerifyingReceiver(NOW, 10)) {
            assertThat(sender(configured(receiver.endpoint()), new JdkNoticeHttpClient(), NOW - 10)
                    .send(request()).delivered()).isTrue();
        }
        try (VerifyingReceiver receiver = new VerifyingReceiver(NOW, 10)) {
            assertFailure(sender(configured(receiver.endpoint()), new JdkNoticeHttpClient(), NOW - 11)
                    .send(request()), "HTTP_401");
            assertThat(receiver.sideEffects.get()).isZero();
        }
    }

    @Test
    void retryingTheSameEventWithANewSignatureDoesNotRepeatItsSideEffect() throws Exception {
        try (VerifyingReceiver receiver = new VerifyingReceiver(NOW, 300)) {
            NoticeChannelProperties properties = configured(receiver.endpoint());
            assertThat(sender(properties, new JdkNoticeHttpClient(), NOW - 1).send(request()).delivered()).isTrue();

            assertFailure(sender(properties, new JdkNoticeHttpClient(), NOW).send(request()), "HTTP_409");
            assertThat(receiver.sideEffects.get()).isEqualTo(1);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"cloud", "single"})
    void bothModesBindTheSameSigningContract(String mode) {
        RecordingClient http = new RecordingClient();
        new ApplicationContextRunner()
                .withUserConfiguration(NoticeChannelConfiguration.class)
                .withPropertyValues("bixi.deployment.mode=" + mode,
                        "bixi.notice.channels.webhook.enabled=true",
                        "bixi.notice.channels.webhook.endpoint=https://receiver.example.test/notice",
                        "bixi.notice.channels.webhook.signing-secret=" + SECRET)
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withBean(NoticeHttpClient.class, () -> http)
                .withBean(WebhookNoticeChannelSender.class)
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(NoticeChannelSender.class)
                            .hasSingleBean(WebhookNoticeChannelSender.class);
                    assertThat(context.getBean(NoticeChannelSender.class).send(request()).delivered()).isTrue();
                });

        assertThat(http.headers).hasSize(1);
        Map<String, String> headers = http.headers.get(0);
        assertThat(headers.get(ID_HEADER)).isEqualTo(EVENT_ID);
        assertThat(headers.get(TIMESTAMP_HEADER)).matches("[0-9]+");
        assertThat(headers.get(SIGNATURE_HEADER)).isEqualTo(
                signature(headers.get(TIMESTAMP_HEADER), EVENT_ID, http.bodies.get(0)));
    }

    @Test
    void transportFailuresAndConfigurationLoggingNeverExposeSensitiveValues() {
        NoticeChannelProperties properties = configured(URI.create("https://receiver.example.test/notice"));
        properties.getChannels().getWebhook().setApiKey("private-api-key");
        properties.getChannels().getWebhook().setBearerToken("private-bearer-token");
        properties.getReceipt().setSecret("private-receipt-secret");
        NoticeHttpClient failingClient = (uri, body, headers, timeout) -> {
            throw new IOException(SECRET + " " + headers.get(SIGNATURE_HEADER) + " " + body);
        };
        Logger rootLogger = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> events = new ListAppender<>();
        events.start();
        rootLogger.addAppender(events);
        TenantContextHolder.set(7L);
        try {
            NoticeChannelResult result = dispatcher(sender(properties, failingClient, NOW)).dispatch(request(), 22L);
            LoggerFactory.getLogger(WebhookSigningTest.class).warn("Delivery outcome: {}", result);
            LoggerFactory.getLogger(WebhookSigningTest.class).warn("Notice configuration: {}", properties);

            assertFailure(result, "HTTP_ERROR");
            assertThat(result.toString()).doesNotContain(SECRET, EXPECTED_SIGNATURE, EXPECTED_BODY);
            assertThat(properties.toString()).doesNotContain(SECRET, "private-api-key", "private-bearer-token",
                    "private-receipt-secret");
            String logs = events.list.stream().map(event -> event.getFormattedMessage()
                            + (event.getThrowableProxy() == null ? "" : ThrowableProxyUtil.asString(event.getThrowableProxy())))
                    .reduce("", (left, right) -> left + "\n" + right);
            assertThat(logs).doesNotContain(SECRET, EXPECTED_SIGNATURE, EXPECTED_BODY,
                    "private-api-key", "private-bearer-token", "private-receipt-secret");
        } finally {
            rootLogger.detachAppender(events);
            events.stop();
        }
    }

    private static WebhookNoticeChannelSender sender(NoticeChannelProperties properties, NoticeHttpClient http,
                                                      long timestamp) {
        return new WebhookNoticeChannelSender(properties, http, new ObjectMapper(),
                Clock.fixed(Instant.ofEpochSecond(timestamp), ZoneOffset.UTC));
    }

    private static NoticeChannelProperties configured(URI endpoint) {
        NoticeChannelProperties properties = new NoticeChannelProperties();
        properties.getChannels().getWebhook().setEnabled(true);
        properties.getChannels().getWebhook().setEndpoint(endpoint.toString());
        properties.getChannels().getWebhook().setSigningSecret(SECRET);
        return properties;
    }

    private static NoticeChannelRequest request() {
        return new NoticeChannelRequest(NoticeChannel.WEBHOOK, 7L, 99L, 22L, "通知", "body", null, 55L);
    }

    private static NoticeChannelDispatcher dispatcher(NoticeChannelSender sender) {
        SysUserService users = mock(SysUserService.class);
        SysUser recipient = new SysUser();
        recipient.setId(22L);
        recipient.setTenantId(7L);
        when(users.getById(22L)).thenReturn(recipient);
        return new NoticeChannelDispatcher(List.of(sender), users);
    }

    private static void assertFailure(NoticeChannelResult result, String code) {
        assertThat(result.delivered()).isFalse();
        assertThat(result.code()).isEqualTo(code);
    }

    private static String signature(String timestamp, String eventId, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "sha256=" + HexFormat.of().formatHex(mac.doFinal(
                    (timestamp + "." + eventId + "." + body).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) {
            throw new AssertionError("JDK HMAC support required", failure);
        }
    }

    private static final class RecordingClient implements NoticeHttpClient {
        private final List<Map<String, String>> headers = new ArrayList<>();
        private final List<String> bodies = new ArrayList<>();

        @Override
        public NoticeHttpResponse post(URI uri, String body, Map<String, String> headers, Duration timeout) {
            this.headers.add(Map.copyOf(headers));
            this.bodies.add(body);
            return new NoticeHttpResponse(204, "");
        }
    }

    /** Independent loopback fixture; durable replay protection is tested in the Node example. */
    private static final class VerifyingReceiver implements AutoCloseable {
        private final HttpServer server;
        private final Set<String> accepted = ConcurrentHashMap.newKeySet();
        private final AtomicInteger sideEffects = new AtomicInteger();
        private volatile Map<String, String> headers;
        private volatile String body;

        private VerifyingReceiver(long now, long maxAgeSeconds) throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/notice", exchange -> {
                body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                headers = Map.of(ID_HEADER, exchange.getRequestHeaders().getFirst(ID_HEADER),
                        TIMESTAMP_HEADER, exchange.getRequestHeaders().getFirst(TIMESTAMP_HEADER),
                        SIGNATURE_HEADER, exchange.getRequestHeaders().getFirst(SIGNATURE_HEADER));
                int status = 401;
                try {
                    String timestamp = headers.get(TIMESTAMP_HEADER);
                    String eventId = headers.get(ID_HEADER);
                    long sentAt = Long.parseLong(timestamp);
                    boolean authentic = MessageDigest.isEqual(signature(timestamp, eventId, body)
                            .getBytes(StandardCharsets.US_ASCII), headers.get(SIGNATURE_HEADER)
                            .getBytes(StandardCharsets.US_ASCII));
                    if (authentic && sentAt <= now && now - sentAt <= maxAgeSeconds) {
                        status = accepted.add(eventId) ? 204 : 409;
                        if (status == 204) {
                            sideEffects.incrementAndGet();
                        }
                    }
                } catch (RuntimeException invalidRequest) {
                    status = 401;
                }
                exchange.sendResponseHeaders(status, -1);
                exchange.close();
            });
            server.start();
        }

        private URI endpoint() {
            return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/notice");
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}

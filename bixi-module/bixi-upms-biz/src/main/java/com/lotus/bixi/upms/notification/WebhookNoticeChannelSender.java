package com.lotus.bixi.upms.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lotus.bixi.upms.api.constant.NoticeChannel;
import com.lotus.bixi.upms.api.dto.NoticeChannelRequest;
import com.lotus.bixi.upms.api.dto.NoticeChannelResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Map;

/** Signed JSON webhook adapter. The receiver owns freshness and durable deduplication. */
@Component
public class WebhookNoticeChannelSender extends AbstractHttpNoticeChannelSender {

    private final NoticeChannelProperties properties;
    private final Clock clock;

    @Autowired
    public WebhookNoticeChannelSender(NoticeChannelProperties properties,
                                      NoticeHttpClient httpClient,
                                      ObjectMapper objectMapper) {
        this(properties, httpClient, objectMapper, Clock.systemUTC());
    }

    WebhookNoticeChannelSender(NoticeChannelProperties properties, NoticeHttpClient httpClient,
                              ObjectMapper objectMapper, Clock clock) {
        super(httpClient, objectMapper);
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public NoticeChannel channel() {
        return NoticeChannel.WEBHOOK;
    }

    @Override
    public boolean enabled() {
        return properties.getChannels().getWebhook().isEnabled();
    }

    @Override
    public boolean requiresRecipientAddress() {
        return false;
    }

    @Override
    public NoticeChannelResult send(NoticeChannelRequest request) {
        if (request == null || request.channel() != NoticeChannel.WEBHOOK) {
            return NoticeChannelResult.failed("INVALID_CHANNEL", "webhook request is required");
        }
        if (!enabled()) {
            return NoticeChannelResult.failed("DISABLED", "WEBHOOK delivery is disabled");
        }
        String secret = properties.getChannels().getWebhook().getSigningSecret();
        if (secret == null || secret.isBlank()) {
            return NoticeChannelResult.failed("SIGNING_NOT_CONFIGURED", "webhook signing secret is required");
        }
        if (!positive(request.tenantId()) || !positive(request.noticeId()) || !positive(request.recipientId())) {
            return NoticeChannelResult.failed("INVALID_EVENT", "webhook tenant, notice and recipient ids are required");
        }
        Map<String, Object> payload = basePayload(request);
        payload.put("channel", NoticeChannel.WEBHOOK.name());
        return post(properties.getChannels().getWebhook(), request, payload);
    }

    @Override
    protected Map<String, String> deliveryHeaders(NoticeChannelRequest request, String body) throws Exception {
        String eventId = "bixi-notice-v1-" + request.tenantId() + "-" + request.noticeId() + "-" + request.recipientId();
        String timestamp = Long.toString(clock.instant().getEpochSecond());
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(properties.getChannels().getWebhook().getSigningSecret()
                .getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        mac.update((timestamp + "." + eventId + ".").getBytes(StandardCharsets.UTF_8));
        String signature = "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        return Map.of("X-Bixi-Webhook-Id", eventId,
                "X-Bixi-Webhook-Timestamp", timestamp,
                "X-Bixi-Webhook-Signature", signature);
    }

    private static boolean positive(Long id) {
        return id != null && id > 0;
    }
}

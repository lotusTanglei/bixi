package com.lotus.bixi.upms.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lotus.bixi.upms.api.constant.NoticeChannel;
import com.lotus.bixi.upms.api.dto.NoticeChannelRequest;
import com.lotus.bixi.upms.api.dto.NoticeChannelResult;
import com.lotus.bixi.upms.api.service.NoticeChannelSender;

import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

abstract class AbstractHttpNoticeChannelSender implements NoticeChannelSender {

    private final NoticeHttpClient httpClient;
    private final ObjectMapper objectMapper;

    protected AbstractHttpNoticeChannelSender(NoticeHttpClient httpClient, ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    protected final NoticeChannelResult post(NoticeChannelProperties.HttpChannel properties,
                                             NoticeChannelRequest request,
                                             Map<String, Object> payload) {
        if (!properties.isEnabled()) {
            return NoticeChannelResult.failed("DISABLED", channel() + " delivery is disabled");
        }
        String endpoint = properties.getEndpoint();
        if (endpoint == null || endpoint.isBlank()) {
            return NoticeChannelResult.failed("NOT_CONFIGURED", channel() + " endpoint is not configured");
        }
        URI uri;
        try {
            uri = URI.create(endpoint.trim());
            if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())
                    || uri.getHost() == null || uri.getHost().isBlank()) {
                return NoticeChannelResult.failed("NOT_CONFIGURED", channel() + " endpoint must be an HTTP(S) URL");
            }
        } catch (IllegalArgumentException invalidEndpoint) {
            return NoticeChannelResult.failed("NOT_CONFIGURED", channel() + " endpoint is invalid");
        }

        String body;
        try {
            body = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException | RuntimeException failure) {
            return NoticeChannelResult.failed("PAYLOAD_SERIALIZATION_FAILED", "notice payload could not be encoded");
        }
        Map<String, String> headers = new LinkedHashMap<>();
        if (properties.getApiKey() != null && !properties.getApiKey().isBlank()) {
            headers.put("X-Api-Key", properties.getApiKey());
        }
        if (properties.getBearerToken() != null && !properties.getBearerToken().isBlank()) {
            headers.put("Authorization", "Bearer " + properties.getBearerToken());
        }
        long timeoutMillis = Math.max(1_000L, Math.min(120_000L, properties.getTimeoutMillis()));
        try {
            // Sign the serialized bytes that will actually be sent. Never reserialize after signing.
            headers.putAll(deliveryHeaders(request, body));
            NoticeHttpResponse response = httpClient.post(uri, body, headers, Duration.ofMillis(timeoutMillis));
            if (response != null && response.statusCode() >= 200 && response.statusCode() < 300) {
                return NoticeChannelResult.success();
            }
            // A missing response means the remote outcome is ambiguous. Keep
            // it on the UNKNOWN path instead of treating it as a definitive
            // HTTP failure in the delivery ledger.
            if (response == null) {
                return NoticeChannelResult.failed("HTTP_ERROR", channel() + " provider response was unavailable");
            }
            int status = response.statusCode();
            return NoticeChannelResult.failed("HTTP_" + status, channel() + " provider returned HTTP " + status);
        } catch (Exception failure) {
            // This result is persisted and logged by callers. HTTP exceptions may
            // contain credentials, signed headers or the complete request body.
            return NoticeChannelResult.failed("HTTP_ERROR", channel() + " provider request failed");
        }
    }

    /** Headers derived from the exact serialized body, without changing that body. */
    protected Map<String, String> deliveryHeaders(NoticeChannelRequest request, String body) throws Exception {
        return Map.of();
    }

    protected static Map<String, Object> basePayload(NoticeChannelRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tenantId", request.tenantId());
        payload.put("noticeId", request.noticeId());
        payload.put("recipientId", request.recipientId());
        // Provider callbacks use this stable recipient-row id. Keep recipientId
        // as the user id for compatibility with existing provider contracts.
        payload.put("userNoticeId", request.userNoticeId());
        payload.put("title", request.title());
        payload.put("content", request.content());
        return payload;
    }

    public abstract NoticeChannel channel();
}

package com.lotus.bixi.upms.api.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.Map;

/**
 * Bounded operational counters.  Maps contain only known channel/state/error
 * categories and therefore do not create an unbounded high-cardinality label.
 */
@Data
public class NoticeDeliveryMetrics {
    private static final Set<String> KNOWN_ERROR_CATEGORIES = Set.of(
            "HTTP_ERROR", "SEND_EXCEPTION", "TIMEOUT", "CONNECTION_ERROR",
            "RETRY_TRANSPORT", "PROVIDER_FAILURE");
    private long total;
    private long pending;
    private long sent;
    private long failed;
    private long unknown;
    private long reconciled;
    private long retryable;
    private long retryExhausted;
    private Double failureRate;
    private Double unknownRate;
    private Long oldestUnresolvedSeconds;
    private LocalDateTime oldestUnresolvedAt;
    private LocalDateTime latestUnresolvedAt;
    private final Map<String, Long> byChannel = new LinkedHashMap<>();
    private final Map<String, Long> byErrorCategory = new LinkedHashMap<>();
    private final Map<String, Long> latencyBuckets = new LinkedHashMap<>();

    public void countChannel(String channel) {
        if (channel == null || channel.isBlank()) return;
        byChannel.merge(channel, 1L, Long::sum);
    }

    public void countError(String category) {
        if (category == null || category.isBlank()) return;
        String bounded = KNOWN_ERROR_CATEGORIES.contains(category) ? category : "OTHER";
        byErrorCategory.merge(bounded, 1L, Long::sum);
    }

    public void countLatency(String bucket) {
        if (bucket == null || bucket.isBlank()) return;
        latencyBuckets.merge(bucket, 1L, Long::sum);
    }
}

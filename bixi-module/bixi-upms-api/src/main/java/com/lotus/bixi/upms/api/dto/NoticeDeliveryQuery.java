package com.lotus.bixi.upms.api.dto;

import lombok.Data;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDateTime;

/**
 * Provider-neutral, tenant-scoped filter for delivery operations.
 *
 * <p>The tenant is deliberately absent: it always comes from the authenticated
 * tenant context.  This prevents callers from turning a query parameter into a
 * cross-tenant read.</p>
 */
@Data
public class NoticeDeliveryQuery {

    public static final long DEFAULT_SIZE = 20L;
    public static final long MAX_SIZE = 100L;

    private LocalDateTime from;
    private LocalDateTime to;
    private String state;
    private String channel;
    @Min(value = 1L, message = "current must be positive")
    private long current = 1L;

    @Min(value = 1L, message = "size must be positive")
    @Max(value = MAX_SIZE, message = "size must be at most 100")
    private long size = DEFAULT_SIZE;

    public NoticeDeliveryQuery normalized() {
        if (current < 1L) {
            throw new IllegalArgumentException("current must be positive");
        }
        if (size < 1L || size > MAX_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_SIZE);
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("from must not be after to");
        }
        if (state != null && !state.isBlank()) {
            state = state.trim().toUpperCase();
            if (!switch (state) {
                case "PENDING", "SENT", "FAILED", "UNKNOWN" -> true;
                default -> false;
            }) {
                throw new IllegalArgumentException("unsupported delivery state");
            }
        } else {
            state = null;
        }
        if (channel != null && !channel.isBlank()) {
            channel = channel.trim().toUpperCase();
            if (!switch (channel) {
                case "EMAIL", "SMS", "WECHAT", "WEBHOOK" -> true;
                default -> false;
            }) {
                throw new IllegalArgumentException("unsupported delivery channel");
            }
        } else {
            channel = null;
        }
        return this;
    }
}

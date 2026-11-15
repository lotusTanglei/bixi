package com.lotus.bixi.upms.api.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * Safe operational projection of a delivery row.  It intentionally excludes
 * recipient addresses, payload digests, last error text and credentials.
 */
@Data
public class NoticeDeliverySummary {
    private String eventId;
    private Long noticeId;
    private String channel;
    private String state;
    private Integer attemptCount;
    private String errorCategory;
    private LocalDateTime firstAttemptAt;
    private LocalDateTime lastAttemptAt;
    private LocalDateTime reconciledAt;
    private boolean retryable;
    private boolean terminal;
}

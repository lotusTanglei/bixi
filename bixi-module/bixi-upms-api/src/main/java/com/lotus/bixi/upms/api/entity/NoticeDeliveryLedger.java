package com.lotus.bixi.upms.api.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lotus.bixi.common.mybatis.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * Durable, provider-neutral evidence for one outbound notice event.
 *
 * <p>The request body is never stored.  {@code payloadSha256} is only a
 * correlation digest and eventId is the idempotency fence shared by all
 * deployment modes.</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_notice_delivery_ledger")
public class NoticeDeliveryLedger extends BaseEntity<NoticeDeliveryLedger> {

    public static final String PENDING = "PENDING";
    public static final String SENT = "SENT";
    public static final String FAILED = "FAILED";
    public static final String UNKNOWN = "UNKNOWN";
    public static final int MAX_ATTEMPTS = 3;
    public static final long CLAIM_LEASE_SECONDS = 300L;

    private Long noticeId;
    private String channel;
    private Long recipientId;
    /** A one-way digest of a recipient address, never the address itself. */
    private String recipientHash;
    private String eventId;
    private String payloadSha256;
    private String state;
    private Integer attemptCount;
    private LocalDateTime firstAttemptAt;
    private LocalDateTime lastAttemptAt;
    private String errorCategory;
    private String lastError;
    private LocalDateTime reconciledAt;
    private Long reconciledBy;
    private String reconciliationReason;
}

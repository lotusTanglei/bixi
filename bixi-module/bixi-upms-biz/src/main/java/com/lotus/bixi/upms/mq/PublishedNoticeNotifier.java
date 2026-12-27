package com.lotus.bixi.upms.mq;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.upms.api.constant.NoticeChannel;
import com.lotus.bixi.upms.notification.NoticeChannelDispatcher;
import com.lotus.bixi.upms.api.dto.NoticeChannelRequest;
import com.lotus.bixi.upms.api.dto.NoticeChannelResult;
import com.lotus.bixi.upms.api.entity.SysNotice;
import com.lotus.bixi.upms.api.entity.SysUserNotice;
import com.lotus.bixi.upms.mapper.SysNoticeMapper;
import com.lotus.bixi.upms.mapper.SysUserNoticeMapper;
import com.lotus.bixi.upms.service.SysUserNoticeSseService;
import com.lotus.bixi.upms.service.NoticeDeliveryLedgerService;
import com.lotus.bixi.upms.api.entity.NoticeDeliveryLedger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.time.LocalDateTime;
import java.util.Objects;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

@Slf4j
@Component
public class PublishedNoticeNotifier {

    private final SysNoticeMapper noticeMapper;
    private final SysUserNoticeMapper userNoticeMapper;
    private final SysUserNoticeSseService sseService;
    private final NoticeChannelDispatcher channelDispatcher;
    /** Optional during the A3 rollout so the existing SSE-only fixtures remain valid. */
    private final NoticeDeliveryLedgerService deliveryLedger;

    /** Backward-compatible ObjectProvider constructor for provider-free test fixtures. */
    public PublishedNoticeNotifier(SysNoticeMapper noticeMapper,
                                   SysUserNoticeMapper userNoticeMapper,
                                   SysUserNoticeSseService sseService,
                                   ObjectProvider<NoticeChannelDispatcher> dispatcherProvider) {
        this(noticeMapper, userNoticeMapper, sseService,
                dispatcherProvider == null ? null
                        : dispatcherProvider.getIfAvailable(), null);
    }

    /** Spring constructor with the durable A3 delivery ledger. */
    @Autowired
    public PublishedNoticeNotifier(SysNoticeMapper noticeMapper,
                                   SysUserNoticeMapper userNoticeMapper,
                                   SysUserNoticeSseService sseService,
                                   ObjectProvider<NoticeChannelDispatcher> dispatcherProvider,
                                   ObjectProvider<NoticeDeliveryLedgerService> ledgerProvider) {
        this(noticeMapper, userNoticeMapper, sseService,
                dispatcherProvider == null ? null : dispatcherProvider.getIfAvailable(),
                ledgerProvider == null ? null : ledgerProvider.getIfAvailable());
    }

    /** Backward-compatible constructor for the existing SSE-only test fixtures. */
    public PublishedNoticeNotifier(SysNoticeMapper noticeMapper,
                                   SysUserNoticeMapper userNoticeMapper,
                                   SysUserNoticeSseService sseService) {
        this(noticeMapper, userNoticeMapper, sseService, (NoticeChannelDispatcher) null);
    }

    public PublishedNoticeNotifier(SysNoticeMapper noticeMapper,
                                   SysUserNoticeMapper userNoticeMapper,
                                   SysUserNoticeSseService sseService,
                                   NoticeChannelDispatcher channelDispatcher) {
        this(noticeMapper, userNoticeMapper, sseService, channelDispatcher, null);
    }

    /** Constructor used by focused tests and by the single/cloud composition roots. */
    public PublishedNoticeNotifier(SysNoticeMapper noticeMapper,
                                   SysUserNoticeMapper userNoticeMapper,
                                   SysUserNoticeSseService sseService,
                                   NoticeChannelDispatcher channelDispatcher,
                                   NoticeDeliveryLedgerService deliveryLedger) {
        this.noticeMapper = noticeMapper;
        this.userNoticeMapper = userNoticeMapper;
        this.sseService = sseService;
        this.channelDispatcher = channelDispatcher;
        this.deliveryLedger = deliveryLedger;
    }

    public void notifyRecipientsAfterCommit(Long noticeId) {
        Objects.requireNonNull(noticeId, "noticeId is required");
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            notifyRecipients(noticeId);
            return;
        }
        Long tenantId = TenantContextHolder.get();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                Long previousTenant = TenantContextHolder.get();
                try {
                    TenantContextHolder.set(tenantId);
                    notifyRecipients(noticeId);
                } catch (RuntimeException failure) {
                    log.warn("Notice was committed but delivery failed, noticeId={}, errorType={}", noticeId,
                            failure.getClass().getSimpleName());
                } finally {
                    if (previousTenant == null) TenantContextHolder.clear();
                    else TenantContextHolder.set(previousTenant);
                }
            }
        });
    }

    public void notifyRecipients(Long noticeId) {
        notifyRecipients(noticeId, null, null, false, null);
    }

    /** Replay one FAILED/UNKNOWN event with the original event id after operator authorization. */
    public void retryEvent(String eventId) {
        retryEvent(eventId, "manual retry");
    }

    /** Replay one event and carry the bounded operator reason into the ledger outcome. */
    public void retryEvent(String eventId, String operatorReason) {
        if (deliveryLedger == null) {
            throw new IllegalStateException("notice delivery ledger is not configured");
        }
        NoticeDeliveryLedger row = deliveryLedger.getByEventId(eventId);
        if (row == null || row.getNoticeId() == null || row.getRecipientId() == null) {
            throw new IllegalArgumentException("notice delivery event is unavailable");
        }
        Long tenantId = TenantContextHolder.get();
        if (tenantId == null || !tenantId.equals(row.getTenantId())) {
            throw new IllegalArgumentException("notice delivery event is unavailable");
        }
        if (NoticeDeliveryLedger.SENT.equals(row.getState())) {
            throw new IllegalStateException("SENT delivery cannot be retried");
        }
        if (!NoticeDeliveryLedger.FAILED.equals(row.getState())
                && !NoticeDeliveryLedger.UNKNOWN.equals(row.getState())) {
            throw new IllegalStateException("only FAILED or UNKNOWN delivery can be retried");
        }
        SysNotice notice = noticeMapper.selectById(row.getNoticeId());
        if (notice == null || !"1".equals(notice.getStatus())) {
            throw new IllegalStateException("notice is unavailable for retry");
        }
        notifyRecipients(row.getNoticeId(), row.getRecipientId(), eventId, true,
                operatorReason == null || operatorReason.isBlank() ? "manual retry" : operatorReason);
    }

    /**
     * Delivers either all recipients or one explicitly selected event during a
     * controlled reconciliation retry. The event identity is validated against
     * the canonical tenant/notice/recipient tuple before any provider call.
     */
    public void notifyRecipients(Long noticeId, Long targetRecipientId, String requestedEventId) {
        // A target event identity is only emitted by the protected reconciliation
        // path; allowing UNKNOWN here preserves the original event on retry.
        notifyRecipients(noticeId, targetRecipientId, requestedEventId, requestedEventId != null, null);
    }

    private void notifyRecipients(Long noticeId, Long targetRecipientId, String requestedEventId,
                                  boolean allowUnknownRetry, String operatorReason) {
        Objects.requireNonNull(noticeId, "noticeId is required");
        SysNotice notice = noticeMapper.selectById(noticeId);
        if (notice == null || !"1".equals(notice.getStatus())) {
            log.info("Skip notification for unavailable notice: {}", noticeId);
            return;
        }

        List<SysUserNotice> recipients = userNoticeMapper.selectList(
                Wrappers.<SysUserNotice>lambdaQuery()
                        .eq(SysUserNotice::getNoticeId, noticeId)
                        .apply("del_flag = '0'"));
        if (recipients == null || recipients.isEmpty()) {
            log.info("No receivers found for notice: {}", noticeId);
            return;
        }

        RuntimeException firstFailure = null;
        NoticeChannel firstFailureChannel = null;
        int delivered = 0;
        boolean targetFound = targetRecipientId == null;
        for (SysUserNotice recipient : recipients) {
            Long recipientId = recipient.getId();
            Long userId = recipient.getUserId();
            if (targetRecipientId != null && !targetRecipientId.equals(userId)) {
                continue;
            }
            targetFound = true;
            if (recipientId == null || (targetRecipientId == null
                    && SysUserNotice.DELIVERY_DELIVERED.equals(recipient.getDeliveryStatus()))) {
                continue;
            }

            NoticeChannel channel = NoticeChannel.parse(notice.getDeliveryChannel());
            String eventId = null;
            boolean ledgerClaimed = false;
            int ledgerAttempt = 0;
            NoticeDeliveryLedger ledgerRow = null;
            if (deliveryLedger != null && channel != NoticeChannel.IN_APP) {
                // A2 Webhook signs the provider recipient (sys_user.id), not the
                // internal sys_user_notice row id. Keep the ledger identity equal
                // to the header event id across all channels.
                eventId = eventId(TenantContextHolder.get(), notice.getId(), userId);
                if (requestedEventId != null && !requestedEventId.isBlank()
                        && !requestedEventId.equals(eventId)) {
                    throw new IllegalArgumentException("notice event identity does not match recipient");
                }
                try {
                    ledgerRow = deliveryLedger.getOrCreatePending(
                            TenantContextHolder.get(), notice.getId(), channel, userId, eventId,
                            payloadSha256(notice, recipient, channel), recipientHash(TenantContextHolder.get(), userId));
                    // A SENT event is terminal. Do not send it again even when the legacy
                    // sys_user_notice row was left behind by a lost state update.
                    if (ledgerRow != null && NoticeDeliveryLedger.SENT.equals(ledgerRow.getState())) {
                        continue;
                    }
                } catch (RuntimeException ledgerFailure) {
                    if (firstFailure == null) firstFailure = new IllegalStateException("delivery ledger unavailable");
                    log.warn("Could not reserve notice delivery ledger, noticeId={}, recipientId={}",
                            notice.getId(), recipientId);
                    continue;
                }
            }

            int previousAttempts = recipient.getDeliveryAttempts() == null
                    ? 0 : Math.max(0, recipient.getDeliveryAttempts());
            LocalDateTime staleBefore = LocalDateTime.now()
                    .minusSeconds(SysUserNotice.DELIVERY_LEASE_SECONDS);

            // A conditional update is the delivery fence. A zero result means
            // another consumer already owns this attempt or the row is done.
            boolean legacyAlreadyDelivered = SysUserNotice.DELIVERY_DELIVERED.equals(recipient.getDeliveryStatus());
            int claimed = legacyAlreadyDelivered && targetRecipientId != null ? 0
                    : userNoticeMapper.claimDelivery(recipientId, staleBefore, previousAttempts);
            if (claimed == 0 && !legacyAlreadyDelivered) {
                continue;
            }
            int expectedAttempt = previousAttempts + 1;
            boolean ledgerOutcomeRecorded = false;
            try {
                if (deliveryLedger != null && channel != NoticeChannel.IN_APP) {
                    ledgerAttempt = (ledgerRow == null || ledgerRow.getAttemptCount() == null)
                            ? 1 : ledgerRow.getAttemptCount() + 1;
                    ledgerClaimed = deliveryLedger.claimAttempt(eventId, allowUnknownRetry);
                    if (!ledgerClaimed) {
                        userNoticeMapper.markDeliveryFailed(recipientId, expectedAttempt,
                                "delivery ledger attempt is already owned");
                        continue;
                    }
                }
                if (channel == NoticeChannel.IN_APP) {
                    sseService.publishRefresh(recipient.getUserId(), recipient.getNoticeId(), recipientId);
                } else if (channelDispatcher == null) {
                    throw new IllegalStateException("notice channel dispatcher is not configured");
                } else {
                    NoticeChannelResult result = channelDispatcher.dispatch(
                            new NoticeChannelRequest(channel, TenantContextHolder.get(), notice.getId(),
                                    recipient.getUserId(), notice.getTitle(), notice.getContent())
                                    .withUserNoticeId(recipientId),
                            recipient.getUserId());
                    if (!result.delivered()) {
                        if (deliveryLedger != null && ledgerClaimed) {
                            if (isUnknown(result.code())) {
                                deliveryLedger.markUnknown(eventId, ledgerAttempt, result.code(), safeOutcome(result.code()),
                                        outcomeReason(operatorReason, "provider response did not establish delivery"));
                            } else {
                                deliveryLedger.markFailed(eventId, ledgerAttempt, result.code(), safeOutcome(result.code()),
                                        outcomeReason(operatorReason, "provider rejected notice"));
                            }
                            ledgerOutcomeRecorded = true;
                        }
                        // Provider text is deliberately excluded from the exception because
                        // it may echo a signed body or credentials.
                        throw new IllegalStateException(safeOutcome(result.code()));
                    }
                }
                if (deliveryLedger != null && ledgerClaimed) {
                    deliveryLedger.markSent(eventId, ledgerAttempt,
                            outcomeReason(operatorReason, "provider accepted notice"));
                    ledgerOutcomeRecorded = true;
                }
                if (!legacyAlreadyDelivered && userNoticeMapper.markDeliveryDelivered(recipientId, expectedAttempt) != 1) {
                    throw new IllegalStateException("notice delivery state could not be marked DELIVERED");
                }
                delivered++;
            } catch (RuntimeException failure) {
                if (deliveryLedger != null && ledgerClaimed && !ledgerOutcomeRecorded) {
                    // Dispatcher normally converts transport failures to HTTP_ERROR. If
                    // a custom provider throws before returning a result, preserve the
                    // same UNKNOWN semantics without persisting exception text.
                    try {
                        deliveryLedger.markUnknown(eventId, ledgerAttempt, "SEND_EXCEPTION", failure.getClass().getSimpleName(),
                                outcomeReason(operatorReason, "provider outcome is unknown"));
                    } catch (RuntimeException ledgerFailure) {
                        log.warn("Could not persist notice ledger outcome, noticeId={}, recipientId={}",
                                notice.getId(), recipientId);
                    }
                }
                String error = channel == NoticeChannel.IN_APP
                        ? summarizeLocalFailure(failure)
                        : summarize(failure);
                try {
                    userNoticeMapper.markDeliveryFailed(recipientId, expectedAttempt, error);
                } catch (RuntimeException stateFailure) {
                    log.warn("Could not persist notice delivery failure, recipientId={}, errorType={}",
                            recipientId, stateFailure.getClass().getSimpleName());
                }
                if (firstFailure == null) {
                    firstFailure = failure;
                    firstFailureChannel = channel;
                }
                log.warn("Notice delivery failed, recipientId={}, errorType={}", recipientId,
                        failure.getClass().getSimpleName());
            }
        }
        if (!targetFound) {
            throw new IllegalArgumentException("notice recipient was not found");
        }
        if (firstFailure != null) {
            // Never propagate external provider text to an MQ caller or an HTTP
            // error handler; it may contain a body, signature, or credential. A
            // local SSE failure may retain a bounded, filtered diagnostic because
            // it never crosses a provider boundary.
            String failureSummary = firstFailureChannel == NoticeChannel.IN_APP
                    ? firstFailure.getClass().getSimpleName() + ": " + summarizeLocalFailure(firstFailure)
                    : firstFailure.getClass().getSimpleName();
            throw new IllegalStateException("notice delivery failed: "
                    + failureSummary);
        }
        log.info("Notice notification sent to {} users via SSE, noticeId={}", delivered, noticeId);
    }

    private static String summarize(Throwable failure) {
        // Exception messages can include request bodies, signed headers or provider
        // credentials. Persist only the stable type as the legacy recipient error.
        return failure == null ? "UNKNOWN_FAILURE" : failure.getClass().getSimpleName();
    }

    private static String summarizeLocalFailure(Throwable failure) {
        String type = failure == null ? "UNKNOWN_FAILURE" : failure.getClass().getSimpleName();
        if (failure == null || failure.getMessage() == null) {
            return type;
        }
        String message = failure.getMessage().replaceAll("[\\r\\n\\t]+", " ").trim();
        if (message.isBlank() || message.length() > 160
                || message.matches("(?i).*?(secret|signature|authorization|bearer|token|password|api[-_ ]?key|https?://|request body).*")) {
            return type;
        }
        return message;
    }

    private static boolean isUnknown(String code) {
        return "HTTP_ERROR".equals(code) || "SEND_EXCEPTION".equals(code)
                || "TIMEOUT".equals(code) || "CONNECTION_ERROR".equals(code);
    }

    /** Only stable provider codes enter the durable ledger; response text may contain credentials/body data. */
    private static String safeOutcome(String code) {
        if (code == null || code.isBlank()) return "PROVIDER_FAILURE";
        String normalized = code.trim().replaceAll("[^A-Za-z0-9_.-]", "_");
        return normalized.length() <= 64 ? normalized : normalized.substring(0, 64);
    }

    private static String outcomeReason(String operatorReason, String fallback) {
        return operatorReason == null || operatorReason.isBlank() ? fallback : operatorReason;
    }

    private static String eventId(Long tenantId, Long noticeId, Long recipientId) {
        if (tenantId == null || tenantId <= 0 || noticeId == null || noticeId <= 0
                || recipientId == null || recipientId <= 0) {
            throw new IllegalArgumentException("notice event identity is required");
        }
        return "bixi-notice-v1-" + tenantId + "-" + noticeId + "-" + recipientId;
    }

    private static String recipientHash(Long tenantId, Long recipientId) {
        return sha256(tenantId + ":" + recipientId);
    }

    private static String payloadSha256(SysNotice notice, SysUserNotice recipient, NoticeChannel channel) {
        String payload = String.join("\u001f", channel.name(), String.valueOf(notice.getId()),
                String.valueOf(recipient.getUserId()), nullToEmpty(notice.getTitle()), nullToEmpty(notice.getContent()));
        return sha256(payload);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}

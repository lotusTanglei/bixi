package com.lotus.bixi.upms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.common.core.exception.TenantNotSetException;
import com.lotus.bixi.common.security.service.BixiUser;
import com.lotus.bixi.common.security.util.SecurityUtils;
import com.lotus.bixi.upms.api.entity.NoticeDeliveryLedger;
import com.lotus.bixi.upms.api.dto.NoticeDeliveryMetrics;
import com.lotus.bixi.upms.api.dto.NoticeDeliveryPage;
import com.lotus.bixi.upms.api.dto.NoticeDeliveryQuery;
import com.lotus.bixi.upms.api.dto.NoticeDeliverySummary;
import com.lotus.bixi.upms.mq.PublishedNoticeNotifier;
import com.lotus.bixi.upms.service.NoticeDeliveryLedgerService;
import com.lotus.bixi.upms.service.NoticeDeliveryReconciliationService;
import com.lotus.bixi.upms.notification.NoticeReceiptClassification;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Collections;
import java.time.Duration;
import java.time.LocalDateTime;

/** Shared cloud/single implementation for operator reconciliation. */
@Service
@RequiredArgsConstructor
public class NoticeDeliveryReconciliationServiceImpl implements NoticeDeliveryReconciliationService {

    private final NoticeDeliveryLedgerService ledger;
    private final PublishedNoticeNotifier notifier;

    @Override
    public NoticeDeliveryLedger get(String eventId) {
        return requireOwned(eventId);
    }

    @Override
    public NoticeDeliverySummary getSummary(String eventId) {
        requirePermission("sys_notice_view");
        return summary(requireOwned(eventId));
    }

    @Override
    public List<NoticeDeliveryLedger> unresolved() {
        return ledger.findUnresolved(currentTenant());
    }

    @Override
    public List<NoticeDeliverySummary> unresolvedSummaries() {
        requirePermission("sys_notice_view");
        List<NoticeDeliveryLedger> rows = unresolved();
        if (rows == null || rows.isEmpty()) return Collections.emptyList();
        return rows.stream().map(NoticeDeliveryReconciliationServiceImpl::summary).toList();
    }

    @Override
    public NoticeDeliveryPage page(NoticeDeliveryQuery query) {
        requirePermission("sys_notice_view");
        NoticeDeliveryQuery filter = query == null ? new NoticeDeliveryQuery() : query;
        filter.normalized();
        Long tenantId = currentTenant();
        LambdaQueryWrapper<NoticeDeliveryLedger> wrapper = wrapper(tenantId, filter);
        IPage<NoticeDeliveryLedger> result = ledger.page(
                new Page<>(filter.getCurrent(), filter.getSize()), wrapper);
        if (result == null) {
            return new NoticeDeliveryPage(filter.getCurrent(), filter.getSize(), 0L, Collections.emptyList());
        }
        List<NoticeDeliverySummary> records = result.getRecords() == null ? Collections.emptyList()
                : result.getRecords().stream().map(NoticeDeliveryReconciliationServiceImpl::summary).toList();
        return new NoticeDeliveryPage(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    @Override
    public NoticeDeliveryMetrics metrics(NoticeDeliveryQuery query) {
        requirePermission("sys_notice_view");
        NoticeDeliveryQuery filter = query == null ? new NoticeDeliveryQuery() : query;
        filter.normalized();
        List<NoticeDeliveryLedger> rows = ledger.list(wrapper(currentTenant(), filter));
        NoticeDeliveryMetrics metrics = new NoticeDeliveryMetrics();
        if (rows == null) return metrics;
        for (NoticeDeliveryLedger row : rows) {
            if (row == null) continue;
            metrics.setTotal(metrics.getTotal() + 1);
            String state = row.getState();
            if (NoticeDeliveryLedger.PENDING.equals(state)) metrics.setPending(metrics.getPending() + 1);
            else if (NoticeDeliveryLedger.SENT.equals(state)) metrics.setSent(metrics.getSent() + 1);
            else if (NoticeDeliveryLedger.FAILED.equals(state)) metrics.setFailed(metrics.getFailed() + 1);
            else if (NoticeDeliveryLedger.UNKNOWN.equals(state)) metrics.setUnknown(metrics.getUnknown() + 1);
            if (row.getReconciledAt() != null) metrics.setReconciled(metrics.getReconciled() + 1);
            if (isRetryable(row)) metrics.setRetryable(metrics.getRetryable() + 1);
            if (!NoticeDeliveryLedger.SENT.equals(state) && row.getAttemptCount() != null
                    && row.getAttemptCount() >= NoticeDeliveryLedger.MAX_ATTEMPTS) {
                metrics.setRetryExhausted(metrics.getRetryExhausted() + 1);
            }
            if (!NoticeDeliveryLedger.SENT.equals(state) && isUnresolved(state) && row.getLastAttemptAt() != null) {
                if (metrics.getOldestUnresolvedAt() == null
                        || row.getLastAttemptAt().isBefore(metrics.getOldestUnresolvedAt())) {
                    metrics.setOldestUnresolvedAt(row.getLastAttemptAt());
                }
                if (metrics.getLatestUnresolvedAt() == null
                        || row.getLastAttemptAt().isAfter(metrics.getLatestUnresolvedAt())) {
                    metrics.setLatestUnresolvedAt(row.getLastAttemptAt());
                }
            }
            if (row.getFirstAttemptAt() != null && row.getLastAttemptAt() != null) {
                metrics.countLatency(latencyBucket(Duration.between(row.getFirstAttemptAt(),
                        row.getLastAttemptAt()).getSeconds()));
            }
            metrics.countChannel(row.getChannel());
            metrics.countError(row.getErrorCategory());
        }
        long denominator = metrics.getSent() + metrics.getFailed();
        metrics.setFailureRate(denominator == 0 ? null : (double) metrics.getFailed() / denominator);
        metrics.setUnknownRate(metrics.getTotal() == 0 ? null : (double) metrics.getUnknown() / metrics.getTotal());
        if (metrics.getOldestUnresolvedAt() != null) {
            metrics.setOldestUnresolvedSeconds(Math.max(0L,
                    Duration.between(metrics.getOldestUnresolvedAt(), LocalDateTime.now()).getSeconds()));
        }
        return metrics;
    }

    @Override
    public boolean retry(String eventId, String reason) {
        NoticeDeliveryLedger row = requireOwned(eventId);
        if (NoticeDeliveryLedger.SENT.equals(row.getState())) {
            throw new IllegalStateException("SENT delivery cannot be retried");
        }
        if (!NoticeDeliveryLedger.FAILED.equals(row.getState())
                && !NoticeDeliveryLedger.UNKNOWN.equals(row.getState())) {
            throw new IllegalStateException("only FAILED or UNKNOWN delivery can be retried");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("retry reason is required");
        }
        Integer attempts = row.getAttemptCount() == null ? 0 : row.getAttemptCount();
        if (attempts >= NoticeDeliveryLedger.MAX_ATTEMPTS) {
            throw new IllegalStateException("delivery retry is unavailable or exhausted");
        }

        BixiUser actor = SecurityUtils.getUser();
        if (actor == null || actor.getId() == null) {
            throw new IllegalStateException("authenticated operator is required");
        }
        try {
            notifier.retryEvent(eventId, reason);
            ledger.markReconciled(eventId, actor.getId(), reason);
        } catch (RuntimeException failure) {
            // A transport exception cannot tell us whether the provider saw
            // the request. Preserve UNKNOWN rather than claiming FAILED. If
            // the notifier already classified a definitive non-2xx response
            // as FAILED, do not overwrite that stronger outcome.
            NoticeDeliveryLedger afterAttempt = ledger.getByEventId(eventId, currentTenant());
            int attemptsAfter = afterAttempt == null || afterAttempt.getAttemptCount() == null
                    ? 0 : Math.max(0, afterAttempt.getAttemptCount());
            if (afterAttempt != null && NoticeDeliveryLedger.PENDING.equals(afterAttempt.getState())) {
                ledger.markUnknown(eventId, "RETRY_TRANSPORT", failure.getClass().getSimpleName(), reason);
            }
            // Pre-attempt failures (for example an unavailable notice) must not
            // be recorded as reconciled. Only an incremented attempt proves the
            // notifier actually started a provider attempt.
            if (attemptsAfter > attempts) {
                ledger.markReconciled(eventId, actor.getId(), reason);
            }
            throw failure;
        }
        return true;
    }

    @Override
    @Transactional
    public boolean confirm(String eventId, String reason) {
        return confirm(eventId, NoticeReceiptClassification.UNKNOWN, reason);
    }

    @Override
    @Transactional
    public boolean confirm(String eventId, NoticeReceiptClassification classification, String reason) {
        NoticeDeliveryLedger row = requireOwned(eventId);
        BixiUser actor = SecurityUtils.getUser();
        if (actor == null || actor.getId() == null) {
            throw new IllegalStateException("authenticated operator is required");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("confirmation reason is required");
        }
        NoticeReceiptClassification outcome = classification == null
                ? NoticeReceiptClassification.UNKNOWN : classification;
        if (NoticeDeliveryLedger.SENT.equals(row.getState())
                && outcome != NoticeReceiptClassification.REMOTE_CONFIRMED_SUCCESS) {
            throw new IllegalStateException("SENT delivery cannot be changed by confirmation");
        }
        if (outcome == NoticeReceiptClassification.REMOTE_CONFIRMED_SUCCESS
                && !NoticeDeliveryLedger.SENT.equals(row.getState())) {
            ledger.markSent(row.getEventId(), reason);
        } else if (outcome == NoticeReceiptClassification.REMOTE_CONFIRMED_FAILURE
                && !NoticeDeliveryLedger.SENT.equals(row.getState())
                && !NoticeDeliveryLedger.FAILED.equals(row.getState())) {
            ledger.markFailed(row.getEventId(), "MANUAL_CONFIRMATION", "REMOTE_CONFIRMED_FAILURE", reason);
        }
        return ledger.markReconciled(row.getEventId(), actor.getId(), reason);
    }

    private NoticeDeliveryLedger requireOwned(String eventId) {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId is required");
        }
        Long tenantId = currentTenant();
        NoticeDeliveryLedger row = ledger.getByEventId(eventId, tenantId);
        if (row == null) {
            throw new IllegalArgumentException("delivery event not found");
        }
        return row;
    }

    private static LambdaQueryWrapper<NoticeDeliveryLedger> wrapper(Long tenantId, NoticeDeliveryQuery filter) {
        LambdaQueryWrapper<NoticeDeliveryLedger> wrapper = new LambdaQueryWrapper<NoticeDeliveryLedger>()
                .eq(NoticeDeliveryLedger::getTenantId, tenantId)
                .eq(NoticeDeliveryLedger::getDelFlag, "0")
                .orderByDesc(NoticeDeliveryLedger::getLastAttemptAt)
                .orderByDesc(NoticeDeliveryLedger::getId);
        if (filter.getState() != null) wrapper.eq(NoticeDeliveryLedger::getState, filter.getState());
        if (filter.getChannel() != null) wrapper.eq(NoticeDeliveryLedger::getChannel, filter.getChannel());
        if (filter.getFrom() != null) wrapper.ge(NoticeDeliveryLedger::getLastAttemptAt, filter.getFrom());
        if (filter.getTo() != null) wrapper.lt(NoticeDeliveryLedger::getLastAttemptAt, filter.getTo());
        return wrapper;
    }

    private static NoticeDeliverySummary summary(NoticeDeliveryLedger row) {
        NoticeDeliverySummary result = new NoticeDeliverySummary();
        result.setEventId(row.getEventId());
        result.setNoticeId(row.getNoticeId());
        result.setChannel(row.getChannel());
        result.setState(row.getState());
        result.setAttemptCount(row.getAttemptCount());
        result.setErrorCategory(row.getErrorCategory());
        result.setFirstAttemptAt(row.getFirstAttemptAt());
        result.setLastAttemptAt(row.getLastAttemptAt());
        result.setReconciledAt(row.getReconciledAt());
        result.setRetryable(isRetryable(row));
        result.setTerminal(NoticeDeliveryLedger.SENT.equals(row.getState())
                || (row.getAttemptCount() != null && row.getAttemptCount() >= NoticeDeliveryLedger.MAX_ATTEMPTS));
        return result;
    }

    private static boolean isRetryable(NoticeDeliveryLedger row) {
        if (row == null || NoticeDeliveryLedger.SENT.equals(row.getState())) return false;
        int attempts = row.getAttemptCount() == null ? 0 : row.getAttemptCount();
        return (NoticeDeliveryLedger.FAILED.equals(row.getState())
                || NoticeDeliveryLedger.UNKNOWN.equals(row.getState()))
                && attempts < NoticeDeliveryLedger.MAX_ATTEMPTS;
    }

    private static boolean isUnresolved(String state) {
        return NoticeDeliveryLedger.FAILED.equals(state) || NoticeDeliveryLedger.UNKNOWN.equals(state);
    }

    private static String latencyBucket(long seconds) {
        if (seconds < 60) return "lt_1m";
        if (seconds < 300) return "1m_5m";
        if (seconds < 900) return "5m_15m";
        if (seconds < 3600) return "15m_1h";
        return "gte_1h";
    }

    private Long currentTenant() {
        Long tenantId = TenantContextHolder.get();
        if (tenantId == null || tenantId <= 0) {
            throw new TenantNotSetException();
        }
        return tenantId;
    }

    private static void requirePermission(String permission) {
        BixiUser actor = SecurityUtils.getUser();
        if (actor == null || actor.getAuthorities() == null
                || actor.getAuthorities().stream().noneMatch(a -> permission.equals(a.getAuthority()))) {
            throw new org.springframework.security.access.AccessDeniedException("permission denied");
        }
    }
}

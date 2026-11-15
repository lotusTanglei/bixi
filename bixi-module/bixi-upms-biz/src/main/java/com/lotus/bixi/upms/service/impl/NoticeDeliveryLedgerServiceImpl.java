package com.lotus.bixi.upms.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.lotus.bixi.upms.api.constant.NoticeChannel;
import com.lotus.bixi.upms.api.entity.NoticeDeliveryLedger;
import com.lotus.bixi.upms.api.entity.NoticeDeliveryLedgerTransition;
import com.lotus.bixi.upms.mapper.NoticeDeliveryLedgerMapper;
import com.lotus.bixi.upms.mapper.NoticeDeliveryLedgerTransitionMapper;
import com.lotus.bixi.upms.service.NoticeDeliveryLedgerService;
import com.lotus.bixi.common.security.service.BixiUser;
import com.lotus.bixi.common.security.util.SecurityUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/** Single implementation used by cloud and single composition roots. */
@Service
public class NoticeDeliveryLedgerServiceImpl extends ServiceImpl<NoticeDeliveryLedgerMapper, NoticeDeliveryLedger>
        implements NoticeDeliveryLedgerService {

    /** Optional in focused provider-free fixtures; required in a normal app context. */
    private NoticeDeliveryLedgerTransitionMapper transitionMapper;

    @Autowired(required = false)
    public void setTransitionMapper(NoticeDeliveryLedgerTransitionMapper transitionMapper) {
        this.transitionMapper = transitionMapper;
    }

    @Override
    public NoticeDeliveryLedger getByEventId(String eventId) {
        if (eventId == null || eventId.isBlank()) return null;
        return baseMapper.selectByEventId(eventId);
    }

    @Override
    public NoticeDeliveryLedger getByEventId(String eventId, Long tenantId) {
        if (eventId == null || eventId.isBlank() || tenantId == null || tenantId <= 0) return null;
        return baseMapper.selectByEventIdAndTenant(eventId, tenantId);
    }

    @Override
    @Transactional
    public NoticeDeliveryLedger getOrCreatePending(Long tenantId, Long noticeId, NoticeChannel channel,
                                                    Long recipientId, String eventId, String payloadSha256,
                                                    String recipientHash) {
        requirePositive(tenantId, "tenantId");
        requirePositive(noticeId, "noticeId");
        requirePositive(recipientId, "recipientId");
        if (channel == null || channel == NoticeChannel.IN_APP) throw new IllegalArgumentException("external channel required");
        if (eventId == null || eventId.isBlank() || eventId.length() > 128
                || !eventId.matches("[A-Za-z0-9._:-]+")) throw new IllegalArgumentException("eventId is invalid");
        if (payloadSha256 == null || !payloadSha256.matches("[0-9a-fA-F]{64}")) throw new IllegalArgumentException("payloadSha256 must be SHA-256 hex");
        NoticeDeliveryLedger existing = getByEventId(eventId);
        if (existing != null) {
            return verifyIdentity(existing, tenantId, noticeId, channel, recipientId, payloadSha256, recipientHash);
        }
        NoticeDeliveryLedger row = new NoticeDeliveryLedger();
        row.setTenantId(tenantId);
        row.setNoticeId(noticeId);
        row.setChannel(channel.name());
        row.setRecipientId(recipientId);
        row.setRecipientHash(bound(recipientHash, 64));
        row.setEventId(eventId);
        row.setPayloadSha256(payloadSha256.toLowerCase());
        row.setState(NoticeDeliveryLedger.PENDING);
        row.setAttemptCount(0);
        row.setDelFlag("0");
        row.setStatus("0");
        row.setDataStatus("0");
        try {
            baseMapper.insert(row);
            recordTransition(row, null, NoticeDeliveryLedger.PENDING, 0, "delivery reserved");
            return row;
        } catch (DuplicateKeyException collision) {
            // Concurrent publishers converge on the unique event-id row.
            NoticeDeliveryLedger winner = getByEventId(eventId);
            if (winner == null) throw collision;
            return verifyIdentity(winner, tenantId, noticeId, channel, recipientId, payloadSha256, recipientHash);
        }
    }

    private static NoticeDeliveryLedger verifyIdentity(NoticeDeliveryLedger existing, Long tenantId, Long noticeId,
                                                       NoticeChannel channel, Long recipientId, String payloadSha256,
                                                       String recipientHash) {
        if (!tenantId.equals(existing.getTenantId()) || !noticeId.equals(existing.getNoticeId())
                || !channel.name().equals(existing.getChannel()) || !recipientId.equals(existing.getRecipientId())
                || !payloadSha256.equalsIgnoreCase(existing.getPayloadSha256())
                || (recipientHash != null && !recipientHash.equals(existing.getRecipientHash()))) {
            throw new IllegalStateException("eventId is already bound to a different notice delivery");
        }
        return existing;
    }

    @Override
    @Transactional
    public boolean claimAttempt(String eventId, boolean allowUnknownRetry) {
        NoticeDeliveryLedger row = getByEventId(eventId);
        if (row == null || NoticeDeliveryLedger.SENT.equals(row.getState())) return false;
        if (NoticeDeliveryLedger.UNKNOWN.equals(row.getState()) && !allowUnknownRetry) return false;
        int attempts = row.getAttemptCount() == null ? 0 : Math.max(0, row.getAttemptCount());
        if (attempts >= NoticeDeliveryLedger.MAX_ATTEMPTS) return false;
        LocalDateTime staleBefore = LocalDateTime.now().minusSeconds(NoticeDeliveryLedger.CLAIM_LEASE_SECONDS);
        boolean claimed = baseMapper.claimAttempt(eventId, attempts, NoticeDeliveryLedger.MAX_ATTEMPTS, staleBefore) == 1;
        if (claimed) {
            recordTransition(row, row.getState(), NoticeDeliveryLedger.PENDING, attempts + 1,
                    "delivery attempt claimed");
        }
        return claimed;
    }

    @Override
    @Transactional
    public boolean markSent(String eventId, String reason) {
        return markState(eventId, null, NoticeDeliveryLedger.SENT, null, null, reason);
    }

    @Override
    @Transactional
    public boolean markSent(String eventId, int attempt, String reason) {
        return markState(eventId, attempt, NoticeDeliveryLedger.SENT, null, null, reason);
    }

    @Override
    @Transactional
    public boolean markFailed(String eventId, String category, String error, String reason) {
        return markOutcome(eventId, null, NoticeDeliveryLedger.FAILED, category, error, reason);
    }

    @Override
    @Transactional
    public boolean markFailed(String eventId, int attempt, String category, String error, String reason) {
        return markOutcome(eventId, attempt, NoticeDeliveryLedger.FAILED, category, error, reason);
    }

    @Override
    @Transactional
    public boolean markUnknown(String eventId, String category, String error, String reason) {
        return markOutcome(eventId, null, NoticeDeliveryLedger.UNKNOWN, category, error, reason);
    }

    @Override
    @Transactional
    public boolean markUnknown(String eventId, int attempt, String category, String error, String reason) {
        return markOutcome(eventId, attempt, NoticeDeliveryLedger.UNKNOWN, category, error, reason);
    }

    private boolean markOutcome(String eventId, Integer attempt, String state, String category, String error, String reason) {
        if (!NoticeDeliveryLedger.FAILED.equals(state) && !NoticeDeliveryLedger.UNKNOWN.equals(state)) {
            throw new IllegalArgumentException("unsupported ledger outcome");
        }
        return markState(eventId, attempt, state, category, error, reason);
    }

    private boolean markState(String eventId, Integer attempt, String state, String category,
                              String error, String reason) {
        NoticeDeliveryLedger before = getByEventId(eventId);
        int updated;
        if (NoticeDeliveryLedger.SENT.equals(state)) {
            updated = baseMapper.markSent(eventId, attempt, safeText(reason));
        } else {
            updated = baseMapper.markOutcome(eventId, attempt, state, safeText(category, 64),
                    safeText(error), safeText(reason));
        }
        if (updated == 1 && before != null) {
            recordTransition(before, before.getState(), state,
                    before.getAttemptCount() == null ? 0 : before.getAttemptCount(), reason);
        }
        return updated == 1;
    }

    @Override
    @Transactional
    public boolean markReconciled(String eventId, Long actorId, String reason) {
        requirePositive(actorId, "actorId");
        return baseMapper.markReconciled(eventId, actorId, safeText(reason)) == 1;
    }

    @Override
    public List<NoticeDeliveryLedger> findUnresolved(Long tenantId) {
        requirePositive(tenantId, "tenantId");
        return baseMapper.selectUnresolved(tenantId);
    }

    private static void requirePositive(Long value, String field) {
        if (value == null || value <= 0) throw new IllegalArgumentException(field + " is required");
    }

    private static String bound(String value, int max) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }

    private static String safeText(String value) {
        return safeText(value, 500);
    }

    /** Keep operator/error evidence bounded and remove common credential/body markers. */
    private static String safeText(String value, int max) {
        String text = bound(value, max);
        if (text == null) return null;
        if (text.matches("(?is).*\\b(secret|signing[-_ ]?secret|signature|authorization|password|token|body|content|payload|credential)\\b.*")) {
            return "[REDACTED]";
        }
        return text;
    }

    private void recordTransition(NoticeDeliveryLedger row, String fromState, String toState,
                                  int attemptCount, String reason) {
        if (transitionMapper == null || row == null || row.getEventId() == null) return;
        NoticeDeliveryLedgerTransition transition = new NoticeDeliveryLedgerTransition();
        transition.setTenantId(row.getTenantId());
        transition.setEventId(row.getEventId());
        transition.setFromState(fromState);
        transition.setToState(toState);
        transition.setAttemptCount(Math.max(0, attemptCount));
        transition.setActorId(currentActorId());
        transition.setReason(safeText(reason));
        transition.setCreatedAt(LocalDateTime.now());
        transitionMapper.insert(transition);
    }

    private static Long currentActorId() {
        try {
            BixiUser actor = SecurityUtils.getUser();
            return actor == null ? null : actor.getId();
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}

package com.lotus.bixi.upms.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.lotus.bixi.upms.api.entity.NoticeDeliveryLedger;
import com.lotus.bixi.upms.api.constant.NoticeChannel;

import java.util.List;

/** Durable event-id ledger shared by cloud and single notification delivery. */
public interface NoticeDeliveryLedgerService extends IService<NoticeDeliveryLedger> {

    NoticeDeliveryLedger getByEventId(String eventId);

    NoticeDeliveryLedger getByEventId(String eventId, Long tenantId);

    NoticeDeliveryLedger getOrCreatePending(Long tenantId, Long noticeId, NoticeChannel channel,
                                             Long recipientId, String eventId, String payloadSha256,
                                             String recipientHash);

    /** Claims one attempt; duplicate/concurrent claims return false. */
    boolean claimAttempt(String eventId, boolean allowUnknownRetry);

    boolean markSent(String eventId, String reason);

    boolean markSent(String eventId, int attempt, String reason);

    boolean markFailed(String eventId, String category, String error, String reason);

    boolean markFailed(String eventId, int attempt, String category, String error, String reason);

    boolean markUnknown(String eventId, String category, String error, String reason);

    boolean markUnknown(String eventId, int attempt, String category, String error, String reason);

    boolean markReconciled(String eventId, Long actorId, String reason);

    List<NoticeDeliveryLedger> findUnresolved(Long tenantId);
}

package com.lotus.bixi.upms.service;

import com.lotus.bixi.upms.api.entity.NoticeDeliveryLedger;
import com.lotus.bixi.upms.api.dto.NoticeDeliveryMetrics;
import com.lotus.bixi.upms.api.dto.NoticeDeliveryPage;
import com.lotus.bixi.upms.api.dto.NoticeDeliveryQuery;
import com.lotus.bixi.upms.api.dto.NoticeDeliverySummary;
import com.lotus.bixi.upms.notification.NoticeReceiptClassification;

import java.util.List;

/**
 * Tenant-scoped operator operations for notification delivery evidence.
 *
 * <p>The service deliberately delegates state changes to the durable ledger
 * service.  It does not send HTTP itself, so cloud and single continue to use
 * the same NoticeDelivery/PublishedNoticeNotifier path.</p>
 */
public interface NoticeDeliveryReconciliationService {

    NoticeDeliveryLedger get(String eventId);

    /** Return a safe provider-neutral projection for an authorized event. */
    NoticeDeliverySummary getSummary(String eventId);

    List<NoticeDeliveryLedger> unresolved();

    /** Return safe projections for unresolved events in the current tenant. */
    List<NoticeDeliverySummary> unresolvedSummaries();

    /** Return a bounded, desensitized page for the current tenant. */
    NoticeDeliveryPage page(NoticeDeliveryQuery query);

    /** Return provider-neutral counters for the current tenant and filters. */
    NoticeDeliveryMetrics metrics(NoticeDeliveryQuery query);

    /** Claim a bounded retry for an UNKNOWN/FAILED event and replay its notice. */
    boolean retry(String eventId, String reason);

    /** Record an operator acknowledgement without exposing payload contents. */
    boolean confirm(String eventId, String reason);

    /** Apply a provider-neutral manual outcome and record the operator evidence. */
    boolean confirm(String eventId, NoticeReceiptClassification classification, String reason);
}

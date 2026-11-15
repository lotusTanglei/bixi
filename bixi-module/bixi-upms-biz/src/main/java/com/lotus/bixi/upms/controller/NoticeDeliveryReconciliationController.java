package com.lotus.bixi.upms.controller;

import com.lotus.bixi.common.core.util.R;
import com.lotus.bixi.common.log.annotation.SysLog;
import com.lotus.bixi.common.mq.reliable.Idempotent;
import com.lotus.bixi.common.security.annotation.HasPermission;
import com.lotus.bixi.upms.api.dto.NoticeDeliveryMetrics;
import com.lotus.bixi.upms.api.dto.NoticeDeliveryPage;
import com.lotus.bixi.upms.api.dto.NoticeDeliveryQuery;
import com.lotus.bixi.upms.api.dto.NoticeDeliverySummary;
import com.lotus.bixi.upms.service.NoticeDeliveryReconciliationService;
import com.lotus.bixi.upms.notification.NoticeReceiptClassification;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Tenant-scoped query and controlled retry entry point for delivery ledger. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/notice/delivery")
@Tag(name = "通知投递对账")
public class NoticeDeliveryReconciliationController {

    private final NoticeDeliveryReconciliationService reconciliation;

    @GetMapping("/{eventId}")
    @HasPermission("sys_notice_view")
    @Operation(summary = "查询通知投递状态")
    public R<NoticeDeliverySummary> get(@PathVariable String eventId) {
        return R.ok(reconciliation.getSummary(eventId));
    }

    @GetMapping({"/unresolved", "/reconcile"})
    @HasPermission("sys_notice_view")
    @Operation(summary = "查询失败或未知通知投递")
    public R<List<NoticeDeliverySummary>> unresolved() {
        return R.ok(reconciliation.unresolvedSummaries());
    }

    @GetMapping("/page")
    @HasPermission("sys_notice_view")
    @Operation(summary = "分页查询通知投递摘要")
    public R<NoticeDeliveryPage> page(@Valid @ModelAttribute NoticeDeliveryQuery query) {
        return R.ok(reconciliation.page(query));
    }

    @GetMapping("/metrics")
    @HasPermission("sys_notice_view")
    @Operation(summary = "查询通知投递运营指标")
    public R<NoticeDeliveryMetrics> metrics(@Valid @ModelAttribute NoticeDeliveryQuery query) {
        return R.ok(reconciliation.metrics(query));
    }

    @PostMapping("/{eventId}/retry")
    @SysLog("人工重试通知投递")
    @Idempotent(scope = "notice.delivery.reconcile.retry")
    @HasPermission("sys_notice_send")
    @Operation(summary = "受控重试未知或失败投递")
    public R<Boolean> retry(@PathVariable String eventId, @RequestParam String reason) {
        return R.ok(reconciliation.retry(eventId, reason));
    }

    @PostMapping("/{eventId}/confirm")
    @SysLog("人工确认通知投递")
    @Idempotent(scope = "notice.delivery.reconcile.confirm")
    @HasPermission("sys_notice_send")
    @Operation(summary = "记录通知投递人工确认")
    public R<Boolean> confirm(@PathVariable String eventId, @RequestParam String reason,
                              @RequestParam(required = false, defaultValue = "UNKNOWN") String outcome) {
        final NoticeReceiptClassification classification;
        try {
            classification = NoticeReceiptClassification.valueOf(outcome.trim().toUpperCase());
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("unsupported confirmation outcome");
        }
        return R.ok(reconciliation.confirm(eventId, classification, reason));
    }
}

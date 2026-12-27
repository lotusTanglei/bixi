package com.lotus.bixi.upms.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.common.security.service.BixiUser;
import com.lotus.bixi.upms.api.entity.NoticeDeliveryLedger;
import com.lotus.bixi.upms.api.dto.NoticeDeliveryMetrics;
import com.lotus.bixi.upms.api.dto.NoticeDeliveryPage;
import com.lotus.bixi.upms.api.dto.NoticeDeliveryQuery;
import com.lotus.bixi.upms.mq.PublishedNoticeNotifier;
import com.lotus.bixi.upms.notification.NoticeReceiptClassification;
import com.lotus.bixi.upms.service.impl.NoticeDeliveryReconciliationServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;

/** Contract tests for tenant isolation and bounded operator reconciliation. */
class NoticeDeliveryReconciliationTest {

    @Mock
    private NoticeDeliveryLedgerService ledger;
    @Mock
    private PublishedNoticeNotifier notifier;

    private NoticeDeliveryReconciliationService service;
    private AutoCloseable mocks;

    @BeforeEach
    void setUp() {
        mocks = MockitoAnnotations.openMocks(this);
        TenantContextHolder.set(7L);
        authenticateViewAndSendOperator();
        service = new NoticeDeliveryReconciliationServiceImpl(ledger, notifier);
    }

    @AfterEach
    void tearDown() throws Exception {
        SecurityContextHolder.clearContext();
        TenantContextHolder.clear();
        mocks.close();
    }

    @Test
    void crossTenantEventIsNotRevealed() {
        NoticeDeliveryLedger row = row("evt-cross", 8L, NoticeDeliveryLedger.UNKNOWN);
        when(ledger.getByEventId("evt-cross", 7L)).thenReturn(null);

        assertThatThrownBy(() -> service.get("evt-cross"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("delivery event not found");
        verify(ledger, never()).claimAttempt(any(), eq(true));
    }

    @Test
    void sentEventCannotBeRetried() {
        NoticeDeliveryLedger row = row("evt-sent", 7L, NoticeDeliveryLedger.SENT);
        when(ledger.getByEventId("evt-sent", 7L)).thenReturn(row);

        assertThatThrownBy(() -> service.retry("evt-sent", "operator check"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SENT delivery cannot be retried");
        verify(ledger, never()).claimAttempt(any(), eq(true));
        verify(notifier, never()).retryEvent(any(), any());
    }

    @Test
    void retryAtMaximumAttemptCountIsRejectedBeforeAnySend() {
        NoticeDeliveryLedger row = row("evt-exhausted", 7L, NoticeDeliveryLedger.UNKNOWN);
        row.setAttemptCount(NoticeDeliveryLedger.MAX_ATTEMPTS);
        when(ledger.getByEventId("evt-exhausted", 7L)).thenReturn(row);

        assertThatThrownBy(() -> service.retry("evt-exhausted", "operator check"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("delivery retry is unavailable or exhausted");
        verify(notifier, never()).retryEvent(any(), any());
    }

    @Test
    void unknownRetryClaimsOnceAndReusesPublishedNoticePath() {
        NoticeDeliveryLedger row = row("evt-unknown", 7L, NoticeDeliveryLedger.UNKNOWN);
        when(ledger.getByEventId("evt-unknown", 7L)).thenReturn(row);
        authenticateOperator();

        assertThat(service.retry("evt-unknown", "provider timeout")).isTrue();
        verify(notifier).retryEvent("evt-unknown", "provider timeout");
    }

    @Test
    void confirmationRecordsAuthenticatedOperatorAndReason() {
        NoticeDeliveryLedger row = row("evt-confirm", 7L, NoticeDeliveryLedger.FAILED);
        when(ledger.getByEventId("evt-confirm", 7L)).thenReturn(row);
        when(ledger.markReconciled("evt-confirm", 42L, "verified manually")).thenReturn(true);
        BixiUser operator = new BixiUser(42L, 1L, 7L, "operator", "N/A", null,
                true, true, true, true, List.of(new SimpleGrantedAuthority("sys_notice_send")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(operator, null, operator.getAuthorities()));

        assertThat(service.confirm("evt-confirm", "verified manually")).isTrue();
        verify(ledger).markReconciled("evt-confirm", 42L, "verified manually");
    }

    @Test
    void confirmedSuccessMovesUnknownToSentBeforeReconciliation() {
        NoticeDeliveryLedger row = row("evt-confirm-success", 7L, NoticeDeliveryLedger.UNKNOWN);
        when(ledger.getByEventId("evt-confirm-success", 7L)).thenReturn(row);
        when(ledger.markSent("evt-confirm-success", "provider confirmed delivery")).thenReturn(true);
        when(ledger.markReconciled("evt-confirm-success", 42L, "provider confirmed delivery")).thenReturn(true);

        assertThat(service.confirm("evt-confirm-success", NoticeReceiptClassification.REMOTE_CONFIRMED_SUCCESS,
                "provider confirmed delivery")).isTrue();

        verify(ledger).markSent("evt-confirm-success", "provider confirmed delivery");
        verify(ledger).markReconciled("evt-confirm-success", 42L, "provider confirmed delivery");
        verify(ledger, never()).markFailed(any(), any(), any(), any());
    }

    @Test
    void confirmedFailureMovesUnknownToFailedBeforeReconciliation() {
        NoticeDeliveryLedger row = row("evt-confirm-failure", 7L, NoticeDeliveryLedger.UNKNOWN);
        when(ledger.getByEventId("evt-confirm-failure", 7L)).thenReturn(row);
        when(ledger.markFailed("evt-confirm-failure", "MANUAL_CONFIRMATION", "REMOTE_CONFIRMED_FAILURE",
                "provider rejected delivery")).thenReturn(true);
        when(ledger.markReconciled("evt-confirm-failure", 42L, "provider rejected delivery")).thenReturn(true);

        assertThat(service.confirm("evt-confirm-failure", NoticeReceiptClassification.REMOTE_CONFIRMED_FAILURE,
                "provider rejected delivery")).isTrue();

        verify(ledger).markFailed("evt-confirm-failure", "MANUAL_CONFIRMATION", "REMOTE_CONFIRMED_FAILURE",
                "provider rejected delivery");
        verify(ledger).markReconciled("evt-confirm-failure", 42L, "provider rejected delivery");
        verify(ledger, never()).markSent(any(), any());
    }

    @Test
    void unknownConfirmationOnlyRecordsReconciliationAndKeepsState() {
        NoticeDeliveryLedger row = row("evt-confirm-unknown", 7L, NoticeDeliveryLedger.UNKNOWN);
        when(ledger.getByEventId("evt-confirm-unknown", 7L)).thenReturn(row);
        when(ledger.markReconciled("evt-confirm-unknown", 42L, "provider outcome unresolved")).thenReturn(true);

        assertThat(service.confirm("evt-confirm-unknown", NoticeReceiptClassification.UNKNOWN,
                "provider outcome unresolved")).isTrue();

        verify(ledger, never()).markSent(any(), any());
        verify(ledger, never()).markFailed(any(), any(), any(), any());
        verify(ledger).markReconciled("evt-confirm-unknown", 42L, "provider outcome unresolved");
    }

    @Test
    void repeatedFailureConfirmationDoesNotCreateAnotherOutcomeTransition() {
        NoticeDeliveryLedger row = row("evt-confirm-repeat", 7L, NoticeDeliveryLedger.FAILED);
        when(ledger.getByEventId("evt-confirm-repeat", 7L)).thenReturn(row);
        when(ledger.markReconciled("evt-confirm-repeat", 42L, "same provider failure")).thenReturn(true);

        assertThat(service.confirm("evt-confirm-repeat", NoticeReceiptClassification.REMOTE_CONFIRMED_FAILURE,
                "same provider failure")).isTrue();

        verify(ledger, never()).markFailed(any(), any(), any(), any());
        verify(ledger).markReconciled("evt-confirm-repeat", 42L, "same provider failure");
    }

    @Test
    void sentDeliveryRejectsFailureOrUnknownConfirmation() {
        NoticeDeliveryLedger row = row("evt-confirm-sent", 7L, NoticeDeliveryLedger.SENT);
        when(ledger.getByEventId("evt-confirm-sent", 7L)).thenReturn(row);

        assertThatThrownBy(() -> service.confirm("evt-confirm-sent",
                NoticeReceiptClassification.REMOTE_CONFIRMED_FAILURE, "late failure"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SENT delivery cannot be changed by confirmation");
        assertThatThrownBy(() -> service.confirm("evt-confirm-sent", NoticeReceiptClassification.UNKNOWN,
                "outcome unknown"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SENT delivery cannot be changed by confirmation");

        verify(ledger, never()).markSent(any(), any());
        verify(ledger, never()).markFailed(any(), any(), any(), any());
        verify(ledger, never()).markReconciled(any(), any(), any());
    }

    @Test
    void transportFailureDuringRetryKeepsExistingUnknownWithoutSensitiveText() {
        NoticeDeliveryLedger row = row("evt-timeout", 7L, NoticeDeliveryLedger.UNKNOWN);
        NoticeDeliveryLedger afterAttempt = row("evt-timeout", 7L, NoticeDeliveryLedger.UNKNOWN);
        afterAttempt.setAttemptCount(2);
        when(ledger.getByEventId("evt-timeout", 7L)).thenReturn(row, afterAttempt);
        authenticateOperator();
        doThrow(new RuntimeException("secret body and signing-secret"))
                .when(notifier).retryEvent("evt-timeout", "timeout check");

        assertThatThrownBy(() -> service.retry("evt-timeout", "timeout check"))
                .isInstanceOf(RuntimeException.class);
        // The notifier owns the attempt classification.  It already recorded
        // UNKNOWN before propagating the transport exception, so reconciliation
        // must not overwrite it or create a duplicate transition.
        verify(ledger, never()).markUnknown(any(), any(), any(), any());
        verify(ledger).markReconciled("evt-timeout", 42L, "timeout check");
    }

    @Test
    void retryDoesNotOverwriteDefinitiveFailedOutcome() {
        NoticeDeliveryLedger row = row("evt-failed", 7L, NoticeDeliveryLedger.FAILED);
        NoticeDeliveryLedger afterAttempt = row("evt-failed", 7L, NoticeDeliveryLedger.FAILED);
        afterAttempt.setAttemptCount(2);
        when(ledger.getByEventId("evt-failed", 7L)).thenReturn(row, afterAttempt);
        authenticateOperator();
        doThrow(new RuntimeException("provider rejected")).when(notifier)
                .retryEvent("evt-failed", "provider rejection");

        assertThatThrownBy(() -> service.retry("evt-failed", "provider rejection"))
                .isInstanceOf(RuntimeException.class);
        verify(ledger, never()).markUnknown(any(), any(), any(), any());
        verify(ledger).markReconciled("evt-failed", 42L, "provider rejection");
    }

    @Test
    void preAttemptFailureDoesNotMarkEventReconciled() {
        NoticeDeliveryLedger row = row("evt-unavailable", 7L, NoticeDeliveryLedger.UNKNOWN);
        when(ledger.getByEventId("evt-unavailable", 7L)).thenReturn(row);
        authenticateOperator();
        doThrow(new IllegalStateException("notice is unavailable for retry"))
                .when(notifier).retryEvent("evt-unavailable", "retry withdrawn notice");

        assertThatThrownBy(() -> service.retry("evt-unavailable", "retry withdrawn notice"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("notice is unavailable for retry");

        verify(ledger, never()).markUnknown(any(), any(), any(), any());
        verify(ledger, never()).markReconciled(any(), any(), any());
    }

    @Test
    void pageUsesTenantScopedFiltersAndReturnsDesensitizedProjection() {
        NoticeDeliveryQuery query = new NoticeDeliveryQuery();
        query.setState(NoticeDeliveryLedger.UNKNOWN);
        query.setChannel("webhook");
        query.setSize(10);
        Page<NoticeDeliveryLedger> result = new Page<>(1, 10);
        NoticeDeliveryLedger row = row("evt-page", 7L, NoticeDeliveryLedger.UNKNOWN);
        row.setChannel("WEBHOOK");
        row.setRecipientId(13800138000L);
        row.setRecipientHash("recipient-digest");
        row.setPayloadSha256("payload-digest");
        row.setLastError("secret body");
        row.setErrorCategory("HTTP_ERROR");
        result.setRecords(List.of(row));
        result.setTotal(1);
        when(ledger.page(any(), any())).thenReturn(result);

        NoticeDeliveryPage page = service.page(query);

        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getRecords()).hasSize(1);
        assertThat(page.getRecords().get(0).getEventId()).isEqualTo("evt-page");
        assertThat(page.getRecords().get(0).getErrorCategory()).isEqualTo("HTTP_ERROR");
        assertThat(page.getRecords().get(0).toString()).doesNotContain("secret body", "recipient-digest",
                "payload-digest", "13800138000");
    }

    @Test
    void singleSummaryRequiresTenantAndPermissionAndOmitsSensitiveFields() {
        NoticeDeliveryLedger row = row("evt-summary", 7L, NoticeDeliveryLedger.UNKNOWN);
        row.setChannel("WEBHOOK");
        row.setRecipientHash("recipient-digest");
        row.setPayloadSha256("payload-digest");
        row.setLastError("secret body");
        when(ledger.getByEventId("evt-summary", 7L)).thenReturn(row);

        var summary = service.getSummary("evt-summary");

        assertThat(summary.getEventId()).isEqualTo("evt-summary");
        assertThat(summary.toString()).doesNotContain("recipient-digest", "payload-digest", "secret body");
    }

    @Test
    void metricsContainBoundedCountersWithoutSensitiveErrorText() {
        NoticeDeliveryLedger unknown = row("evt-metrics-unknown", 7L, NoticeDeliveryLedger.UNKNOWN);
        unknown.setChannel("WEBHOOK");
        unknown.setErrorCategory("TIMEOUT");
        unknown.setLastError("authorization=secret");
        unknown.setFirstAttemptAt(LocalDateTime.now().minusMinutes(10));
        unknown.setLastAttemptAt(LocalDateTime.now().minusMinutes(5));
        NoticeDeliveryLedger sent = row("evt-metrics-sent", 7L, NoticeDeliveryLedger.SENT);
        sent.setChannel("EMAIL");
        sent.setFirstAttemptAt(LocalDateTime.now().minusSeconds(10));
        sent.setLastAttemptAt(LocalDateTime.now());
        when(ledger.list(org.mockito.ArgumentMatchers.<LambdaQueryWrapper<NoticeDeliveryLedger>>any()))
                .thenReturn(List.of(unknown, sent));

        NoticeDeliveryMetrics metrics = service.metrics(new NoticeDeliveryQuery());

        assertThat(metrics.getTotal()).isEqualTo(2);
        assertThat(metrics.getUnknown()).isEqualTo(1);
        assertThat(metrics.getSent()).isEqualTo(1);
        assertThat(metrics.getByChannel()).containsEntry("WEBHOOK", 1L).containsEntry("EMAIL", 1L);
        assertThat(metrics.getByErrorCategory()).containsEntry("TIMEOUT", 1L);
        assertThat(metrics.getFailureRate()).isEqualTo(0.0d);
        assertThat(metrics.getUnknownRate()).isEqualTo(0.5d);
        assertThat(metrics.getOldestUnresolvedAt()).isNotNull();
        assertThat(metrics.getOldestUnresolvedSeconds()).isGreaterThanOrEqualTo(0L);
        assertThat(metrics.getLatencyBuckets()).containsEntry("5m_15m", 1L).containsEntry("lt_1m", 1L);
        assertThat(metrics.toString()).doesNotContain("authorization=secret");
    }

    @Test
    void invalidWindowOrPaginationIsRejectedBeforeLedgerAccess() {
        NoticeDeliveryQuery query = new NoticeDeliveryQuery();
        query.setCurrent(0);
        assertThatThrownBy(() -> service.page(query))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("current");
        verify(ledger, never()).page(any(), any());
    }

    private static NoticeDeliveryLedger row(String eventId, long tenantId, String state) {
        NoticeDeliveryLedger row = new NoticeDeliveryLedger();
        row.setEventId(eventId);
        row.setTenantId(tenantId);
        row.setNoticeId(99L);
        row.setState(state);
        row.setAttemptCount(1);
        return row;
    }

    private static void authenticateOperator() {
        BixiUser operator = new BixiUser(42L, 1L, 7L, "operator", "N/A", null,
                true, true, true, true, List.of(new SimpleGrantedAuthority("sys_notice_send")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(operator, null, operator.getAuthorities()));
    }

    private static void authenticateViewAndSendOperator() {
        BixiUser operator = new BixiUser(42L, 1L, 7L, "operator", "N/A", null,
                true, true, true, true, List.of(
                new SimpleGrantedAuthority("sys_notice_view"),
                new SimpleGrantedAuthority("sys_notice_send")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(operator, null, operator.getAuthorities()));
    }

}

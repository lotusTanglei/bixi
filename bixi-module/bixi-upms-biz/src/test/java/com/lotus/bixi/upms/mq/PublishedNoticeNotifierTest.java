package com.lotus.bixi.upms.mq;

import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.upms.api.constant.NoticeChannel;
import com.lotus.bixi.upms.api.entity.SysNotice;
import com.lotus.bixi.upms.api.entity.SysUserNotice;
import com.lotus.bixi.upms.api.entity.NoticeDeliveryLedger;
import com.lotus.bixi.upms.mapper.SysNoticeMapper;
import com.lotus.bixi.upms.mapper.SysUserNoticeMapper;
import com.lotus.bixi.upms.notification.NoticeChannelDispatcher;
import com.lotus.bixi.upms.api.dto.NoticeChannelResult;
import com.lotus.bixi.upms.service.SysUserNoticeSseService;
import com.lotus.bixi.upms.service.NoticeDeliveryLedgerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;

class PublishedNoticeNotifierTest {

    @AfterEach
    void cleanupSynchronization() {
        TenantContextHolder.clear();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void defersRefreshUntilTheNoticeTransactionHasCommitted() {
        SysNoticeMapper notices = mock(SysNoticeMapper.class);
        SysUserNoticeMapper recipients = mock(SysUserNoticeMapper.class);
        SysUserNoticeSseService sse = mock(SysUserNoticeSseService.class);
        PublishedNoticeNotifier notifier = new PublishedNoticeNotifier(notices, recipients, sse);
        SysNotice notice = mock(SysNotice.class);
        SysUserNotice recipient = mock(SysUserNotice.class);
        when(notice.getStatus()).thenReturn("1");
        when(notices.selectById(99L)).thenAnswer(invocation -> {
            assertThat(TenantContextHolder.get()).isEqualTo(42L);
            return notice;
        });
        when(recipients.selectList(any())).thenReturn(List.of(recipient));
        when(recipient.getUserId()).thenReturn(22L);
        when(recipient.getNoticeId()).thenReturn(99L);
        when(recipient.getId()).thenReturn(100L);
        when(recipient.getDeliveryAttempts()).thenReturn(0);
        when(recipients.claimDelivery(eq(100L), any(LocalDateTime.class), eq(0))).thenReturn(1);
        when(recipients.markDeliveryDelivered(100L, 1)).thenReturn(1);
        TenantContextHolder.set(42L);
        TransactionSynchronizationManager.initSynchronization();

        notifier.notifyRecipientsAfterCommit(99L);

        verifyNoInteractions(notices, recipients, sse);
        TenantContextHolder.clear();
        for (TransactionSynchronization synchronization
                : TransactionSynchronizationManager.getSynchronizations()) {
            synchronization.afterCommit();
        }
        verify(sse).publishRefresh(22L, 99L, 100L);
        assertThat(TenantContextHolder.get()).isNull();
    }

    @Test
    void externalChannelUsesTheSameFencedRecipientStatus() {
        SysNoticeMapper notices = mock(SysNoticeMapper.class);
        SysUserNoticeMapper recipients = mock(SysUserNoticeMapper.class);
        SysUserNoticeSseService sse = mock(SysUserNoticeSseService.class);
        NoticeChannelDispatcher dispatcher = mock(NoticeChannelDispatcher.class);
        PublishedNoticeNotifier notifier = new PublishedNoticeNotifier(notices, recipients, sse, dispatcher);
        SysNotice notice = mock(SysNotice.class);
        SysUserNotice recipient = mock(SysUserNotice.class);
        when(notice.getStatus()).thenReturn("1");
        when(notice.getDeliveryChannel()).thenReturn(NoticeChannel.EMAIL.name());
        when(notice.getId()).thenReturn(99L);
        when(notice.getTitle()).thenReturn("title");
        when(notice.getContent()).thenReturn("content");
        when(notices.selectById(99L)).thenReturn(notice);
        when(recipients.selectList(any())).thenReturn(List.of(recipient));
        when(recipient.getId()).thenReturn(100L);
        when(recipient.getUserId()).thenReturn(22L);
        when(recipient.getNoticeId()).thenReturn(99L);
        when(recipient.getDeliveryAttempts()).thenReturn(0);
        when(recipients.claimDelivery(eq(100L), any(LocalDateTime.class), eq(0))).thenReturn(1);
        when(recipients.markDeliveryDelivered(100L, 1)).thenReturn(1);
        when(dispatcher.dispatch(any(), eq(22L))).thenReturn(NoticeChannelResult.success());
        TenantContextHolder.set(42L);

        notifier.notifyRecipients(99L);

        verify(dispatcher).dispatch(any(), eq(22L));
        verify(recipients).markDeliveryDelivered(100L, 1);
        verifyNoInteractions(sse);
    }

    @Test
    void transportOutcomeIsUnknownAndSensitiveProviderTextIsNotPersisted() {
        SysNoticeMapper notices = mock(SysNoticeMapper.class);
        SysUserNoticeMapper recipients = mock(SysUserNoticeMapper.class);
        SysUserNoticeSseService sse = mock(SysUserNoticeSseService.class);
        NoticeChannelDispatcher dispatcher = mock(NoticeChannelDispatcher.class);
        NoticeDeliveryLedgerService ledger = mock(NoticeDeliveryLedgerService.class);
        PublishedNoticeNotifier notifier = new PublishedNoticeNotifier(notices, recipients, sse, dispatcher, ledger);
        SysNotice notice = mock(SysNotice.class);
        SysUserNotice recipient = mock(SysUserNotice.class);
        NoticeDeliveryLedger row = new NoticeDeliveryLedger();
        row.setState(NoticeDeliveryLedger.PENDING);
        when(notice.getStatus()).thenReturn("1");
        when(notice.getDeliveryChannel()).thenReturn(NoticeChannel.WEBHOOK.name());
        when(notice.getId()).thenReturn(99L);
        when(notice.getTitle()).thenReturn("title");
        when(notice.getContent()).thenReturn("body");
        when(notices.selectById(99L)).thenReturn(notice);
        when(recipients.selectList(any())).thenReturn(List.of(recipient));
        when(recipient.getId()).thenReturn(100L);
        when(recipient.getUserId()).thenReturn(22L);
        when(recipient.getNoticeId()).thenReturn(99L);
        when(recipient.getDeliveryAttempts()).thenReturn(0);
        when(recipients.claimDelivery(eq(100L), any(LocalDateTime.class), eq(0))).thenReturn(1);
        when(recipients.markDeliveryFailed(eq(100L), eq(1), any())).thenReturn(1);
        when(ledger.getOrCreatePending(eq(42L), eq(99L), eq(NoticeChannel.WEBHOOK), eq(22L),
                eq("bixi-notice-v1-42-99-22"), any(), any())).thenReturn(row);
        when(ledger.claimAttempt("bixi-notice-v1-42-99-22", false)).thenReturn(true);
        when(dispatcher.dispatch(any(), eq(22L)))
                .thenReturn(NoticeChannelResult.failed("HTTP_ERROR", "secret-body-and-signature"));
        TenantContextHolder.set(42L);

        assertThatThrownBy(() -> notifier.notifyRecipients(99L))
                .isInstanceOf(IllegalStateException.class);

        verify(ledger).markUnknown("bixi-notice-v1-42-99-22", 1, "HTTP_ERROR", "HTTP_ERROR",
                "provider response did not establish delivery");
        org.mockito.ArgumentCaptor<String> safeError = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(recipients).markDeliveryFailed(eq(100L), eq(1), safeError.capture());
        assertThat(safeError.getValue()).doesNotContain("secret-body-and-signature");
    }

    @Test
    void alreadySentEventDoesNotInvokeProviderAgain() {
        SysNoticeMapper notices = mock(SysNoticeMapper.class);
        SysUserNoticeMapper recipients = mock(SysUserNoticeMapper.class);
        SysUserNoticeSseService sse = mock(SysUserNoticeSseService.class);
        NoticeChannelDispatcher dispatcher = mock(NoticeChannelDispatcher.class);
        NoticeDeliveryLedgerService ledger = mock(NoticeDeliveryLedgerService.class);
        PublishedNoticeNotifier notifier = new PublishedNoticeNotifier(notices, recipients, sse, dispatcher, ledger);
        SysNotice notice = mock(SysNotice.class);
        SysUserNotice recipient = mock(SysUserNotice.class);
        NoticeDeliveryLedger row = new NoticeDeliveryLedger();
        row.setState(NoticeDeliveryLedger.SENT);
        when(notice.getStatus()).thenReturn("1");
        when(notice.getDeliveryChannel()).thenReturn(NoticeChannel.EMAIL.name());
        when(notice.getId()).thenReturn(99L);
        when(notices.selectById(99L)).thenReturn(notice);
        when(recipients.selectList(any())).thenReturn(List.of(recipient));
        when(recipient.getId()).thenReturn(100L);
        when(recipient.getUserId()).thenReturn(22L);
        when(ledger.getOrCreatePending(eq(42L), eq(99L), eq(NoticeChannel.EMAIL), eq(22L),
                eq("bixi-notice-v1-42-99-22"), any(), any())).thenReturn(row);
        TenantContextHolder.set(42L);

        notifier.notifyRecipients(99L);

        verify(dispatcher, never()).dispatch(any(), any());
        verify(recipients, never()).claimDelivery(any(), any(), anyInt());
        verify(ledger, never()).claimAttempt(any(), anyBoolean());
    }

    @Test
    void controlledUnknownRetryReusesTheSameEventId() {
        SysNoticeMapper notices = mock(SysNoticeMapper.class);
        SysUserNoticeMapper recipients = mock(SysUserNoticeMapper.class);
        SysUserNoticeSseService sse = mock(SysUserNoticeSseService.class);
        NoticeChannelDispatcher dispatcher = mock(NoticeChannelDispatcher.class);
        NoticeDeliveryLedgerService ledger = mock(NoticeDeliveryLedgerService.class);
        PublishedNoticeNotifier notifier = new PublishedNoticeNotifier(notices, recipients, sse, dispatcher, ledger);
        SysNotice notice = mock(SysNotice.class);
        SysUserNotice recipient = mock(SysUserNotice.class);
        NoticeDeliveryLedger row = new NoticeDeliveryLedger();
        row.setTenantId(42L);
        row.setState(NoticeDeliveryLedger.UNKNOWN);
        row.setAttemptCount(1);
        row.setTenantId(42L);
        row.setNoticeId(99L);
        row.setRecipientId(22L);
        when(notice.getStatus()).thenReturn("1");
        when(notice.getDeliveryChannel()).thenReturn(NoticeChannel.WEBHOOK.name());
        when(notice.getId()).thenReturn(99L);
        when(notice.getTitle()).thenReturn("title");
        when(notice.getContent()).thenReturn("body");
        when(notices.selectById(99L)).thenReturn(notice);
        when(recipients.selectList(any())).thenReturn(List.of(recipient));
        when(recipient.getId()).thenReturn(100L);
        when(recipient.getUserId()).thenReturn(22L);
        when(recipient.getNoticeId()).thenReturn(99L);
        when(recipient.getDeliveryAttempts()).thenReturn(1);
        when(recipients.claimDelivery(eq(100L), any(LocalDateTime.class), eq(1))).thenReturn(1);
        when(recipients.markDeliveryDelivered(100L, 2)).thenReturn(1);
        when(ledger.getByEventId("bixi-notice-v1-42-99-22")).thenReturn(row);
        when(ledger.getOrCreatePending(eq(42L), eq(99L), eq(NoticeChannel.WEBHOOK), eq(22L),
                eq("bixi-notice-v1-42-99-22"), any(), any())).thenReturn(row);
        when(ledger.claimAttempt("bixi-notice-v1-42-99-22", true)).thenReturn(true);
        when(dispatcher.dispatch(any(), eq(22L))).thenReturn(NoticeChannelResult.success());
        TenantContextHolder.set(42L);

        notifier.retryEvent("bixi-notice-v1-42-99-22");

        verify(ledger).claimAttempt("bixi-notice-v1-42-99-22", true);
        verify(dispatcher).dispatch(any(), eq(22L));
    }

    @Test
    void retryEventRejectsUnavailableNoticeBeforeClaimingOrSending() {
        SysNoticeMapper notices = mock(SysNoticeMapper.class);
        SysUserNoticeMapper recipients = mock(SysUserNoticeMapper.class);
        SysUserNoticeSseService sse = mock(SysUserNoticeSseService.class);
        NoticeChannelDispatcher dispatcher = mock(NoticeChannelDispatcher.class);
        NoticeDeliveryLedgerService ledger = mock(NoticeDeliveryLedgerService.class);
        PublishedNoticeNotifier notifier = new PublishedNoticeNotifier(notices, recipients, sse, dispatcher, ledger);
        SysNotice notice = mock(SysNotice.class);
        NoticeDeliveryLedger row = new NoticeDeliveryLedger();
        row.setTenantId(42L);
        row.setState(NoticeDeliveryLedger.UNKNOWN);
        row.setAttemptCount(1);
        row.setNoticeId(99L);
        row.setRecipientId(22L);
        when(notice.getStatus()).thenReturn("2");
        when(notices.selectById(99L)).thenReturn(notice);
        when(ledger.getByEventId("bixi-notice-v1-42-99-22")).thenReturn(row);
        TenantContextHolder.set(42L);

        assertThatThrownBy(() -> notifier.retryEvent("bixi-notice-v1-42-99-22", "retry withdrawn notice"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("notice is unavailable for retry");

        verify(ledger, never()).claimAttempt(any(), anyBoolean());
        verify(recipients, never()).claimDelivery(any(), any(), anyInt());
        verify(dispatcher, never()).dispatch(any(), any());
    }
}

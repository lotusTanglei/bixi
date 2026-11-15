package com.lotus.bixi.upms.service;

import com.lotus.bixi.upms.api.constant.NoticeChannel;
import com.lotus.bixi.upms.api.entity.NoticeDeliveryLedger;
import com.lotus.bixi.upms.api.entity.NoticeDeliveryLedgerTransition;
import com.lotus.bixi.upms.mapper.NoticeDeliveryLedgerMapper;
import com.lotus.bixi.upms.mapper.NoticeDeliveryLedgerTransitionMapper;
import com.lotus.bixi.upms.service.impl.NoticeDeliveryLedgerServiceImpl;
import com.lotus.bixi.common.security.service.BixiUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

class NoticeDeliveryLedgerTest {

    private NoticeDeliveryLedgerMapper mapper;
    private NoticeDeliveryLedgerTransitionMapper transitionMapper;
    private NoticeDeliveryLedgerServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(NoticeDeliveryLedgerMapper.class);
        transitionMapper = mock(NoticeDeliveryLedgerTransitionMapper.class);
        service = new NoticeDeliveryLedgerServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "transitionMapper", transitionMapper);
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createsOnlyDigestAndNeverStoresPayloadText() {
        when(mapper.selectByEventId("event-1")).thenReturn(null);
        when(mapper.insert(any(NoticeDeliveryLedger.class))).thenReturn(1);

        NoticeDeliveryLedger created = service.getOrCreatePending(7L, 9L, NoticeChannel.WEBHOOK, 11L,
                "event-1", "ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789",
                "0123456789abcdef");

        assertThat(created.getState()).isEqualTo(NoticeDeliveryLedger.PENDING);
        assertThat(created.getPayloadSha256()).isEqualTo(
                "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789");
        assertThat(created.getRemark()).isNull();
        ArgumentCaptor<NoticeDeliveryLedger> captured = ArgumentCaptor.forClass(NoticeDeliveryLedger.class);
        verify(mapper).insert(captured.capture());
        assertThat(captured.getValue().getPayloadSha256()).hasSize(64);
        assertThat(captured.getValue().getLastError()).isNull();
    }

    @Test
    void unknownRequiresExplicitManualRetryAndSentIsTerminal() {
        NoticeDeliveryLedger unknown = new NoticeDeliveryLedger();
        unknown.setState(NoticeDeliveryLedger.UNKNOWN);
        unknown.setAttemptCount(1);
        when(mapper.selectByEventId("event-2")).thenReturn(unknown);
        when(mapper.claimAttempt(eq("event-2"), eq(1), eq(NoticeDeliveryLedger.MAX_ATTEMPTS), any()))
                .thenReturn(1);

        assertThat(service.claimAttempt("event-2", false)).isFalse();
        assertThat(service.claimAttempt("event-2", true)).isTrue();

        NoticeDeliveryLedger sent = new NoticeDeliveryLedger();
        sent.setState(NoticeDeliveryLedger.SENT);
        when(mapper.selectByEventId("event-3")).thenReturn(sent);
        assertThat(service.claimAttempt("event-3", true)).isFalse();
        verify(mapper, never()).claimAttempt(eq("event-3"), any(Integer.class), any(Integer.class), any());
    }

    @Test
    void rejectsMalformedDigestBeforeWriting() {
        assertThatThrownBy(() -> service.getOrCreatePending(7L, 9L, NoticeChannel.EMAIL, 11L,
                "event-4", "not-a-digest", "hash"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("payloadSha256");
        verify(mapper, never()).insert((NoticeDeliveryLedger) any());
    }

    @Test
    void recordsImmutableTransitionWithSafeReasonAndActor() {
        NoticeDeliveryLedger row = new NoticeDeliveryLedger();
        row.setTenantId(7L);
        row.setEventId("event-audit");
        row.setState(NoticeDeliveryLedger.PENDING);
        row.setAttemptCount(1);
        when(mapper.selectByEventId("event-audit")).thenReturn(row);
        when(mapper.markOutcome(eq("event-audit"), eq(1), eq(NoticeDeliveryLedger.UNKNOWN),
                eq("HTTP_ERROR"), eq("RuntimeException"), eq("provider timeout"))).thenReturn(1);
        BixiUser actor = new BixiUser(42L, 1L, 7L, "operator", "N/A", null,
                true, true, true, true, List.of(new SimpleGrantedAuthority("sys_notice_send")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(actor, null, actor.getAuthorities()));

        assertThat(service.markUnknown("event-audit", 1, "HTTP_ERROR", "RuntimeException", "provider timeout"))
                .isTrue();

        ArgumentCaptor<NoticeDeliveryLedgerTransition> captured =
                ArgumentCaptor.forClass(NoticeDeliveryLedgerTransition.class);
        verify(transitionMapper).insert(captured.capture());
        NoticeDeliveryLedgerTransition transition = captured.getValue();
        assertThat(transition.getTenantId()).isEqualTo(7L);
        assertThat(transition.getEventId()).isEqualTo("event-audit");
        assertThat(transition.getFromState()).isEqualTo(NoticeDeliveryLedger.PENDING);
        assertThat(transition.getToState()).isEqualTo(NoticeDeliveryLedger.UNKNOWN);
        assertThat(transition.getAttemptCount()).isEqualTo(1);
        assertThat(transition.getActorId()).isEqualTo(42L);
        assertThat(transition.getReason()).isEqualTo("provider timeout");
        assertThat(transition.getReason()).doesNotContain("secret", "signature", "body");
    }
}

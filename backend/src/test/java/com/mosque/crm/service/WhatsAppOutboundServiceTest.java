package com.mosque.crm.service;

import java.time.LocalDateTime;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;

import com.mosque.crm.entity.WhatsAppOutboundMessage;
import com.mosque.crm.multitenancy.TenantContext;
import com.mosque.crm.repository.OrganizationRepository;
import com.mosque.crm.repository.PersonRepository;
import com.mosque.crm.repository.WhatsAppInboundRepository;
import com.mosque.crm.repository.WhatsAppOptOutRepository;
import com.mosque.crm.repository.WhatsAppOutboundRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WhatsAppOutboundServiceTest {

    @Mock private WhatsAppOutboundRepository outboundRepository;
    @Mock private WhatsAppOptOutRepository optOutRepository;
    @Mock private WhatsAppInboundRepository inboundRepository;
    @Mock private PersonRepository personRepository;
    @Mock private OrganizationRepository organizationRepository;
    @Mock private SpintaxResolver spintaxResolver;
    @Mock private WhatsAppRateLimiter rateLimiter;
    @Mock private WahaSettingsService wahaSettings;
    @Mock private WhatsAppChannelService channelService;
    @Mock private AuthorizationService authorizationService;
    @InjectMocks private WhatsAppOutboundService service;

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void retryFailedMessageGetsAFreshAttemptBudgetAndSkipsQuietHours() {
        WhatsAppOutboundMessage message = message(WhatsAppOutboundMessage.Status.FAILED);
        message.setAttemptCount(3);
        message.setIgnoreQuietHours(false);
        allowAccess(message);
        when(outboundRepository.save(any(WhatsAppOutboundMessage.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        LocalDateTime before = LocalDateTime.now();
        service.retry(42L);

        assertThat(message.getStatus()).isEqualTo(WhatsAppOutboundMessage.Status.QUEUED);
        assertThat(message.getAttemptCount()).isZero();
        assertThat(message.isIgnoreQuietHours()).isTrue();
        assertThat(message.getNextAttemptAt()).isAfterOrEqualTo(before);
        assertThat(message.getLastError()).isNull();
        verify(outboundRepository).save(message);
    }

    @Test
    void retryQueuedMessageMovesItForwardWithoutResettingAttempts() {
        WhatsAppOutboundMessage message = message(WhatsAppOutboundMessage.Status.QUEUED);
        message.setAttemptCount(1);
        message.setNextAttemptAt(LocalDateTime.now().plusHours(3));
        allowAccess(message);
        when(outboundRepository.save(any(WhatsAppOutboundMessage.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        LocalDateTime before = LocalDateTime.now();
        service.retry(42L);

        assertThat(message.getStatus()).isEqualTo(WhatsAppOutboundMessage.Status.QUEUED);
        assertThat(message.getAttemptCount()).isEqualTo(1);
        assertThat(message.isIgnoreQuietHours()).isTrue();
        assertThat(message.getNextAttemptAt()).isAfterOrEqualTo(before);
    }

    @Test
    void retryRejectsMessagesThatWereAlreadySent() {
        WhatsAppOutboundMessage message = message(WhatsAppOutboundMessage.Status.SENT);
        allowAccess(message);

        assertThatThrownBy(() -> service.retry(42L))
                .isInstanceOf(IllegalStateException.class);
        verify(outboundRepository, never()).save(message);
    }

    @Test
    void retryRequiresManagePermission() {
        when(authorizationService.hasPermission("whatsapp.manage")).thenReturn(false);

        assertThatThrownBy(() -> service.retry(42L))
                .isInstanceOf(AccessDeniedException.class);
        verify(outboundRepository, never()).findVisibleForUpdate(42L, null);
    }

    @Test
    void deletingQueuedMessageCancelsAndRemovesItsContents() {
        WhatsAppOutboundMessage message = message(WhatsAppOutboundMessage.Status.QUEUED);
        allowAccess(message);

        service.deleteMessage(42L);

        assertThat(message.getStatus()).isEqualTo(WhatsAppOutboundMessage.Status.CANCELLED);
        assertThat(message.getDeletedAt()).isNotNull();
        assertThat(message.getRecipientPhone()).isEmpty();
        assertThat(message.getRecipientName()).isNull();
        assertThat(message.getRenderedBody()).isEmpty();
        assertThat(message.getLastError()).isNull();
        assertThat(message.getWaMessageId()).isNull();
        verify(outboundRepository).save(message);
    }

    @Test
    void deletingSentMessagePreservesSentStatusAndTimeForRateLimits() {
        WhatsAppOutboundMessage message = message(WhatsAppOutboundMessage.Status.SENT);
        LocalDateTime sentAt = LocalDateTime.of(2026, 1, 5, 12, 0);
        message.setSentAt(sentAt);
        allowAccess(message);

        service.deleteMessage(42L);

        assertThat(message.getStatus()).isEqualTo(WhatsAppOutboundMessage.Status.SENT);
        assertThat(message.getSentAt()).isEqualTo(sentAt);
        assertThat(message.getDeletedAt()).isNotNull();
        assertThat(message.getRecipientPhone()).isEmpty();
        assertThat(message.getRenderedBody()).isEmpty();
        verify(outboundRepository).save(message);
    }

    @Test
    void cannotDeleteMessageClaimedByDispatcher() {
        WhatsAppOutboundMessage message = message(WhatsAppOutboundMessage.Status.SENDING);
        allowAccess(message);

        assertThatThrownBy(() -> service.deleteMessage(42L))
                .isInstanceOf(IllegalStateException.class);
        assertThat(message.getDeletedAt()).isNull();
        assertThat(message.getRenderedBody()).isEqualTo("Hello");
        verify(outboundRepository, never()).save(message);
    }

    @Test
    void deleteUsesActiveOrganizationForLockedLookup() {
        TenantContext.setCurrentOrganizationId(7L);
        when(authorizationService.hasPermission("whatsapp.manage")).thenReturn(true);
        when(outboundRepository.findVisibleForUpdate(42L, 7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.deleteMessage(42L))
                .isInstanceOf(IllegalArgumentException.class);
        verify(outboundRepository).findVisibleForUpdate(42L, 7L);
    }

    @Test
    void deleteRequiresManagePermission() {
        when(authorizationService.hasPermission("whatsapp.manage")).thenReturn(false);

        assertThatThrownBy(() -> service.deleteMessage(42L))
                .isInstanceOf(AccessDeniedException.class);
        verify(outboundRepository, never()).findVisibleForUpdate(42L, null);
    }

    @Test
    void deleteRejectsMessageOutsideUsersOrganizationEvenWithoutTenantContext() {
        WhatsAppOutboundMessage message = message(WhatsAppOutboundMessage.Status.QUEUED);
        when(authorizationService.hasPermission("whatsapp.manage")).thenReturn(true);
        when(outboundRepository.findVisibleForUpdate(42L, null)).thenReturn(Optional.of(message));
        when(authorizationService.hasPermissionForOrganization("whatsapp.manage", 7L)).thenReturn(false);

        assertThatThrownBy(() -> service.deleteMessage(42L))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(message.getDeletedAt()).isNull();
        verify(outboundRepository, never()).save(message);
    }

    @Test
    void cancellingAlsoUsesLockedLookupAndCannotChangeSendingMessage() {
        WhatsAppOutboundMessage message = message(WhatsAppOutboundMessage.Status.SENDING);
        allowAccess(message);

        assertThatThrownBy(() -> service.cancel(42L))
                .isInstanceOf(IllegalStateException.class);
        verify(outboundRepository).findVisibleForUpdate(42L, 7L);
        verify(outboundRepository, never()).save(message);
    }

    @Test
    void allQueueFiltersUseVisibleMessageQueries() {
        PageRequest page = PageRequest.of(0, 20);
        when(outboundRepository.findByDeletedAtIsNullOrderByCreatedAtDesc(page)).thenReturn(Page.empty());
        when(outboundRepository.findByStatusAndDeletedAtIsNullOrderByCreatedAtDesc("SENT", page))
                .thenReturn(Page.empty());
        when(outboundRepository.findByCampaignIdAndDeletedAtIsNullOrderByCreatedAtAsc("campaign", page))
                .thenReturn(Page.empty());

        service.list(null, null, page);
        service.list("sent", null, page);
        service.list(null, "campaign", page);

        verify(outboundRepository).findByDeletedAtIsNullOrderByCreatedAtDesc(page);
        verify(outboundRepository).findByStatusAndDeletedAtIsNullOrderByCreatedAtDesc("SENT", page);
        verify(outboundRepository).findByCampaignIdAndDeletedAtIsNullOrderByCreatedAtAsc("campaign", page);
    }

    @Test
    void receiptIsStoredOnTheMatchingOutboxRow() {
        WhatsAppOutboundMessage message = message(WhatsAppOutboundMessage.Status.SENT);
        when(outboundRepository.findFirstByWaMessageIdAndChannelIdAndDeletedAtIsNullOrderByIdDesc("message-id", 7L))
                .thenReturn(Optional.of(message));

        assertThat(service.recordAck(7L, "message-id", "+5971234567", 3, "READ")).isTrue();

        assertThat(message.getAck()).isEqualTo(3);
        assertThat(message.getAckName()).isEqualTo("READ");
        assertThat(message.getAckedAt()).isNotNull();
        verify(outboundRepository).save(message);
    }

    @Test
    void olderReceiptNeverDowngradesAReadReceipt() {
        WhatsAppOutboundMessage message = message(WhatsAppOutboundMessage.Status.SENT);
        message.setAck(WhatsAppOutboundMessage.Ack.READ);
        when(outboundRepository.findFirstByWaMessageIdAndChannelIdAndDeletedAtIsNullOrderByIdDesc("message-id", 7L))
                .thenReturn(Optional.of(message));

        assertThat(service.recordAck(7L, "message-id", "+5971234567",
                WhatsAppOutboundMessage.Ack.DEVICE, "DEVICE")).isTrue();

        assertThat(message.getAck()).isEqualTo(WhatsAppOutboundMessage.Ack.READ);
        assertThat(message.getAckName()).isNull();
        verify(outboundRepository, never()).save(message);
    }

    @Test
    void unknownMessageIdFallsBackToTheLatestSendForThatContact() {
        WhatsAppOutboundMessage message = message(WhatsAppOutboundMessage.Status.SENT);
        when(outboundRepository.findFirstByChannelIdAndRecipientPhoneAndStatusAndDeletedAtIsNullOrderByIdDesc(
                7L, "+5971234567", WhatsAppOutboundMessage.Status.SENT)).thenReturn(Optional.of(message));

        assertThat(service.recordAck(7L, null, "+5971234567", 1, null)).isTrue();

        assertThat(message.getAck()).isEqualTo(WhatsAppOutboundMessage.Ack.SERVER);
        assertThat(message.getAckName()).isEqualTo("SERVER");
    }

    @Test
    void statsExposesTheConfiguredDefaultCountryCode() {
        com.mosque.crm.config.WahaProperties settings = new com.mosque.crm.config.WahaProperties();
        settings.setDefaultCountryCode("597");
        when(wahaSettings.effective()).thenReturn(settings);
        when(channelService.list()).thenReturn(java.util.List.of());
        when(inboundRepository.findAllByOrderByReceivedAtDesc(org.mockito.ArgumentMatchers.any(PageRequest.class)))
                .thenReturn(java.util.List.of());

        assertThat(service.stats().getDefaultCountryCode()).isEqualTo("597");
    }

    @Test
    void startSendingNowRePacesEveryQueuedMessageAndOverridesQuietHours() {
        com.mosque.crm.config.WahaProperties settings = new com.mosque.crm.config.WahaProperties();
        settings.setColdDelayMinSeconds(15);
        settings.setColdDelayMaxSeconds(15);
        when(wahaSettings.effective()).thenReturn(settings);
        when(authorizationService.hasPermission("whatsapp.manage")).thenReturn(true);

        WhatsAppOutboundMessage first = message(WhatsAppOutboundMessage.Status.QUEUED);
        first.setChannelId(1L);
        first.setNextAttemptAt(LocalDateTime.now().plusDays(1));
        WhatsAppOutboundMessage second = message(WhatsAppOutboundMessage.Status.QUEUED);
        second.setId(43L);
        second.setChannelId(1L);
        second.setNextAttemptAt(LocalDateTime.now().plusDays(1).plusMinutes(1));
        when(outboundRepository.findQueuedForUpdate()).thenReturn(java.util.List.of(first, second));
        when(inboundRepository.existsByChannelIdAndFromPhoneAndReceivedAtAfter(
                org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any())).thenReturn(false);

        LocalDateTime before = LocalDateTime.now();
        int released = service.startSendingNow();

        assertThat(released).isEqualTo(2);
        assertThat(first.isIgnoreQuietHours()).isTrue();
        assertThat(second.isIgnoreQuietHours()).isTrue();
        assertThat(first.getNextAttemptAt()).isAfterOrEqualTo(before.plusSeconds(15));
        assertThat(second.getNextAttemptAt()).isAfter(first.getNextAttemptAt());
        verify(outboundRepository).save(first);
        verify(outboundRepository).save(second);
    }

    @Test
    void claimNextHoldsAnOverdueMessageUntilThePreviousSendIsOldEnough() {
        com.mosque.crm.config.WahaProperties settings = new com.mosque.crm.config.WahaProperties();
        settings.setColdDelayMinSeconds(180);
        settings.setColdDelayMaxSeconds(360);
        when(wahaSettings.effective()).thenReturn(settings);

        WhatsAppOutboundMessage overdue = message(WhatsAppOutboundMessage.Status.QUEUED);
        overdue.setChannelId(1L);
        overdue.setNextAttemptAt(LocalDateTime.now().minusHours(2));
        when(outboundRepository.findDueForUpdate(any(), any())).thenReturn(java.util.List.of(overdue));
        when(outboundRepository.findLastSentAt()).thenReturn(Optional.of(LocalDateTime.now().minusSeconds(30)));
        when(inboundRepository.existsByChannelIdAndFromPhoneAndReceivedAtAfter(
                org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any())).thenReturn(false);

        assertThat(service.claimNext()).isEmpty();
        assertThat(overdue.getStatus()).isEqualTo(WhatsAppOutboundMessage.Status.QUEUED);
        verify(outboundRepository, never()).save(overdue);
    }

    @Test
    void claimNextSendsAgainOnceThePreviousSendIsOldEnough() {
        com.mosque.crm.config.WahaProperties settings = new com.mosque.crm.config.WahaProperties();
        settings.setColdDelayMinSeconds(180);
        settings.setColdDelayMaxSeconds(360);
        when(wahaSettings.effective()).thenReturn(settings);

        WhatsAppOutboundMessage overdue = message(WhatsAppOutboundMessage.Status.QUEUED);
        overdue.setChannelId(1L);
        overdue.setNextAttemptAt(LocalDateTime.now().minusHours(2));
        when(outboundRepository.findDueForUpdate(any(), any())).thenReturn(java.util.List.of(overdue));
        when(outboundRepository.findLastSentAt()).thenReturn(Optional.of(LocalDateTime.now().minusSeconds(200)));
        when(inboundRepository.existsByChannelIdAndFromPhoneAndReceivedAtAfter(
                org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any())).thenReturn(false);

        assertThat(service.claimNext()).contains(overdue);
        assertThat(overdue.getStatus()).isEqualTo(WhatsAppOutboundMessage.Status.SENDING);
    }

    @Test
    void aSendRePacesEveryOverdueMessageBehindIt() {
        com.mosque.crm.config.WahaProperties settings = new com.mosque.crm.config.WahaProperties();
        settings.setColdDelayMinSeconds(180);
        settings.setColdDelayMaxSeconds(180);
        settings.setConversationDelayMinSeconds(45);
        settings.setConversationDelayMaxSeconds(90);
        when(wahaSettings.effective()).thenReturn(settings);

        WhatsAppOutboundMessage first = message(WhatsAppOutboundMessage.Status.QUEUED);
        first.setChannelId(1L);
        first.setNextAttemptAt(LocalDateTime.now().minusHours(2));
        WhatsAppOutboundMessage second = message(WhatsAppOutboundMessage.Status.QUEUED);
        second.setId(43L);
        second.setChannelId(1L);
        second.setNextAttemptAt(LocalDateTime.now().minusHours(1));
        WhatsAppOutboundMessage third = message(WhatsAppOutboundMessage.Status.QUEUED);
        third.setId(44L);
        third.setChannelId(1L);
        third.setNextAttemptAt(LocalDateTime.now().minusMinutes(30));
        when(outboundRepository.findNextQueued(any())).thenReturn(java.util.List.of(first, second, third));
        when(outboundRepository.save(any(WhatsAppOutboundMessage.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(inboundRepository.existsByChannelIdAndFromPhoneAndReceivedAtAfter(
                org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any())).thenReturn(false);

        LocalDateTime sentAt = LocalDateTime.now();
        int changed = service.resequenceQueueAfterSend(sentAt);

        assertThat(changed).isEqualTo(3);
        assertThat(first.getNextAttemptAt()).isAfterOrEqualTo(sentAt.plusSeconds(180));
        assertThat(second.getNextAttemptAt()).isAfterOrEqualTo(first.getNextAttemptAt().plusSeconds(180));
        assertThat(third.getNextAttemptAt()).isAfterOrEqualTo(second.getNextAttemptAt().plusSeconds(180));
    }

    @Test
    void anOverdueBacklogNeverReleasesTwoMessagesWithinTheConfiguredDelay() {
        com.mosque.crm.config.WahaProperties settings = new com.mosque.crm.config.WahaProperties();
        settings.setColdDelayMinSeconds(180);
        settings.setColdDelayMaxSeconds(180);
        settings.setConversationDelayMinSeconds(45);
        settings.setConversationDelayMaxSeconds(90);
        when(wahaSettings.effective()).thenReturn(settings);

        WhatsAppOutboundMessage first = message(WhatsAppOutboundMessage.Status.QUEUED);
        first.setChannelId(1L);
        first.setNextAttemptAt(LocalDateTime.now().minusHours(3));
        WhatsAppOutboundMessage second = message(WhatsAppOutboundMessage.Status.QUEUED);
        second.setId(43L);
        second.setChannelId(1L);
        second.setNextAttemptAt(LocalDateTime.now().minusHours(2));
        WhatsAppOutboundMessage third = message(WhatsAppOutboundMessage.Status.QUEUED);
        third.setId(44L);
        third.setChannelId(1L);
        third.setNextAttemptAt(LocalDateTime.now().minusHours(1));
        java.util.List<WhatsAppOutboundMessage> queue = java.util.List.of(first, second, third);

        java.util.concurrent.atomic.AtomicReference<Optional<LocalDateTime>> lastSent =
                new java.util.concurrent.atomic.AtomicReference<>(Optional.of(LocalDateTime.now().minusHours(10)));
        when(outboundRepository.findDueForUpdate(any(), any())).thenAnswer(invocation -> {
            LocalDateTime now = invocation.getArgument(0);
            return queue.stream()
                    .filter(m -> WhatsAppOutboundMessage.Status.QUEUED.equals(m.getStatus()))
                    .filter(m -> !m.getNextAttemptAt().isAfter(now))
                    .limit(1)
                    .collect(java.util.stream.Collectors.toList());
        });
        when(outboundRepository.findNextQueued(any())).thenAnswer(invocation -> queue.stream()
                .filter(m -> WhatsAppOutboundMessage.Status.QUEUED.equals(m.getStatus()))
                .collect(java.util.stream.Collectors.toList()));
        when(outboundRepository.findLastSentAt()).thenAnswer(invocation -> lastSent.get());
        when(outboundRepository.save(any(WhatsAppOutboundMessage.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(inboundRepository.existsByChannelIdAndFromPhoneAndReceivedAtAfter(
                org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any())).thenReturn(false);

        assertThat(service.claimNext()).contains(first);

        // The dispatcher sends the claimed row and records when it left
        first.setStatus(WhatsAppOutboundMessage.Status.SENT);
        lastSent.set(Optional.of(LocalDateTime.now()));
        service.resequenceQueueAfterSend(LocalDateTime.now());

        assertThat(service.claimNext()).isEmpty();
        assertThat(second.getStatus()).isEqualTo(WhatsAppOutboundMessage.Status.QUEUED);
        assertThat(third.getStatus()).isEqualTo(WhatsAppOutboundMessage.Status.QUEUED);
    }

    @Test
    void startSendingNowRequiresManagePermission() {
        when(authorizationService.hasPermission("whatsapp.manage")).thenReturn(false);

        assertThatThrownBy(() -> service.startSendingNow())
                .isInstanceOf(AccessDeniedException.class);
        verify(outboundRepository, never()).findQueuedForUpdate();
    }

    @Test
    void aMessageLeftInSendingByADeadWorkerIsRecoveredAsFailedNotResent() {
        WhatsAppOutboundMessage stuck = message(WhatsAppOutboundMessage.Status.SENDING);
        stuck.setId(189L);
        stuck.setWaMessageId(null);
        when(outboundRepository.findStaleSendingForUpdate(any(LocalDateTime.class), any(PageRequest.class)))
                .thenReturn(java.util.List.of(stuck));
        when(outboundRepository.save(any(WhatsAppOutboundMessage.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        int recovered = service.reapStaleSending(10);

        assertThat(recovered).isEqualTo(1);
        assertThat(stuck.getStatus()).isEqualTo(WhatsAppOutboundMessage.Status.FAILED);
        assertThat(stuck.getLastError()).contains("Interrupted while sending");
        verify(outboundRepository).save(stuck);
    }

    @Test
    void staleSendingSweepOnlyLooksAtRowsOlderThanTheThreshold() {
        when(outboundRepository.findStaleSendingForUpdate(any(LocalDateTime.class), any(PageRequest.class)))
                .thenReturn(java.util.List.of());

        LocalDateTime before = LocalDateTime.now();
        assertThat(service.reapStaleSending(10)).isZero();

        org.mockito.ArgumentCaptor<LocalDateTime> cutoff =
                org.mockito.ArgumentCaptor.forClass(LocalDateTime.class);
        verify(outboundRepository).findStaleSendingForUpdate(cutoff.capture(), any(PageRequest.class));
        assertThat(cutoff.getValue()).isBeforeOrEqualTo(before.minusMinutes(10));
    }

    private WhatsAppOutboundMessage message(String status) {
        WhatsAppOutboundMessage message = new WhatsAppOutboundMessage();
        message.setId(42L);
        message.setOrganizationId(7L);
        message.setStatus(status);
        message.setRecipientPhone("+5971234567");
        message.setRecipientName("Recipient");
        message.setRenderedBody("Hello");
        message.setLastError("Error");
        message.setWaMessageId("message-id");
        return message;
    }

    private void allowAccess(WhatsAppOutboundMessage message) {
        TenantContext.setCurrentOrganizationId(7L);
        when(authorizationService.hasPermission("whatsapp.manage")).thenReturn(true);
        when(outboundRepository.findVisibleForUpdate(42L, 7L)).thenReturn(Optional.of(message));
        when(authorizationService.hasPermissionForOrganization("whatsapp.manage", 7L)).thenReturn(true);
    }
}

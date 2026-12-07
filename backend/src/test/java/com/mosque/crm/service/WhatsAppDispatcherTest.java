package com.mosque.crm.service;

import java.time.LocalDateTime;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.mosque.crm.config.WahaProperties;
import com.mosque.crm.entity.WhatsAppChannel;
import com.mosque.crm.entity.WhatsAppOutboundMessage;
import com.mosque.crm.repository.WhatsAppOptOutRepository;
import com.mosque.crm.waha.WahaClient;
import com.mosque.crm.waha.WahaException;
import com.mosque.crm.waha.WahaSessionStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WhatsAppDispatcherTest {

    @Mock private WhatsAppOutboundService outboundService;
    @Mock private WhatsAppRateLimiter rateLimiter;
    @Mock private WhatsAppOptOutRepository optOutRepository;
    @Mock private WhatsAppChannelService channelService;
    @Mock private WahaClient wahaClient;
    @Mock private WahaSettingsService wahaSettings;
    @Mock private ActivationLinkService activationLinkService;
    @InjectMocks private WhatsAppDispatcher dispatcher;

    @Test
    void everyTickRecoversRowsLeftInSendingByADeadWorkerEvenWithoutWaha() {
        when(wahaClient.isConfigured()).thenReturn(false);
        when(wahaSettings.effective()).thenReturn(new WahaProperties());
        when(outboundService.reapStaleSending(10)).thenReturn(1);

        dispatcher.tick();

        verify(outboundService).reapStaleSending(10);
        verify(outboundService, never()).claimNext();
    }

    @Test
    void quietHoursStillSendMessagesReleasedWithStartSendingNow() {
        LocalDateTime retryAt = LocalDateTime.now().plusHours(9);
        when(wahaClient.isConfigured()).thenReturn(true);
        when(rateLimiter.check(any())).thenReturn(
                WhatsAppRateLimiter.Decision.blocked(retryAt, WhatsAppRateLimiter.REASON_QUIET_HOURS));
        when(rateLimiter.checkCaps(any())).thenReturn(WhatsAppRateLimiter.Decision.allow());
        when(outboundService.claimNextIgnoringQuietHours()).thenReturn(Optional.empty());

        dispatcher.tick();

        verify(outboundService).claimNextIgnoringQuietHours();
        verify(outboundService, never()).claimNext();
        verify(outboundService, never()).deferDue(any());
    }

    @Test
    void quietHoursDeferEverythingWhenTheCapsBlockSending() {
        LocalDateTime retryAt = LocalDateTime.now().plusMinutes(15);
        when(wahaClient.isConfigured()).thenReturn(true);
        when(rateLimiter.check(any())).thenReturn(
                WhatsAppRateLimiter.Decision.blocked(retryAt, WhatsAppRateLimiter.REASON_QUIET_HOURS));
        when(rateLimiter.checkCaps(any())).thenReturn(
                WhatsAppRateLimiter.Decision.blocked(retryAt, WhatsAppRateLimiter.REASON_HOURLY_CAP));
        when(outboundService.deferDue(retryAt)).thenReturn(3);

        dispatcher.tick();

        verify(outboundService).deferDue(retryAt);
        verify(outboundService, never()).claimNextIgnoringQuietHours();
        verify(outboundService, never()).claimNext();
    }

    @Test
    void aSuccessfulSendRePacesTheWholeQueueNotEmptyJustTheNextRow() {
        WhatsAppOutboundMessage message = new WhatsAppOutboundMessage();
        message.setId(42L);
        message.setChannelId(1L);
        message.setWahaSession("members");
        message.setRecipientPhone("+5971234567");
        message.setRenderedBody("Hello");

        WhatsAppChannel channel = new WhatsAppChannel();
        channel.setId(1L);
        channel.setLabel("Members");
        channel.setWahaSession("members");
        channel.setEnabled(true);

        WahaProperties settings = new WahaProperties();
        settings.setTypingMinSeconds(0);
        settings.setTypingMaxSeconds(0);

        when(wahaClient.isConfigured()).thenReturn(true);
        when(rateLimiter.check(any())).thenReturn(WhatsAppRateLimiter.Decision.allow());
        when(outboundService.claimNext()).thenReturn(Optional.of(message));
        when(channelService.findById(1L)).thenReturn(Optional.of(channel));
        when(wahaClient.status("members")).thenReturn(WahaSessionStatus.WORKING);
        when(optOutRepository.existsByChannelIdAndPhoneE164(1L, "+5971234567")).thenReturn(false);
        when(optOutRepository.existsByPhoneE164AndChannelIdIsNull("+5971234567")).thenReturn(false);
        when(wahaSettings.effective()).thenReturn(settings);
        when(wahaClient.sendText(eq("members"), anyString(), eq("Hello"))).thenReturn("wa-message-id");

        dispatcher.tick();

        verify(outboundService).markSent(eq(42L), eq("wa-message-id"));
        verify(outboundService).resequenceQueueAfterSend(any(LocalDateTime.class));
    }

    @Test
    void aSocketDropHoldsTheMessageWithoutUsingADeliveryAttempt() {
        WhatsAppOutboundMessage message = new WhatsAppOutboundMessage();
        message.setId(42L);
        message.setChannelId(1L);
        message.setWahaSession("members");
        message.setRecipientPhone("+5971234567");
        message.setRenderedBody("Hello");

        WhatsAppChannel channel = new WhatsAppChannel();
        channel.setId(1L);
        channel.setLabel("Members");
        channel.setWahaSession("members");
        channel.setEnabled(true);

        WahaProperties settings = new WahaProperties();
        settings.setTypingMinSeconds(0);
        settings.setTypingMaxSeconds(0);
        settings.setOfflineRetryMinutes(5);

        when(wahaClient.isConfigured()).thenReturn(true);
        when(rateLimiter.check(any())).thenReturn(WhatsAppRateLimiter.Decision.allow());
        when(outboundService.claimNext()).thenReturn(Optional.of(message));
        when(channelService.findById(1L)).thenReturn(Optional.of(channel));
        when(wahaClient.status("members")).thenReturn(WahaSessionStatus.WORKING);
        when(optOutRepository.existsByChannelIdAndPhoneE164(1L, "+5971234567")).thenReturn(false);
        when(optOutRepository.existsByPhoneE164AndChannelIdIsNull("+5971234567")).thenReturn(false);
        when(wahaSettings.effective()).thenReturn(settings);
        when(wahaClient.sendText(eq("members"), anyString(), eq("Hello")))
                .thenThrow(new WahaException(
                        "WAHA sendText failed with HTTP 500: {\"message\":\"Connection Closed\"}",
                        true, true, null));

        dispatcher.tick();

        verify(outboundService).release(eq(42L), any(LocalDateTime.class),
                anyString());
        verify(outboundService, never()).markAttemptFailed(anyLong(), anyString(), anyBoolean());
    }

    @Test
    void aRestrictedNumberHoldsItsWholeQueueInsteadOfFailingTheMessages() {
        WhatsAppOutboundMessage message = new WhatsAppOutboundMessage();
        message.setId(42L);
        message.setChannelId(1L);
        message.setWahaSession("members");
        message.setRecipientPhone("+5971234567");
        message.setRenderedBody("Hello");

        WhatsAppChannel channel = new WhatsAppChannel();
        channel.setId(1L);
        channel.setLabel("Members");
        channel.setWahaSession("members");
        channel.setEnabled(true);

        WahaProperties settings = new WahaProperties();
        settings.setTypingMinSeconds(0);
        settings.setTypingMaxSeconds(0);
        settings.setRestrictedHoldMinutes(120);

        when(wahaClient.isConfigured()).thenReturn(true);
        when(rateLimiter.check(any())).thenReturn(WhatsAppRateLimiter.Decision.allow());
        when(outboundService.claimNext()).thenReturn(Optional.of(message));
        when(channelService.findById(1L)).thenReturn(Optional.of(channel));
        when(wahaClient.status("members")).thenReturn(WahaSessionStatus.WORKING);
        when(optOutRepository.existsByChannelIdAndPhoneE164(1L, "+5971234567")).thenReturn(false);
        when(optOutRepository.existsByPhoneE164AndChannelIdIsNull("+5971234567")).thenReturn(false);
        when(wahaSettings.effective()).thenReturn(settings);
        when(wahaClient.sendText(eq("members"), anyString(), eq("Hello")))
                .thenThrow(new WahaException(
                        "WAHA sendText failed with HTTP 500: {\"message\":\"Your account is restricted right now\"}",
                        true, false, true, null));

        dispatcher.tick();

        verify(outboundService).holdChannel(eq(1L), any(LocalDateTime.class), anyString());
        verify(wahaSettings).armWarmupReset(any(LocalDateTime.class));
        verify(outboundService, never()).markAttemptFailed(anyLong(), anyString(), anyBoolean());
    }

    @Test
    void anExpiredActivationLinkIsRefreshedBeforeTheMessageLeaves() {
        String oldUrl = "https://auth.example.test/reset-password?token=old-token";
        String newUrl = "https://auth.example.test/reset-password?token=new-token";
        WhatsAppOutboundMessage message = new WhatsAppOutboundMessage();
        message.setId(42L);
        message.setChannelId(1L);
        message.setWahaSession("members");
        message.setRecipientPhone("+5971234567");
        message.setRenderedBody("Set your password: " + oldUrl);
        message.setActivationUrl(oldUrl);
        message.setAccountUsername("member");

        WhatsAppChannel channel = new WhatsAppChannel();
        channel.setId(1L);
        channel.setLabel("Members");
        channel.setWahaSession("members");
        channel.setEnabled(true);

        WahaProperties settings = new WahaProperties();
        settings.setTypingMinSeconds(0);
        settings.setTypingMaxSeconds(0);

        when(wahaClient.isConfigured()).thenReturn(true);
        when(rateLimiter.check(any())).thenReturn(WhatsAppRateLimiter.Decision.allow());
        when(outboundService.claimNext()).thenReturn(Optional.of(message));
        when(channelService.findById(1L)).thenReturn(Optional.of(channel));
        when(wahaClient.status("members")).thenReturn(WahaSessionStatus.WORKING);
        when(optOutRepository.existsByChannelIdAndPhoneE164(1L, "+5971234567")).thenReturn(false);
        when(optOutRepository.existsByPhoneE164AndChannelIdIsNull("+5971234567")).thenReturn(false);
        when(wahaSettings.effective()).thenReturn(settings);
        when(activationLinkService.refresh(oldUrl, "member"))
                .thenReturn(new ActivationLinkService.RefreshResult(
                        ActivationLinkService.Outcome.REFRESHED, newUrl));
        when(wahaClient.sendText(eq("members"), anyString(), contains("new-token")))
                .thenReturn("wa-message-id");

        dispatcher.tick();

        assertThat(message.getActivationUrl()).isEqualTo(newUrl);
        assertThat(message.getRenderedBody()).contains(newUrl).doesNotContain("old-token");
        verify(outboundService).saveMessage(message);
        verify(outboundService).markSent(eq(42L), eq("wa-message-id"));
    }

    @Test
    void anActivationMessageWhoseAccountIsGoneIsSkippedInsteadOfSendingADeadLink() {
        String oldUrl = "https://auth.example.test/reset-password?token=old-token";
        WhatsAppOutboundMessage message = new WhatsAppOutboundMessage();
        message.setId(42L);
        message.setChannelId(1L);
        message.setWahaSession("members");
        message.setRecipientPhone("+5971234567");
        message.setRenderedBody("Set your password: " + oldUrl);
        message.setActivationUrl(oldUrl);
        message.setAccountUsername("deleted-member");

        WhatsAppChannel channel = new WhatsAppChannel();
        channel.setId(1L);
        channel.setLabel("Members");
        channel.setWahaSession("members");
        channel.setEnabled(true);

        when(wahaClient.isConfigured()).thenReturn(true);
        when(rateLimiter.check(any())).thenReturn(WhatsAppRateLimiter.Decision.allow());
        when(outboundService.claimNext()).thenReturn(Optional.of(message));
        when(channelService.findById(1L)).thenReturn(Optional.of(channel));
        when(wahaClient.status("members")).thenReturn(WahaSessionStatus.WORKING);
        when(optOutRepository.existsByChannelIdAndPhoneE164(1L, "+5971234567")).thenReturn(false);
        when(optOutRepository.existsByPhoneE164AndChannelIdIsNull("+5971234567")).thenReturn(false);
        when(activationLinkService.refresh(oldUrl, "deleted-member"))
                .thenReturn(new ActivationLinkService.RefreshResult(
                        ActivationLinkService.Outcome.USER_UNKNOWN, oldUrl));

        dispatcher.tick();

        verify(outboundService).markSkipped(eq(42L), anyString());
        verify(wahaClient, never()).sendText(anyString(), anyString(), anyString());
        verify(outboundService, never()).markSent(anyLong(), anyString());
    }
}

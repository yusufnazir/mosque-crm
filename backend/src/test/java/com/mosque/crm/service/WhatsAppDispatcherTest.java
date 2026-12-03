package com.mosque.crm.service;

import java.time.LocalDateTime;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.mosque.crm.repository.WhatsAppOptOutRepository;
import com.mosque.crm.waha.WahaClient;

import static org.mockito.ArgumentMatchers.any;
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
    @InjectMocks private WhatsAppDispatcher dispatcher;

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
}

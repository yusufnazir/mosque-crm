package com.mosque.crm.service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.mosque.crm.config.WahaProperties;
import com.mosque.crm.entity.WhatsAppOutboundMessage;
import com.mosque.crm.repository.WhatsAppOutboundRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WhatsAppRateLimiterTest {

    @Mock private WhatsAppOutboundRepository outboundRepository;
    @Mock private WahaSettingsService wahaSettings;
    @InjectMocks private WhatsAppRateLimiter rateLimiter;

    private static final LocalDateTime NIGHT = LocalDateTime.of(2026, 1, 5, 23, 0);

    @Test
    void quietHoursBlockSendingWhenEnabled() {
        when(wahaSettings.effective()).thenReturn(settings(true));

        assertThat(rateLimiter.isQuietHours(NIGHT)).isTrue();
        WhatsAppRateLimiter.Decision decision = rateLimiter.check(NIGHT);
        assertThat(decision.allowed()).isFalse();
        assertThat(decision.reason()).isEqualTo(WhatsAppRateLimiter.REASON_QUIET_HOURS);
    }

    @Test
    void disablingQuietHoursAllowsRoundTheClockSending() {
        when(wahaSettings.effective()).thenReturn(settings(false));

        assertThat(rateLimiter.isQuietHours(NIGHT)).isFalse();
        assertThat(rateLimiter.check(NIGHT).allowed()).isTrue();
    }

    @Test
    void capsStillApplyWhenQuietHoursAreSkipped() {
        when(wahaSettings.effective()).thenReturn(settings(true));
        when(outboundRepository.countByStatusAndSentAtAfter(eq(WhatsAppOutboundMessage.Status.SENT), any()))
                .thenReturn(20L);

        WhatsAppRateLimiter.Decision decision = rateLimiter.checkCaps(NIGHT);

        assertThat(decision.allowed()).isFalse();
        assertThat(decision.reason()).isEqualTo(WhatsAppRateLimiter.REASON_HOURLY_CAP);
    }

    @Test
    void aRestartArmedAfterARestrictionPutsTheNumberBackOnDayOne() {
        WahaProperties settings = rampSettings();
        settings.setWarmupResetAt("2026-01-05T10:00");
        when(wahaSettings.effective()).thenReturn(settings);
        when(outboundRepository.findFirstSentAt())
                .thenReturn(Optional.of(LocalDateTime.of(2025, 6, 1, 10, 0)));

        assertThat(rateLimiter.effectiveDailyCap(LocalDateTime.of(2026, 1, 5, 12, 0))).isEqualTo(10);
        assertThat(rateLimiter.effectiveDailyCap(LocalDateTime.of(2026, 1, 7, 12, 0))).isEqualTo(50);
        assertThat(rateLimiter.effectiveDailyCap(LocalDateTime.of(2026, 1, 10, 12, 0))).isEqualTo(100);
    }

    @Test
    void withoutARestartTheRampStillGrowsFromTheFirstSend() {
        WahaProperties settings = rampSettings();
        when(wahaSettings.effective()).thenReturn(settings);
        when(outboundRepository.findFirstSentAt())
                .thenReturn(Optional.of(LocalDateTime.of(2026, 1, 1, 10, 0)));

        assertThat(rateLimiter.effectiveDailyCap(LocalDateTime.of(2026, 1, 2, 12, 0))).isEqualTo(30);
    }

    private WahaProperties rampSettings() {
        WahaProperties settings = settings(false);
        settings.setWarmupStartPerDay(10);
        settings.setWarmupStepPerDay(20);
        settings.setMaxPerDay(100);
        return settings;
    }

    private WahaProperties settings(boolean quietHoursEnabled) {
        WahaProperties settings = new WahaProperties();
        settings.setTimezone(ZoneId.systemDefault().getId());
        settings.setQuietHoursStart(20);
        settings.setQuietHoursEnd(9);
        settings.setQuietHoursEnabled(quietHoursEnabled);
        return settings;
    }
}

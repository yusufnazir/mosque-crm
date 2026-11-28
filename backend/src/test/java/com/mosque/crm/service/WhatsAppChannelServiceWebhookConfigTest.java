package com.mosque.crm.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.mosque.crm.entity.WhatsAppChannel;
import com.mosque.crm.repository.WhatsAppChannelRepository;
import com.mosque.crm.repository.WhatsAppInboundRepository;
import com.mosque.crm.repository.WhatsAppOptOutRepository;
import com.mosque.crm.repository.WhatsAppOutboundRepository;
import com.mosque.crm.waha.WahaClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * The generated webhook body must authenticate the way the controller checks it: a plain
 * {@code X-Webhook-Token} header. WAHA's {@code hmac} block only signs the body, so it cannot be
 * used here — otherwise every event (including delivery receipts) is rejected with 403.
 */
@ExtendWith(MockitoExtension.class)
class WhatsAppChannelServiceWebhookConfigTest {

    @Mock private WhatsAppChannelRepository channelRepository;
    @Mock private WhatsAppOutboundRepository outboundRepository;
    @Mock private WhatsAppInboundRepository inboundRepository;
    @Mock private WhatsAppOptOutRepository optOutRepository;
    @Mock private ConfigurationService configurationService;
    @Mock private WahaClient wahaClient;
    @Mock private WahaSettingsService wahaSettings;
    @InjectMocks private WhatsAppChannelService service;

    @Test
    @SuppressWarnings("unchecked")
    void webhookBodyCarriesTheTokenAsAHeaderAndSubscribesToReceipts() {
        WhatsAppChannel channel = new WhatsAppChannel();
        channel.setId(3L);
        channel.setLabel("Members");
        channel.setWahaSession("members");
        channel.setWebhookToken("channel-token");
        when(channelRepository.findById(3L)).thenReturn(Optional.of(channel));
        when(configurationService.getAppBaseUrl()).thenReturn("https://app.example.test/");
        when(wahaSettings.webhookEvents()).thenReturn("message,message.ack");

        Map<String, Object> payload = service.webhookConfig(3L);

        Map<String, Object> config = (Map<String, Object>) payload.get("config");
        Map<String, Object> webhook = ((List<Map<String, Object>>) config.get("webhooks")).get(0);

        assertThat(webhook.get("url")).isEqualTo("https://app.example.test" + WhatsAppChannelService.WEBHOOK_PATH);
        assertThat(webhook.get("events")).isEqualTo(List.of("message", "message.ack"));
        assertThat(webhook).doesNotContainKey("hmac");
        assertThat((Map<String, String>) webhook.get("customHeaders"))
                .containsEntry(WahaClient.Header.WEBHOOK_TOKEN, "channel-token");
    }
}

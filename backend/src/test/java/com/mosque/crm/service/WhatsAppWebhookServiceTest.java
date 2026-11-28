package com.mosque.crm.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mosque.crm.entity.WhatsAppChannel;
import com.mosque.crm.repository.PersonRepository;
import com.mosque.crm.repository.WhatsAppInboundRepository;
import com.mosque.crm.repository.WhatsAppOptOutRepository;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A delivery receipt is not a reply: it must update the outbox row and never create an inbound
 * message (the old handler dropped every {@code message.*} event it did not understand).
 */
@ExtendWith(MockitoExtension.class)
class WhatsAppWebhookServiceTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Mock private WhatsAppInboundRepository inboundRepository;
    @Mock private WhatsAppOptOutRepository optOutRepository;
    @Mock private WhatsAppOutboundService outboundService;
    @Mock private WhatsAppChannelService channelService;
    @Mock private PersonRepository personRepository;
    @Mock private WahaSettingsService settings;
    @InjectMocks private WhatsAppWebhookService service;

    @Test
    void ackEventUpdatesTheOutboxRowInsteadOfCreatingAnInboundMessage() throws Exception {
        WhatsAppChannel channel = new WhatsAppChannel();
        channel.setId(3L);
        channel.setLabel("Members");
        JsonNode event = mapper.readTree("""
                {
                  "event": "message.ack",
                  "session": "members",
                  "payload": {
                    "id": "false_5978706021@c.us_3EB0ABC",
                    "to": "5971234567@c.us",
                    "ack": 3,
                    "ackName": "READ",
                    "fromMe": true
                  }
                }
                """);
        when(outboundService.recordAck(3L, "false_5978706021@c.us_3EB0ABC", "+5971234567", 3, "READ"))
                .thenReturn(true);

        service.handleEvent(event, channel);

        verify(outboundService).recordAck(3L, "false_5978706021@c.us_3EB0ABC", "+5971234567", 3, "READ");
        verify(inboundRepository, never()).save(any());
        verify(optOutRepository, never()).save(any());
    }

    @Test
    void ackEventWithoutAnAckValueIsIgnored() throws Exception {
        WhatsAppChannel channel = new WhatsAppChannel();
        channel.setId(3L);
        JsonNode event = mapper.readTree("""
                {"event": "message.ack", "payload": {"id": "x", "to": "5971234567@c.us"}}
                """);

        service.handleEvent(event, channel);

        verify(outboundService, never()).recordAck(anyLong(), any(), any(), anyInt(), any());
        verify(inboundRepository, never()).save(any());
    }
}

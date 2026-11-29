package com.mosque.crm.controller;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import com.mosque.crm.dto.WhatsAppReplyDTO;
import com.mosque.crm.service.AuthorizationService;
import com.mosque.crm.service.WahaSettingsService;
import com.mosque.crm.service.WhatsAppChannelService;
import com.mosque.crm.service.WhatsAppOutboundService;
import com.mosque.crm.service.WhatsAppWebhookService;
import com.mosque.crm.waha.WahaClient;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

/** The Replies tab pages through its own endpoint; that route has to exist and honour page/size. */
class WhatsAppControllerRepliesTest {

    private final WhatsAppOutboundService outboundService = mock(WhatsAppOutboundService.class);
    private final WhatsAppController controller = new WhatsAppController(
            outboundService,
            mock(WhatsAppWebhookService.class),
            mock(WhatsAppChannelService.class),
            mock(WahaClient.class),
            mock(WahaSettingsService.class),
            mock(AuthorizationService.class));

    @Test
    void repliesArePaged() throws Exception {
        WhatsAppReplyDTO reply = new WhatsAppReplyDTO();
        reply.setId(7L);
        reply.setFromPhone("+5971234567");
        reply.setBody("hello");
        reply.setReceivedAt(LocalDateTime.of(2026, 11, 29, 10, 0));
        when(outboundService.listReplies(PageRequest.of(1, 5)))
                .thenReturn(new PageImpl<>(List.of(reply), PageRequest.of(1, 5), 26));

        standaloneSetup(controller).build()
                .perform(get("/whatsapp/replies?page=1&size=5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].body").value("hello"))
                .andExpect(jsonPath("$.totalElements").value(26))
                .andExpect(jsonPath("$.number").value(1));

        verify(outboundService).listReplies(PageRequest.of(1, 5));
    }

    @Test
    void anOversizedPageRequestIsCapped() throws Exception {
        when(outboundService.listReplies(PageRequest.of(0, 100)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 100), 0));

        standaloneSetup(controller).build()
                .perform(get("/whatsapp/replies?page=0&size=5000"))
                .andExpect(status().isOk());

        verify(outboundService).listReplies(PageRequest.of(0, 100));
    }
}

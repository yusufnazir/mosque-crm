package com.mosque.crm.controller;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.mosque.crm.dto.JoinRequestContactDTO;
import com.mosque.crm.dto.JoinRequestDTO;
import com.mosque.crm.service.JoinRequestService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

/**
 * The contact correction is the only way to fix a wrong phone number without SQL, so its route and
 * its status codes are worth pinning down.
 */
class JoinRequestControllerContactTest {

    private final JoinRequestService service = mock(JoinRequestService.class);
    private final JoinRequestController controller = new JoinRequestController(service);

    @Test
    void putsTheNewContactAndReturns200() throws Exception {
        JoinRequestDTO updated = new JoinRequestDTO();
        updated.setId(2L);
        updated.setPhone("+5978877600");
        when(service.getById(2L)).thenReturn(updated);
        when(service.updateContact(eq(2L), any(JoinRequestContactDTO.class), anyString())).thenReturn(updated);

        standaloneSetup(controller).build()
                .perform(put("/join-requests/2/contact")
                        .contentType("application/json")
                        .content("{\"email\":\"member@example.com\",\"phone\":\"+5978877600\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("+5978877600"));

        ArgumentCaptor<JoinRequestContactDTO> sent = ArgumentCaptor.forClass(JoinRequestContactDTO.class);
        verify(service).updateContact(eq(2L), sent.capture(), anyString());
        assertThat(sent.getValue().getPhone()).isEqualTo("+5978877600");
    }

    @Test
    void anInvalidNumberIsAClientErrorNotAMissingRequest() throws Exception {
        JoinRequestDTO existing = new JoinRequestDTO();
        existing.setId(2L);
        when(service.getById(2L)).thenReturn(existing);
        when(service.updateContact(eq(2L), any(JoinRequestContactDTO.class), anyString()))
                .thenThrow(new IllegalArgumentException("Enter a valid phone number including its country code"));

        standaloneSetup(controller).build()
                .perform(put("/join-requests/2/contact")
                        .contentType("application/json")
                        .content("{\"phone\":\"abc\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anUnknownRequestIs404() throws Exception {
        when(service.getById(99L)).thenThrow(new IllegalArgumentException("Join request not found: 99"));

        standaloneSetup(controller).build()
                .perform(put("/join-requests/99/contact")
                        .contentType("application/json")
                        .content("{\"phone\":\"+5978877600\"}"))
                .andExpect(status().isNotFound());
    }
}

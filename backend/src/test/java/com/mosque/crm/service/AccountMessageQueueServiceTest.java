package com.mosque.crm.service;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import com.mosque.crm.entity.Organization;
import com.mosque.crm.entity.WhatsAppOutboundMessage;
import com.mosque.crm.multitenancy.TenantContext;
import com.mosque.crm.repository.OrganizationRepository;
import com.mosque.crm.repository.PersonRepository;
import com.mosque.crm.repository.WhatsAppOutboundRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountMessageQueueServiceTest {

    @Mock private WhatsAppOutboundRepository outboundRepository;
    @Mock private PersonRepository personRepository;
    @Mock private OrganizationRepository organizationRepository;
    @Mock private MessageTemplateService messageTemplateService;
    @Mock private AuthorizationService authorizationService;
    @InjectMocks private AccountMessageQueueService service;

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void rewritesOnlyQueuedActivationMessagesAndKeepsTheirLinks() {
        TenantContext.setCurrentOrganizationId(7L);
        Organization organization = new Organization("Moskee");
        when(authorizationService.hasPermission("message_template.manage")).thenReturn(true);
        when(organizationRepository.findById(7L)).thenReturn(Optional.of(organization));

        WhatsAppOutboundMessage dutch = message(1L,
                "Hallo,\n\nMoskee heeft een ledenaccount voor u aangemaakt.\n\n"
                        + "Stel uw wachtwoord in via deze link (72 uur geldig):\n"
                        + "https://auth.example.test/reset-password?token=abc-123\n\n"
                        + "Uw gebruikersnaam: +5978720668",
                "ledenhandleiding.pdf");
        WhatsAppOutboundMessage english = message(2L,
                "Hello,\n\nSet your password with this link (valid for 72 hours):\n"
                        + "https://auth.example.test/reset-password?token=def-456\n\n"
                        + "Your username: member@example.com",
                null);
        WhatsAppOutboundMessage unrelated = message(3L, "Reminder: the AGM is on Friday.", null);
        when(outboundRepository.findQueuedForUpdate()).thenReturn(List.of(dutch, english, unrelated));
        when(personRepository.findByPhoneCandidates(any())).thenReturn(List.of());
        when(messageTemplateService.renderWhatsAppBody(
                eq(MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP), eq(organization), any(), anyMap()))
                .thenReturn("rewritten");

        assertThat(service.refreshQueuedActivationMessages()).isEqualTo(2);

        assertThat(dutch.getRenderedBody()).isEqualTo("rewritten");
        assertThat(english.getRenderedBody()).isEqualTo("rewritten");
        assertThat(unrelated.getRenderedBody()).isEqualTo("Reminder: the AGM is on Friday.");
        assertThat(dutch.getActivationUrl())
                .isEqualTo("https://auth.example.test/reset-password?token=abc-123");
        assertThat(dutch.getAccountUsername()).isEqualTo("+5978720668");
        assertThat(dutch.getAccountLanguage()).isEqualTo("nl");
        verify(outboundRepository, never()).save(unrelated);
        verify(outboundRepository).save(dutch);
        verify(outboundRepository).save(english);
    }

    @Test
    void passesTheExistingLinkAndUsernameToTheTemplate() {
        TenantContext.setCurrentOrganizationId(7L);
        Organization organization = new Organization("Moskee");
        when(authorizationService.hasPermission("message_template.manage")).thenReturn(true);
        when(organizationRepository.findById(7L)).thenReturn(Optional.of(organization));
        WhatsAppOutboundMessage dutch = message(1L,
                "Hallo,\n\nStel uw wachtwoord in via deze link (72 uur geldig):\n"
                        + "https://auth.example.test/reset-password?token=abc-123\n\n"
                        + "Uw gebruikersnaam: +5978720668",
                "ledenhandleiding.pdf");
        when(outboundRepository.findQueuedForUpdate()).thenReturn(List.of(dutch));
        when(personRepository.findByPhoneCandidates(any())).thenReturn(List.of());
        when(messageTemplateService.renderWhatsAppBody(
                eq(MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP), eq(organization), eq("nl"), anyMap()))
                .thenReturn("rewritten");

        service.refreshQueuedActivationMessages();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.Map<String, String>> variables =
                ArgumentCaptor.forClass(java.util.Map.class);
        verify(messageTemplateService).renderWhatsAppBody(
                eq(MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP), eq(organization), eq("nl"), variables.capture());
        assertThat(variables.getValue())
                .containsEntry("activation.url", "https://auth.example.test/reset-password?token=abc-123")
                .containsEntry("account.username", "+5978720668");
        assertThat(variables.getValue().get("documents.note"))
                .contains("In de bijlage vindt u de ledenhandleiding");
    }

    @Test
    void aSecondRefreshReusesTheStoredLinkAndUsername() {
        TenantContext.setCurrentOrganizationId(7L);
        Organization organization = new Organization("Moskee");
        when(authorizationService.hasPermission("message_template.manage")).thenReturn(true);
        when(organizationRepository.findById(7L)).thenReturn(Optional.of(organization));
        // Already re-rendered once with a custom text that no longer contains the labels.
        WhatsAppOutboundMessage message = message(4L, "Beste,\n\nActiveer via: https://auth.example.test/x", null);
        message.setActivationUrl("https://auth.example.test/reset-password?token=stored-1");
        message.setAccountUsername("+5977000000");
        message.setAccountLanguage("nl");
        when(outboundRepository.findQueuedForUpdate()).thenReturn(List.of(message));
        when(personRepository.findByPhoneCandidates(any())).thenReturn(List.of());
        when(messageTemplateService.renderWhatsAppBody(
                eq(MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP), eq(organization), eq("nl"), anyMap()))
                .thenReturn("rewritten");

        assertThat(service.refreshQueuedActivationMessages()).isEqualTo(1);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.Map<String, String>> variables =
                ArgumentCaptor.forClass(java.util.Map.class);
        verify(messageTemplateService).renderWhatsAppBody(
                eq(MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP), eq(organization), eq("nl"), variables.capture());
        assertThat(variables.getValue())
                .containsEntry("activation.url", "https://auth.example.test/reset-password?token=stored-1")
                .containsEntry("account.username", "+5977000000");
    }

    @Test
    void requiresTemplateManagePermission() {
        when(authorizationService.hasPermission("message_template.manage")).thenReturn(false);

        assertThatThrownBy(() -> service.refreshQueuedActivationMessages())
                .isInstanceOf(AccessDeniedException.class);
        verify(outboundRepository, never()).findQueuedForUpdate();
    }

    private WhatsAppOutboundMessage message(Long id, String body, String mediaFilename) {
        WhatsAppOutboundMessage message = new WhatsAppOutboundMessage();
        message.setId(id);
        message.setOrganizationId(7L);
        message.setStatus(WhatsAppOutboundMessage.Status.QUEUED);
        message.setRecipientPhone("+5978720668");
        message.setRenderedBody(body);
        message.setMediaFilename(mediaFilename);
        return message;
    }
}

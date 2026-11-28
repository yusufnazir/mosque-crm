package com.mosque.crm.service;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.mosque.crm.dto.EmailAttachment;
import com.mosque.crm.entity.Organization;
import com.mosque.crm.repository.OrganizationMessageTemplateRepository;
import com.mosque.crm.repository.OrganizationRepository;
import com.mosque.crm.repository.MembershipTermsVersionRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The approval message must carry the member guide in the language the message itself is sent
 * in; no other template gets the guide attached.
 */
@ExtendWith(MockitoExtension.class)
class MessageTemplateServiceMemberGuideTest {

    @Mock private OrganizationMessageTemplateRepository templateRepository;
    @Mock private OrganizationRepository organizationRepository;
    @Mock private MembershipTermsVersionRepository membershipTermsVersionRepository;
    @Mock private MembershipTermsService membershipTermsService;
    @Mock private ConfigurationService configurationService;
    @Mock private EmailService emailService;
    @Mock private TermsDocumentService termsDocumentService;
    @Mock private MemberGuideService memberGuideService;
    @Mock private WhatsAppOutboundService whatsAppOutboundService;
    @Mock private WhatsAppChannelService whatsAppChannelService;
    @Mock private WahaSettingsService wahaSettingsService;

    private MessageTemplateService service;
    private Organization organization;

    @BeforeEach
    void setUp() {
        service = new MessageTemplateService(templateRepository, organizationRepository,
                membershipTermsVersionRepository, membershipTermsService, configurationService,
                emailService, termsDocumentService, memberGuideService, whatsAppOutboundService,
                whatsAppChannelService, wahaSettingsService);

        organization = new Organization();
        organization.setId(3L);
        organization.setName("Moskee Baitur Rochim");
        organization.setHandle("baitur");
        organization.setEmail("info@baitur.example");

        when(configurationService.getAppName()).thenReturn("MemberFlow");
    }

    @Test
    void approvalMessageAttachesTheDutchGuideWhenTheMessageIsDutch() {
        when(templateRepository.findByOrganizationIdAndTemplateKeyAndLanguage(3L,
                MessageTemplateDefinitions.JOIN_REQUEST_APPROVED, "nl")).thenReturn(Optional.empty());
        when(memberGuideService.attachment(organization, "nl")).thenReturn(
                new EmailAttachment("ledenhandleiding.pdf", "application/pdf", "JVBERi0="));
        when(emailService.sendTemplateEmail(anyString(), anyString(), anyString(), any())).thenReturn(true);

        service.dispatch(MessageTemplateDefinitions.JOIN_REQUEST_APPROVED, organization, "nl",
                "Ahmed Rahman", "ahmed@example.com", "+597 700 2000", null);

        ArgumentCaptor<List<EmailAttachment>> attachments = ArgumentCaptor.forClass(List.class);
        verify(emailService).sendTemplateEmail(eq("ahmed@example.com"), anyString(), anyString(),
                attachments.capture());
        assertThat(attachments.getValue()).extracting(EmailAttachment::getFilename)
                .containsExactly("ledenhandleiding.pdf");
    }

    @Test
    void approvalMessageAttachesTheEnglishGuideWhenTheMessageIsEnglish() {
        when(templateRepository.findByOrganizationIdAndTemplateKeyAndLanguage(3L,
                MessageTemplateDefinitions.JOIN_REQUEST_APPROVED, "en")).thenReturn(Optional.empty());
        when(memberGuideService.attachment(organization, "en")).thenReturn(
                new EmailAttachment("member-guide.pdf", "application/pdf", "JVBERi0="));
        when(emailService.sendTemplateEmail(anyString(), anyString(), anyString(), any())).thenReturn(true);

        service.dispatch(MessageTemplateDefinitions.JOIN_REQUEST_APPROVED, organization, "en",
                "Ahmed Rahman", "ahmed@example.com", null, null);

        ArgumentCaptor<List<EmailAttachment>> attachments = ArgumentCaptor.forClass(List.class);
        verify(emailService).sendTemplateEmail(eq("ahmed@example.com"), anyString(), anyString(),
                attachments.capture());
        assertThat(attachments.getValue()).extracting(EmailAttachment::getFilename)
                .containsExactly("member-guide.pdf");
    }

    @Test
    void rejectionMessageDoesNotCarryTheGuide() {
        when(templateRepository.findByOrganizationIdAndTemplateKeyAndLanguage(3L,
                MessageTemplateDefinitions.JOIN_REQUEST_REJECTED, "en")).thenReturn(Optional.empty());
        when(emailService.sendTemplateEmail(anyString(), anyString(), anyString(), any())).thenReturn(true);

        service.dispatch(MessageTemplateDefinitions.JOIN_REQUEST_REJECTED, organization, "en",
                "Ahmed Rahman", "ahmed@example.com", null, null);

        ArgumentCaptor<List<EmailAttachment>> attachments = ArgumentCaptor.forClass(List.class);
        verify(emailService).sendTemplateEmail(eq("ahmed@example.com"), anyString(), anyString(),
                attachments.capture());
        assertThat(attachments.getValue()).isEmpty();
        verify(memberGuideService, never()).attachment(any(), anyString());
    }
}

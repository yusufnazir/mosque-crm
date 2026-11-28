package com.mosque.crm.service;

import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.lowagie.text.Document;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.PdfWriter;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.mosque.crm.config.WahaProperties;
import com.mosque.crm.dto.EmailAttachment;
import com.mosque.crm.dto.MessageTemplateTestRequestDTO;
import com.mosque.crm.dto.MessageTemplateTestResultDTO;
import com.mosque.crm.dto.WhatsAppEnqueueRequest;
import com.mosque.crm.dto.WhatsAppEnqueueResultDTO;
import com.mosque.crm.entity.MembershipTermsVersion;
import com.mosque.crm.entity.Organization;
import com.mosque.crm.entity.OrganizationMessageTemplate;
import com.mosque.crm.entity.WhatsAppChannel;
import com.mosque.crm.multitenancy.TenantContext;
import com.mosque.crm.repository.OrganizationMessageTemplateRepository;
import com.mosque.crm.repository.OrganizationRepository;
import com.mosque.crm.repository.MembershipTermsVersionRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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
                emailService, termsDocumentService, memberGuideService, new PdfMergeService(),
                whatsAppOutboundService, whatsAppChannelService, wahaSettingsService);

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
        when(emailService.sendTemplateEmail(anyString(), anyString(), anyString(), any())).thenReturn(EmailService.EmailDelivery.ok());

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
        when(emailService.sendTemplateEmail(anyString(), anyString(), anyString(), any())).thenReturn(EmailService.EmailDelivery.ok());

        service.dispatch(MessageTemplateDefinitions.JOIN_REQUEST_APPROVED, organization, "en",
                "Ahmed Rahman", "ahmed@example.com", null, null);

        ArgumentCaptor<List<EmailAttachment>> attachments = ArgumentCaptor.forClass(List.class);
        verify(emailService).sendTemplateEmail(eq("ahmed@example.com"), anyString(), anyString(),
                attachments.capture());
        assertThat(attachments.getValue()).extracting(EmailAttachment::getFilename)
                .containsExactly("member-guide.pdf");
    }

    /**
     * A mail service that refuses the attachment must not look like a complete send: the message
     * goes out anyway, but the caller has to be able to say the guide is missing.
     */
    @Test
    void emailThatLostItsAttachmentReportsIt() {
        when(templateRepository.findByOrganizationIdAndTemplateKeyAndLanguage(3L,
                MessageTemplateDefinitions.JOIN_REQUEST_APPROVED, "en")).thenReturn(Optional.empty());
        when(memberGuideService.attachment(organization, "en")).thenReturn(
                new EmailAttachment("member-guide.pdf", "application/pdf", "JVBERi0="));
        when(emailService.sendTemplateEmail(anyString(), anyString(), anyString(), any()))
                .thenReturn(new EmailService.EmailDelivery(true, true,
                        "The mail service refused the attachment(s), so the message went out without them"));

        MessageTemplateService.DeliveryResult delivery = service.dispatch(
                MessageTemplateDefinitions.JOIN_REQUEST_APPROVED, organization, "en",
                "Ahmed Rahman", "ahmed@example.com", null, null);

        assertThat(delivery.isEmailSent()).isTrue();
        assertThat(delivery.getNote()).contains("without them");
        assertThat(delivery.getFailureReason()).isNull();
    }

    @Test
    void rejectionMessageDoesNotCarryTheGuide() {
        when(templateRepository.findByOrganizationIdAndTemplateKeyAndLanguage(3L,
                MessageTemplateDefinitions.JOIN_REQUEST_REJECTED, "en")).thenReturn(Optional.empty());
        when(emailService.sendTemplateEmail(anyString(), anyString(), anyString(), any())).thenReturn(EmailService.EmailDelivery.ok());

        service.dispatch(MessageTemplateDefinitions.JOIN_REQUEST_REJECTED, organization, "en",
                "Ahmed Rahman", "ahmed@example.com", null, null);

        ArgumentCaptor<List<EmailAttachment>> attachments = ArgumentCaptor.forClass(List.class);
        verify(emailService).sendTemplateEmail(eq("ahmed@example.com"), anyString(), anyString(),
                attachments.capture());
        assertThat(attachments.getValue()).isEmpty();
        verify(memberGuideService, never()).attachment(any(), anyString());
    }

    /**
     * The "send test" button in the template editor must show the same document a real approval
     * carries — the guide, plus the terms when they are selected, merged into the single
     * document WhatsApp can send.
     */
    @Test
    void whatsAppTestSendMergesGuideAndTermsIntoOneDocument() throws Exception {
        TenantContext.setCurrentOrganizationId(3L);
        try {
            when(organizationRepository.findById(3L)).thenReturn(Optional.of(organization));
            when(memberGuideService.attachment(organization, "nl"))
                    .thenReturn(realAttachment("ledenhandleiding.pdf", "Ledenhandleiding"));
            stubTerms();
            stubWhatsApp();

            MessageTemplateTestRequestDTO request = new MessageTemplateTestRequestDTO();
            request.setLanguage("nl");
            request.setChannel(OrganizationMessageTemplate.CHANNEL_WHATSAPP);
            request.setToPhone("+5978542222");
            request.setAttachTerms(true);

            MessageTemplateTestResultDTO result = service.sendTest(
                    MessageTemplateDefinitions.JOIN_REQUEST_APPROVED, request);

            ArgumentCaptor<WhatsAppEnqueueRequest> captor = ArgumentCaptor.forClass(WhatsAppEnqueueRequest.class);
            verify(whatsAppOutboundService).enqueue(captor.capture(), isNull());
            assertThat(captor.getValue().getMediaFilename())
                    .isEqualTo("ledenhandleiding-en-lidmaatschapsvoorwaarden.pdf");
            assertThat(lastPageText(captor.getValue().getMediaBase64())).contains("Testvoorwaarden");
            assertThat(result.isDelivered()).isTrue();
            assertThat(result.getMessage()).contains("één document");
        } finally {
            TenantContext.clear();
        }
    }

    /** The real approval over WhatsApp must carry both documents even though it is one message. */
    @Test
    void approvalOverWhatsAppSendsGuideAndTermsAsOneDocument() throws Exception {
        OrganizationMessageTemplate override = new OrganizationMessageTemplate();
        override.setChannel(OrganizationMessageTemplate.CHANNEL_WHATSAPP);
        override.setAttachTerms(true);
        override.setActive(true);
        when(templateRepository.findByOrganizationIdAndTemplateKeyAndLanguage(3L,
                MessageTemplateDefinitions.JOIN_REQUEST_APPROVED, "nl")).thenReturn(Optional.of(override));
        when(memberGuideService.attachment(organization, "nl"))
                .thenReturn(realAttachment("ledenhandleiding.pdf", "Ledenhandleiding"));
        stubTerms();
        stubWhatsApp();

        MessageTemplateService.DeliveryResult delivery = service.dispatch(
                MessageTemplateDefinitions.JOIN_REQUEST_APPROVED, organization, "nl",
                "Ahmed Rahman", "ahmed@example.com", "+5978542222", null);

        assertThat(delivery.isDelivered()).isTrue();
        ArgumentCaptor<WhatsAppEnqueueRequest> captor = ArgumentCaptor.forClass(WhatsAppEnqueueRequest.class);
        verify(whatsAppOutboundService).enqueue(captor.capture(), isNull());
        assertThat(captor.getValue().getMediaFilename())
                .isEqualTo("ledenhandleiding-en-lidmaatschapsvoorwaarden.pdf");
        assertThat(lastPageText(captor.getValue().getMediaBase64())).contains("Testvoorwaarden");
    }

    private void stubTerms() throws Exception {
        MembershipTermsVersion terms = new MembershipTermsVersion();
        terms.setVersionNumber(1);
        terms.setTitle("Membership terms");
        terms.setContent("Testvoorwaarden");
        when(membershipTermsVersionRepository
                .findFirstByOrganizationIdAndActiveTrueOrderByVersionNumberDesc(3L))
                .thenReturn(Optional.of(terms));
        when(membershipTermsService.renderContent(anyString(), eq(organization)))
                .thenReturn("<p>Testvoorwaarden</p>");
        when(termsDocumentService.generate(anyString(), anyString(), anyString()))
                .thenAnswer(invocation -> realPdf("Testvoorwaarden"));
    }

    private void stubWhatsApp() {
        WhatsAppChannel channel = new WhatsAppChannel();
        channel.setId(5L);
        when(whatsAppChannelService.requireChannel(isNull(), anyString())).thenReturn(channel);
        when(wahaSettingsService.effective()).thenReturn(new WahaProperties());
        WhatsAppEnqueueResultDTO queued = new WhatsAppEnqueueResultDTO();
        queued.setQueued(1);
        when(whatsAppOutboundService.enqueue(any(WhatsAppEnqueueRequest.class), isNull())).thenReturn(queued);
    }

    private EmailAttachment realAttachment(String filename, String text) throws Exception {
        return new EmailAttachment(filename, "application/pdf",
                Base64.getEncoder().encodeToString(realPdf(text)));
    }

    private byte[] realPdf(String text) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document();
        PdfWriter.getInstance(document, out);
        document.open();
        document.add(new Paragraph(text));
        document.close();
        return out.toByteArray();
    }

    private String lastPageText(String base64) throws Exception {
        PdfReader reader = new PdfReader(Base64.getDecoder().decode(base64));
        try {
            return new PdfTextExtractor(reader).getTextFromPage(reader.getNumberOfPages());
        } finally {
            reader.close();
        }
    }
}

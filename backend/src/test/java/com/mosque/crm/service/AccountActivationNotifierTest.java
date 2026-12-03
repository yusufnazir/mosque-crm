package com.mosque.crm.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.io.StringReader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import freemarker.template.Configuration;
import freemarker.template.Template;

import com.mosque.crm.config.WahaProperties;
import com.mosque.crm.dto.EmailAttachment;
import com.mosque.crm.dto.WhatsAppEnqueueRequest;
import com.mosque.crm.dto.WhatsAppEnqueueResultDTO;
import com.mosque.crm.entity.Organization;
import com.mosque.crm.entity.Person;
import com.mosque.crm.entity.User;
import com.mosque.crm.entity.WhatsAppChannel;
import com.mosque.crm.enums.AccountDeliveryChannel;
import com.mosque.crm.repository.OrganizationRepository;
import com.mosque.crm.waha.WahaClient;
import com.mosque.crm.waha.WahaSessionStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

@ExtendWith(MockitoExtension.class)
class AccountActivationNotifierTest {
    @Mock private WhatsAppOutboundService outboundService;
    @Mock private WahaClient wahaClient;
    @Mock private WahaSettingsService wahaSettings;
    @Mock private WhatsAppChannelService channelService;
    @Mock private OrganizationRepository organizationRepository;
    @Mock private EmailService emails;
    @Mock private ConfigurationService configuration;
    @Mock private MessageLanguageService languages;
    @Mock private MemberGuideService memberGuideService;
    @Mock private MessageTemplateService messageTemplateService;
    @Spy @InjectMocks private AccountActivationNotifier notifier;

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void welcomeUsesRecipientLanguageAndOnlyClaimsEmailWhenAccepted(boolean accepted) {
        User user = new User();
        user.setId(12L);
        user.setOrganizationId(7L);
        user.setUsername("member@example.com");
        user.setEmail("member@example.com");
        Person person = new Person();
        person.setFirstName("Member");
        person.setLastName("Example");
        when(languages.resolve(12L, 7L)).thenReturn("nl");
        when(configuration.getAppBaseUrl()).thenReturn("http://example.test");
        when(organizationRepository.findById(7L)).thenReturn(Optional.empty());
        when(messageTemplateService.documentsFor(isNull(), anyString(), anyBoolean(), anyBoolean()))
                .thenReturn(List.of());
        when(messageTemplateService.isActive(
                MessageTemplateDefinitions.ACCOUNT_CREATED_EMAIL, null, "nl")).thenReturn(true);
        when(messageTemplateService.renderEmail(
                eq(MessageTemplateDefinitions.ACCOUNT_CREATED_EMAIL), isNull(), eq("nl"), anyMap()))
                .thenReturn(new MessageTemplateService.RenderedEmail("Welcome", "<p>Welcome</p>", "Welcome"));
        when(emails.sendTemplateEmail(eq("member@example.com"), eq("Welcome"), eq("<p>Welcome</p>"), anyList()))
                .thenReturn(accepted
                        ? EmailService.EmailDelivery.ok()
                        : EmailService.EmailDelivery.failed("nope"));
        if (!accepted) {
            WhatsAppChannel channel = new WhatsAppChannel();
            channel.setId(5L);
            channel.setLabel("Members");
            channel.setWahaSession("members");
            WhatsAppEnqueueResultDTO queued = new WhatsAppEnqueueResultDTO();
            queued.setQueued(1);
            when(wahaSettings.effective()).thenReturn(new WahaProperties());
            when(wahaClient.isConfigured()).thenReturn(true);
            when(channelService.requireChannel(isNull(), anyString())).thenReturn(channel);
            when(wahaClient.status("members")).thenReturn(WahaSessionStatus.WORKING);
            when(outboundService.enqueue(any(WhatsAppEnqueueRequest.class), isNull())).thenReturn(queued);
            when(messageTemplateService.isActive(
                    MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP, null, "nl")).thenReturn(true);
            when(messageTemplateService.renderWhatsAppBody(
                    eq(MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP), isNull(), eq("nl"), anyMap()))
                    .thenReturn("Hallo,\n\nStel uw wachtwoord in via deze link.");
        }

        assertThat(notifier.deliverWelcome(person, user, "setup-token", "+5978123456"))
                .isEqualTo(accepted ? AccountActivationNotifier.Channel.EMAIL : AccountActivationNotifier.Channel.WHATSAPP);
        if (accepted) {
            verify(emails).sendTemplateEmail("member@example.com", "Welcome", "<p>Welcome</p>", List.of());
        } else {
            ArgumentCaptor<WhatsAppEnqueueRequest> request = ArgumentCaptor.forClass(WhatsAppEnqueueRequest.class);
            verify(outboundService).enqueue(request.capture(), isNull());
            assertThat(request.getValue().getTemplate()).contains("Stel uw wachtwoord in");
        }
    }

    @Test
    void whatsappFirstQueuesTheLinkBeforeUsingEmail() {
        User user = new User();
        user.setId(12L);
        user.setOrganizationId(3L);
        user.setUsername("member@example.com");
        user.setEmail("member@example.com");
        Person person = new Person();
        person.setFirstName("Member");
        person.setLastName("Example");
        Organization organization = new Organization("Example");
        WhatsAppEnqueueResultDTO result = new WhatsAppEnqueueResultDTO();
        result.setQueued(1);
        WhatsAppChannel channel = new WhatsAppChannel();
        channel.setId(5L);
        channel.setLabel("Members");
        channel.setWahaSession("members");
        when(languages.resolve(12L, 3L)).thenReturn("en");
        when(configuration.getAppBaseUrl()).thenReturn("http://example.test");
        when(wahaSettings.effective()).thenReturn(new WahaProperties());
        when(wahaClient.isConfigured()).thenReturn(true);
        when(channelService.requireChannel(isNull(), anyString())).thenReturn(channel);
        when(wahaClient.status("members")).thenReturn(WahaSessionStatus.WORKING);
        when(organizationRepository.findById(3L)).thenReturn(Optional.of(organization));
        when(messageTemplateService.documentsFor(organization, "en", true, false)).thenReturn(List.of());
        when(messageTemplateService.isActive(
                MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP, organization, "en")).thenReturn(true);
        when(messageTemplateService.renderWhatsAppBody(
                eq(MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP), eq(organization), eq("en"), anyMap()))
                .thenReturn("Hello,\n\nSet your password with this link.");
        when(outboundService.enqueue(any(WhatsAppEnqueueRequest.class), isNull())).thenReturn(result);

        assertThat(notifier.deliverWelcome(person, user, "setup-token", "+5978542222",
                AccountDeliveryChannel.WHATSAPP)).isEqualTo(AccountActivationNotifier.Channel.WHATSAPP);

        verifyNoInteractions(emails);
    }

    @Test
    void whatsappFirstFallsBackToEmailWhenWhatsAppIsUnavailable() {
        User user = new User();
        user.setId(12L);
        user.setOrganizationId(3L);
        user.setUsername("member@example.com");
        user.setEmail("member@example.com");
        Person person = new Person();
        person.setFirstName("Member");
        person.setLastName("Example");
        when(languages.resolve(12L, 3L)).thenReturn("en");
        when(configuration.getAppBaseUrl()).thenReturn("http://example.test");
        when(wahaSettings.effective()).thenReturn(new WahaProperties());
        when(wahaClient.isConfigured()).thenReturn(false);
        when(organizationRepository.findById(3L)).thenReturn(Optional.empty());
        when(messageTemplateService.documentsFor(isNull(), anyString(), anyBoolean(), anyBoolean()))
                .thenReturn(List.of());
        when(messageTemplateService.isActive(
                MessageTemplateDefinitions.ACCOUNT_CREATED_EMAIL, null, "en")).thenReturn(true);
        when(messageTemplateService.renderEmail(
                eq(MessageTemplateDefinitions.ACCOUNT_CREATED_EMAIL), isNull(), eq("en"), anyMap()))
                .thenReturn(new MessageTemplateService.RenderedEmail("Welcome", "<p>Welcome</p>", "Welcome"));
        when(emails.sendTemplateEmail(eq("member@example.com"), eq("Welcome"), eq("<p>Welcome</p>"), anyList()))
                .thenReturn(EmailService.EmailDelivery.ok());

        assertThat(notifier.deliverWelcome(person, user, "setup-token", "+5978542222",
                AccountDeliveryChannel.WHATSAPP)).isEqualTo(AccountActivationNotifier.Channel.EMAIL);
    }

    @Test
    void unconfiguredMailServerIsNotReportedAsEmailSuccess() {
        when(configuration.getAppBaseUrl()).thenReturn("http://example.test");
        EmailService service = new EmailService(configuration, mock(Configuration.class));

        assertThat(service.sendWelcomeEmail("member@example.com", "Member", "member@example.com",
                "Test CRM", "setup-token", "en")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 500})
    void welcomeEmailReportsMailServiceAcceptanceOrFailure(int status) throws Exception {
        when(configuration.getAppBaseUrl()).thenReturn("http://example.test");
        when(configuration.getMailServerHost()).thenReturn("http://mail.example.test");
        Configuration templates = mock(Configuration.class);
        when(templates.getTemplate(anyString())).thenReturn(new Template("welcome",
                new StringReader("Hello ${firstName}, ${setupUrl}"),
                new Configuration(Configuration.VERSION_2_3_32)));
        EmailService service = new EmailService(configuration, templates);
        RestTemplate restTemplate = (RestTemplate) ReflectionTestUtils.getField(service, "restTemplate");
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        server.expect(requestTo("http://mail.example.test/rest/v1/api/register-mail"))
                .andRespond(withStatus(HttpStatus.valueOf(status)));

        assertThat(service.sendWelcomeEmail("member@example.com", "Member", "member@example.com",
                "Test CRM", "setup-token", "en")).isEqualTo(status == 200);
        server.verify();
    }

    @Test
    void dutchActivationMessageIsQueuedWithCorrectOrganization() {
        Organization organization = new Organization("Example");
        WhatsAppEnqueueResultDTO result = new WhatsAppEnqueueResultDTO();
        result.setQueued(1);
        WhatsAppChannel channel = new WhatsAppChannel();
        channel.setId(5L);
        channel.setLabel("Members");
        channel.setWahaSession("members");
        when(wahaSettings.effective()).thenReturn(new WahaProperties());
        when(wahaClient.isConfigured()).thenReturn(true);
        when(channelService.requireChannel(isNull(), anyString())).thenReturn(channel);
        when(wahaClient.status("members")).thenReturn(WahaSessionStatus.WORKING);
        when(organizationRepository.findById(3L)).thenReturn(Optional.of(organization));
        when(messageTemplateService.isActive(
                MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP, organization, "nl")).thenReturn(true);
        when(messageTemplateService.renderWhatsAppBody(
                eq(MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP), eq(organization), eq("nl"), anyMap()))
                .thenReturn("rendered account message");
        when(outboundService.enqueue(any(WhatsAppEnqueueRequest.class), isNull())).thenReturn(result);

        assertThat(notifier.deliver("Name", "+5978542222", "member", "https://example.invalid/token",
                false, "nl", 3L)).isEqualTo(AccountActivationNotifier.Channel.WHATSAPP);

        ArgumentCaptor<WhatsAppEnqueueRequest> request = ArgumentCaptor.forClass(WhatsAppEnqueueRequest.class);
        ArgumentCaptor<Map<String, String>> variables = ArgumentCaptor.forClass(Map.class);
        verify(outboundService).enqueue(request.capture(), isNull());
        verify(messageTemplateService).renderWhatsAppBody(
                eq(MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP), eq(organization), eq("nl"), variables.capture());
        assertThat(request.getValue().getChannelId()).isEqualTo(5L);
        assertThat(request.getValue().getTemplate()).isEqualTo("rendered account message");
        assertThat(request.getValue().getActivationUrl()).isEqualTo("https://example.invalid/token");
        assertThat(request.getValue().getAccountUsername()).isEqualTo("member");
        assertThat(request.getValue().getAccountLanguage()).isEqualTo("nl");
        assertThat(variables.getValue())
                .containsEntry("account.username", "member")
                .containsEntry("activation.url", "https://example.invalid/token")
                .containsEntry("person.fullName", "Name");
    }

    /**
     * A member without an email address only receives this WhatsApp message, so the member
     * guide must ride along as a document — in the same language as the message.
     */
    @Test
    void guideIsAttachedToTheFallbackMessageInItsOwnLanguage() {
        Organization organization = new Organization("Example");
        WhatsAppEnqueueResultDTO result = new WhatsAppEnqueueResultDTO();
        result.setQueued(1);
        WhatsAppChannel channel = new WhatsAppChannel();
        channel.setId(5L);
        channel.setLabel("Members");
        channel.setWahaSession("members");
        when(wahaSettings.effective()).thenReturn(new WahaProperties());
        when(wahaClient.isConfigured()).thenReturn(true);
        when(channelService.requireChannel(isNull(), anyString())).thenReturn(channel);
        when(wahaClient.status("members")).thenReturn(WahaSessionStatus.WORKING);
        when(organizationRepository.findById(3L)).thenReturn(Optional.of(organization));
        when(memberGuideService.attachment(organization, "nl")).thenReturn(
                new EmailAttachment("ledenhandleiding.pdf", "application/pdf", "JVBERi0="));
        when(memberGuideService.filename("nl")).thenReturn("ledenhandleiding.pdf");
        when(messageTemplateService.isActive(
                MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP, organization, "nl")).thenReturn(true);
        when(messageTemplateService.renderWhatsAppBody(
                eq(MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP), eq(organization), eq("nl"), anyMap()))
                .thenReturn("rendered with guide");
        when(outboundService.enqueue(any(WhatsAppEnqueueRequest.class), isNull())).thenReturn(result);

        assertThat(notifier.deliver("Name", "+5978542222", "member", "https://example.invalid/token",
                false, "nl", 3L)).isEqualTo(AccountActivationNotifier.Channel.WHATSAPP);

        ArgumentCaptor<WhatsAppEnqueueRequest> request = ArgumentCaptor.forClass(WhatsAppEnqueueRequest.class);
        ArgumentCaptor<Map<String, String>> variables = ArgumentCaptor.forClass(Map.class);
        verify(outboundService).enqueue(request.capture(), isNull());
        verify(messageTemplateService).renderWhatsAppBody(
                eq(MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP), eq(organization), eq("nl"), variables.capture());
        assertThat(request.getValue().getMediaFilename()).isEqualTo("ledenhandleiding.pdf");
        assertThat(request.getValue().getMediaMimetype()).isEqualTo("application/pdf");
        assertThat(request.getValue().getMediaBase64()).isEqualTo("JVBERi0=");
        assertThat(variables.getValue().get("documents.note"))
                .contains("In de bijlage vindt u de ledenhandleiding");
    }

    /**
     * When the tenant selected the membership terms, the fallback must carry the same combined
     * document the approval message would have delivered.
     */
    @Test
    void fallbackCarriesGuideAndTermsWhenTheTemplateSelectsThem() {
        Organization organization = new Organization("Example");
        WhatsAppEnqueueResultDTO result = new WhatsAppEnqueueResultDTO();
        result.setQueued(1);
        WhatsAppChannel channel = new WhatsAppChannel();
        channel.setId(5L);
        channel.setLabel("Members");
        channel.setWahaSession("members");
        when(wahaSettings.effective()).thenReturn(new WahaProperties());
        when(wahaClient.isConfigured()).thenReturn(true);
        when(channelService.requireChannel(isNull(), anyString())).thenReturn(channel);
        when(wahaClient.status("members")).thenReturn(WahaSessionStatus.WORKING);
        when(organizationRepository.findById(3L)).thenReturn(Optional.of(organization));
        when(messageTemplateService.whatsAppDocumentFor(
                MessageTemplateDefinitions.JOIN_REQUEST_APPROVED, organization, "nl")).thenReturn(
                new EmailAttachment("ledenhandleiding-en-lidmaatschapsvoorwaarden.pdf", "application/pdf", "JVBERi0="));
        when(memberGuideService.filename("nl")).thenReturn("ledenhandleiding.pdf");
        when(messageTemplateService.isActive(
                MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP, organization, "nl")).thenReturn(true);
        when(messageTemplateService.renderWhatsAppBody(
                eq(MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP), eq(organization), eq("nl"), anyMap()))
                .thenReturn("rendered with guide and terms");
        when(outboundService.enqueue(any(WhatsAppEnqueueRequest.class), isNull())).thenReturn(result);

        assertThat(notifier.deliver("Name", "+5978542222", "member", "https://example.invalid/token",
                false, "nl", 3L, MessageTemplateDefinitions.JOIN_REQUEST_APPROVED))
                .isEqualTo(AccountActivationNotifier.Channel.WHATSAPP);

        ArgumentCaptor<WhatsAppEnqueueRequest> request = ArgumentCaptor.forClass(WhatsAppEnqueueRequest.class);
        ArgumentCaptor<Map<String, String>> variables = ArgumentCaptor.forClass(Map.class);
        verify(outboundService).enqueue(request.capture(), isNull());
        verify(messageTemplateService).renderWhatsAppBody(
                eq(MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP), eq(organization), eq("nl"), variables.capture());
        assertThat(request.getValue().getMediaFilename())
                .isEqualTo("ledenhandleiding-en-lidmaatschapsvoorwaarden.pdf");
        assertThat(variables.getValue().get("documents.note"))
                .contains("In de bijlage vindt u de ledenhandleiding en de lidmaatschapsvoorwaarden");
    }
}

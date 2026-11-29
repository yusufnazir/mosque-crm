package com.mosque.crm.service;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.mosque.crm.config.WahaProperties;
import com.mosque.crm.dto.JoinRequestContactDTO;
import com.mosque.crm.dto.JoinRequestDTO;
import com.mosque.crm.entity.JoinRequest;
import com.mosque.crm.entity.Organization;
import com.mosque.crm.entity.Person;
import com.mosque.crm.entity.User;
import com.mosque.crm.entity.WhatsAppOutboundMessage;
import com.mosque.crm.repository.JoinRequestRepository;
import com.mosque.crm.repository.MembershipTermsVersionRepository;
import com.mosque.crm.repository.OrganizationRepository;
import com.mosque.crm.repository.PasswordResetTokenRepository;
import com.mosque.crm.repository.PersonRepository;
import com.mosque.crm.repository.RoleRepository;
import com.mosque.crm.repository.UserMemberLinkRepository;
import com.mosque.crm.repository.UserRepository;
import com.mosque.crm.repository.WhatsAppOutboundRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

/**
 * Approving or resending must record what happened to the message, otherwise an admin has no way
 * to tell whether the applicant was actually told about the decision.
 */
@ExtendWith(MockitoExtension.class)
class JoinRequestServiceMessageTrackingTest {

    @Mock private JoinRequestRepository joinRequestRepository;
    @Mock private OrganizationRepository organizationRepository;
    @Mock private PersonRepository personRepository;
    @Mock private UserRepository userRepository;
    @Mock private PasswordResetTokenRepository passwordResetTokenRepository;
    @Mock private UserMemberLinkRepository userMemberLinkRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private EmailService emailService;
    @Mock private ConfigurationService configurationService;
    @Mock private MembershipTermsVersionRepository membershipTermsVersionRepository;
    @Mock private AccountActivationNotifier accountActivationNotifier;
    @Mock private MessageLanguageService messageLanguageService;
    @Mock private UserContactService userContacts;
    @Mock private MessageTemplateService messageTemplateService;
    @Mock private MemberGuideService memberGuideService;
    @Mock private WahaSettingsService wahaSettings;
    @Mock private WhatsAppOutboundRepository whatsAppOutboundRepository;
    @InjectMocks private JoinRequestService service;

    @Test
    void pendingRequestsWithoutOutboxRowsDoNotThrow() {
        JoinRequest first = approvedCandidate();
        first.setStatus(JoinRequest.Status.PENDING.name());
        first.setMessageOutboundId(null);
        JoinRequest second = approvedCandidate();
        second.setId(2L);
        second.setStatus(JoinRequest.Status.PENDING.name());
        second.setMessageOutboundId(null);
        when(joinRequestRepository.findByStatusOrderBySubmittedAtDesc("PENDING"))
                .thenReturn(List.of(first, second));

        List<JoinRequestDTO> result = service.getByStatus("PENDING");

        assertThat(result).hasSize(2);
        assertThat(result).allMatch(dto -> dto.getMessageOutboundId() == null);
    }

    /**
     * The card must follow the outbox row: a row the dispatcher already sent reads as sent, not as
     * queued, and carries its WhatsApp receipt.
     */
    @Test
    void aSentOutboxRowOverridesTheQueuedStatus() {
        JoinRequest request = approvedCandidate();
        request.setStatus(JoinRequest.Status.APPROVED.name());
        request.setMessageChannel(JoinRequest.MessageChannel.WHATSAPP);
        request.setMessageStatus(JoinRequest.MessageStatus.QUEUED);
        request.setMessageOutboundId(77L);
        WhatsAppOutboundMessage row = new WhatsAppOutboundMessage();
        row.setId(77L);
        row.setStatus(WhatsAppOutboundMessage.Status.SENT);
        row.setAck(WhatsAppOutboundMessage.Ack.DEVICE);
        row.setAckName("DEVICE");
        when(joinRequestRepository.findById(1L)).thenReturn(Optional.of(request));
        when(whatsAppOutboundRepository.findById(77L)).thenReturn(Optional.of(row));

        JoinRequestDTO dto = service.getById(1L);

        assertThat(dto.getMessageStatus()).isEqualTo(JoinRequest.MessageStatus.SENT);
        assertThat(dto.getMessageAck()).isEqualTo(WhatsAppOutboundMessage.Ack.DEVICE);
        assertThat(dto.getMessageAckName()).isEqualTo("DEVICE");
    }

    @Test
    void aFailedOutboxRowReadsAsNotSentWithItsError() {
        JoinRequest request = approvedCandidate();
        request.setStatus(JoinRequest.Status.APPROVED.name());
        request.setMessageChannel(JoinRequest.MessageChannel.WHATSAPP);
        request.setMessageStatus(JoinRequest.MessageStatus.QUEUED);
        request.setMessageOutboundId(77L);
        WhatsAppOutboundMessage row = new WhatsAppOutboundMessage();
        row.setId(77L);
        row.setStatus(WhatsAppOutboundMessage.Status.FAILED);
        row.setLastError("WAHA sendFile failed with HTTP 500");
        when(joinRequestRepository.findById(1L)).thenReturn(Optional.of(request));
        when(whatsAppOutboundRepository.findById(77L)).thenReturn(Optional.of(row));

        JoinRequestDTO dto = service.getById(1L);

        assertThat(dto.getMessageStatus()).isEqualTo(JoinRequest.MessageStatus.NOT_SENT);
        assertThat(dto.getMessageError()).contains("HTTP 500");
    }

    /**
     * A number typed without a country code is corrected against the tenant's default country
     * code and pushed to the request, the member record and the account in one go.
     */
    @Test
    void correctingThePhoneUpdatesRequestMemberAndAccount() {
        JoinRequest request = approvedCandidate();
        request.setPhone("0 12 345 678");
        request.setPersonId(5L);
        Person person = new Person();
        person.setId(5L);
        User user = new User();
        user.setId(12L);
        user.setUsername("member@example.com");
        when(joinRequestRepository.findById(1L)).thenReturn(Optional.of(request));
        when(personRepository.findById(5L)).thenReturn(Optional.of(person));
        when(userRepository.findByUsername("member@example.com")).thenReturn(Optional.of(user));
        WahaProperties settings = new WahaProperties();
        settings.setDefaultCountryCode("597");
        when(wahaSettings.effective()).thenReturn(settings);
        JoinRequestContactDTO dto = new JoinRequestContactDTO();
        dto.setEmail("member@example.com");
        dto.setPhone("0 887 7600");

        service.updateContact(1L, dto, "admin");

        assertThat(request.getPhone()).isEqualTo("+5978877600");
        assertThat(person.getPhone()).isEqualTo("+5978877600");
        verify(userContacts).setPhone(user, "+5978877600");
        verify(userContacts).setEmail(user, "member@example.com");
    }

    /**
     * When the account was created with the phone number as its login, replacing the number must
     * move the username too — otherwise the member signs in with a number that no longer exists.
     */
    @Test
    void replacingTheNumberAlsoMovesAPhoneBasedLogin() {
        JoinRequest request = approvedCandidate();
        request.setEmail(null);
        request.setPhone("+5978877600");
        when(joinRequestRepository.findById(1L)).thenReturn(Optional.of(request));
        User user = new User();
        user.setId(12L);
        user.setUsername("+5978877600");
        when(userRepository.findByUsername("+5978877600")).thenReturn(Optional.of(user));
        WahaProperties settings = new WahaProperties();
        settings.setDefaultCountryCode("597");
        when(wahaSettings.effective()).thenReturn(settings);
        JoinRequestContactDTO dto = new JoinRequestContactDTO();
        dto.setPhone("+5977001234");

        service.updateContact(1L, dto, "admin");

        assertThat(request.getPhone()).isEqualTo("+5977001234");
        assertThat(user.getUsername()).isEqualTo("+5977001234");
        verify(userContacts).validateUsername("+5977001234", 12L);
    }

    @Test
    void aNumberWithoutAnyContactIsRejected() {
        JoinRequest request = approvedCandidate();
        when(joinRequestRepository.findById(1L)).thenReturn(Optional.of(request));

        assertThatThrownBy(() -> service.updateContact(1L, new JoinRequestContactDTO(), "admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("email address or a phone number");
    }

    @Test
    void aLinkOnTheDevelopmentHostIsReportedOnTheRequest() {
        JoinRequest request = approvedCandidate();
        when(joinRequestRepository.findById(1L)).thenReturn(Optional.of(request));
        Organization org = new Organization("Example");
        org.setId(7L);
        org.setHandle("example");
        when(organizationRepository.findById(7L)).thenReturn(Optional.of(org));
        // The unconfigured defaults: http on the local development host.
        when(configurationService.getFrontendProtocol()).thenReturn("http");
        when(configurationService.getFrontendBaseDomain()).thenReturn("lvh.me:3002");
        when(messageLanguageService.resolve(anyLong(), eq(7L))).thenReturn("en");
        User user = new User();
        user.setId(12L);
        user.setUsername("member@example.com");
        user.setOrganizationId(7L);
        when(userRepository.findByUsername("member@example.com")).thenReturn(Optional.of(user));
        MessageTemplateService.DeliveryResult delivery = new MessageTemplateService.DeliveryResult();
        delivery.setEmailSent(true);
        when(messageTemplateService.dispatch(anyString(), any(), anyString(), anyString(), any(), any(), any()))
                .thenReturn(delivery);

        service.approve(1L, "admin");

        assertThat(request.getMessageError()).contains("development host");
    }

    @Test
    void approvalRecordsTheQueuedWhatsAppMessage() {
        JoinRequest request = approvedCandidate();
        stubCommon(request);
        MessageTemplateService.DeliveryResult delivery = new MessageTemplateService.DeliveryResult();
        delivery.setWhatsappQueued(true);
        delivery.setWhatsappMessageId(99L);
        when(messageTemplateService.dispatch(eq(MessageTemplateDefinitions.JOIN_REQUEST_APPROVED), any(), anyString(),
                anyString(), any(), any(), any())).thenReturn(delivery);

        service.approve(1L, "admin");

        assertThat(request.getStatus()).isEqualTo(JoinRequest.Status.APPROVED.name());
        assertThat(request.getMessageChannel()).isEqualTo(JoinRequest.MessageChannel.WHATSAPP);
        assertThat(request.getMessageStatus()).isEqualTo(JoinRequest.MessageStatus.QUEUED);
        assertThat(request.getMessageOutboundId()).isEqualTo(99L);
        assertThat(request.getMessageError()).isNull();
        assertThat(request.getMessageAt()).isNotNull();
    }

    @Test
    void approvalRecordsWhyNothingWasSent() {
        JoinRequest request = approvedCandidate();
        stubCommon(request);
        MessageTemplateService.DeliveryResult delivery = new MessageTemplateService.DeliveryResult();
        delivery.setFailureReason("Recipient opted out of WhatsApp");
        when(messageTemplateService.dispatch(eq(MessageTemplateDefinitions.JOIN_REQUEST_APPROVED), any(), anyString(),
                anyString(), any(), any(), any())).thenReturn(delivery);
        when(accountActivationNotifier.deliver(any(), any(), anyString(), anyString(), eq(false), anyString(),
                anyLong(), eq(MessageTemplateDefinitions.JOIN_REQUEST_APPROVED)))
                .thenReturn(AccountActivationNotifier.Channel.MANUAL);

        service.approve(1L, "admin");

        assertThat(request.getMessageStatus()).isEqualTo(JoinRequest.MessageStatus.NOT_SENT);
        assertThat(request.getMessageChannel()).isNull();
        assertThat(request.getMessageError()).contains("Recipient opted out of WhatsApp");
    }

    @Test
    void approvalRecordsTheEmailWhenTheMailServiceAcceptedIt() {
        JoinRequest request = approvedCandidate();
        stubCommon(request);
        MessageTemplateService.DeliveryResult delivery = new MessageTemplateService.DeliveryResult();
        delivery.setEmailSent(true);
        when(messageTemplateService.dispatch(eq(MessageTemplateDefinitions.JOIN_REQUEST_APPROVED), any(), anyString(),
                anyString(), any(), any(), any())).thenReturn(delivery);

        service.approve(1L, "admin");

        assertThat(request.getMessageChannel()).isEqualTo(JoinRequest.MessageChannel.EMAIL);
        assertThat(request.getMessageStatus()).isEqualTo(JoinRequest.MessageStatus.SENT);
    }

    @Test
    void resendingOverwritesTheRecordedOutcome() {
        JoinRequest request = approvedCandidate();
        request.setStatus(JoinRequest.Status.APPROVED.name());
        request.setMessageStatus(JoinRequest.MessageStatus.NOT_SENT);
        stubCommon(request);
        MessageTemplateService.DeliveryResult delivery = new MessageTemplateService.DeliveryResult();
        delivery.setWhatsappQueued(true);
        delivery.setWhatsappMessageId(123L);
        when(messageTemplateService.dispatch(anyString(), any(), anyString(), anyString(), any(), any(), any()))
                .thenReturn(delivery);

        service.resendDecisionMessage(1L, "admin");

        assertThat(request.getMessageStatus()).isEqualTo(JoinRequest.MessageStatus.QUEUED);
        assertThat(request.getMessageOutboundId()).isEqualTo(123L);
    }

    private Organization stubCommon(JoinRequest request) {
        Organization org = new Organization("Example");
        org.setId(7L);
        org.setHandle("example");
        when(joinRequestRepository.findById(1L)).thenReturn(Optional.of(request));
        when(organizationRepository.findById(7L)).thenReturn(Optional.of(org));
        when(configurationService.getFrontendProtocol()).thenReturn("https");
        when(configurationService.getFrontendBaseDomain()).thenReturn("example.test");
        when(messageLanguageService.resolve(anyLong(), eq(7L))).thenReturn("en");
        User user = new User();
        user.setId(12L);
        user.setUsername("member@example.com");
        user.setOrganizationId(org.getId());
        when(userRepository.findByUsername("member@example.com")).thenReturn(Optional.of(user));
        return org;
    }

    private JoinRequest approvedCandidate() {
        JoinRequest request = new JoinRequest();
        request.setId(1L);
        request.setOrganizationId(7L);
        request.setStatus(JoinRequest.Status.PENDING.name());
        request.setFirstName("Member");
        request.setLastName("Example");
        request.setEmail("member@example.com");
        request.setPhone("+5971234567");
        // Already linked, so approving does not have to create the person and the user.
        request.setPersonId(5L);
        return request;
    }
}

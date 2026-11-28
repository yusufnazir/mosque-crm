package com.mosque.crm.service;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.mosque.crm.entity.JoinRequest;
import com.mosque.crm.entity.Organization;
import com.mosque.crm.entity.User;
import com.mosque.crm.repository.JoinRequestRepository;
import com.mosque.crm.repository.MembershipTermsVersionRepository;
import com.mosque.crm.repository.OrganizationRepository;
import com.mosque.crm.repository.PasswordResetTokenRepository;
import com.mosque.crm.repository.PersonRepository;
import com.mosque.crm.repository.RoleRepository;
import com.mosque.crm.repository.UserMemberLinkRepository;
import com.mosque.crm.repository.UserRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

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
    @InjectMocks private JoinRequestService service;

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

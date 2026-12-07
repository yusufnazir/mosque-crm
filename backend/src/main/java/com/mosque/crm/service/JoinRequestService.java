package com.mosque.crm.service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mosque.crm.dto.JoinRequestContactDTO;
import com.mosque.crm.dto.JoinRequestCreateDTO;
import com.mosque.crm.dto.JoinRequestDTO;
import com.mosque.crm.entity.JoinRequest;
import com.mosque.crm.entity.MembershipTermsVersion;
import com.mosque.crm.entity.Organization;
import com.mosque.crm.entity.PasswordResetToken;
import com.mosque.crm.entity.Person;
import com.mosque.crm.entity.Role;
import com.mosque.crm.entity.User;
import com.mosque.crm.entity.UserMemberLink;
import com.mosque.crm.multitenancy.TenantContext;
import com.mosque.crm.repository.JoinRequestRepository;
import com.mosque.crm.repository.MembershipTermsVersionRepository;
import com.mosque.crm.repository.OrganizationRepository;
import com.mosque.crm.repository.PasswordResetTokenRepository;
import com.mosque.crm.repository.PersonRepository;
import com.mosque.crm.repository.RoleRepository;
import com.mosque.crm.repository.UserMemberLinkRepository;
import com.mosque.crm.repository.UserRepository;
import com.mosque.crm.repository.WhatsAppOutboundRepository;
import com.mosque.crm.util.PhoneUtils;

@Service
@Transactional
public class JoinRequestService {

    private static final Logger log = LoggerFactory.getLogger(JoinRequestService.class);
    private static final int APPROVAL_TOKEN_HOURS = ActivationLinkService.ACTIVATION_TOKEN_TTL_DAYS * 24;

    private final JoinRequestRepository joinRequestRepository;
    private final OrganizationRepository organizationRepository;
    private final PersonRepository personRepository;
    private final UserRepository userRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final UserMemberLinkRepository userMemberLinkRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final ConfigurationService configurationService;
    private final MembershipTermsVersionRepository membershipTermsVersionRepository;
    private final AccountActivationNotifier accountActivationNotifier;
    private final MessageLanguageService messageLanguageService;
    private final UserContactService userContacts;
    private final MessageTemplateService messageTemplateService;
    private final MemberGuideService memberGuideService;
    private final WahaSettingsService wahaSettings;
    private final WhatsAppOutboundRepository whatsAppOutboundRepository;

    public JoinRequestService(
            JoinRequestRepository joinRequestRepository,
            OrganizationRepository organizationRepository,
            PersonRepository personRepository,
            UserRepository userRepository,
            PasswordResetTokenRepository passwordResetTokenRepository,
            UserMemberLinkRepository userMemberLinkRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder,
            EmailService emailService,
            ConfigurationService configurationService,
            MembershipTermsVersionRepository membershipTermsVersionRepository,
            AccountActivationNotifier accountActivationNotifier,
            MessageLanguageService messageLanguageService,
            UserContactService userContacts,
            MessageTemplateService messageTemplateService,
            MemberGuideService memberGuideService,
            WahaSettingsService wahaSettings,
            WhatsAppOutboundRepository whatsAppOutboundRepository) {
        this.joinRequestRepository = joinRequestRepository;
        this.organizationRepository = organizationRepository;
        this.personRepository = personRepository;
        this.userRepository = userRepository;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.userMemberLinkRepository = userMemberLinkRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailService = emailService;
        this.configurationService = configurationService;
        this.membershipTermsVersionRepository = membershipTermsVersionRepository;
        this.accountActivationNotifier = accountActivationNotifier;
        this.messageLanguageService = messageLanguageService;
        this.userContacts = userContacts;
        this.messageTemplateService = messageTemplateService;
        this.memberGuideService = memberGuideService;
        this.wahaSettings = wahaSettings;
        this.whatsAppOutboundRepository = whatsAppOutboundRepository;
    }

    /**
     * Public endpoint — no tenant context. Looks up org by handle.
     */
    public JoinRequestDTO apply(JoinRequestCreateDTO dto) {
        Organization org = organizationRepository.findByHandle(dto.getOrgHandle())
                .orElseThrow(() -> new IllegalArgumentException("Organization not found: " + dto.getOrgHandle()));

        String normalizedEmail = normalizeEmail(dto.getEmail());
        String normalizedPhone = normalizePhone(dto.getPhone());

        // Either an email address or a phone number is needed — it becomes the login.
        if (normalizedEmail == null && normalizedPhone == null) {
            throw new IllegalArgumentException("Please provide either an email address or a phone number.");
        }

        if (normalizedEmail != null) {
            if (joinRequestRepository.existsByEmailIgnoreCaseAndOrganizationId(normalizedEmail, org.getId())) {
                throw new IllegalStateException("This email already has a registration request in this organization.");
            }

            if (userRepository.existsByEmailIgnoreCaseAndOrganizationId(normalizedEmail, org.getId())) {
                throw new IllegalStateException("This email is already registered in this organization.");
            }
        } else if (joinRequestRepository.existsByPhoneAndOrganizationId(normalizedPhone, org.getId())) {
            throw new IllegalStateException("This phone number already has a registration request in this organization.");
        }

        Optional<MembershipTermsVersion> activeTerms = membershipTermsVersionRepository
                .findFirstByOrganizationIdAndActiveTrueOrderByVersionNumberDesc(org.getId());
        if (activeTerms.isPresent()) {
            Long acceptedTermsVersionId = dto.getAcceptedTermsVersionId();
            if (acceptedTermsVersionId == null || !acceptedTermsVersionId.equals(activeTerms.get().getId())) {
                throw new IllegalStateException("You must accept the latest membership terms before signing up.");
            }
        }

        JoinRequest request = new JoinRequest();
        request.setOrganizationId(org.getId());
        request.setStatus(JoinRequest.Status.PENDING.name());
        request.setFirstName(dto.getFirstName());
        request.setLastName(dto.getLastName());
        request.setEmail(normalizedEmail);
        request.setPhone(normalizedPhone);
        request.setGender(dto.getGender());
        request.setDateOfBirth(dto.getDateOfBirth());
        request.setAddress(dto.getAddress());
        request.setCity(dto.getCity());
        request.setCountry(dto.getCountry());
        request.setPostalCode(dto.getPostalCode());
        request.setIdNumber(dto.getIdNumber());
        request.setSubmittedAt(LocalDateTime.now());
        if (activeTerms.isPresent()) {
            MembershipTermsVersion termsVersion = activeTerms.get();
            request.setTermsVersionId(termsVersion.getId());
            request.setTermsVersionNumber(termsVersion.getVersionNumber());
            request.setTermsTitle(termsVersion.getTitle());
            request.setTermsAcceptedAt(LocalDateTime.now());
        }

        JoinRequest saved = joinRequestRepository.save(request);

        // Notify the registrant (only possible when an email address was supplied)
        if (normalizedEmail != null) {
            try {
                String appName = configurationService.getAppName();
                emailService.sendJoinRequestReceivedEmail(normalizedEmail, dto.getFirstName(), org.getName(), appName,
                        messageLanguageService.organizationLanguage(org.getId()));
            } catch (Exception e) {
                log.warn("Failed to send join request received email: {}", e.getMessage());
            }
        }

        // Notify all org admins
        try {
            String adminUrl = buildOrgUrl(org.getHandle(), "/member-requests");
            String appName = configurationService.getAppName();
            String requesterName = dto.getFirstName() + " " + dto.getLastName();
            String requesterContact = normalizedEmail != null ? normalizedEmail : normalizedPhone;
            List<User> admins = userRepository.findAdminUsersWithEmail(org.getId());
            if (admins.isEmpty()) {
                log.warn("No admin recipients with email found for organization {}. Join request id={}", org.getId(), saved.getId());
            }
            for (User admin : admins) {
                try {
                    emailService.sendJoinRequestAdminNotification(
                            admin.getEmail(), requesterName, requesterContact,
                            org.getName(), appName, adminUrl,
                            messageLanguageService.resolve(admin.getId(), org.getId()));
                } catch (Exception e) {
                    log.warn("Failed to send admin notification to {}: {}", admin.getEmail(), e.getMessage());
                }
            }
        } catch (Exception e) {
            log.warn("Failed to send admin notifications: {}", e.getMessage());
        }

        return toDTO(saved);
    }

    /**
     * Normalizes an email address. Returns {@code null} when no email was supplied —
     * applicants may register with only a phone number.
     */
    private String normalizeEmail(String email) {
        if (email == null) {
            return null;
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        return normalized.isEmpty() ? null : normalized;
    }

    /**
     * Normalizes a phone number. Values sent by the registration form are already in
     * E.164 format ({@code +<country><number>}); anything else is kept as typed so the admin
     * can still see what the applicant entered.
     */
    private String normalizePhone(String phone) {
        if (phone == null) {
            return null;
        }
        String trimmed = phone.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.startsWith("+")) {
            String digits = trimmed.substring(1).replaceAll("[^0-9]", "");
            return digits.isEmpty() ? null : "+" + digits;
        }
        return trimmed;
    }

    /**
     * Login identifier for the member account: the email address when present,
     * otherwise the phone number.
     */
    private String resolveLoginIdentifier(JoinRequest request) {
        String email = normalizeEmail(request.getEmail());
        if (email != null) {
            return email;
        }
        String phone = normalizePhone(request.getPhone());
        if (phone == null) {
            throw new IllegalStateException(
                    "This application has no email address or phone number, so a member account cannot be created.");
        }
        return phone;
    }

    public List<JoinRequestDTO> getAll() {
        return toDTOs(joinRequestRepository.findAllByOrderBySubmittedAtDesc());
    }

    public List<JoinRequestDTO> getByStatus(String status) {
        return toDTOs(joinRequestRepository.findByStatusOrderBySubmittedAtDesc(status));
    }

    public long getPendingCount() {
        return joinRequestRepository.countByStatus(JoinRequest.Status.PENDING.name());
    }

    public JoinRequestDTO getById(Long id) {
        JoinRequest request = joinRequestRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Join request not found: " + id));
        return toDTO(request);
    }

    /**
     * Admin — delete a join request record.
     *
     * Note: If the request was already approved and created a user/person,
     * deleting the request does NOT delete those linked records.
     */
    public void delete(Long id) {
        JoinRequest request = joinRequestRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Join request not found: " + id));

        if (JoinRequest.Status.APPROVED.name().equals(request.getStatus())) {
            throw new IllegalStateException("Approved join requests cannot be deleted.");
        }

        joinRequestRepository.delete(request);
    }

    public JoinRequestDTO approve(Long id, String reviewedBy) {
        JoinRequest request = joinRequestRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Join request not found: " + id));

        if (!JoinRequest.Status.PENDING.name().equals(request.getStatus())) {
            throw new IllegalStateException("Join request is not in PENDING status");
        }

        String token = UUID.randomUUID().toString();
        request.setApprovalToken(token);
        request.setTokenExpiresAt(LocalDateTime.now().plusHours(APPROVAL_TOKEN_HOURS));
        request.setStatus(JoinRequest.Status.APPROVED.name());
        request.setReviewedAt(LocalDateTime.now());
        request.setReviewedBy(reviewedBy);

        Organization org = organizationRepository.findById(request.getOrganizationId())
            .orElseThrow(() -> new IllegalArgumentException("Organization not found"));

        // Login identifier is the email address, or the phone number when no email was given.
        String loginIdentifier = resolveLoginIdentifier(request);

        // Create person + user immediately when approved
        if (request.getPersonId() == null) {
            Person savedPerson = createPersonFromRequest(request, org);
            User user = createMemberUserFromRequest(request, org, loginIdentifier);
            createUserMemberLink(org, user, savedPerson);
            request.setPersonId(savedPerson.getId());
        }

        joinRequestRepository.save(request);

        User user = userRepository.findByUsername(loginIdentifier)
            .orElseThrow(() -> new IllegalStateException("Approved member user not found"));
        String activationUrl = issueActivationLink(user, org);
        String language = messageLanguageService.resolve(user.getId(), org.getId());

        sendApprovalMessage(request, org, loginIdentifier, language, activationUrl);

        JoinRequestDTO dto = toDTO(request);
        if (normalizeEmail(request.getEmail()) == null) {
            // No email on file — hand the set-password link back to the admin.
            dto.setActivationUrl(activationUrl);
        }
        return dto;
    }

    /**
     * Re-sends the message that announced the decision (approval or rejection) and records the new
     * outcome on the request. An approved member gets a fresh set-password link, so resending is
     * always safe even when the original one has expired.
     *
     * @param requestedBy the admin who asked for the resend, for the audit log
     * @return the request with its refreshed message tracking
     */
    public JoinRequestDTO resendDecisionMessage(Long id, String requestedBy) {
        JoinRequest request = joinRequestRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Join request not found: " + id));

        if (JoinRequest.Status.PENDING.name().equals(request.getStatus())) {
            throw new IllegalStateException("Approve or reject the request before resending its message");
        }

        Organization org = organizationRepository.findById(request.getOrganizationId())
            .orElseThrow(() -> new IllegalArgumentException("Organization not found"));
        String displayName = displayNameOf(request);
        String language;
        String activationUrl = null;

        if (JoinRequest.Status.APPROVED.name().equals(request.getStatus())) {
            User user = userRepository.findByUsername(resolveLoginIdentifier(request))
                    .orElseThrow(() -> new IllegalStateException("Approved member user not found"));
            language = messageLanguageService.resolve(user.getId(), org.getId());
            activationUrl = issueActivationLink(user, org);
            sendApprovalMessage(request, org, resolveLoginIdentifier(request), language, activationUrl);
        } else {
            language = messageLanguageService.organizationLanguage(org.getId());
            sendRejectionMessage(request, org, language, displayName);
        }

        log.info("Decision message for join request {} resent by {}", request.getId(),
                requestedBy == null || requestedBy.isBlank() ? "an administrator" : requestedBy);

        JoinRequestDTO dto = toDTO(request);
        if (activationUrl != null && normalizeEmail(request.getEmail()) == null) {
            dto.setActivationUrl(activationUrl);
        }
        return dto;
    }

    /**
     * Corrects the applicant's email address and/or phone number.
     *
     * The number on a request is what the approval message is sent to, so a typo (a national number
     * with the wrong country code being the usual one) has to be fixable without SQL. The same
     * values are pushed to the member record and the account that approval already created, so the
     * member does not end up with two different numbers.
     *
     * @param requestedBy the admin who made the correction, for the audit log
     */
    public JoinRequestDTO updateContact(Long id, JoinRequestContactDTO dto, String requestedBy) {
        JoinRequest request = joinRequestRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Join request not found: " + id));

        String email = normalizeEmail(dto == null ? null : dto.getEmail());
        String phone = toE164(dto == null ? null : dto.getPhone());
        if (email == null && phone == null) {
            throw new IllegalArgumentException("Provide an email address or a phone number.");
        }

        String oldLogin = loginIdentifierOrNull(request);
        String oldPhone = normalizePhone(request.getPhone());

        requireContactAvailable(request, email, phone);

        request.setEmail(email);
        request.setPhone(phone);
        joinRequestRepository.save(request);

        if (request.getPersonId() != null) {
            personRepository.findById(request.getPersonId()).ifPresent(person -> {
                if (email != null) {
                    person.setEmail(email);
                }
                if (phone != null) {
                    person.setPhone(phone);
                }
                personRepository.save(person);
            });
        }

        updateAccountContacts(oldLogin, oldPhone, email, phone);

        log.info("Contact details of join request {} updated by {} (email {}, phone {})", request.getId(),
                requestedBy == null || requestedBy.isBlank() ? "an administrator" : requestedBy,
                email == null ? "unchanged/absent" : email,
                phone == null ? "unchanged/absent" : PhoneUtils.mask(phone));
        return toDTO(request);
    }

    /** Refuses a contact that another request in the same organization already uses. */
    private void requireContactAvailable(JoinRequest request, String email, String phone) {
        if (email != null && !email.equalsIgnoreCase(request.getEmail())
                && joinRequestRepository.existsByEmailIgnoreCaseAndOrganizationId(email, request.getOrganizationId())) {
            throw new IllegalStateException("This email already has a registration request in this organization.");
        }
        if (phone != null && !phone.equals(normalizePhone(request.getPhone()))
                && joinRequestRepository.existsByPhoneAndOrganizationId(phone, request.getOrganizationId())) {
            throw new IllegalStateException("This phone number already has a registration request in this organization.");
        }
    }

    /**
     * Keeps the member account in step with the corrected details. When the account was created
     * with the phone number as its login and that number is being replaced, the username follows —
     * otherwise the member would sign in with a number that no longer exists.
     */
    private void updateAccountContacts(String oldLogin, String oldPhone, String email, String phone) {
        if (oldLogin == null) {
            return;
        }
        userRepository.findByUsername(oldLogin).ifPresent(user -> {
            if (email != null) {
                userContacts.setEmail(user, email);
            }
            if (phone != null) {
                userContacts.setPhone(user, phone);
            }
            boolean phoneWasTheLogin = email == null && oldPhone != null && oldPhone.equals(oldLogin);
            if (phoneWasTheLogin && phone != null && !phone.equals(oldPhone)) {
                userContacts.validateUsername(phone, user.getId());
                user.setUsername(phone);
                log.info("Login of user {} moved from {} to {}", user.getId(),
                        PhoneUtils.mask(oldPhone), PhoneUtils.mask(phone));
            }
            userRepository.save(user);
        });
    }

    /** The request's login identifier, or {@code null} when it has neither an email nor a phone. */
    private String loginIdentifierOrNull(JoinRequest request) {
        String email = normalizeEmail(request.getEmail());
        return email != null ? email : normalizePhone(request.getPhone());
    }

    /** E.164 form of a typed number, using the tenant's default country code; null when unusable. */
    private String toE164(String rawPhone) {
        if (rawPhone == null || rawPhone.isBlank()) {
            return null;
        }
        String phone = PhoneUtils.toE164(rawPhone, wahaSettings.effective().getDefaultCountryCode());
        if (phone == null) {
            throw new IllegalArgumentException("Enter a valid phone number including its country code");
        }
        return phone;
    }

    /**
     * Creates a fresh set-password token for the member and returns the URL that goes into the
     * message. A resend therefore never depends on whether the previous link is still valid.
     */
    private String issueActivationLink(User user, Organization org) {
        String setupToken = UUID.randomUUID().toString();
        passwordResetTokenRepository.save(new PasswordResetToken(user, setupToken,
                LocalDateTime.now().plusDays(ActivationLinkService.ACTIVATION_TOKEN_TTL_DAYS)));
        return buildOrgUrl(org.getHandle(), "/reset-password?token=" + setupToken);
    }

    /**
     * Sends the tenant-configured "membership approved" message (email or WhatsApp) and stores the
     * outcome on the request, so an admin can see whether anything left the application and resend
     * it without reading the log.
     */
    private void sendApprovalMessage(JoinRequest request, Organization org, String loginIdentifier,
                                     String language, String activationUrl) {
        String displayName = displayNameOf(request);
        MessageTemplateService.DeliveryResult delivery = messageTemplateService.dispatch(
                MessageTemplateDefinitions.JOIN_REQUEST_APPROVED,
                org,
                language,
                displayName.isEmpty() ? "applicant" : displayName,
                normalizeEmail(request.getEmail()),
                request.getPhone(),
                buildMessageVariables(request, org, language, activationUrl, null));

        String primaryFailure = delivery.getFailureReason();
        AccountActivationNotifier.Channel fallback = null;
        if (!delivery.isDelivered()) {
            // Nothing went out (no email, email failed, or WhatsApp could not be queued): fall back
            // to the activation-link notifier so the member still hears about the account.
            fallback = accountActivationNotifier.deliver(
                    displayName.isEmpty() ? null : displayName,
                    request.getPhone(),
                    loginIdentifier,
                    activationUrl,
                    false, language, org.getId(),
                    MessageTemplateDefinitions.JOIN_REQUEST_APPROVED);
        }
        String linkWarning = developmentLinkWarning(activationUrl);
        if (linkWarning != null) {
            delivery.setNote(delivery.getNote() == null ? linkWarning : delivery.getNote() + "; " + linkWarning);
        }
        recordDecisionMessage(request, delivery, fallback, primaryFailure);
    }

    /**
     * A link a member cannot open is worse than a message that admits it: on an unconfigured
     * installation the set-password URL is built on the local development host.
     */
    private static String developmentLinkWarning(String url) {
        if (url == null) {
            return null;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        boolean local = lower.contains("://localhost") || lower.contains(".lvh.me") || lower.contains("://127.0.0.1");
        return local
                ? "The set-password link points at a development host — set the platform base domain"
                : null;
    }

    private void sendRejectionMessage(JoinRequest request, Organization org, String language,
                                      String displayName) {
        MessageTemplateService.DeliveryResult delivery;
        try {
            delivery = messageTemplateService.dispatch(
                    MessageTemplateDefinitions.JOIN_REQUEST_REJECTED,
                    org,
                    language,
                    displayName.isEmpty() ? "applicant" : displayName,
                    normalizeEmail(request.getEmail()),
                    request.getPhone(),
                    buildMessageVariables(request, org, language, null, request.getRejectionReason()));
        } catch (Exception e) {
            log.warn("Failed to send rejection message: {}", e.getMessage());
            delivery = new MessageTemplateService.DeliveryResult();
            delivery.setFailureReason(e.getMessage());
        }
        recordDecisionMessage(request, delivery, null, delivery.getFailureReason());
    }

    /**
     * Stores what the decision message became: its channel, its status, the WhatsApp outbox row
     * and the reason when nothing was delivered.
     */
    private void recordDecisionMessage(JoinRequest request, MessageTemplateService.DeliveryResult delivery,
                                       AccountActivationNotifier.Channel fallback, String primaryFailure) {
        String channel;
        String status;
        Long outboundId = delivery.getWhatsappMessageId();
        String error;

        if (delivery.isDelivered()) {
            channel = delivery.isWhatsappQueued() ? JoinRequest.MessageChannel.WHATSAPP : JoinRequest.MessageChannel.EMAIL;
            status = delivery.isWhatsappQueued() ? JoinRequest.MessageStatus.QUEUED : JoinRequest.MessageStatus.SENT;
            // A delivered message can still be incomplete (attachment refused); say so.
            error = delivery.getNote();
        } else if (fallback == AccountActivationNotifier.Channel.WHATSAPP) {
            // The activation-link fallback queued its own WhatsApp message; it does not expose the
            // outbox row here, so the admin follows it up from WhatsApp → Queue.
            channel = JoinRequest.MessageChannel.WHATSAPP;
            status = JoinRequest.MessageStatus.QUEUED;
            error = "Sent as the activation-link fallback (" + describe(primaryFailure) + ")";
        } else if (fallback == AccountActivationNotifier.Channel.EMAIL) {
            channel = JoinRequest.MessageChannel.EMAIL;
            status = JoinRequest.MessageStatus.SENT;
            error = null;
        } else {
            channel = null;
            status = JoinRequest.MessageStatus.NOT_SENT;
            error = describe(primaryFailure) + (fallback == AccountActivationNotifier.Channel.MANUAL
                    ? "; the activation-link fallback could not be queued either"
                    : "");
        }

        request.setMessageChannel(channel);
        request.setMessageStatus(status);
        request.setMessageOutboundId(outboundId);
        request.setMessageError(truncate(error, 1000));
        request.setMessageAt(LocalDateTime.now());
        joinRequestRepository.save(request);
    }

    private static String describe(String failureReason) {
        return failureReason == null || failureReason.isBlank() ? "nothing was sent" : failureReason;
    }

    private static String truncate(String value, int max) {
        return value == null ? null : value.substring(0, Math.min(value.length(), max));
    }

    private static String displayNameOf(JoinRequest request) {
        return ((request.getFirstName() == null ? "" : request.getFirstName().trim()) + " "
                + (request.getLastName() == null ? "" : request.getLastName().trim())).trim();
    }

    private Person createPersonFromRequest(JoinRequest request, Organization org) {
        Person person = new Person();
        person.setOrganizationId(org.getId());
        person.setFirstName(request.getFirstName());
        person.setLastName(request.getLastName());
        person.setEmail(request.getEmail());
        person.setPhone(request.getPhone());
        person.setGender(request.getGender());
        person.setDateOfBirth(request.getDateOfBirth());
        person.setAddress(request.getAddress());
        person.setCity(request.getCity());
        person.setCountry(request.getCountry());
        person.setPostalCode(request.getPostalCode());
        person.setIdNumber(request.getIdNumber());
        return personRepository.save(person);
    }

    private User createMemberUserFromRequest(JoinRequest request, Organization org, String loginIdentifier) {
        String username = loginIdentifier;
        User existing = userRepository.findByUsername(username).orElse(null);
        if (existing != null) {
            if (existing.getOrganizationId() == null || !existing.getOrganizationId().equals(org.getId())) {
                throw new IllegalStateException(
                        "This email or phone number is already used by an account in another organization.");
            }
            return existing;
        }

        User user = new User();
        user.setUsername(username);
        userContacts.initializeMemberContacts(user, request.getEmail(), request.getPhone());
        user.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
        user.setMustChangePassword(true);
        user.setAccountEnabled(true);
        user.setOrganizationId(org.getId());
        user.setSelectedOrganizationId(org.getId());

        // Member accounts from join requests are always MEMBER only.
        Role memberRole = roleRepository.findByNameAndOrganizationId("MEMBER", org.getId())
                .orElseGet(() -> roleRepository.findByNameAndOrganizationIdIsNull("MEMBER")
                        .orElseThrow(() -> new IllegalStateException("MEMBER role not found")));
        Set<Role> roles = new HashSet<>();
        roles.add(memberRole);
        user.setRoles(roles);

        return userRepository.save(user);
    }

    private void createUserMemberLink(Organization org, User user, Person person) {
        UserMemberLink link = new UserMemberLink();
        link.setOrganizationId(org.getId());
        link.setUser(user);
        link.setPerson(person);
        userMemberLinkRepository.save(link);
    }

    public JoinRequestDTO reject(Long id, String rejectionReason, String reviewedBy) {
        JoinRequest request = joinRequestRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Join request not found: " + id));

        if (!JoinRequest.Status.PENDING.name().equals(request.getStatus())) {
            throw new IllegalStateException("Join request is not in PENDING status");
        }

        request.setStatus(JoinRequest.Status.REJECTED.name());
        request.setRejectionReason(rejectionReason);
        request.setReviewedAt(LocalDateTime.now());
        request.setReviewedBy(reviewedBy);

        joinRequestRepository.save(request);

        // Tenant-configured "membership rejected" message (email or WhatsApp)
        Organization org = organizationRepository.findById(request.getOrganizationId())
                .orElseThrow(() -> new IllegalArgumentException("Organization not found"));
        sendRejectionMessage(request, org, messageLanguageService.organizationLanguage(org.getId()),
                displayNameOf(request));

        return toDTO(request);
    }

    /**
     * Public — validates approval token and returns basic info for the completion form.
     * Uses native query to bypass Hibernate @Filter.
     */
    @Transactional(readOnly = true)
    public JoinRequestDTO validateToken(String token) {
        JoinRequest request = joinRequestRepository.findByApprovalTokenNative(token)
                .orElseThrow(() -> new IllegalArgumentException("Invalid or expired token"));

        if (!JoinRequest.Status.APPROVED.name().equals(request.getStatus())) {
            throw new IllegalStateException("Token is not for an approved request");
        }
        if (request.getTokenExpiresAt() != null && request.getTokenExpiresAt().isBefore(LocalDateTime.now())) {
            throw new IllegalStateException("Token has expired");
        }

        return toDTO(request);
    }

    /**
     * Public — completes registration: creates Person, User, UserMemberLink.
     * Returns the org handle so the frontend can redirect to the correct subdomain.
     */
    public String completeRegistration(String token, String password) {
        JoinRequest request = joinRequestRepository.findByApprovalTokenNative(token)
                .orElseThrow(() -> new IllegalArgumentException("Invalid or expired token"));

        if (!JoinRequest.Status.APPROVED.name().equals(request.getStatus())) {
            throw new IllegalStateException("Token is not valid");
        }
        if (request.getTokenExpiresAt() != null && request.getTokenExpiresAt().isBefore(LocalDateTime.now())) {
            throw new IllegalStateException("Token has expired");
        }
        if (request.getPersonId() != null) {
            throw new IllegalStateException("Registration already completed");
        }

        Organization org = organizationRepository.findById(request.getOrganizationId())
                .orElseThrow(() -> new IllegalArgumentException("Organization not found"));

        // Create Person
        Person person = new Person();
        person.setOrganizationId(org.getId());
        person.setFirstName(request.getFirstName());
        person.setLastName(request.getLastName());
        person.setEmail(request.getEmail());
        person.setPhone(request.getPhone());
        person.setGender(request.getGender());
        person.setDateOfBirth(request.getDateOfBirth());
        person.setAddress(request.getAddress());
        person.setCity(request.getCity());
        person.setCountry(request.getCountry());
        person.setPostalCode(request.getPostalCode());
        person.setIdNumber(request.getIdNumber());
        Person savedPerson = personRepository.save(person);

        // Create User (username = email address, or phone number when no email was given)
        String username = resolveLoginIdentifier(request);
        User user = userRepository.findByUsername(username).orElse(null);
        if (user == null) {
            user = new User();
            user.setUsername(username);
            userContacts.initializeMemberContacts(user, request.getEmail(), request.getPhone());
            user.setPassword(passwordEncoder.encode(password));
            user.setAccountEnabled(true);
            user.setOrganizationId(org.getId());
            user.setSelectedOrganizationId(org.getId());

            // Assign MEMBER role
            Role memberRole = roleRepository.findByNameAndOrganizationId("MEMBER", org.getId())
                    .orElseGet(() -> roleRepository.findByNameAndOrganizationIdIsNull("MEMBER")
                            .orElseThrow(() -> new IllegalStateException("MEMBER role not found")));
            Set<Role> roles = new HashSet<>();
            roles.add(memberRole);
            user.setRoles(roles);

            userRepository.save(user);
        }

        // Create UserMemberLink
        UserMemberLink link = new UserMemberLink();
        link.setOrganizationId(org.getId());
        link.setUser(user);
        link.setPerson(savedPerson);
        userMemberLinkRepository.save(link);

        // Mark join request as completed
        request.setPersonId(savedPerson.getId());
        // Invalidate token
        request.setApprovalToken(null);
        joinRequestRepository.save(request);

        return org.getHandle();
    }

    /**
     * Send a membership invitation email to the given address for the current tenant.
     */
    public void sendInvite(String email) {
        Long orgId = TenantContext.getCurrentOrganizationId();
        if (orgId == null) {
            throw new IllegalStateException("No organization context found.");
        }
        Organization org = organizationRepository.findById(orgId)
                .orElseThrow(() -> new IllegalArgumentException("Organization not found"));
        String encodedEmail;
        try {
            encodedEmail = java.net.URLEncoder.encode(email, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception ex) {
            encodedEmail = email;
        }
        String registrationUrl = buildOrgUrl(org.getHandle(), "/register-member?email=" + encodedEmail);
        String appName = configurationService.getAppName();
        Long recipientId = userRepository.findByEmailIgnoreCaseAndOrganizationId(email, orgId)
                .map(User::getId).orElse(null);
        emailService.sendMemberInviteEmail(email, org.getName(), appName, registrationUrl,
                messageLanguageService.resolve(recipientId, orgId));
    }

    private String buildOrgUrl(String orgHandle, String path) {
        String protocol = configurationService.getFrontendProtocol();
        String baseDomain = configurationService.getFrontendBaseDomain();
        return protocol + "://" + orgHandle + "." + baseDomain + path;
    }

    /**
     * Placeholder values available to the "membership request" message templates.
     */
    private Map<String, String> buildMessageVariables(JoinRequest request, Organization organization,
                                                      String language, String activationUrl, String rejectionReason) {
        Map<String, String> variables = new LinkedHashMap<>();
        String firstName = request.getFirstName() == null ? "" : request.getFirstName().trim();
        String lastName = request.getLastName() == null ? "" : request.getLastName().trim();
        variables.put("person.firstName", firstName);
        variables.put("person.lastName", lastName);
        variables.put("person.fullName", (firstName + " " + lastName).trim());
        variables.put("person.email", request.getEmail() == null ? "" : request.getEmail().trim());
        variables.put("person.phone", request.getPhone() == null ? "" : request.getPhone().trim());
        variables.put("request.submittedAt", request.getSubmittedAt() == null
                ? ""
                : request.getSubmittedAt().format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)));
        if (activationUrl != null) {
            variables.put("activation.url", activationUrl);
        }
        if (organization != null) {
            variables.put("member.guide.url", memberGuideService.publicUrl(organization, language));
        }
        variables.put("rejection.reason", rejectionReason == null ? "" : rejectionReason.trim());
        return variables;
    }

    private JoinRequestDTO toDTO(JoinRequest r) {
        return toDTO(r, outboundMessageFor(r));
    }

    /** The stored outcome is only the starting point: the outbox row knows what happened next. */
    private com.mosque.crm.entity.WhatsAppOutboundMessage outboundMessageFor(JoinRequest r) {
        Long outboundId = r.getMessageOutboundId();
        return outboundId == null ? null : whatsAppOutboundRepository.findById(outboundId).orElse(null);
    }

    private List<JoinRequestDTO> toDTOs(List<JoinRequest> requests) {
        List<Long> outboundIds = requests.stream()
                .map(JoinRequest::getMessageOutboundId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        Map<Long, com.mosque.crm.entity.WhatsAppOutboundMessage> rows = outboundIds.isEmpty()
                ? Map.of()
                : whatsAppOutboundRepository.findAllById(outboundIds).stream()
                        .collect(Collectors.toMap(com.mosque.crm.entity.WhatsAppOutboundMessage::getId, row -> row));
        return requests.stream()
                .map(request -> toDTO(request,
                        request.getMessageOutboundId() == null
                                ? null
                                : rows.get(request.getMessageOutboundId())))
                .collect(Collectors.toList());
    }

    /**
     * Fills the DTO with the request plus — when it went out over WhatsApp — the current state of
     * that outbox row, so a queued message stops looking queued once it was sent, failed or was
     * cancelled.
     */
    private JoinRequestDTO toDTO(JoinRequest r, com.mosque.crm.entity.WhatsAppOutboundMessage outbound) {
        JoinRequestDTO dto = new JoinRequestDTO();
        dto.setId(r.getId());
        dto.setOrganizationId(r.getOrganizationId());
        dto.setStatus(r.getStatus());
        dto.setFirstName(r.getFirstName());
        dto.setLastName(r.getLastName());
        dto.setEmail(r.getEmail());
        dto.setPhone(r.getPhone());
        dto.setGender(r.getGender());
        dto.setDateOfBirth(r.getDateOfBirth());
        dto.setAddress(r.getAddress());
        dto.setCity(r.getCity());
        dto.setCountry(r.getCountry());
        dto.setPostalCode(r.getPostalCode());
        dto.setIdNumber(r.getIdNumber());
        dto.setReviewedAt(r.getReviewedAt());
        dto.setReviewedBy(r.getReviewedBy());
        dto.setRejectionReason(r.getRejectionReason());
        dto.setPersonId(r.getPersonId());
        dto.setSubmittedAt(r.getSubmittedAt());
        dto.setTermsVersionId(r.getTermsVersionId());
        dto.setTermsVersionNumber(r.getTermsVersionNumber());
        dto.setTermsTitle(r.getTermsTitle());
        dto.setTermsAcceptedAt(r.getTermsAcceptedAt());
        dto.setMessageChannel(r.getMessageChannel());
        dto.setMessageStatus(r.getMessageStatus());
        dto.setMessageOutboundId(r.getMessageOutboundId());
        dto.setMessageError(r.getMessageError());
        dto.setMessageAt(r.getMessageAt());
        applyOutboundState(dto, outbound);
        return dto;
    }

    /**
     * Replaces the recorded outcome with the outbox row's current state.
     *
     * The recorded status is the outcome of queueing; the row keeps changing afterwards (the
     * dispatcher sends it, a WAHA error fails it, an admin cancels it), so showing the stored value
     * would leave a delivered message marked "queued" forever.
     */
    private void applyOutboundState(JoinRequestDTO dto,
                                    com.mosque.crm.entity.WhatsAppOutboundMessage outbound) {
        if (outbound == null) {
            return;
        }
        String status = outbound.getStatus();
        if (com.mosque.crm.entity.WhatsAppOutboundMessage.Status.SENT.equals(status)) {
            dto.setMessageStatus(JoinRequest.MessageStatus.SENT);
        } else if (com.mosque.crm.entity.WhatsAppOutboundMessage.Status.FAILED.equals(status)
                || com.mosque.crm.entity.WhatsAppOutboundMessage.Status.CANCELLED.equals(status)
                || com.mosque.crm.entity.WhatsAppOutboundMessage.Status.SKIPPED.equals(status)) {
            dto.setMessageStatus(JoinRequest.MessageStatus.NOT_SENT);
            if (outbound.getLastError() != null && !outbound.getLastError().isBlank()) {
                dto.setMessageError(outbound.getLastError());
            }
        } else {
            dto.setMessageStatus(JoinRequest.MessageStatus.QUEUED);
        }
        dto.setMessageAck(outbound.getAck());
        dto.setMessageAckName(outbound.getAckName());
    }
}

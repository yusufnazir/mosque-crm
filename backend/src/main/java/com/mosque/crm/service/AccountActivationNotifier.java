package com.mosque.crm.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.mosque.crm.dto.EmailAttachment;
import com.mosque.crm.dto.WhatsAppEnqueueRequest;
import com.mosque.crm.dto.WhatsAppEnqueueResultDTO;
import com.mosque.crm.dto.WhatsAppSkippedRecipientDTO;
import com.mosque.crm.entity.Organization;
import com.mosque.crm.entity.Person;
import com.mosque.crm.entity.User;
import com.mosque.crm.entity.WhatsAppChannel;
import com.mosque.crm.entity.WhatsAppOutboundMessage;
import com.mosque.crm.enums.AccountDeliveryChannel;
import com.mosque.crm.repository.OrganizationRepository;
import com.mosque.crm.util.PhoneUtils;
import com.mosque.crm.waha.WahaClient;
import com.mosque.crm.waha.WahaSessionStatus;

/**
 * Delivers an account activation / set-password link to a member who has no usable email address.
 *
 * Email stays the first choice — the caller sends it and reports whether it was attempted. When
 * it was not (or could not be), this service queues the same link as a WhatsApp message so the
 * new member still hears about their account, subject to the normal queue, caps and quiet hours.
 *
 * Every outcome is logged with the member's name and the number as stored, including the ones
 * that could not be delivered, so an admin can fix a broken phone number instead of guessing.
 */
@Service
public class AccountActivationNotifier {

    private static final Logger log = LoggerFactory.getLogger(AccountActivationNotifier.class);

    /** How the activation link reached the member. */
    public enum Channel {
        /** An email was handed to the mail service by the caller. */
        EMAIL,
        /** Queued on the WhatsApp outbox (the dispatcher sends it when the queue allows). */
        WHATSAPP,
        /** Nothing could be sent; the link has been logged for the admin to share manually. */
        MANUAL
    }

    private final WhatsAppOutboundService outboundService;
    private final WahaClient wahaClient;
    private final WahaSettingsService wahaSettings;
    private final WhatsAppChannelService channelService;
    private final OrganizationRepository organizationRepository;
    private final EmailService emailService;
    private final ConfigurationService configurationService;
    private final MessageLanguageService messageLanguageService;
    private final MemberGuideService memberGuideService;
    private final MessageTemplateService messageTemplateService;

    public AccountActivationNotifier(WhatsAppOutboundService outboundService,
                                     WahaClient wahaClient,
                                     WahaSettingsService wahaSettings,
                                     WhatsAppChannelService channelService,
                                     OrganizationRepository organizationRepository,
                                     EmailService emailService,
                                     ConfigurationService configurationService,
                                     MessageLanguageService messageLanguageService,
                                     MemberGuideService memberGuideService,
                                     MessageTemplateService messageTemplateService) {
        this.outboundService = outboundService;
        this.wahaClient = wahaClient;
        this.wahaSettings = wahaSettings;
        this.channelService = channelService;
        this.organizationRepository = organizationRepository;
        this.emailService = emailService;
        this.configurationService = configurationService;
        this.messageLanguageService = messageLanguageService;
        this.memberGuideService = memberGuideService;
        this.messageTemplateService = messageTemplateService;
    }

    public Channel deliverWelcome(Person person, User user, String setupToken, String rawPhone) {
        return deliverWelcome(person, user, setupToken, rawPhone, AccountDeliveryChannel.EMAIL, true, false);
    }

    public Channel deliverWelcome(Person person, User user, String setupToken, String rawPhone,
                                  AccountDeliveryChannel preferredChannel) {
        return deliverWelcome(person, user, setupToken, rawPhone, preferredChannel, true, false);
    }

    /**
     * Delivers the welcome / set-password link, trying the preferred channel first and carrying
     * only the documents the administrator selected.
     *
     * <p>{@link AccountDeliveryChannel#EMAIL} keeps the historical behaviour: an accepted email wins,
     * WhatsApp is the fallback. {@link AccountDeliveryChannel#WHATSAPP} queues the link on WhatsApp
     * first and only falls back to email when the member has a usable address and WhatsApp could
     * not be used — so the link is never silently lost.</p>
     *
     * <p>The selected documents that actually exist travel with the message: as separate PDFs on
     * email, merged into one document on WhatsApp. A selected document that cannot be rendered is
     * left out rather than announced.</p>
     *
     * @param attachGuide attach the member guide when it can be rendered
     * @param attachTerms attach the active membership terms when there is one
     */
    public Channel deliverWelcome(Person person, User user, String setupToken, String rawPhone,
                                  AccountDeliveryChannel preferredChannel,
                                  boolean attachGuide, boolean attachTerms) {
        String language = messageLanguageService.resolve(user.getId(), user.getOrganizationId());
        String name = ((person.getFirstName() == null ? "" : person.getFirstName()) + " "
                + (person.getLastName() == null ? "" : person.getLastName())).trim();
        String activationUrl = configurationService.getAppBaseUrl() + "/reset-password?token=" + setupToken;
        boolean hasEmail = user.getEmail() != null && !user.getEmail().isBlank();
        Organization organization = user.getOrganizationId() == null ? null
                : organizationRepository.findById(user.getOrganizationId()).orElse(null);
        // Only documents that really exist are announced in the message.
        List<EmailAttachment> documents = messageTemplateService.documentsFor(organization, language,
                attachGuide, attachTerms);
        boolean guideAttached = documents.stream()
                .anyMatch(document -> memberGuideService.filename(language).equals(document.getFilename()));
        boolean termsAttached = !documents.isEmpty() && documents.size() > (guideAttached ? 1 : 0);
        EmailAttachment whatsAppDocument = documents.isEmpty() ? null
                : messageTemplateService.whatsAppDocument(documents, language);
        Map<String, String> variables = variables(person, name, user.getUsername(), activationUrl, language,
                guideAttached, termsAttached);
        if (preferredChannel == AccountDeliveryChannel.WHATSAPP) {
            DeliveryAttempt whatsapp = attemptWhatsApp(name, rawPhone, user.getUsername(), activationUrl,
                    organization, whatsAppDocument, language, variables);
            if (whatsapp.channel() == Channel.WHATSAPP) {
                return Channel.WHATSAPP;
            }
            boolean emailed = hasEmail && sendWelcomeEmail(user, person, organization, language, activationUrl,
                    documents, guideAttached, termsAttached, variables);
            if (emailed) {
                return Channel.EMAIL;
            }
            String who = name.isBlank() ? "member without a name" : name;
            logManual(who, whatsapp.reason() == null ? "email could not be sent" : whatsapp.reason(),
                    user.getUsername(), activationUrl);
            return Channel.MANUAL;
        }
        boolean emailed = hasEmail && sendWelcomeEmail(user, person, organization, language, activationUrl,
                documents, guideAttached, termsAttached, variables);
        if (emailed) {
            return Channel.EMAIL;
        }
        DeliveryAttempt whatsapp = attemptWhatsApp(name, rawPhone, user.getUsername(), activationUrl,
                organization, whatsAppDocument, language, variables);
        if (whatsapp.channel() == Channel.WHATSAPP) {
            return Channel.WHATSAPP;
        }
        String who = name.isBlank() ? "member without a name" : name;
        logManual(who, whatsapp.reason(), user.getUsername(), activationUrl);
        return Channel.MANUAL;
    }

    /**
     * Sends the welcome email from the tenant's "Member account created — email" template.
     * Returns false when email is unavailable, the template is switched off, or the mail
     * service did not accept the message, so the caller falls back to WhatsApp.
     */
    private boolean sendWelcomeEmail(User user, Person person, Organization organization, String language,
                                     String activationUrl, List<EmailAttachment> documents,
                                     boolean guideAttached, boolean termsAttached,
                                     Map<String, String> variables) {
        if (user.getEmail() == null || user.getEmail().isBlank()) {
            return false;
        }
        if (!messageTemplateService.isActive(MessageTemplateDefinitions.ACCOUNT_CREATED_EMAIL,
                organization, language)) {
            return false;
        }
        MessageTemplateService.RenderedEmail rendered = messageTemplateService.renderEmail(
                MessageTemplateDefinitions.ACCOUNT_CREATED_EMAIL, organization, language, variables);
        return emailService.sendTemplateEmail(user.getEmail(), rendered.subject(), rendered.html(), documents).sent();
    }

    /**
     * Delivers the activation link, WhatsApp-only.
     *
     * @param personName    member name, used in the message and in the log
     * @param rawPhone      the number exactly as stored on the member (may be null / invalid)
     * @param username      the login the member must use, shown in the message
     * @param activationUrl full set-password URL (already includes the token)
     * @param emailAttempted {@code true} when the caller already sent (or handed over) an email
     * @return which channel was used
     */
    public Channel deliver(String personName, String rawPhone, String username,
                           String activationUrl, boolean emailAttempted, String language, Long organizationId) {
        return deliver(personName, rawPhone, username, activationUrl, emailAttempted, language, organizationId,
                null);
    }

    /**
     * Same as the seven-argument variant, but the document that travels with the link is taken
     * from the given message template — so a member who never receives the approval email still
     * gets the guide and, when the tenant selected them, the membership terms.
     *
     * @param documentTemplateKey template whose attachment(s) should be delivered, or {@code null}
     *                            for the member guide only
     */
    public Channel deliver(String personName, String rawPhone, String username,
                           String activationUrl, boolean emailAttempted, String language, Long organizationId,
                           String documentTemplateKey) {
        if (emailAttempted) {
            return Channel.EMAIL;
        }

        String who = personName == null || personName.isBlank() ? "member without a name" : personName;
        Organization organization = organizationId == null ? null
                : organizationRepository.findById(organizationId).orElse(null);
        EmailAttachment document = organization == null ? null
                : documentTemplateKey == null
                        ? memberGuideService.attachment(organization, language)
                        : messageTemplateService.whatsAppDocumentFor(documentTemplateKey, organization, language);
        boolean withGuide = document != null;
        boolean withTerms = document != null
                && !document.getFilename().equals(memberGuideService.filename(language));
        Map<String, String> variables = variables(null, personName, username, activationUrl, language,
                withGuide, withTerms);
        DeliveryAttempt attempt = attemptWhatsApp(who, rawPhone, username, activationUrl,
                organization, document, language, variables);
        if (attempt.channel() == Channel.WHATSAPP) {
            return Channel.WHATSAPP;
        }
        logManual(who, attempt.reason(), username, activationUrl);
        return Channel.MANUAL;
    }

    /**
     * Attempts the WhatsApp delivery only. Queueing problems are logged with their warning level,
     * but the manual-share WARN line is left to the caller so a successful email fallback does not
     * also claim the link was lost.
     *
     * @param organization   receiver organization (may be {@code null}; used for the message text)
     * @param document       the single document WhatsApp may carry, or {@code null}
     * @param withGuide      whether the message should announce the member guide
     * @param withTerms      whether the message should announce the membership terms
     */
    private DeliveryAttempt attemptWhatsApp(String who, String rawPhone, String username,
                                            String activationUrl, Organization organization,
                                            EmailAttachment document, String language,
                                            Map<String, String> variables) {
        String phone = normalizePhone(rawPhone);

        if (phone == null) {
            String why = rawPhone == null || rawPhone.isBlank()
                    ? "no phone number on file"
                    : "the phone number '" + rawPhone + "' is not a valid international number";
            return new DeliveryAttempt(Channel.MANUAL, why);
        }

        if (!wahaClient.isConfigured()) {
            return new DeliveryAttempt(Channel.MANUAL, "WhatsApp is not configured on this installation");
        }

        WhatsAppChannel channel;
        try {
            channel = channelService.requireChannel(null, WhatsAppChannelService.FLOW_NOTIFICATIONS);
        } catch (IllegalArgumentException e) {
            return new DeliveryAttempt(Channel.MANUAL, e.getMessage());
        }

        try {
            if (!messageTemplateService.isActive(MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP,
                    organization, language)) {
                return new DeliveryAttempt(Channel.MANUAL,
                        "the WhatsApp account-created message template is disabled for this organization");
            }
            String body = messageTemplateService.renderWhatsAppBody(
                    MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP, organization, language, variables);

            WhatsAppEnqueueRequest request = new WhatsAppEnqueueRequest();
            request.setRecipientType("CUSTOM");
            request.setPhones(List.of(phone));
            request.setChannelId(channel.getId());
            request.setProfile(WhatsAppOutboundMessage.Profile.CONVERSATION);
            request.setDefaultCountryCode(wahaSettings.effective().getDefaultCountryCode());
            request.setTemplate(body);
            request.setActivationUrl(activationUrl);
            request.setAccountUsername(username);
            request.setAccountLanguage(language);
            if (document != null) {
                request.setMediaFilename(document.getFilename());
                request.setMediaMimetype(document.getContentType());
                request.setMediaBase64(document.getBase64Content());
            }

            WhatsAppEnqueueResultDTO result = outboundService.enqueue(request, null);
            if (result.getQueued() > 0) {
                WahaSessionStatus status = wahaClient.status(channel.getWahaSession());
                if (!status.isWorking()) {
                    log.warn("Activation link for {} queued on WhatsApp via channel '{}' ({}), but that session is {} — it will be sent once the number is connected",
                            who, channel.getLabel(), channel.getWahaSession(), status);
                } else {
                    log.info("Activation link for {} queued on WhatsApp via channel '{}' ({})",
                            who, channel.getLabel(), PhoneUtils.mask(phone));
                }
                return new DeliveryAttempt(Channel.WHATSAPP, null);
            }

            String reason = result.getSkipped().isEmpty()
                    ? "the number could not be queued"
                    : skippedReason(result.getSkipped().get(0));
            return new DeliveryAttempt(Channel.MANUAL, "WhatsApp could not be used: " + reason);
        } catch (Exception e) {
            log.error("Failed to queue the activation link for {} on WhatsApp: {}", who, e.getMessage(), e);
            return new DeliveryAttempt(Channel.MANUAL, "queueing the WhatsApp message failed");
        }
    }

    /** Outcome of a WhatsApp-only attempt; {@code reason} explains a {@link Channel#MANUAL} result. */
    private record DeliveryAttempt(Channel channel, String reason) {
    }

    private String skippedReason(WhatsAppSkippedRecipientDTO skipped) {
        if (WhatsAppSkippedRecipientDTO.Reason.NO_PHONE.equals(skipped.getReason())) {
            return "no phone number on file";
        }
        if (WhatsAppSkippedRecipientDTO.Reason.INVALID_FORMAT.equals(skipped.getReason())) {
            return "the number is not a valid international number";
        }
        if (WhatsAppSkippedRecipientDTO.Reason.OPT_OUT.equals(skipped.getReason())) {
            return "this member opted out of WhatsApp messages";
        }
        if (WhatsAppSkippedRecipientDTO.Reason.ALREADY_QUEUED.equals(skipped.getReason())) {
            return "another message for this number is already queued";
        }
        return "the number was skipped (" + skipped.getReason() + ")";
    }

    /** E.164 form of a stored number (using the configured default country code), or {@code null}. */
    public String normalizePhone(String rawPhone) {
        return PhoneUtils.toE164(rawPhone, wahaSettings.effective().getDefaultCountryCode());
    }

    /** Never lose the link: one WARN line an admin can copy out of the log. */
    private void logManual(String who, String why, String username, String activationUrl) {
        log.warn("Activation link for {} could not be delivered ({}) — share it manually. Username: {} | Link: {}",
                who, why, username, activationUrl);
    }

    /**
     * Placeholder values for both account-created templates. {@code person} may be {@code null}
     * (the join-request fallback only knows the name); the name is then split from {@code personName}.
     */
    static Map<String, String> variables(Person person, String personName, String username,
                                         String activationUrl, String language,
                                         boolean guideAttached, boolean termsAttached) {
        Map<String, String> values = new LinkedHashMap<>();
        String fullName = person != null
                ? ((safe(person.getFirstName()) + " " + safe(person.getLastName())).trim())
                : safe(personName);
        String firstName = person != null ? safe(person.getFirstName()) : firstWord(personName);
        values.put("person.firstName", firstName);
        values.put("person.lastName", person != null ? safe(person.getLastName()) : "");
        values.put("person.fullName", fullName);
        values.put("person.email", person != null ? safe(person.getEmail()) : "");
        values.put("person.phone", person != null ? safe(person.getPhone()) : "");
        values.put("account.username", safe(username));
        values.put("activation.url", safe(activationUrl));
        values.put("documents.note", documentsNote(language, guideAttached, termsAttached));
        return values;
    }

    /** The attachment sentence the account message appends when documents travel with it. */
    static String documentsNote(String language, boolean guideAttached, boolean termsAttached) {
        boolean dutch = "nl".equals(language);
        if (guideAttached && termsAttached) {
            return dutch
                    ? "\n\nIn de bijlage vindt u de ledenhandleiding en de lidmaatschapsvoorwaarden."
                    : "\n\nThe member guide and the membership terms are attached.";
        }
        if (guideAttached) {
            return dutch
                    ? "\n\nIn de bijlage vindt u de ledenhandleiding."
                    : "\n\nThe member guide is attached.";
        }
        if (termsAttached) {
            return dutch
                    ? "\n\nIn de bijlage vindt u de lidmaatschapsvoorwaarden."
                    : "\n\nThe membership terms are attached.";
        }
        return "";
    }

    private static String firstWord(String value) {
        String trimmed = safe(value).trim();
        int space = trimmed.indexOf(' ');
        return space < 0 ? trimmed : trimmed.substring(0, space);
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}

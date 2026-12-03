package com.mosque.crm.service;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mosque.crm.dto.EmailAttachment;
import com.mosque.crm.dto.MessageTemplateDTO;
import com.mosque.crm.dto.MessageTemplatePlaceholderDTO;
import com.mosque.crm.dto.MessageTemplatePreviewDTO;
import com.mosque.crm.dto.MessageTemplatePreviewResultDTO;
import com.mosque.crm.dto.MessageTemplateTestRequestDTO;
import com.mosque.crm.dto.MessageTemplateTestResultDTO;
import com.mosque.crm.dto.MessageTemplateUpdateDTO;
import com.mosque.crm.dto.WhatsAppEnqueueRequest;
import com.mosque.crm.dto.WhatsAppEnqueueResultDTO;
import com.mosque.crm.dto.WhatsAppSkippedRecipientDTO;
import com.mosque.crm.entity.MembershipTermsVersion;
import com.mosque.crm.entity.Organization;
import com.mosque.crm.entity.OrganizationMessageTemplate;
import com.mosque.crm.entity.WhatsAppChannel;
import com.mosque.crm.entity.WhatsAppOutboundMessage;
import com.mosque.crm.multitenancy.TenantContext;
import com.mosque.crm.repository.MembershipTermsVersionRepository;
import com.mosque.crm.repository.OrganizationMessageTemplateRepository;
import com.mosque.crm.repository.OrganizationRepository;
import com.mosque.crm.util.PhoneUtils;

/**
 * Organization message templates: tenants edit the text of transactional notifications
 * (currently the membership approve/reject messages) per language and choose whether the
 * message leaves as an email or as a WhatsApp message.
 *
 * Only customisations are stored; everything else resolves to the shipped defaults in
 * {@link MessageTemplateDefinitions}.
 */
@Service
@Transactional
public class MessageTemplateService {

    private static final Logger log = LoggerFactory.getLogger(MessageTemplateService.class);

    private static final Pattern PLACEHOLDER_PATTERN =
            Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_.]+)\\s*}}");

    private static final String COLOR_PRIMARY = "#047857";
    private static final String COLOR_TEXT = "#1C1917";
    private static final String COLOR_MUTED = "#6B7280";
    private static final String COLOR_BG = "#FAFAF9";

    private final OrganizationMessageTemplateRepository templateRepository;
    private final OrganizationRepository organizationRepository;
    private final MembershipTermsVersionRepository membershipTermsVersionRepository;
    private final MembershipTermsService membershipTermsService;
    private final ConfigurationService configurationService;
    private final EmailService emailService;
    private final TermsDocumentService termsDocumentService;
    private final MemberGuideService memberGuideService;
    private final PdfMergeService pdfMergeService;
    private final WhatsAppOutboundService whatsAppOutboundService;
    private final WhatsAppChannelService whatsAppChannelService;
    private final WahaSettingsService wahaSettingsService;

    public MessageTemplateService(OrganizationMessageTemplateRepository templateRepository,
                                  OrganizationRepository organizationRepository,
                                  MembershipTermsVersionRepository membershipTermsVersionRepository,
                                  MembershipTermsService membershipTermsService,
                                  ConfigurationService configurationService,
                                  EmailService emailService,
                                  TermsDocumentService termsDocumentService,
                                  MemberGuideService memberGuideService,
                                  PdfMergeService pdfMergeService,
                                  WhatsAppOutboundService whatsAppOutboundService,
                                  WhatsAppChannelService whatsAppChannelService,
                                  WahaSettingsService wahaSettingsService) {
        this.templateRepository = templateRepository;
        this.organizationRepository = organizationRepository;
        this.membershipTermsVersionRepository = membershipTermsVersionRepository;
        this.membershipTermsService = membershipTermsService;
        this.configurationService = configurationService;
        this.emailService = emailService;
        this.termsDocumentService = termsDocumentService;
        this.memberGuideService = memberGuideService;
        this.pdfMergeService = pdfMergeService;
        this.whatsAppOutboundService = whatsAppOutboundService;
        this.whatsAppChannelService = whatsAppChannelService;
        this.wahaSettingsService = wahaSettingsService;
    }

    // ==================== Read ====================

    @Transactional(readOnly = true)
    public List<MessageTemplateDTO> listForCurrentTenant() {
        Long organizationId = requireOrganizationId();
        Organization organization = getOrganization(organizationId);
        Map<String, OrganizationMessageTemplate> overrides = templateRepository
                .findByOrganizationIdOrderByTemplateKeyAscLanguageAsc(organizationId)
                .stream()
                .collect(Collectors.toMap(this::overrideKey, template -> template, (a, b) -> a));

        List<MessageTemplateDTO> result = new ArrayList<>();
        for (MessageTemplateDefinition definition : MessageTemplateDefinitions.all()) {
            for (String language : MessageTemplateDefinitions.supportedLanguages()) {
                String key = definition.getKey() + "|" + language;
                result.add(toDTO(definition, language, overrides.get(key), organization));
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    public MessageTemplateDTO getForCurrentTenant(String templateKey, String language) {
        Long organizationId = requireOrganizationId();
        Organization organization = getOrganization(organizationId);
        MessageTemplateDefinition definition = requireDefinition(templateKey);
        String lang = normalizeLanguage(language);
        OrganizationMessageTemplate override = templateRepository
                .findByOrganizationIdAndTemplateKeyAndLanguage(organizationId, definition.getKey(), lang)
                .orElse(null);
        return toDTO(definition, lang, override, organization);
    }

    @Transactional(readOnly = true)
    public List<MessageTemplatePlaceholderDTO> placeholders(String templateKey) {
        Long organizationId = TenantContext.getCurrentOrganizationId();
        Organization organization = organizationId == null ? null : getOrganization(organizationId);
        return placeholders(templateKey, organization);
    }

    private List<MessageTemplatePlaceholderDTO> placeholders(String templateKey, Organization organization) {
        MessageTemplateDefinition definition = requireDefinition(templateKey);
        Map<String, String> samples = buildSampleValues(organization);
        List<MessageTemplatePlaceholderDTO> items = new ArrayList<>();
        for (String code : definition.getPlaceholderCodes()) {
            String value = samples.get(code);
            items.add(new MessageTemplatePlaceholderDTO(
                    code, value != null ? value : MessageTemplateDefinitions.sampleValue(code)));
        }
        return items;
    }

    /**
     * Sample values for the editor, the preview and the test send: the tenant's own
     * organization details plus a realistic (but unusable) activation link for that tenant.
     */
    private Map<String, String> buildSampleValues(Organization organization) {
        Map<String, String> values = buildVariables(organization);
        values.put("activation.url", sampleActivationUrl(organization));
        values.put("member.guide.url", memberGuideService.publicUrl(organization, MemberGuideService.LANGUAGE_EN));
        return values;
    }

    /**
     * The link a real applicant would receive for this tenant, with a harmless placeholder
     * token, so previews and test messages never show a link that could actually be used.
     */
    private String sampleActivationUrl(Organization organization) {
        String path = "/reset-password?token=preview-sample";
        String handle = organization == null ? "" : safe(organization.getHandle());
        if (handle.isEmpty()) {
            String base = safe(configurationService.getAppBaseUrl());
            while (base.endsWith("/")) {
                base = base.substring(0, base.length() - 1);
            }
            return base + path;
        }
        return configurationService.getFrontendProtocol() + "://" + handle + "."
                + configurationService.getFrontendBaseDomain() + path;
    }

    public List<String> supportedLanguages() {
        return MessageTemplateDefinitions.supportedLanguages();
    }

    // ==================== Write ====================

    public MessageTemplateDTO updateForCurrentTenant(String templateKey, String language, MessageTemplateUpdateDTO dto) {
        Long organizationId = requireOrganizationId();
        Organization organization = getOrganization(organizationId);
        MessageTemplateDefinition definition = requireDefinition(templateKey);
        String lang = normalizeLanguage(language);

        String channel = resolveChannel(definition, dto != null ? dto.getChannel() : null);
        String body = dto != null ? trimToNull(dto.getBody()) : null;
        if (body == null) {
            throw new IllegalArgumentException("The message body cannot be empty.");
        }
        String subject = dto != null ? trimToNull(dto.getSubject()) : null;
        if (OrganizationMessageTemplate.CHANNEL_EMAIL.equals(channel) && subject == null) {
            // An email without a subject would be rejected by most mail clients; use the default.
            subject = definition.defaultSubject(lang);
        }
        boolean attachTerms = definition.isSupportsTermsAttachment() && dto != null && dto.isAttachTerms();
        boolean active = dto == null || dto.isActive();

        // Saving the shipped defaults back means "no customisation": drop the override so a
        // future change to the default text is picked up automatically.
        boolean equalsDefault = channel.equalsIgnoreCase(definition.getDefaultChannel())
                && normalizeBody(body).equals(normalizeBody(definition.defaultBody(channel, lang)))
                && normalizeSubject(subject, channel).equals(
                        normalizeSubject(definition.defaultSubject(lang), channel))
                && !attachTerms
                && active;

        OrganizationMessageTemplate template = templateRepository
                .findByOrganizationIdAndTemplateKeyAndLanguage(organizationId, definition.getKey(), lang)
                .orElse(null);

        if (equalsDefault) {
            if (template != null) {
                templateRepository.delete(template);
            }
            return toDTO(definition, lang, null, organization);
        }

        if (template == null) {
            template = new OrganizationMessageTemplate();
            template.setOrganizationId(organizationId);
            template.setTemplateKey(definition.getKey());
            template.setLanguage(lang);
        }
        template.setChannel(channel);
        template.setSubject(OrganizationMessageTemplate.CHANNEL_EMAIL.equals(channel) ? subject : null);
        template.setBody(body);
        template.setAttachTerms(attachTerms);
        template.setActive(active);

        OrganizationMessageTemplate saved = templateRepository.save(template);
        return toDTO(definition, lang, saved, organization);
    }

    public MessageTemplateDTO resetForCurrentTenant(String templateKey, String language) {
        Long organizationId = requireOrganizationId();
        Organization organization = getOrganization(organizationId);
        MessageTemplateDefinition definition = requireDefinition(templateKey);
        String lang = normalizeLanguage(language);
        templateRepository.deleteByOrganizationIdAndTemplateKeyAndLanguage(organizationId, definition.getKey(), lang);
        return toDTO(definition, lang, null, organization);
    }

    public void resetAllForCurrentTenant(String templateKey) {
        Long organizationId = requireOrganizationId();
        MessageTemplateDefinition definition = requireDefinition(templateKey);
        templateRepository.deleteByOrganizationIdAndTemplateKey(organizationId, definition.getKey());
    }

    // ==================== Preview ====================

    @Transactional(readOnly = true)
    public MessageTemplatePreviewResultDTO preview(String templateKey, MessageTemplatePreviewDTO dto) {
        Long organizationId = requireOrganizationId();
        Organization organization = getOrganization(organizationId);
        MessageTemplateDefinition definition = requireDefinition(templateKey);
        String language = normalizeLanguage(dto != null ? dto.getLanguage() : null);
        String channel = resolveChannel(definition, dto != null ? dto.getChannel() : null);

        String subject = trimToNull(dto != null ? dto.getSubject() : null);
        if (subject == null) {
            subject = definition.defaultSubject(language);
        }
        String body = trimToNull(dto != null ? dto.getBody() : null);
        if (body == null) {
            body = definition.defaultBody(channel, language);
        }

        Map<String, String> values = buildSampleValues(organization);
        for (String code : definition.getPlaceholderCodes()) {
            values.putIfAbsent(code, MessageTemplateDefinitions.sampleValue(code));
        }
        if (dto != null && dto.getVariables() != null) {
            values.putAll(dto.getVariables());
        }

        MessageTemplatePreviewResultDTO result = new MessageTemplatePreviewResultDTO();
        result.setChannel(channel);
        result.setVariables(values);
        result.setBody(render(body, values, true));
        if (OrganizationMessageTemplate.CHANNEL_EMAIL.equals(channel)) {
            result.setSubject(render(subject, values, true));
            boolean showTerms = dto != null && dto.isAttachTerms();
            result.setHtml(buildEmailHtml(organization, result.getBody(), showTerms, language));
        } else {
            boolean dutch = "nl".equals(language);
            // WhatsApp sends one document: the guide, the terms, or both merged into one file.
            String guideFilename = memberGuideFilenameFor(templateKey, language);
            MembershipTermsVersion previewTerms = dto != null && dto.isAttachTerms()
                    ? currentTerms(organization.getId())
                    : null;
            String attachmentName;
            if (guideFilename != null && previewTerms != null) {
                attachmentName = mergedDocumentFilename(language);
            } else if (guideFilename != null) {
                attachmentName = guideFilename;
            } else if (previewTerms != null) {
                attachmentName = termsFilename(language, previewTerms);
            } else {
                attachmentName = null;
            }
            if (attachmentName != null) {
                result.setBody(result.getBody() + "\n\n" + (dutch ? "Bijlage: " : "Attachment: ") + attachmentName);
            } else if (dto != null && dto.isAttachTerms()) {
                result.setBody(result.getBody() + "\n\n"
                        + (dutch ? "Geen actieve voorwaarden gevonden." : "No active terms found."));
            }
        }
        return result;
    }

    // ==================== Resolve + render ====================

    @Transactional(readOnly = true)
    public ResolvedTemplate resolve(String templateKey, Long organizationId, String language) {
        MessageTemplateDefinition definition = requireDefinition(templateKey);
        String lang = normalizeLanguage(language);
        OrganizationMessageTemplate override = organizationId == null ? null
                : templateRepository
                        .findByOrganizationIdAndTemplateKeyAndLanguage(organizationId, definition.getKey(), lang)
                        .orElse(null);

        ResolvedTemplate resolved = new ResolvedTemplate();
        resolved.setKey(definition.getKey());
        resolved.setLanguage(lang);
        if (override == null) {
            resolved.setChannel(definition.getDefaultChannel());
            resolved.setSubject(definition.defaultSubject(lang));
            resolved.setBody(definition.defaultBody(definition.getDefaultChannel(), lang));
            resolved.setAttachTerms(false);
            resolved.setActive(true);
            resolved.setCustomized(false);
        } else {
            String channel = resolveChannel(definition, override.getChannel());
            resolved.setChannel(channel);
            resolved.setSubject(trimToNull(override.getSubject()) != null
                    ? override.getSubject()
                    : definition.defaultSubject(lang));
            resolved.setBody(trimToNull(override.getBody()) != null
                    ? override.getBody()
                    : definition.defaultBody(channel, lang));
            resolved.setAttachTerms(override.isAttachTerms());
            resolved.setActive(override.isActive());
            resolved.setCustomized(true);
        }
        return resolved;
    }

    public Map<String, String> buildVariables(Organization organization) {
        Map<String, String> values = new LinkedHashMap<>();
        if (organization != null) {
            values.put("organization.name", safe(organization.getName()));
            values.put("organization.shortName", safe(organization.getShortName()));
            values.put("organization.address", safe(organization.getAddress()));
            values.put("organization.city", safe(organization.getCity()));
            values.put("organization.country", safe(organization.getCountry()));
            values.put("organization.postalCode", safe(organization.getPostalCode()));
            values.put("organization.phone", safe(organization.getPhone()));
            values.put("organization.email", safe(organization.getEmail()));
            values.put("organization.website", safe(organization.getWebsite()));
        }
        values.put("app.name", safe(configurationService.getAppName()));
        return values;
    }

    /** The text this template produces on WhatsApp (no delivery, no attachments). */
    @Transactional(readOnly = true)
    public String renderWhatsAppBody(String templateKey, Organization organization, String language,
                                     Map<String, String> extras) {
        ResolvedTemplate template = resolve(templateKey, organization == null ? null : organization.getId(), language);
        Map<String, String> values = buildVariables(organization);
        if (extras != null) {
            values.putAll(extras);
        }
        return render(template.getBody(), values, false).trim();
    }

    /** The subject and HTML body this template produces for email (no delivery, no attachments). */
    @Transactional(readOnly = true)
    public RenderedEmail renderEmail(String templateKey, Organization organization, String language,
                                     Map<String, String> extras) {
        ResolvedTemplate template = resolve(templateKey, organization == null ? null : organization.getId(), language);
        Map<String, String> values = buildVariables(organization);
        if (extras != null) {
            values.putAll(extras);
        }
        String subject = render(template.getSubject(), values, false).trim();
        String body = render(template.getBody(), values, false).trim();
        String html = wrapHtml(organization, convertToHtml(body), null, language);
        return new RenderedEmail(subject, html, body);
    }

    /** true when the tenant has not switched this template off. */
    @Transactional(readOnly = true)
    public boolean isActive(String templateKey, Organization organization, String language) {
        return resolve(templateKey, organization == null ? null : organization.getId(), language).isActive();
    }

    /** A rendered email: subject plus the branded HTML body. */
    public record RenderedEmail(String subject, String html, String body) {
    }

    /**
     * Replaces {@code {{placeholders}}}. Unknown placeholders are removed for real messages
     * (a recipient should never see {{...}}) but kept in previews so the editor can spot a typo.
     */
    public String render(String text, Map<String, String> values, boolean keepUnknown) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        Matcher matcher = PLACEHOLDER_PATTERN.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String code = matcher.group(1);
            String value = values == null ? null : values.get(code);
            if (value == null) {
                value = keepUnknown ? matcher.group(0) : "";
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(out);
        return out.toString().replace("\r\n", "\n");
    }

    // ==================== Delivery ====================

    /**
     * Sends a template over the channel its tenant configuration selects.
     *
     * @param recipientName used only in logs
     * @param toEmail       applicant email, may be {@code null}
     * @param toPhone       applicant phone, may be {@code null}
     * @param extras        additional placeholder values (person.*, activation.url, ...)
     */
    public DeliveryResult dispatch(String templateKey, Organization organization, String language,
                                   String recipientName, String toEmail, String toPhone,
                                   Map<String, String> extras) {
        DeliveryResult result = new DeliveryResult();
        try {
            ResolvedTemplate template = resolve(templateKey, organization.getId(), language);
            if (!template.isActive()) {
                result.setFailureReason("The '" + templateKey + "' message template is disabled for this organization");
                log.info("Message template '{}' is disabled for organization {} - nothing sent to {}",
                        templateKey, organization.getId(), recipientName);
                return result;
            }

            Map<String, String> values = buildVariables(organization);
            if (extras != null) {
                values.putAll(extras);
            }

            String body = render(template.getBody(), values, false).trim();

            if (OrganizationMessageTemplate.CHANNEL_WHATSAPP.equals(template.getChannel())) {
                List<EmailAttachment> documents = attachmentsFor(templateKey, organization, language,
                        template.isAttachTerms());
                EmailAttachment document = whatsAppDocument(documents, language);
                if (document == null && expectsMemberGuide(templateKey)) {
                    // The guide is generated from the packaged manual; only a rendering failure
                    // leaves it out, and that must not look like a normal send.
                    result.setNote("Sent without the member guide: it could not be generated");
                    log.error("Message template '{}' carries the member guide but it could not be generated "
                            + "(language '{}')", templateKey, language);
                }
                WhatsAppEnqueue queued = queueWhatsApp(organization, toPhone, body, document);
                result.setWhatsappQueued(queued.queued());
                result.setWhatsappMessageId(queued.messageId());
                if (!result.isWhatsappQueued()) {
                    result.setFailureReason(queued.failureReason());
                    log.info("WhatsApp delivery of '{}' to {} was not possible: {}",
                            templateKey, recipientName, queued.failureReason());
                }
                return result;
            }

            if (toEmail == null || toEmail.isBlank()) {
                result.setFailureReason("No email address on file");
                log.info("Message template '{}' uses email but {} has no email address", templateKey, recipientName);
                return result;
            }

            MembershipTermsVersion terms = template.isAttachTerms() ? currentTerms(organization.getId()) : null;
            String termsHtml = terms != null
                    ? convertToHtml(membershipTermsService.renderContent(termsContent(terms, language), organization))
                    : null;
            String subject = render(template.getSubject(), values, false).trim();
            String html = wrapHtml(organization, convertToHtml(body), termsHtml, language);

            List<EmailAttachment> attachments = attachmentsFor(templateKey, organization, language,
                    template.isAttachTerms());
            if (attachments.isEmpty() && expectsMemberGuide(templateKey)) {
                result.setNote("Sent without the member guide: it could not be generated");
                log.error("Message template '{}' carries the member guide but it could not be generated "
                        + "(language '{}')", templateKey, language);
            }

            EmailService.EmailDelivery email = emailService.sendTemplateEmail(toEmail, subject, html, attachments);
            result.setEmailSent(email.sent());
            if (!email.sent()) {
                result.setFailureReason(email.reason() == null
                        ? "The mail service did not accept the message"
                        : email.reason());
                log.warn("Email delivery of '{}' to {} was not accepted by the mail service", templateKey, recipientName);
            } else if (email.attachmentsDropped()) {
                result.setNote(email.reason());
                log.warn("Email delivery of '{}' to {} went out without its attachment(s): {}",
                        templateKey, recipientName, email.reason());
            }
            return result;
        } catch (Exception e) {
            result.setFailureReason(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            log.error("Failed to dispatch message template '{}' to {}: {}", templateKey, recipientName, e.getMessage(), e);
            return result;
        }
    }

    public String buildEmailHtml(Organization organization, String bodyText, boolean attachTerms, String language) {
        MembershipTermsVersion terms = attachTerms ? currentTerms(organization.getId()) : null;
        String termsHtml = terms != null
                ? convertToHtml(membershipTermsService.renderContent(termsContent(terms, language), organization))
                : null;
        return wrapHtml(organization, convertToHtml(bodyText), termsHtml, language);
    }

    // ==================== Test send ====================

    /**
     * Sends the (possibly unsaved) template to a supplied address/number so an admin can verify
     * that the mail service, the placeholders and the terms attachment really work.
     *
     * Placeholders are filled with the same sample values the editor previews, and the message is
     * marked as a test so a real recipient is never confused.
     */
    public MessageTemplateTestResultDTO sendTest(String templateKey, MessageTemplateTestRequestDTO request) {
        Long organizationId = requireOrganizationId();
        Organization organization = getOrganization(organizationId);
        MessageTemplateDefinition definition = requireDefinition(templateKey);
        String language = normalizeLanguage(request != null ? request.getLanguage() : null);
        String channel = resolveChannel(definition, request != null ? request.getChannel() : null);
        boolean dutch = "nl".equalsIgnoreCase(language);

        MessageTemplateTestResultDTO result = new MessageTemplateTestResultDTO();
        result.setChannel(channel);

        Map<String, String> values = buildSampleValues(organization);
        for (String code : definition.getPlaceholderCodes()) {
            values.putIfAbsent(code, MessageTemplateDefinitions.sampleValue(code));
        }

        String subjectDraft = request != null ? trimToNull(request.getSubject()) : null;
        if (subjectDraft == null) {
            subjectDraft = definition.defaultSubject(language);
        }
        String bodyDraft = request != null ? trimToNull(request.getBody()) : null;
        if (bodyDraft == null) {
            bodyDraft = definition.defaultBody(channel, language);
        }

        String renderedSubject = render(subjectDraft, values, false).trim();
        String renderedBody = render(bodyDraft, values, false).trim();

        if (OrganizationMessageTemplate.CHANNEL_WHATSAPP.equals(channel)) {
            boolean attachRequested = request != null && request.isAttachTerms()
                    && definition.isSupportsTermsAttachment();
            // A test send must show exactly what a real approval delivers: the guide, plus the
            // terms when they are selected — merged into the one document WhatsApp can carry.
            List<EmailAttachment> documents = attachmentsFor(templateKey, organization, language, attachRequested);
            EmailAttachment attachment = whatsAppDocument(documents, language);
            boolean guideAttached = !documents.isEmpty()
                    && MessageTemplateDefinitions.JOIN_REQUEST_APPROVED.equals(templateKey);
            boolean termsAttached = documents.size() > (guideAttached ? 1 : 0);
            MembershipTermsVersion activeTerms = attachRequested ? currentTerms(organization.getId()) : null;
            boolean termsLanguageMissing = termsAttached && activeTerms != null
                    && termsLanguageMissing(activeTerms, language);
            String note = whatsAppAttachmentNote(dutch, guideAttached, termsAttached, attachRequested,
                    termsLanguageMissing);
            return sendWhatsAppTest(request, renderedBody, attachment, note, result, dutch);
        }
        return sendEmailTest(request, organization, definition, language, renderedSubject, renderedBody, result, dutch);
    }

    private MessageTemplateTestResultDTO sendWhatsAppTest(MessageTemplateTestRequestDTO request, String renderedBody,
                                                          EmailAttachment attachment, String attachmentNote,
                                                          MessageTemplateTestResultDTO result, boolean dutch) {
        String rawPhone = request != null ? trimToNull(request.getToPhone()) : null;
        if (rawPhone == null) {
            result.setStatus(MessageTemplateTestResultDTO.STATUS_NO_RECIPIENT);
            result.setMessage(dutch
                    ? "Voer een telefoonnummer in om de test naar te versturen."
                    : "Enter a phone number to send the test to.");
            return result;
        }

        String phone = normalizeWhatsAppPhone(rawPhone);
        if (phone == null) {
            result.setStatus(MessageTemplateTestResultDTO.STATUS_FAILED);
            result.setMessage(dutch
                    ? "Het nummer '" + rawPhone + "' is geen geldig internationaal nummer."
                    : "'" + rawPhone + "' is not a valid international number.");
            return result;
        }
        result.setRecipient(phone);

        String body = (dutch ? "Testbericht - er is geen actie nodig.\n\n" : "Test message - no action required.\n\n")
                + renderedBody;
        String termsNote = attachmentNote == null ? "" : attachmentNote;
        try {
            WhatsAppEnqueueResultDTO enqueued = enqueueWhatsApp(phone, body, attachment);
            if (enqueued.getQueued() > 0) {
                result.setStatus(MessageTemplateTestResultDTO.STATUS_QUEUED);
                result.setDelivered(true);
                result.setMessage((dutch
                        ? "Testbericht in de wachtrij geplaatst voor " + phone + ". De verzender verstuurt het binnen enkele seconden."
                        : "Test message queued for " + phone + ". The dispatcher sends it within a few seconds.") + termsNote);
            } else {
                String reason = enqueued.getSkipped().isEmpty()
                        ? (dutch ? "het bericht kon niet in de wachtrij worden geplaatst"
                                 : "the message could not be queued")
                        : describeSkip(enqueued.getSkipped().get(0), dutch);
                result.setStatus(MessageTemplateTestResultDTO.STATUS_SKIPPED);
                result.setMessage(dutch ? "Niet verstuurd: " + reason + "." : "Not sent: " + reason + ".");
            }
        } catch (Exception e) {
            result.setStatus(MessageTemplateTestResultDTO.STATUS_FAILED);
            result.setMessage(dutch
                    ? "WhatsApp is niet beschikbaar: " + e.getMessage()
                    : "WhatsApp is not available: " + e.getMessage());
        }
        return result;
    }

    private MessageTemplateTestResultDTO sendEmailTest(MessageTemplateTestRequestDTO request, Organization organization,
                                                       MessageTemplateDefinition definition, String language,
                                                       String renderedSubject, String renderedBody,
                                                       MessageTemplateTestResultDTO result, boolean dutch) {
        String toEmail = request != null ? trimToNull(request.getToEmail()) : null;
        if (toEmail == null) {
            result.setStatus(MessageTemplateTestResultDTO.STATUS_NO_RECIPIENT);
            result.setMessage(dutch
                    ? "Voer een e-mailadres in om de test naar te versturen."
                    : "Enter an email address to send the test to.");
            return result;
        }
        result.setRecipient(toEmail);

        String host = configurationService.getMailServerHost();
        if (host == null || host.isBlank()) {
            result.setStatus(MessageTemplateTestResultDTO.STATUS_NOT_CONFIGURED);
            result.setMessage(dutch
                    ? "Er is geen mailserver geconfigureerd, dus er is niets verstuurd."
                    : "No mail server is configured, so nothing was sent.");
            return result;
        }

        boolean attachRequested = request != null && request.isAttachTerms()
                && definition.isSupportsTermsAttachment();
        MembershipTermsVersion terms = attachRequested ? currentTerms(organization.getId()) : null;
        String termsHtml = terms != null
                ? convertToHtml(membershipTermsService.renderContent(termsContent(terms, language), organization))
                : null;

        List<EmailAttachment> attachments = attachmentsFor(definition.getKey(), organization, language, attachRequested);
        boolean guideAttached = !attachments.isEmpty()
                && MessageTemplateDefinitions.JOIN_REQUEST_APPROVED.equals(definition.getKey());

        String html = wrapHtml(organization, testBanner(language) + convertToHtml(renderedBody), termsHtml, language);
        EmailService.EmailDelivery email = emailService.sendTemplateEmail(
                toEmail, "[Test] " + renderedSubject, html, attachments);

        if (!email.sent()) {
            result.setStatus(MessageTemplateTestResultDTO.STATUS_FAILED);
            result.setMessage(dutch
                    ? "De mailservice heeft het bericht niet geaccepteerd. Controleer de mailserverinstellingen en de backend-log."
                    : "The mail service did not accept the message. Check the mail server settings and the backend log.");
            return result;
        }

        result.setStatus(MessageTemplateTestResultDTO.STATUS_SENT);
        result.setDelivered(true);
        StringBuilder message = new StringBuilder(dutch
                ? "Testbericht verzonden naar " + toEmail
                : "Test message sent to " + toEmail);
        if (email.attachmentsDropped()) {
            message.append(dutch
                    ? " — zonder bijlage: de mailservice weigerde de bijlage."
                    : " — without the attachment: the mail service refused it.");
            result.setMessage(message.toString());
            return result;
        }
        if (guideAttached) {
            message.append(dutch
                    ? " met de ledenhandleiding als bijlage"
                    : " with the member guide attached");
            if (terms != null) {
                message.append(dutch
                        ? " en de lidmaatschapsvoorwaarden (v" + terms.getVersionNumber() + ")"
                        : " and the membership terms (v" + terms.getVersionNumber() + ")");
            }
            message.append(".");
            if (terms != null && termsLanguageMissing(terms, language)) {
                message.append(dutch
                        ? " Deze versie heeft geen Nederlandse vertaling; de Engelse tekst is gebruikt."
                        : " This version has no translation for the selected language, so the default text was used.");
            }
        } else if (terms != null) {
            message.append(dutch
                    ? " met de lidmaatschapsvoorwaarden (v" + terms.getVersionNumber() + ") als bijlage."
                    : " with the membership terms (v" + terms.getVersionNumber() + ") attached.");
            if (termsLanguageMissing(terms, language)) {
                message.append(dutch
                        ? " Deze versie heeft geen Nederlandse vertaling; de Engelse tekst is gebruikt."
                        : " This version has no translation for the selected language, so the default text was used.");
            }
        } else if (attachRequested) {
            message.append(dutch
                    ? ". Er is geen actieve versie van de voorwaarden gevonden, dus er is geen bijlage toegevoegd."
                    : ". No active membership terms version was found, so no attachment was added.");
        } else {
            message.append(".");
        }
        result.setMessage(message.toString());
        return result;
    }

    private String describeSkip(WhatsAppSkippedRecipientDTO skipped, boolean dutch) {
        String reason = skipped.getReason();
        if (WhatsAppSkippedRecipientDTO.Reason.NO_PHONE.equals(reason)) {
            return dutch ? "er is geen telefoonnummer opgegeven" : "no phone number was provided";
        }
        if (WhatsAppSkippedRecipientDTO.Reason.INVALID_FORMAT.equals(reason)) {
            return dutch ? "het nummer is geen geldig internationaal nummer" : "the number is not a valid international number";
        }
        if (WhatsAppSkippedRecipientDTO.Reason.OPT_OUT.equals(reason)) {
            return dutch ? "dit nummer heeft zich afgemeld voor WhatsApp-berichten"
                         : "this number opted out of WhatsApp messages";
        }
        if (WhatsAppSkippedRecipientDTO.Reason.ALREADY_QUEUED.equals(reason)) {
            return dutch ? "er staat al een bericht voor dit nummer in de wachtrij"
                         : "another message for this number is already queued";
        }
        return dutch ? "het nummer is overgeslagen (" + reason + ")" : "the number was skipped (" + reason + ")";
    }

    private String testBanner(String language) {
        boolean dutch = "nl".equalsIgnoreCase(language);
        return "<div style=\"background:#FEF3C7;border:1px solid #F59E0B;color:#92400E;font-size:12px;"
                + "line-height:1.5;padding:10px 12px;border-radius:6px;margin-bottom:16px;\">"
                + (dutch ? "Testbericht &ndash; er is geen actie nodig." : "Test message &ndash; no action required.")
                + "</div>";
    }

    // ==================== WhatsApp ====================

    /**
     * Outcome of queueing one WhatsApp message: whether the outbox accepted it, the row it created
     * (when known) and the reason when it did not.
     */
    private record WhatsAppEnqueue(boolean queued, Long messageId, String failureReason) {
    }

    private WhatsAppEnqueue queueWhatsApp(Organization organization, String rawPhone, String body,
                                          EmailAttachment attachment) {
        if (body == null || body.isBlank()) {
            return new WhatsAppEnqueue(false, null, "The message body is empty");
        }
        String phone = normalizeWhatsAppPhone(rawPhone);
        if (phone == null) {
            return new WhatsAppEnqueue(false, null, rawPhone == null || rawPhone.isBlank()
                    ? "No phone number on file"
                    : "The phone number '" + rawPhone + "' is not a valid international number");
        }
        try {
            WhatsAppEnqueueResultDTO enqueued = enqueueWhatsApp(phone, body, attachment);
            if (enqueued.getQueued() > 0) {
                return new WhatsAppEnqueue(true, enqueued.getFirstQueuedMessageId(), null);
            }
            String reason = enqueued.getSkipped().isEmpty()
                    ? "The message could not be queued"
                    : describeSkip(enqueued.getSkipped().get(0), false);
            return new WhatsAppEnqueue(false, null, reason);
        } catch (Exception e) {
            log.warn("Could not queue the WhatsApp message to {}: {}", PhoneUtils.mask(phone), e.getMessage());
            return new WhatsAppEnqueue(false, null, "WhatsApp is not available: " + e.getMessage());
        }
    }

    private String normalizeWhatsAppPhone(String rawPhone) {
        return PhoneUtils.toE164(rawPhone, wahaSettingsService.effective().getDefaultCountryCode());
    }

    private WhatsAppEnqueueResultDTO enqueueWhatsApp(String phone, String body, EmailAttachment attachment) throws Exception {
        WhatsAppChannel channel = whatsAppChannelService.requireChannel(null, WhatsAppChannelService.FLOW_NOTIFICATIONS);
        WhatsAppEnqueueRequest request = new WhatsAppEnqueueRequest();
        request.setRecipientType("CUSTOM");
        request.setPhones(List.of(phone));
        request.setChannelId(channel.getId());
        // Membership decisions are notifications, not replies to a live conversation.
        request.setProfile(WhatsAppOutboundMessage.Profile.COLD);
        request.setDefaultCountryCode(wahaSettingsService.effective().getDefaultCountryCode());
        request.setTemplate(body);
        if (attachment != null) {
            request.setMediaFilename(attachment.getFilename());
            request.setMediaMimetype(attachment.getContentType());
            request.setMediaBase64(attachment.getBase64Content());
        }
        return whatsAppOutboundService.enqueue(request, null);
    }

    // ==================== HTML ====================

    private String wrapHtml(Organization organization, String bodyHtml, String termsHtml, String language) {
        boolean dutch = "nl".equalsIgnoreCase(language);
        String orgName = organization != null && organization.getName() != null
                ? escapeHtml(organization.getName())
                : "";

        StringBuilder footer = new StringBuilder();
        if (organization != null) {
            if (organization.getWebsite() != null && !organization.getWebsite().isBlank()) {
                footer.append("<a href=\"").append(escapeHtml(organization.getWebsite()))
                        .append("\" style=\"color:").append(COLOR_PRIMARY).append(";text-decoration:none;\">")
                        .append(escapeHtml(organization.getWebsite())).append("</a>");
            }
            if (organization.getEmail() != null && !organization.getEmail().isBlank()) {
                if (footer.length() > 0) {
                    footer.append(" &middot; ");
                }
                footer.append(escapeHtml(organization.getEmail()));
            }
        }

        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html><body style=\"margin:0;padding:0;background:")
                .append(COLOR_BG).append(";font-family:Arial,Helvetica,sans-serif;\">")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:")
                .append(COLOR_BG).append(";\"><tr><td align=\"center\" style=\"padding:24px 12px;\">")
                .append("<table role=\"presentation\" width=\"600\" cellpadding=\"0\" cellspacing=\"0\" ")
                .append("style=\"width:600px;max-width:600px;background:#ffffff;border-radius:10px;overflow:hidden;\">");

        if (!orgName.isEmpty()) {
            html.append("<tr><td style=\"background:").append(COLOR_PRIMARY)
                    .append(";padding:20px 28px;color:#ffffff;font-size:18px;font-weight:bold;\">")
                    .append(orgName).append("</td></tr>");
        }

        html.append("<tr><td style=\"padding:28px;color:").append(COLOR_TEXT)
                .append(";font-size:15px;line-height:1.65;\">").append(bodyHtml).append("</td></tr>");

        if (termsHtml != null) {
            html.append("<tr><td style=\"padding:0 28px 28px;\">")
                    .append("<div style=\"border-top:1px solid #e5e7eb;padding-top:18px;\">")
                    .append("<div style=\"font-size:13px;font-weight:bold;color:").append(COLOR_PRIMARY)
                    .append(";margin-bottom:8px;\">")
                    .append(dutch ? "Lidmaatschapsvoorwaarden" : "Membership terms &amp; conditions")
                    .append("</div>")
                    .append("<div style=\"font-size:12px;line-height:1.6;color:").append(COLOR_MUTED).append(";\">")
                    .append(termsHtml).append("</div></div></td></tr>");
        }

        html.append("<tr><td style=\"padding:16px 28px;border-top:1px solid #e5e7eb;color:")
                .append(COLOR_MUTED).append(";font-size:12px;\">").append(footer).append("</td></tr>");
        html.append("</table></td></tr></table></body></html>");
        return html.toString();
    }

    /** Minimal Markdown rendering: paragraphs, line breaks, bold and links. */
    private String convertToHtml(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String escaped = escapeHtml(text.replace("\r\n", "\n"));
        escaped = escaped.replaceAll("\\*\\*([^*]+)\\*\\*", "<strong>$1</strong>");
        escaped = escaped.replaceAll("\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)",
                "<a href=\"$2\" style=\"color:" + COLOR_PRIMARY + ";text-decoration:none;\">$1</a>");

        String[] paragraphs = escaped.split("\n{2,}");
        StringBuilder out = new StringBuilder();
        for (String paragraph : paragraphs) {
            String trimmed = paragraph.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            out.append("<p style=\"margin:0 0 12px;\">")
                    .append(trimmed.replace("\n", "<br/>"))
                    .append("</p>");
        }
        return out.toString();
    }

    private String escapeHtml(String value) {
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    // ==================== Helpers ====================

    private MembershipTermsVersion currentTerms(Long organizationId) {
        return membershipTermsVersionRepository
                .findFirstByOrganizationIdAndActiveTrueOrderByVersionNumberDesc(organizationId)
                .orElse(null);
    }

    /**
     * The member guide is attached to the "membership approved" message: a new member receives
     * the activation link and the guide that explains what their account can do. Returns
     * {@code null} for every other template (or when PDF generation failed).
     */
    private EmailAttachment memberGuideFor(String templateKey, Organization organization, String language) {
        if (!expectsMemberGuide(templateKey)) {
            return null;
        }
        return memberGuideService.attachment(organization, language);
    }

    /** True for the one template that must always carry the member guide. */
    private boolean expectsMemberGuide(String templateKey) {
        return MessageTemplateDefinitions.JOIN_REQUEST_APPROVED.equals(templateKey);
    }

    /** The guide's file name for templates that carry it, without rendering the PDF. */
    private String memberGuideFilenameFor(String templateKey, String language) {
        return MessageTemplateDefinitions.JOIN_REQUEST_APPROVED.equals(templateKey)
                ? memberGuideService.filename(language)
                : null;
    }

    /** Every document a message should carry, in order: the member guide first, then the terms. */
    private List<EmailAttachment> attachmentsFor(String templateKey, Organization organization, String language,
                                                boolean attachTerms) {
        List<EmailAttachment> attachments = new ArrayList<>();
        EmailAttachment guide = memberGuideFor(templateKey, organization, language);
        if (guide != null) {
            attachments.add(guide);
        }
        if (attachTerms) {
            EmailAttachment terms = termsAttachment(organization, language);
            if (terms != null) {
                attachments.add(terms);
            }
        }
        return attachments;
    }

    /**
     * The one document WhatsApp would carry for this template: the guide, the terms, or both
     * merged. Public so the fallback in {@link AccountActivationNotifier} delivers exactly what
     * the message itself would have carried, including the terms when the tenant selected them.
     */
    public EmailAttachment whatsAppDocumentFor(String templateKey, Organization organization, String language) {
        ResolvedTemplate resolved = resolve(templateKey, organization.getId(), language);
        return whatsAppDocument(attachmentsFor(templateKey, organization, language, resolved.isAttachTerms()),
                language);
    }

    /**
     * The documents an administrator explicitly selected for a member account message — the
     * member guide and/or the active membership terms — as separate email attachments. A
     * selected document that cannot be rendered (or does not exist, e.g. no active terms
     * version) is simply left out, so the caller can report exactly what travelled.
     */
    public List<EmailAttachment> documentsFor(Organization organization, String language,
                                              boolean attachGuide, boolean attachTerms) {
        List<EmailAttachment> attachments = new ArrayList<>();
        if (organization == null) {
            return attachments;
        }
        if (attachGuide) {
            EmailAttachment guide = memberGuideService.attachment(organization, language);
            if (guide != null) {
                attachments.add(guide);
            }
        }
        if (attachTerms) {
            EmailAttachment terms = termsAttachment(organization, language);
            if (terms != null) {
                attachments.add(terms);
            }
        }
        return attachments;
    }

    /**
     * WhatsApp carries one document per message, so the guide and the terms are merged into a
     * single PDF when a message has both. Email keeps them as separate attachments.
     */
    public EmailAttachment whatsAppDocument(List<EmailAttachment> documents, String language) {
        if (documents.isEmpty()) {
            return null;
        }
        if (documents.size() == 1) {
            return documents.get(0);
        }
        return pdfMergeService.merge(mergedDocumentFilename(language), documents);
    }

    /** file name of the combined guide + terms document used on WhatsApp. */
    private String mergedDocumentFilename(String language) {
        return "nl".equalsIgnoreCase(language)
                ? "ledenhandleiding-en-lidmaatschapsvoorwaarden.pdf"
                : "member-guide-and-membership-terms.pdf";
    }

    /** One sentence for the test-send reply that says which document(s) were attached. */
    private String whatsAppAttachmentNote(boolean dutch, boolean guideAttached, boolean termsAttached,
                                          boolean termsRequested, boolean termsLanguageMissing) {
        String note = "";
        if (guideAttached && termsAttached) {
            note = dutch
                    ? " De ledenhandleiding en de lidmaatschapsvoorwaarden zijn als één document bijgevoegd."
                    : " The member guide and the membership terms are attached as one document.";
        } else if (guideAttached) {
            note = dutch
                    ? " De ledenhandleiding is als document bijgevoegd."
                    : " The member guide is attached as a document.";
        } else if (termsAttached) {
            note = dutch
                    ? " De lidmaatschapsvoorwaarden zijn als document bijgevoegd."
                    : " The membership terms are attached as a document.";
        } else if (termsRequested) {
            return dutch
                    ? " Er is geen actieve versie van de voorwaarden gevonden, dus er is geen document bijgevoegd."
                    : " No active membership terms version was found, so no document was attached.";
        }
        if (termsAttached && termsLanguageMissing) {
            note += dutch
                    ? " Deze versie heeft geen Nederlandse vertaling; de Engelse tekst is gebruikt."
                    : " This version has no translation for the selected language, so the default text was used.";
        }
        return note;
    }

    /**
     * The active membership terms rendered to PDF, ready to attach to an email or a WhatsApp
     * document. Returns {@code null} when there is no active version (or PDF generation failed).
     */
    private EmailAttachment termsAttachment(Organization organization, String language) {
        MembershipTermsVersion terms = currentTerms(organization.getId());
        if (terms == null) {
            return null;
        }
        byte[] pdf = termsDocumentService.generate(organization.getName(), localizedTermsTitle(terms, language),
                membershipTermsService.renderContent(termsContent(terms, language), organization));
        if (pdf == null) {
            return null;
        }
        String filename = termsFilename(language, terms);
        return new EmailAttachment(
                filename,
                "application/pdf",
                Base64.getEncoder().encodeToString(pdf));
    }

    /** file name of the rendered membership terms, e.g. {@code lidmaatschapsvoorwaarden-v2.pdf}. */
    private String termsFilename(String language, MembershipTermsVersion terms) {
        return ("nl".equalsIgnoreCase(language) ? "lidmaatschapsvoorwaarden" : "membership-terms")
                + "-v" + terms.getVersionNumber() + ".pdf";
    }

    /** The terms title in the requested language (falls back to the default title). */
    private String localizedTermsTitle(MembershipTermsVersion terms, String language) {
        if ("nl".equalsIgnoreCase(language) && terms.getTitleNl() != null && !terms.getTitleNl().isBlank()) {
            return terms.getTitleNl();
        }
        return terms.getTitle();
    }

    /** true when the requested language is not available for this terms version. */
    private boolean termsLanguageMissing(MembershipTermsVersion terms, String language) {
        return "nl".equalsIgnoreCase(language)
                && (terms.getContentNl() == null || terms.getContentNl().isBlank());
    }

    private String termsContent(MembershipTermsVersion terms, String language) {
        if ("nl".equalsIgnoreCase(language) && terms.getContentNl() != null && !terms.getContentNl().isBlank()) {
            return terms.getContentNl();
        }
        return terms.getContent();
    }

    private MessageTemplateDTO toDTO(MessageTemplateDefinition definition, String language,
                                     OrganizationMessageTemplate override, Organization organization) {
        String channel = override != null
                ? resolveChannel(definition, override.getChannel())
                : definition.getDefaultChannel();

        MessageTemplateDTO dto = new MessageTemplateDTO();
        dto.setKey(definition.getKey());
        dto.setName(definition.getName());
        dto.setDescription(definition.getDescription());
        dto.setCategory(definition.getCategory());
        dto.setLanguage(language);
        dto.setDefaultChannel(definition.getDefaultChannel());
        dto.setDefaultSubject(definition.defaultSubject(language));
        dto.setDefaultBody(definition.defaultBody(channel, language));
        dto.setSupportsTermsAttachment(definition.isSupportsTermsAttachment());
        dto.setChannelFixed(definition.isChannelFixed());
        dto.setPlaceholders(placeholders(definition.getKey(), organization));

        if (override == null) {
            dto.setChannel(definition.getDefaultChannel());
            dto.setSubject(definition.defaultSubject(language));
            dto.setBody(definition.defaultBody(definition.getDefaultChannel(), language));
            dto.setAttachTerms(false);
            dto.setActive(true);
            dto.setCustomized(false);
        } else {
            dto.setChannel(channel);
            dto.setSubject(trimToNull(override.getSubject()) != null
                    ? override.getSubject()
                    : definition.defaultSubject(language));
            dto.setBody(trimToNull(override.getBody()) != null
                    ? override.getBody()
                    : definition.defaultBody(channel, language));
            dto.setAttachTerms(override.isAttachTerms());
            dto.setActive(override.isActive());
            dto.setCustomized(true);
            dto.setUpdatedAt(override.getUpdatedAt());
        }

        return dto;
    }

    private String overrideKey(OrganizationMessageTemplate template) {
        return template.getTemplateKey() + "|" + template.getLanguage();
    }

    private MessageTemplateDefinition requireDefinition(String templateKey) {
        return MessageTemplateDefinitions.find(templateKey)
                .orElseThrow(() -> new IllegalArgumentException("Unknown message template: " + templateKey));
    }

    private String normalizeLanguage(String language) {
        return language != null && "nl".equalsIgnoreCase(language)
                ? MessageTemplateDefinitions.LANGUAGE_NL
                : MessageTemplateDefinitions.LANGUAGE_EN;
    }

    /** The channel an event uses. Fixed-channel templates ignore whatever the editor submitted. */
    private String resolveChannel(MessageTemplateDefinition definition, String submitted) {
        if (definition.isChannelFixed()) {
            return definition.getDefaultChannel();
        }
        return normalizeChannel(submitted, definition.getDefaultChannel());
    }

    private String normalizeChannel(String channel, String fallback) {
        if (channel == null || channel.isBlank()) {
            return fallback;
        }
        String normalized = channel.trim().toUpperCase(Locale.ROOT);
        if (!OrganizationMessageTemplate.CHANNEL_EMAIL.equals(normalized)
                && !OrganizationMessageTemplate.CHANNEL_WHATSAPP.equals(normalized)) {
            throw new IllegalArgumentException("Unsupported channel: " + channel);
        }
        return normalized;
    }

    private String normalizeBody(String body) {
        return body == null ? "" : body.replace("\r\n", "\n").trim();
    }

    private String normalizeSubject(String subject, String channel) {
        if (OrganizationMessageTemplate.CHANNEL_WHATSAPP.equals(channel)) {
            return "";
        }
        return subject == null ? "" : subject.trim();
    }

    private Long requireOrganizationId() {
        Long organizationId = TenantContext.getCurrentOrganizationId();
        if (organizationId == null) {
            throw new IllegalStateException("No organization context found.");
        }
        return organizationId;
    }

    private Organization getOrganization(Long organizationId) {
        return organizationRepository.findById(organizationId)
                .orElseThrow(() -> new IllegalArgumentException("Organization not found: " + organizationId));
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** Effective template text, ready to be rendered. */
    public static class ResolvedTemplate {
        private String key;
        private String language;
        private String channel;
        private String subject;
        private String body;
        private boolean attachTerms;
        private boolean active;
        private boolean customized;

        public String getKey() { return key; }
        public void setKey(String key) { this.key = key; }

        public String getLanguage() { return language; }
        public void setLanguage(String language) { this.language = language; }

        public String getChannel() { return channel; }
        public void setChannel(String channel) { this.channel = channel; }

        public String getSubject() { return subject; }
        public void setSubject(String subject) { this.subject = subject; }

        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }

        public boolean isAttachTerms() { return attachTerms; }
        public void setAttachTerms(boolean attachTerms) { this.attachTerms = attachTerms; }

        public boolean isActive() { return active; }
        public void setActive(boolean active) { this.active = active; }

        public boolean isCustomized() { return customized; }
        public void setCustomized(boolean customized) { this.customized = customized; }

        public boolean isEmailChannel() {
            return OrganizationMessageTemplate.CHANNEL_EMAIL.equals(channel);
        }

        public Optional<String> emailSubject() {
            return isEmailChannel() ? Optional.ofNullable(subject) : Optional.empty();
        }
    }

    /** Which channels a template dispatch actually used, and why it did nothing when it didn't. */
    public static class DeliveryResult {
        private boolean emailSent;
        private boolean whatsappQueued;
        private Long whatsappMessageId;
        private String failureReason;
        private String note;

        public boolean isEmailSent() { return emailSent; }
        public void setEmailSent(boolean emailSent) { this.emailSent = emailSent; }

        public boolean isWhatsappQueued() { return whatsappQueued; }
        public void setWhatsappQueued(boolean whatsappQueued) { this.whatsappQueued = whatsappQueued; }

        /** The outbox row when the message was queued over WhatsApp. */
        public Long getWhatsappMessageId() { return whatsappMessageId; }
        public void setWhatsappMessageId(Long whatsappMessageId) { this.whatsappMessageId = whatsappMessageId; }

        /** Admin-facing explanation when nothing was delivered. */
        public String getFailureReason() { return failureReason; }
        public void setFailureReason(String failureReason) { this.failureReason = failureReason; }

        /**
         * Admin-facing caveat about a message that <em>was</em> delivered — e.g. the mail service
         * refused the attachment, so the guide is missing from an email that otherwise went out.
         */
        public String getNote() { return note; }
        public void setNote(String note) { this.note = note; }

        public boolean isDelivered() { return emailSent || whatsappQueued; }
    }
}

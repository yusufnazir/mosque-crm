package com.mosque.crm.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mosque.crm.entity.Organization;
import com.mosque.crm.entity.Person;
import com.mosque.crm.entity.WhatsAppOutboundMessage;
import com.mosque.crm.multitenancy.TenantContext;
import com.mosque.crm.repository.OrganizationRepository;
import com.mosque.crm.repository.PersonRepository;
import com.mosque.crm.repository.WhatsAppOutboundRepository;

/**
 * Re-renders account-activation messages that are still queued, so an administrator can correct
 * the wording after accounts were created without losing the activation links.
 *
 * <p>The queued rows already contain the per-member link and username. Those two values are
 * lifted out of the stored text and fed to the tenant's current "Member account created —
 * WhatsApp" template; attachments and pacing stay untouched. The token itself is refreshed by
 * {@link ActivationLinkService} at send time, so a message that waited in the queue still
 * carries a working link.</p>
 */
@Service
public class AccountMessageQueueService {

    private static final Logger log = LoggerFactory.getLogger(AccountMessageQueueService.class);

    private static final Pattern ACTIVATION_URL =
            Pattern.compile("https?://\\S*?/reset-password\\?token=[A-Za-z0-9-]+");
    private static final Pattern USERNAME =
            Pattern.compile("(?im)^[^\\n]*?(?:gebruikersnaam|username)\\s*:\\s*(\\S+)\\s*$");

    private final WhatsAppOutboundRepository outboundRepository;
    private final PersonRepository personRepository;
    private final OrganizationRepository organizationRepository;
    private final MessageTemplateService messageTemplateService;
    private final AuthorizationService authorizationService;

    public AccountMessageQueueService(WhatsAppOutboundRepository outboundRepository,
                                      PersonRepository personRepository,
                                      OrganizationRepository organizationRepository,
                                      MessageTemplateService messageTemplateService,
                                      AuthorizationService authorizationService) {
        this.outboundRepository = outboundRepository;
        this.personRepository = personRepository;
        this.organizationRepository = organizationRepository;
        this.messageTemplateService = messageTemplateService;
        this.authorizationService = authorizationService;
    }

    /**
     * Rewrites every queued account-activation message of the current organisation with the
     * current template.
     *
     * @return how many messages were updated (messages that are not activation links are left alone)
     */
    @Transactional
    public int refreshQueuedActivationMessages() {
        if (!authorizationService.hasPermission("message_template.manage")) {
            throw new AccessDeniedException("Insufficient permissions to manage message templates");
        }
        Long organizationId = TenantContext.getCurrentOrganizationId();
        if (organizationId == null) {
            throw new IllegalArgumentException("No organization selected");
        }
        Organization organization = organizationRepository.findById(organizationId).orElse(null);

        List<WhatsAppOutboundMessage> queued = outboundRepository.findQueuedForUpdate();
        int updated = 0;
        for (WhatsAppOutboundMessage message : queued) {
            String url = message.getActivationUrl();
            String username = message.getAccountUsername();
            String language = message.getAccountLanguage();
            if (url == null || url.isBlank()) {
                ActivationDetails details = extract(message.getRenderedBody());
                if (details == null) {
                    continue;
                }
                url = details.url();
                username = details.username();
                message.setActivationUrl(url);
                message.setAccountUsername(username);
            }
            if (username == null) {
                username = "";
            }
            if (language == null || language.isBlank()) {
                language = detectLanguage(message.getRenderedBody());
                message.setAccountLanguage(language);
            }
            Person person = findPerson(message.getRecipientPhone(), organizationId);
            DocumentFlags documents = documentsOf(message.getMediaFilename());
            Map<String, String> variables = AccountActivationNotifier.variables(
                    person, message.getRecipientName(), username, url,
                    language, documents.guide(), documents.terms());
            String body = messageTemplateService.renderWhatsAppBody(
                    MessageTemplateDefinitions.ACCOUNT_CREATED_WHATSAPP, organization, language, variables);
            message.setRenderedBody(body);
            outboundRepository.save(message);
            updated++;
        }
        if (updated > 0) {
            log.info("Re-rendered {} queued account-activation message(s) for organization {}",
                    updated, organizationId);
        }
        return updated;
    }

    /** The link and username already present in the queued text. */
    record ActivationDetails(String url, String username) {
    }

    /** Which documents the queued row carries, so the attachment sentence stays truthful. */
    record DocumentFlags(boolean guide, boolean terms) {
    }

    static ActivationDetails extract(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        Matcher url = ACTIVATION_URL.matcher(body);
        if (!url.find()) {
            return null;
        }
        Matcher username = USERNAME.matcher(body);
        return new ActivationDetails(url.group(), username.find() ? username.group(1) : "");
    }

    static String detectLanguage(String body) {
        if (body == null) {
            return MessageTemplateDefinitions.LANGUAGE_EN;
        }
        String lower = body.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("wachtwoord") || lower.contains("gebruikersnaam")
                ? MessageTemplateDefinitions.LANGUAGE_NL
                : MessageTemplateDefinitions.LANGUAGE_EN;
    }

    static DocumentFlags documentsOf(String filename) {
        if (filename == null || filename.isBlank()) {
            return new DocumentFlags(false, false);
        }
        String name = filename.toLowerCase(java.util.Locale.ROOT);
        boolean guide = name.contains("handleiding") || name.contains("guide");
        boolean terms = name.contains("voorwaarden") || name.contains("terms");
        return new DocumentFlags(guide, terms);
    }

    private Person findPerson(String phone, Long organizationId) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        Set<String> candidates = new LinkedHashSet<>();
        candidates.add(phone);
        String digits = phone.replaceAll("[^0-9]", "");
        if (!digits.isEmpty()) {
            candidates.add(digits);
            if (digits.startsWith("597") && digits.length() > 3) {
                candidates.add(digits.substring(3));
            }
        }
        return personRepository.findByPhoneCandidates(candidates).stream()
                .filter(person -> organizationId.equals(person.getOrganizationId()))
                .findFirst()
                .orElse(null);
    }
}

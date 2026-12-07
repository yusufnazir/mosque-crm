package com.mosque.crm.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.mosque.crm.entity.OrganizationMessageTemplate;

/**
 * The catalogue of message templates the organization settings can edit, including the
 * default texts. Adding a new template means adding one definition here; no migration is
 * needed because tenants only get a database row when they change something.
 */
public final class MessageTemplateDefinitions {

    public static final String JOIN_REQUEST_APPROVED = "join_request.approved";
    public static final String JOIN_REQUEST_REJECTED = "join_request.rejected";

    /** Member account created (activation link) — separate texts for the email and WhatsApp delivery. */
    public static final String ACCOUNT_CREATED_EMAIL = "account.created.email";
    public static final String ACCOUNT_CREATED_WHATSAPP = "account.created.whatsapp";

    public static final String CATEGORY_JOIN_REQUEST = "join_request";
    public static final String CATEGORY_ACCOUNT = "account";

    public static final String LANGUAGE_EN = "en";
    public static final String LANGUAGE_NL = "nl";

    private static final List<String> COMMON_PLACEHOLDERS = Arrays.asList(
            "organization.name",
            "organization.shortName",
            "organization.address",
            "organization.city",
            "organization.country",
            "organization.postalCode",
            "organization.phone",
            "organization.email",
            "organization.website",
            "app.name",
            "person.firstName",
            "person.lastName",
            "person.fullName",
            "person.email",
            "person.phone",
            "request.submittedAt");

    private static final List<String> ACCOUNT_PLACEHOLDERS = Arrays.asList(
            "organization.name",
            "organization.shortName",
            "organization.address",
            "organization.city",
            "organization.country",
            "organization.postalCode",
            "organization.phone",
            "organization.email",
            "organization.website",
            "app.name",
            "person.firstName",
            "person.lastName",
            "person.fullName",
            "person.email",
            "person.phone",
            "account.username",
            "activation.url");

    private static final Map<String, String> PLACEHOLDER_SAMPLES = buildSamples();

    private static final List<MessageTemplateDefinition> DEFINITIONS = buildDefinitions();

    private MessageTemplateDefinitions() {
    }

    public static List<MessageTemplateDefinition> all() {
        return DEFINITIONS;
    }

    public static Optional<MessageTemplateDefinition> find(String key) {
        if (key == null) {
            return Optional.empty();
        }
        return DEFINITIONS.stream().filter(definition -> definition.getKey().equals(key)).findFirst();
    }

    public static List<String> supportedLanguages() {
        return Arrays.asList(LANGUAGE_EN, LANGUAGE_NL);
    }

    public static String sampleValue(String code) {
        return PLACEHOLDER_SAMPLES.getOrDefault(code, "");
    }

    public static List<String> placeholdersFor(String key) {
        return find(key).map(MessageTemplateDefinition::getPlaceholderCodes).orElseGet(ArrayList::new);
    }

    /**
     * Fallback sample values for placeholders that cannot be derived from the tenant's own
     * data. Organization details and the activation link are filled in per tenant elsewhere
     * (see the message template service), so they are deliberately not listed here.
     */
    private static Map<String, String> buildSamples() {
        Map<String, String> samples = new LinkedHashMap<>();
        samples.put("app.name", "MemberFlow");
        samples.put("person.firstName", "Ahmed");
        samples.put("person.lastName", "Rahman");
        samples.put("person.fullName", "Ahmed Rahman");
        samples.put("person.email", "ahmed@example.com");
        samples.put("person.phone", "+597 700 2000");
        samples.put("request.submittedAt", "24 Nov 2026");
        samples.put("rejection.reason", "The 2026 membership fee is still outstanding.");
        samples.put("account.username", "+597 700 2000");
        samples.put("documents.note", "\n\nThe member guide is attached.");
        return samples;
    }

    private static List<MessageTemplateDefinition> buildDefinitions() {
        List<MessageTemplateDefinition> definitions = new ArrayList<>();
        definitions.add(approvedDefinition());
        definitions.add(rejectedDefinition());
        definitions.add(accountCreatedEmailDefinition());
        definitions.add(accountCreatedWhatsAppDefinition());
        return definitions;
    }

    private static MessageTemplateDefinition approvedDefinition() {
        List<String> placeholders = new ArrayList<>(COMMON_PLACEHOLDERS);
        placeholders.add("activation.url");
        placeholders.add("member.guide.url");

        Map<String, String> subjects = new LinkedHashMap<>();
        subjects.put(LANGUAGE_EN, "{{organization.name}} - Your membership request was approved");
        subjects.put(LANGUAGE_NL, "{{organization.name}} - Uw lidmaatschapsaanvraag is goedgekeurd");

        Map<String, String> emailBodies = new LinkedHashMap<>();
        emailBodies.put(LANGUAGE_EN,
                "Dear {{person.firstName}},\n"
              + "\n"
              + "Good news! {{organization.name}} has approved your membership request.\n"
              + "\n"
              + "To activate your account and choose your password, open this link:\n"
              + "{{activation.url}}\n"
              + "\n"
              + "The link is valid for 30 days. If it has expired, ask us for a new one.\n"
              + "\n"
              + "In the attachment you will find our member guide: how to sign in, how to reset your\n"
              + "password, how to register your own business in the directory, and where to find\n"
              + "everything else. You can download it again here:\n"
              + "{{member.guide.url}}\n"
              + "\n"
              + "Kind regards,\n"
              + "{{organization.name}}\n"
              + "{{organization.website}}");
        emailBodies.put(LANGUAGE_NL,
                "Beste {{person.firstName}},\n"
              + "\n"
              + "Goed nieuws! {{organization.name}} heeft uw lidmaatschapsaanvraag goedgekeurd.\n"
              + "\n"
              + "Activeer uw account en kies uw wachtwoord via deze link:\n"
              + "{{activation.url}}\n"
              + "\n"
              + "De link is 30 dagen geldig. Is de link verlopen? Vraag ons dan om een nieuwe.\n"
              + "\n"
              + "In de bijlage vindt u onze ledenhandleiding: inloggen, uw wachtwoord herstellen, uw\n"
              + "eigen bedrijf registreren in de gids, en waar u al het andere vindt. U kunt de\n"
              + "handleiding hier opnieuw downloaden:\n"
              + "{{member.guide.url}}\n"
              + "\n"
              + "Met vriendelijke groet,\n"
              + "{{organization.name}}\n"
              + "{{organization.website}}");

        Map<String, String> whatsappBodies = new LinkedHashMap<>();
        whatsappBodies.put(LANGUAGE_EN,
                "Hi {{person.firstName}}, {{organization.name}} approved your membership request. "
              + "Activate your account here: {{activation.url}} (valid for 30 days). "
              + "Member guide: {{member.guide.url}}");
        whatsappBodies.put(LANGUAGE_NL,
                "Hallo {{person.firstName}}, {{organization.name}} heeft uw lidmaatschapsaanvraag goedgekeurd. "
              + "Activeer uw account via: {{activation.url}} (30 dagen geldig). "
              + "Ledenhandleiding: {{member.guide.url}}");

        return new MessageTemplateDefinition(
                JOIN_REQUEST_APPROVED,
                "Membership request approved",
                "Sent to the applicant when an admin approves the membership request.",
                CATEGORY_JOIN_REQUEST,
                placeholders,
                OrganizationMessageTemplate.CHANNEL_EMAIL,
                true,
                false,
                subjects,
                emailBodies,
                whatsappBodies);
    }

    private static MessageTemplateDefinition rejectedDefinition() {
        List<String> placeholders = new ArrayList<>(COMMON_PLACEHOLDERS);
        placeholders.add("rejection.reason");

        Map<String, String> subjects = new LinkedHashMap<>();
        subjects.put(LANGUAGE_EN, "{{organization.name}} - Your membership request");
        subjects.put(LANGUAGE_NL, "{{organization.name}} - Uw lidmaatschapsaanvraag");

        Map<String, String> emailBodies = new LinkedHashMap<>();
        emailBodies.put(LANGUAGE_EN,
                "Dear {{person.firstName}},\n"
              + "\n"
              + "Thank you for your interest in {{organization.name}}.\n"
              + "\n"
              + "Unfortunately we could not approve your membership request.\n"
              + "{{rejection.reason}}\n"
              + "\n"
              + "If you believe this is a mistake or would like more information, "
              + "please contact us at {{organization.email}}.\n"
              + "\n"
              + "Kind regards,\n"
              + "{{organization.name}}");
        emailBodies.put(LANGUAGE_NL,
                "Beste {{person.firstName}},\n"
              + "\n"
              + "Bedankt voor uw interesse in {{organization.name}}.\n"
              + "\n"
              + "Helaas kunnen wij uw lidmaatschapsaanvraag niet goedkeuren.\n"
              + "{{rejection.reason}}\n"
              + "\n"
              + "Denkt u dat dit een vergissing is of wilt u meer informatie? "
              + "Neem dan contact op via {{organization.email}}.\n"
              + "\n"
              + "Met vriendelijke groet,\n"
              + "{{organization.name}}");

        Map<String, String> whatsappBodies = new LinkedHashMap<>();
        whatsappBodies.put(LANGUAGE_EN,
                "Hi {{person.firstName}}, unfortunately {{organization.name}} could not approve your membership request. "
              + "{{rejection.reason}} Questions? Contact us at {{organization.email}}.");
        whatsappBodies.put(LANGUAGE_NL,
                "Hallo {{person.firstName}}, helaas kan {{organization.name}} uw lidmaatschapsaanvraag niet goedkeuren. "
              + "{{rejection.reason}} Vragen? Mail ons via {{organization.email}}.");

        return new MessageTemplateDefinition(
                JOIN_REQUEST_REJECTED,
                "Membership request rejected",
                "Sent to the applicant when an admin rejects the membership request.",
                CATEGORY_JOIN_REQUEST,
                placeholders,
                OrganizationMessageTemplate.CHANNEL_EMAIL,
                true,
                false,
                subjects,
                emailBodies,
                whatsappBodies);
    }

    private static MessageTemplateDefinition accountCreatedEmailDefinition() {
        List<String> placeholders = new ArrayList<>(ACCOUNT_PLACEHOLDERS);

        Map<String, String> subjects = new LinkedHashMap<>();
        subjects.put(LANGUAGE_EN, "Welcome to {{app.name}}");
        subjects.put(LANGUAGE_NL, "Welkom bij {{app.name}}");

        Map<String, String> emailBodies = new LinkedHashMap<>();
        emailBodies.put(LANGUAGE_EN,
                "Hello {{person.firstName}},\n"
              + "\n"
              + "An account has been created for you on {{app.name}}. Set your password to activate it.\n"
              + "\n"
              + "Your username: {{account.username}}\n"
              + "\n"
              + "Set your password with this link (valid for 30 days):\n"
              + "{{activation.url}}\n"
              + "\n"
              + "Best regards,\n"
              + "{{app.name}} Team");
        emailBodies.put(LANGUAGE_NL,
                "Beste {{person.firstName}},\n"
              + "\n"
              + "Er is een account voor u aangemaakt op {{app.name}}. Stel uw wachtwoord in om het te activeren.\n"
              + "\n"
              + "Uw gebruikersnaam: {{account.username}}\n"
              + "\n"
              + "Stel uw wachtwoord in via deze link (30 dagen geldig):\n"
              + "{{activation.url}}\n"
              + "\n"
              + "Met vriendelijke groet,\n"
              + "{{app.name}} Team");

        return new MessageTemplateDefinition(
                ACCOUNT_CREATED_EMAIL,
                "Member account created — email",
                "Sent when an account is created for a member and email is used. The activation link is always included.",
                CATEGORY_ACCOUNT,
                placeholders,
                OrganizationMessageTemplate.CHANNEL_EMAIL,
                false,
                true,
                subjects,
                emailBodies,
                new LinkedHashMap<>());
    }

    private static MessageTemplateDefinition accountCreatedWhatsAppDefinition() {
        List<String> placeholders = new ArrayList<>(ACCOUNT_PLACEHOLDERS);
        placeholders.add("documents.note");

        Map<String, String> whatsappBodies = new LinkedHashMap<>();
        whatsappBodies.put(LANGUAGE_EN,
                "Hello,\n"
              + "\n"
              + "{{organization.name}} has created a member account for you.\n"
              + "\n"
              + "Set your password with this link (valid for 30 days):\n"
              + "{{activation.url}}\n"
              + "\n"
              + "Your username: {{account.username}}{{documents.note}}");
        whatsappBodies.put(LANGUAGE_NL,
                "Hallo,\n"
              + "\n"
              + "{{organization.name}} heeft een ledenaccount voor u aangemaakt.\n"
              + "\n"
              + "Stel uw wachtwoord in via deze link (30 dagen geldig):\n"
              + "{{activation.url}}\n"
              + "\n"
              + "Uw gebruikersnaam: {{account.username}}{{documents.note}}");

        return new MessageTemplateDefinition(
                ACCOUNT_CREATED_WHATSAPP,
                "Member account created — WhatsApp",
                "Sent when an account is created for a member and the activation link goes out on WhatsApp.",
                CATEGORY_ACCOUNT,
                placeholders,
                OrganizationMessageTemplate.CHANNEL_WHATSAPP,
                false,
                true,
                new LinkedHashMap<>(),
                new LinkedHashMap<>(),
                whatsappBodies);
    }
}

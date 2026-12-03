package com.mosque.crm.service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.ui.freemarker.FreeMarkerTemplateUtils;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import com.mosque.crm.dto.EmailAttachment;

import freemarker.template.Configuration;
import freemarker.template.Template;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private static final String REGISTER_MAIL_PATH = "/rest/v1/api/register-mail";
    /** The only endpoint that carries documents; {@code register-mail} ignores attachments. */
    private static final String ATTACHMENT_MAIL_PATH = "/rest/v1/api/send-with-attachments";

    /** Limits of the mail service's attachment endpoint. */
    private static final int MAX_ATTACHMENTS = 40;
    private static final long MAX_ATTACHMENT_BYTES = 8L * 1024 * 1024;
    private static final int MAX_BODY_CHARS = 32_000;
    private static final int MAX_SUBJECT_CHARS = 250;
    private static final java.util.regex.Pattern ATTACHMENT_FILENAME =
            java.util.regex.Pattern.compile("[A-Za-z0-9][A-Za-z0-9_. -]{0,149}");

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON =
            new com.fasterxml.jackson.databind.ObjectMapper();

    private final ConfigurationService configurationService;
    private final RestTemplate restTemplate;
    private final Configuration freemarkerConfig;

    public EmailService(ConfigurationService configurationService, Configuration freemarkerConfig) {
        this.configurationService = configurationService;
        this.freemarkerConfig = freemarkerConfig;

        // Configure RestTemplate to NOT follow redirects
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(5000);
        this.restTemplate = new RestTemplate(factory);
    }

    /**
     * Send password reset email
     */
    public void sendPasswordResetEmail(String toEmail, String username, String resetToken, String locale) {
        if (toEmail == null || toEmail.isEmpty()) {
            log.warn("User {} has no email address. Cannot send password reset email.", username);
            return;
        }

        // Get mail server configuration
        String host = configurationService.getMailServerHost();
        String mailUsername = configurationService.getMailServerUsername();
        String mailPassword = configurationService.getMailServerPassword();
        String projectUuid = configurationService.getMailServerProjectUuid();

        // Check if mail server is configured
        if (host == null || host.isEmpty()) {
            log.error("Mail server not configured. Cannot send password reset email.");
            return;
        }

        // Log configuration status (without exposing sensitive data)
        log.info("Mail server configuration - Host: {}, Username: {}, Password: {}, ProjectUuid: {}",
            host,
            mailUsername != null ? mailUsername : "NOT SET",
            mailPassword != null ? mailPassword : "NOT SET",
            projectUuid != null ? projectUuid : "NOT SET",
             toEmail != null ? toEmail : "NOT SET"
        );

        // Build reset URL
        String resetUrl = configurationService.getAppBaseUrl() + "/reset-password?token=" + resetToken;

        // Prepare email content based on locale
        String emailSubject = getSubject(locale);
        String emailBody = buildPasswordResetEmailBody(username, resetUrl, locale);

        // Prepare request payload matching MailMessageJson structure
        Map<String, Object> payload = new HashMap<>();
        payload.put("to", Arrays.asList(toEmail)); // Must be List<String>
        payload.put("subject", emailSubject);
        payload.put("text", emailBody); // Changed from "body" to "text"
        payload.put("projectId", projectUuid);

        try {
            // Prepare headers with Basic Authentication
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            // Add Basic Auth header if credentials are configured
            if (mailUsername != null && !mailUsername.isEmpty() &&
                mailPassword != null && !mailPassword.isEmpty()) {
                String auth = mailUsername + ":" + mailPassword;
                byte[] encodedAuth = Base64.getEncoder().encode(auth.getBytes(StandardCharsets.UTF_8));
                String authHeader = "Basic " + new String(encodedAuth);
                headers.set("Authorization", authHeader);
                log.info("Added Basic Authentication header for user: {}", mailUsername);
                log.debug("Auth header (first 20 chars): {}...", authHeader.substring(0, Math.min(20, authHeader.length())));
            } else {
                log.warn("Username or password not configured - sending request without authentication");
            }

            // Create request entity
            HttpEntity<Map<String, Object>> request = new HttpEntity<>(payload, headers);

            // Send POST request to mail server
            String mailEndpoint = host + "/rest/v1/api/register-mail";

            log.info("Sending email to mail server: {}", mailEndpoint);
            log.debug("Email payload: to={}, subject={}, projectId={}", toEmail, emailSubject, projectUuid);

            ResponseEntity<String> response = restTemplate.postForEntity(mailEndpoint, request, String.class);

            // Check response status
            HttpStatus status = (HttpStatus) response.getStatusCode();
            if (status.is2xxSuccessful()) {
                log.info("Password reset email sent successfully to: {}", toEmail);
            } else if (status.is3xxRedirection()) {
                log.error("Mail server returned redirect ({}). Check URL configuration. Expected URL: {}", status, mailEndpoint);
                log.info("Redirect location: {}", response.getHeaders().getLocation());
                fallbackLog(toEmail, emailSubject, emailBody, resetUrl);
            } else {
                log.error("Failed to send password reset email. Status: {}, Response: {}", status, response.getBody());
                fallbackLog(toEmail, emailSubject, emailBody, resetUrl);
            }
        } catch (RestClientException e) {
            log.error("Error sending password reset email to {}: {}", toEmail, e.getMessage());
            fallbackLog(toEmail, emailSubject, emailBody, resetUrl);
        } catch (Exception e) {
            log.error("Unexpected error sending password reset email", e);
            fallbackLog(toEmail, emailSubject, emailBody, resetUrl);
        }
    }

    /**
     * Log email details as fallback when mail server fails
     */
    private void fallbackLog(String toEmail, String emailSubject, String emailBody, String resetUrl) {
        log.info("=== PASSWORD RESET EMAIL (Fallback - Mail server error) ===");
        log.info("To: {}", toEmail);
        log.info("Subject: {}", emailSubject);
        log.info("Body:\n{}", emailBody);
        log.info("Reset URL: {}", resetUrl);
        log.info("=============================================================");
    }

    /**
     * Get email subject based on locale
     */
    private String getSubject(String locale) {
        String appName = configurationService.getAppName();
        if ("nl".equalsIgnoreCase(locale)) {
            return "Wachtwoord Herstel Verzoek - " + appName;
        }
        return "Password Reset Request - " + appName;
    }

    /**
     * Send welcome email to a newly created user account with a password setup link
     * @return true only when the mail service accepted the message, not proof of delivery
     */
    public boolean sendWelcomeEmail(String toEmail, String firstName, String username, String appName, String setupToken, String locale) {
        return sendWelcomeEmail(toEmail, firstName, username, appName, setupToken, locale, List.of());
    }

    /**
     * Same welcome email, carrying the documents the administrator selected.
     *
     * <p>The attachment endpoint takes an HTML body, so the plain-text template is wrapped to keep
     * its line breaks; an empty list keeps the historical JSON call exactly as it was.</p>
     *
     * @param attachments guide and/or membership terms as Base64 PDFs (may be empty)
     * @return true only when the mail service accepted the message, not proof of delivery
     */
    public boolean sendWelcomeEmail(String toEmail, String firstName, String username, String appName, String setupToken, String locale, List<EmailAttachment> attachments) {
        if (toEmail == null || toEmail.isEmpty()) {
            log.warn("Cannot send welcome email: no email address provided.");
            return false;
        }

        // Get mail server configuration
        String host = configurationService.getMailServerHost();
        String mailUsername = configurationService.getMailServerUsername();
        String mailPassword = configurationService.getMailServerPassword();
        String projectUuid = configurationService.getMailServerProjectUuid();

        // Build password setup URL using the reset-password page with the token
        String setupUrl = configurationService.getAppBaseUrl() + "/reset-password?token=" + setupToken;

        if (host == null || host.isEmpty()) {
            log.error("Mail server not configured. Cannot send welcome email.");
            log.info("=== WELCOME EMAIL (Fallback - Mail server not configured) ===");
            log.info("To: {}", toEmail);
            log.info("Username: {}", username);
            log.info("App: {}", appName);
            log.info("Password Setup URL: {}", setupUrl);
            log.info("=============================================================");
            return false;
        }

        // Prepare email content
        String emailSubject = getWelcomeSubject(locale, appName);
        String emailBody = buildWelcomeEmailBody(firstName, username, setupUrl, appName, locale);

        if (attachments != null && !attachments.isEmpty()) {
            EmailDelivery delivery = sendTemplateEmail(toEmail, emailSubject, welcomeHtml(emailBody), attachments);
            if (delivery.sent()) {
                log.info("Welcome email with {} attachment(s) sent to: {}", attachments.size(), toEmail);
                if (delivery.attachmentsDropped()) {
                    log.warn("Welcome email to {} went out without its attachment(s): {}",
                            toEmail, delivery.reason());
                }
                return true;
            }
            fallbackWelcomeLog(toEmail, emailSubject, emailBody, setupUrl);
            return false;
        }

        // Prepare request payload
        Map<String, Object> payload = new HashMap<>();
        payload.put("to", Arrays.asList(toEmail));
        payload.put("subject", emailSubject);
        payload.put("text", emailBody);
        payload.put("projectId", projectUuid);

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            if (mailUsername != null && !mailUsername.isEmpty() &&
                mailPassword != null && !mailPassword.isEmpty()) {
                String auth = mailUsername + ":" + mailPassword;
                byte[] encodedAuth = Base64.getEncoder().encode(auth.getBytes(StandardCharsets.UTF_8));
                String authHeader = "Basic " + new String(encodedAuth);
                headers.set("Authorization", authHeader);
            }

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(payload, headers);
            String mailEndpoint = host + "/rest/v1/api/register-mail";

            log.info("Sending welcome email to: {}", toEmail);
            ResponseEntity<String> response = restTemplate.postForEntity(mailEndpoint, request, String.class);

            HttpStatus status = (HttpStatus) response.getStatusCode();
            if (status.is2xxSuccessful()) {
                log.info("Welcome email sent successfully to: {}", toEmail);
                return true;
            } else {
                log.error("Failed to send welcome email. Status: {}", status);
                fallbackWelcomeLog(toEmail, emailSubject, emailBody, setupUrl);
            }
        } catch (Exception e) {
            log.error("Error sending welcome email to {}: {}", toEmail, e.getMessage());
            fallbackWelcomeLog(toEmail, emailSubject, emailBody, setupUrl);
        }
        return false;
    }

    private String getWelcomeSubject(String locale, String appName) {
        if ("nl".equalsIgnoreCase(locale)) {
            return "Welkom bij " + appName;
        }
        return "Welcome to " + appName;
    }

    /** The plain-text welcome body as an HTML block whose line breaks survive the mail service. */
    private String welcomeHtml(String text) {
        String escaped = text == null ? ""
                : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return "<div style=\"white-space:pre-wrap;font-family:Arial,sans-serif;font-size:14px;color:#1C1917\">"
                + escaped + "</div>";
    }

    private void fallbackWelcomeLog(String toEmail, String subject, String body, String setupUrl) {
        log.info("=== WELCOME EMAIL (Fallback - Mail server error) ===");
        log.info("To: {}", toEmail);
        log.info("Subject: {}", subject);
        log.info("Body:\n{}", body);
        log.info("Password Setup URL: {}", setupUrl);
        log.info("=====================================================");
    }

    private String buildWelcomeEmailBody(String firstName, String username, String setupUrl, String appName, String locale) {
        try {
            String templateName = "nl".equalsIgnoreCase(locale)
                ? "email/welcome-nl.ftl"
                : "email/welcome-en.ftl";

            Template template = freemarkerConfig.getTemplate(templateName);

            Map<String, Object> model = new HashMap<>();
            model.put("firstName", firstName);
            model.put("username", username);
            model.put("setupUrl", setupUrl);
            model.put("appName", appName);

            return FreeMarkerTemplateUtils.processTemplateIntoString(template, model);
        } catch (Exception e) {
            log.error("Error processing welcome email template", e);
            // Fallback to simple text
            return String.format("""
                Hello %s,

                An account has been created for you on %s.

                Your username is: %s

                Please visit the link below to set your password:
                %s

                This link will expire in 72 hours.

                Best regards,
                %s Team
                """, firstName, appName, username, setupUrl, appName);
        }
    }

    /**
     * Build password reset email body using FreeMarker template
     */
    private String buildPasswordResetEmailBody(String username, String resetUrl, String locale) {
        try {
            // Determine template name based on locale
            String templateName = "nl".equalsIgnoreCase(locale)
                ? "email/password-reset-nl.ftl"
                : "email/password-reset-en.ftl";

            // Load template
            Template template = freemarkerConfig.getTemplate(templateName);

            // Prepare data model
            Map<String, Object> model = new HashMap<>();
            model.put("username", username);
            model.put("resetUrl", resetUrl);
               // Ensure appName is never null - use fallback if retrieval returns null/empty
               String appName = configurationService.getAppName();
               if (appName == null || appName.isEmpty()) {
                   appName = "MemberFlow";
               }
               model.put("appName", appName);

            // Process template
            return FreeMarkerTemplateUtils.processTemplateIntoString(template, model);
        } catch (Exception e) {
            log.error("Error processing email template", e);
            // Fallback to simple text email
            String appName = configurationService.getAppName();
            return String.format("""
                Hello %s,

                You have requested to reset your password for %s.

                Click the link below to reset your password:
                %s

                This link will expire in 30 minutes.

                If you did not request this, please ignore this email.

                Best regards,
                %s Team
                """, username, appName, resetUrl, appName);
        }
    }

    // â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
    // Join-request email methods
    // â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

    /**
     * Notify a registrant that their application was received and is under review.
     */
    public void sendJoinRequestReceivedEmail(String toEmail, String firstName, String orgName, String appName, String locale) {
        sendTemplatedEmail(toEmail, appName + ("nl".equals(locale) ? " - Lidmaatschapsaanvraag ontvangen" : " - Membership Application Received"),
                buildJoinRequestReceivedBody(firstName, orgName, appName, locale));
    }

    /**
     * Notify an admin that a new join request has been submitted.
     */
    public void sendJoinRequestAdminNotification(String toEmail, String requesterName, String requesterEmail,
            String orgName, String appName, String adminUrl, String locale) {
        sendTemplatedEmail(toEmail, appName + ("nl".equals(locale) ? " - Nieuwe lidmaatschapsaanvraag" : " - New Membership Application"),
                buildJoinRequestAdminNotifyBody(requesterName, requesterEmail, orgName, appName, adminUrl, locale));
    }

    /**
     * Notify the registrant that their request was approved and send the completion link.
     */
    public void sendJoinRequestApprovedEmail(String toEmail, String firstName, String orgName, String appName,
            String completionUrl, String locale) {
        sendTemplatedEmail(toEmail, appName + ("nl".equals(locale) ? " - Lidmaatschapsaanvraag goedgekeurd" : " - Membership Application Approved"),
                buildJoinRequestApprovedBody(firstName, orgName, appName, completionUrl, locale));
    }

    /**
     * Notify the registrant that their request was rejected.
     */
    public void sendJoinRequestRejectedEmail(String toEmail, String firstName, String orgName, String appName,
            String rejectionReason, String locale) {
        sendTemplatedEmail(toEmail, appName + ("nl".equals(locale) ? " - Lidmaatschapsaanvraag afgewezen" : " - Membership Application Rejected"),
                buildJoinRequestRejectedBody(firstName, orgName, appName, rejectionReason, locale));
    }

    /**
     * Send a simple plain-text notification (legacy fallback).
     */
    public void sendPlainNotificationEmail(String toEmail, String subject, String body) {
        sendTemplatedEmail(toEmail, subject, body);
    }

    /**
     * Federation admin notification (partnership workflow, business approval queue).
     */
    public void sendFederationAdminNotificationEmail(String toEmail, String subject, String title,
            String bodyText, String detailMessage, String actionUrl, String actionLabel, String locale) {
        sendTemplatedEmail(toEmail, subject,
                buildFederationAdminNotifyBody(title, bodyText, detailMessage, actionUrl, actionLabel, locale));
    }

    /**
     * Federation member notification (business approved/rejected).
     */
    public void sendFederationMemberNotificationEmail(String toEmail, String subject, String title,
            String memberName, String bodyText, String detailMessage, String locale) {
        sendTemplatedEmail(toEmail, subject,
                buildFederationMemberNotifyBody(title, memberName, bodyText, detailMessage, locale));
    }

    private String buildFederationAdminNotifyBody(String title, String bodyText, String detailMessage,
            String actionUrl, String actionLabel, String locale) {
        try {
            String templateName = "nl".equalsIgnoreCase(locale)
                    ? "email/federation-admin-notify-nl.ftl"
                    : "email/federation-admin-notify-en.ftl";
            Template template = freemarkerConfig.getTemplate(templateName);
            Map<String, Object> model = new HashMap<>();
            model.put("appName", configurationService.getAppName());
            model.put("title", title);
            model.put("bodyText", bodyText);
            model.put("detailMessage", detailMessage);
            model.put("actionUrl", actionUrl);
            model.put("actionLabel", actionLabel);
            return FreeMarkerTemplateUtils.processTemplateIntoString(template, model);
        } catch (Exception e) {
            log.error("Error processing federation-admin-notify template", e);
            return bodyText + (detailMessage != null ? "\n\n" + detailMessage : "")
                    + (actionUrl != null ? "\n\n" + actionUrl : "");
        }
    }

    private String buildFederationMemberNotifyBody(String title, String memberName, String bodyText,
            String detailMessage, String locale) {
        try {
            String templateName = "nl".equalsIgnoreCase(locale)
                    ? "email/federation-member-notify-nl.ftl"
                    : "email/federation-member-notify-en.ftl";
            Template template = freemarkerConfig.getTemplate(templateName);
            Map<String, Object> model = new HashMap<>();
            model.put("appName", configurationService.getAppName());
            model.put("title", title);
            model.put("memberName", memberName);
            model.put("bodyText", bodyText);
            model.put("detailMessage", detailMessage);
            return FreeMarkerTemplateUtils.processTemplateIntoString(template, model);
        } catch (Exception e) {
            log.error("Error processing federation-member-notify template", e);
            return String.format("Dear %s,%n%n%s", memberName, bodyText);
        }
    }

    private void sendTemplatedEmail(String toEmail, String subject, String body) {
        if (toEmail == null || toEmail.isEmpty()) {
            log.warn("sendTemplatedEmail: no email address provided.");
            return;
        }
        String host = configurationService.getMailServerHost();
        String mailUsername = configurationService.getMailServerUsername();
        String mailPassword = configurationService.getMailServerPassword();
        String projectUuid = configurationService.getMailServerProjectUuid();

        if (host == null || host.isEmpty()) {
            log.info("=== EMAIL (Fallback - Mail server not configured) ===");
            log.info("To: {}", toEmail);
            log.info("Subject: {}", subject);
            log.info("Body:\n{}", body);
            log.info("=====================================================");
            return;
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put("to", Arrays.asList(toEmail));
        payload.put("subject", subject);
        payload.put("text", body);
        payload.put("projectId", projectUuid);

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            if (mailUsername != null && !mailUsername.isEmpty() &&
                    mailPassword != null && !mailPassword.isEmpty()) {
                String auth = mailUsername + ":" + mailPassword;
                byte[] encodedAuth = Base64.getEncoder().encode(auth.getBytes(StandardCharsets.UTF_8));
                headers.set("Authorization", "Basic " + new String(encodedAuth));
            }
            HttpEntity<Map<String, Object>> request = new HttpEntity<>(payload, headers);
            String mailEndpoint = host + "/rest/v1/api/register-mail";
            ResponseEntity<String> response = restTemplate.postForEntity(mailEndpoint, request, String.class);
            HttpStatus status = (HttpStatus) response.getStatusCode();
            if (!status.is2xxSuccessful()) {
                log.error("Failed to send email to {}. Status: {}", toEmail, status);
            } else {
                log.info("Email sent successfully to: {}", toEmail);
            }
        } catch (Exception e) {
            log.error("Error sending email to {}: {}", toEmail, e.getMessage());
        }
    }

    // â”€â”€ FTL body builders for join-request emails â”€â”€

    private String buildJoinRequestReceivedBody(String firstName, String orgName, String appName, String locale) {
        try {
            String templateName = "nl".equalsIgnoreCase(locale)
                    ? "email/join-request-received-nl.ftl"
                    : "email/join-request-received-en.ftl";
            Template template = freemarkerConfig.getTemplate(templateName);
            Map<String, Object> model = new HashMap<>();
            model.put("firstName", firstName);
            model.put("orgName", orgName);
            model.put("appName", appName);
            return FreeMarkerTemplateUtils.processTemplateIntoString(template, model);
        } catch (Exception e) {
            log.error("Error processing join-request-received template", e);
            return String.format("Dear %s, your membership application for %s has been received.", firstName, orgName);
        }
    }

    private String buildJoinRequestAdminNotifyBody(String requesterName, String requesterEmail,
            String orgName, String appName, String adminUrl, String locale) {
        try {
            String templateName = "nl".equalsIgnoreCase(locale)
                    ? "email/join-request-admin-notify-nl.ftl"
                    : "email/join-request-admin-notify-en.ftl";
            Template template = freemarkerConfig.getTemplate(templateName);
            Map<String, Object> model = new HashMap<>();
            model.put("requesterName", requesterName);
            model.put("requesterEmail", requesterEmail);
            model.put("orgName", orgName);
            model.put("appName", appName);
            model.put("adminUrl", adminUrl);
            return FreeMarkerTemplateUtils.processTemplateIntoString(template, model);
        } catch (Exception e) {
            log.error("Error processing join-request-admin-notify template", e);
            return String.format("New membership application from %s (%s) for %s. Review at: %s",
                    requesterName, requesterEmail, orgName, adminUrl);
        }
    }

    private String buildJoinRequestApprovedBody(String firstName, String orgName, String appName,
            String completionUrl, String locale) {
        try {
            String templateName = "nl".equalsIgnoreCase(locale)
                    ? "email/join-request-approved-nl.ftl"
                    : "email/join-request-approved-en.ftl";
            Template template = freemarkerConfig.getTemplate(templateName);
            Map<String, Object> model = new HashMap<>();
            model.put("firstName", firstName);
            model.put("orgName", orgName);
            model.put("appName", appName);
            model.put("completionUrl", completionUrl);
            return FreeMarkerTemplateUtils.processTemplateIntoString(template, model);
        } catch (Exception e) {
            log.error("Error processing join-request-approved template", e);
            return String.format("Dear %s, your application for %s has been approved. Activate your account: %s",
                    firstName, orgName, completionUrl);
        }
    }

    private String buildJoinRequestRejectedBody(String firstName, String orgName, String appName,
            String rejectionReason, String locale) {
        try {
            String templateName = "nl".equalsIgnoreCase(locale)
                    ? "email/join-request-rejected-nl.ftl"
                    : "email/join-request-rejected-en.ftl";
            Template template = freemarkerConfig.getTemplate(templateName);
            Map<String, Object> model = new HashMap<>();
            model.put("firstName", firstName);
            model.put("orgName", orgName);
            model.put("appName", appName);
            model.put("rejectionReason", rejectionReason != null ? rejectionReason : "");
            return FreeMarkerTemplateUtils.processTemplateIntoString(template, model);
        } catch (Exception e) {
            log.error("Error processing join-request-rejected template", e);
            return String.format("Dear %s, your membership application for %s could not be approved.", firstName, orgName);
        }
    }

    /**
     * Send a membership invitation to a prospective member with the registration link.
     */
    public void sendMemberInviteEmail(String toEmail, String orgName, String appName, String registrationUrl, String locale) {
        sendTemplatedEmail(toEmail, appName + ("nl".equals(locale) ? " - Uitnodiging voor " : " - Invitation to Join ") + orgName,
                buildMemberInviteBody(orgName, appName, registrationUrl, locale));
    }

    private String buildMemberInviteBody(String orgName, String appName, String registrationUrl, String locale) {
        try {
            String templateName = "nl".equalsIgnoreCase(locale)
                    ? "email/member-invite-nl.ftl"
                    : "email/member-invite-en.ftl";
            Template template = freemarkerConfig.getTemplate(templateName);
            Map<String, Object> model = new HashMap<>();
            model.put("orgName", orgName);
            model.put("appName", appName);
            model.put("registrationUrl", registrationUrl);
            return FreeMarkerTemplateUtils.processTemplateIntoString(template, model);
        } catch (Exception e) {
            log.error("Error processing member-invite template", e);
            return String.format("You have been invited to register as a member of %s. Register at: %s", orgName, registrationUrl);
        }
    }

    /**
     * Send a bulk email to a list of recipients (used by the communications module).
     *
     * @param recipients list of recipient email addresses
     * @param subject    email subject
     * @param bodyHtml   HTML body (may contain {{organizationName}} placeholders already resolved)
     * @return number of successfully dispatched emails (0 or recipients.size())
     */
    public int sendBulkEmail(java.util.List<String> recipients, String subject, String bodyHtml) {
        if (recipients == null || recipients.isEmpty()) {
            log.warn("sendBulkEmail called with empty recipient list");
            return 0;
        }

        String host = configurationService.getMailServerHost();
        String mailUsername = configurationService.getMailServerUsername();
        String mailPassword = configurationService.getMailServerPassword();
        String projectUuid = configurationService.getMailServerProjectUuid();

        if (host == null || host.isEmpty()) {
            log.error("Mail server not configured. Cannot send bulk email.");
            log.info("=== BULK EMAIL (Fallback - Mail server not configured) ===");
            log.info("Subject: {}", subject);
            log.info("Recipients: {}", recipients);
            log.info("==========================================================");
            return 0;
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put("to", recipients);
        payload.put("subject", subject);
        payload.put("text", bodyHtml);
        payload.put("projectId", projectUuid);

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            if (mailUsername != null && !mailUsername.isEmpty() &&
                mailPassword != null && !mailPassword.isEmpty()) {
                String auth = mailUsername + ":" + mailPassword;
                byte[] encodedAuth = Base64.getEncoder().encode(auth.getBytes(StandardCharsets.UTF_8));
                headers.set("Authorization", "Basic " + new String(encodedAuth));
            }

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(payload, headers);
            String mailEndpoint = host + "/rest/v1/api/register-mail";

            log.info("Sending bulk email to {} recipients. Subject: {}", recipients.size(), subject);
            ResponseEntity<String> response = restTemplate.postForEntity(mailEndpoint, request, String.class);

            HttpStatus status = (HttpStatus) response.getStatusCode();
            if (status.is2xxSuccessful()) {
                log.info("Bulk email sent successfully to {} recipients", recipients.size());
                return recipients.size();
            } else {
                log.error("Failed to send bulk email. Status: {}, Response: {}", status, response.getBody());
                return 0;
            }
        } catch (Exception e) {
            log.error("Error sending bulk email: {}", e.getMessage());
            return 0;
        }
    }

    /** What happened to one outgoing email.
     *
     * @param sent              the mail service accepted the message
     * @param attachmentsDropped it was accepted only without its attachments, because the mail
     *                           service refused the payload that carried them
     * @param reason             why it was not sent, or why it went out without the attachments
     */
    public record EmailDelivery(boolean sent, boolean attachmentsDropped, String reason) {

        static EmailDelivery ok() {
            return new EmailDelivery(true, false, null);
        }

        static EmailDelivery failed(String reason) {
            return new EmailDelivery(false, false, reason);
        }
    }

    /**
     * Sends an already-rendered HTML email, optionally with attachments.
     *
     * The mail service has two endpoints: {@code register-mail} takes JSON and <b>ignores</b> any
     * attachment array, while {@code send-with-attachments} takes multipart form data. A document
     * therefore only travels when the multipart endpoint is used — that is the difference between
     * "the member got the guide" and "the member was told there is an attachment that is not there".
     *
     * @param toEmail    recipient address
     * @param subject    email subject
     * @param bodyHtml   HTML body
     * @param attachments optional attachments (Base64 encoded)
     */
    public EmailDelivery sendTemplateEmail(String toEmail, String subject, String bodyHtml,
            List<EmailAttachment> attachments) {
        if (toEmail == null || toEmail.isBlank()) {
            log.warn("sendTemplateEmail: no email address provided.");
            return EmailDelivery.failed("No email address on file");
        }

        String host = configurationService.getMailServerHost();
        if (host == null || host.isEmpty()) {
            log.info("=== EMAIL (Fallback - Mail server not configured) ===");
            log.info("To: {}", toEmail);
            log.info("Subject: {}", subject);
            log.info("Body:\n{}", bodyHtml);
            log.info("=====================================================");
            return EmailDelivery.failed("No mail server is configured");
        }

        boolean hasAttachments = attachments != null && !attachments.isEmpty();
        if (!hasAttachments) {
            return postMail(host, plainPayload(toEmail, subject, bodyHtml))
                    ? EmailDelivery.ok()
                    : EmailDelivery.failed("The mail service did not accept the message");
        }

        String skipReason = attachmentPrecheck(subject, bodyHtml, attachments);
        if (skipReason != null) {
            return withoutAttachments(host, toEmail, subject, bodyHtml, skipReason);
        }

        AttachmentSend attempt = postAttachmentMail(host, toEmail, subject, bodyHtml, attachments);
        if (attempt == AttachmentSend.SENT) {
            return EmailDelivery.ok();
        }
        if (attempt == AttachmentSend.REJECTED) {
            return withoutAttachments(host, toEmail, subject, bodyHtml,
                    "The mail service refused the attachment(s), so the message went out without them");
        }
        // The mail service may have sent it before failing to answer — retrying without the
        // attachment would put a second copy in the member's inbox, so report the failure instead.
        return EmailDelivery.failed(
                "The mail service could not confirm sending the message with its attachment(s)");
    }

    /** Sends the message again without attachments, and says so. */
    private EmailDelivery withoutAttachments(String host, String toEmail, String subject, String bodyHtml,
                                             String reason) {
        log.warn("Mail to {} goes out without its attachment(s): {}", toEmail, reason);
        if (postMail(host, plainPayload(toEmail, subject, bodyHtml))) {
            return new EmailDelivery(true, true, reason);
        }
        return EmailDelivery.failed("The mail service did not accept the message");
    }

    private Map<String, Object> plainPayload(String toEmail, String subject, String bodyHtml) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("to", Arrays.asList(toEmail));
        payload.put("subject", subject);
        payload.put("text", bodyHtml);
        payload.put("projectId", configurationService.getMailServerProjectUuid());
        return payload;
    }

    /**
     * The attachment endpoint's limits, checked before the call so a document that cannot travel
     * still produces a message (with a reason the admin can read) instead of an error page.
     */
    private String attachmentPrecheck(String subject, String bodyHtml, List<EmailAttachment> attachments) {
        if (attachments.size() > MAX_ATTACHMENTS) {
            return "there are more attachments than the mail service accepts (" + MAX_ATTACHMENTS + ")";
        }
        if (subject != null && subject.length() > MAX_SUBJECT_CHARS) {
            return "the subject is too long for the attachment endpoint";
        }
        if (bodyHtml != null && bodyHtml.length() > MAX_BODY_CHARS) {
            return "the message body is too long for the attachment endpoint (" + MAX_BODY_CHARS + " characters)";
        }
        long total = 0;
        for (EmailAttachment attachment : attachments) {
            if (attachment.getFilename() == null || !ATTACHMENT_FILENAME.matcher(attachment.getFilename()).matches()) {
                return "the attachment name '" + attachment.getFilename() + "' is not accepted by the mail service";
            }
            if (decode(attachment) == null) {
                return "the attachment '" + attachment.getFilename() + "' could not be decoded";
            }
            total += decodeLength(attachment);
        }
        if (total > MAX_ATTACHMENT_BYTES) {
            return "the attachments exceed the mail service limit of 8 MB";
        }
        return null;
    }

    /** Posts the message and its documents to {@code send-with-attachments}. */
    private AttachmentSend postAttachmentMail(String host, String toEmail, String subject, String bodyHtml,
                                              List<EmailAttachment> attachments) {
        try {
            Map<String, Object> message = new LinkedHashMap<>();
            message.put("projectId", configurationService.getMailServerProjectUuid());
            message.put("to", toEmail);
            message.put("subject", subject);
            message.put("text", bodyHtml);

            HttpHeaders jsonHeaders = new HttpHeaders();
            jsonHeaders.setContentType(MediaType.APPLICATION_JSON);
            MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
            form.add("message", new HttpEntity<>(JSON.writeValueAsString(message), jsonHeaders));

            for (EmailAttachment attachment : attachments) {
                byte[] content = decode(attachment);
                HttpHeaders fileHeaders = new HttpHeaders();
                fileHeaders.setContentType(MediaType.parseMediaType(attachment.getContentType()));
                form.add("files", new HttpEntity<>(new NamedByteArrayResource(content, attachment.getFilename()),
                        fileHeaders));
            }

            HttpHeaders headers = authHeaders();
            headers.setContentType(MediaType.MULTIPART_FORM_DATA);
            String endpoint = host + ATTACHMENT_MAIL_PATH;
            ResponseEntity<String> response = restTemplate.postForEntity(endpoint,
                    new HttpEntity<>(form, headers), String.class);
            if (response.getStatusCode().is2xxSuccessful()) {
                log.info("Email with {} attachment(s) sent to: {}", attachments.size(), toEmail);
                return AttachmentSend.SENT;
            }
            log.warn("Mail service refused the attachment payload for {}: {}", toEmail, response.getStatusCode());
            return AttachmentSend.FAILED;
        } catch (org.springframework.web.client.HttpClientErrorException e) {
            // 400/413 mean the payload was refused before anything was sent, so the message can
            // still go out without the documents. Any other 4xx is a configuration problem.
            log.warn("Mail service refused the attachment payload for {}: {} {}", toEmail,
                    e.getStatusCode(), e.getResponseBodyAsString());
            int status = e.getStatusCode().value();
            return status == 400 || status == 413 ? AttachmentSend.REJECTED : AttachmentSend.FAILED;
        } catch (org.springframework.web.client.HttpServerErrorException e) {
            log.warn("Mail service could not handle the attachments for {}: {} {}", toEmail,
                    e.getStatusCode(), e.getResponseBodyAsString());
            // 503 = the attachment transport is unavailable (e.g. SMTP without TLS/SSL) and
            // nothing was stored, so the message itself can still be delivered without them.
            // 502 = the message was stored but sending it failed; retrying could duplicate it.
            return e.getStatusCode().value() == 503 ? AttachmentSend.REJECTED : AttachmentSend.FAILED;
        } catch (RestClientException e) {
            // Transport failure: the request may or may not have reached the service.
            log.error("Error sending email with attachments to {}: {}", toEmail, e.getMessage());
            return AttachmentSend.FAILED;
        } catch (Exception e) {
            log.error("Could not build the attachment payload for {}: {}", toEmail, e.getMessage());
            return AttachmentSend.REJECTED;
        }
    }

    private enum AttachmentSend { SENT, REJECTED, FAILED }

    /** A byte resource that keeps the file name the mail service stores and shows. */
    private static final class NamedByteArrayResource extends ByteArrayResource {

        private final String filename;

        private NamedByteArrayResource(byte[] content, String filename) {
            super(content);
            this.filename = filename;
        }

        @Override
        public String getFilename() {
            return filename;
        }
    }

    private static byte[] decode(EmailAttachment attachment) {
        try {
            return Base64.getDecoder().decode(attachment.getBase64Content());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static long decodeLength(EmailAttachment attachment) {
        String content = attachment.getBase64Content();
        return content == null ? 0 : (long) content.length() * 3 / 4;
    }

    /** Basic-auth headers; also the base for the multipart request. */
    private HttpHeaders authHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        String mailUsername = configurationService.getMailServerUsername();
        String mailPassword = configurationService.getMailServerPassword();
        if (mailUsername != null && !mailUsername.isEmpty()
                && mailPassword != null && !mailPassword.isEmpty()) {
            String auth = mailUsername + ":" + mailPassword;
            byte[] encodedAuth = Base64.getEncoder().encode(auth.getBytes(StandardCharsets.UTF_8));
            headers.set("Authorization", "Basic " + new String(encodedAuth));
        }
        return headers;
    }

    private boolean postMail(String host, Map<String, Object> payload) {
        try {
            HttpEntity<Map<String, Object>> request = new HttpEntity<>(payload, authHeaders());
            String mailEndpoint = host + REGISTER_MAIL_PATH;
            ResponseEntity<String> response = restTemplate.postForEntity(mailEndpoint, request, String.class);
            HttpStatus status = (HttpStatus) response.getStatusCode();
            if (!status.is2xxSuccessful()) {
                log.error("Failed to send email to {}. Status: {}, Response: {}",
                        payload.get("to"), status, response.getBody());
                return false;
            }
            log.info("Email sent successfully to: {}", payload.get("to"));
            return true;
        } catch (Exception e) {
            log.error("Error sending email to {}: {}", payload.get("to"), e.getMessage());
            return false;
        }
    }
}

package com.mosque.crm.service;

import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import com.mosque.crm.dto.EmailAttachment;

import freemarker.template.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

/**
 * The mail service ignores an {@code attachments} array on {@code register-mail}; documents only
 * travel through {@code send-with-attachments} (multipart). Getting this wrong is invisible: the
 * mail is still delivered, just without the member guide.
 */
class EmailServiceAttachmentTest {

    private static final String HOST = "http://mail.example.test";
    private static final String ATTACHMENT_ENDPOINT = HOST + "/rest/v1/api/send-with-attachments";
    private static final String PLAIN_ENDPOINT = HOST + "/rest/v1/api/register-mail";

    private final ConfigurationService configuration = mock(ConfigurationService.class);
    private final EmailService service = new EmailService(configuration, mock(Configuration.class));

    private MockRestServiceServer server() {
        RestTemplate restTemplate = (RestTemplate) ReflectionTestUtils.getField(service, "restTemplate");
        return MockRestServiceServer.bindTo(restTemplate).build();
    }

    private EmailAttachment guide() {
        return new EmailAttachment("member-guide.pdf", "application/pdf",
                Base64.getEncoder().encodeToString("%PDF-1.4 guide".getBytes()));
    }

    @Test
    void documentsGoThroughTheMultipartEndpoint() {
        when(configuration.getMailServerHost()).thenReturn(HOST);
        when(configuration.getMailServerProjectUuid()).thenReturn("project-uuid");
        MockRestServiceServer server = server();
        server.expect(requestTo(ATTACHMENT_ENDPOINT))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("member-guide.pdf")))
                .andRespond(withStatus(HttpStatus.OK));

        EmailService.EmailDelivery delivery = service.sendTemplateEmail(
                "member@example.com", "Subject", "<p>Hello</p>", List.of(guide()));

        assertThat(delivery.sent()).isTrue();
        assertThat(delivery.attachmentsDropped()).isFalse();
        server.verify();
    }

    @Test
    void aRefusedAttachmentStillDeliversTheMessageAndSaysSo() {
        when(configuration.getMailServerHost()).thenReturn(HOST);
        when(configuration.getMailServerProjectUuid()).thenReturn("project-uuid");
        MockRestServiceServer server = server();
        server.expect(requestTo(ATTACHMENT_ENDPOINT)).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        server.expect(requestTo(PLAIN_ENDPOINT)).andRespond(withStatus(HttpStatus.OK));

        EmailService.EmailDelivery delivery = service.sendTemplateEmail(
                "member@example.com", "Subject", "<p>Hello</p>", List.of(guide()));

        assertThat(delivery.sent()).isTrue();
        assertThat(delivery.attachmentsDropped()).isTrue();
        assertThat(delivery.reason()).contains("without them");
        server.verify();
    }

    /**
     * 503 means the attachment transport is unavailable (the mail service requires TLS/SSL SMTP
     * for documents) and nothing was stored — the message itself can still go out.
     */
    @Test
    void anUnavailableAttachmentTransportStillDeliversTheMessageAndSaysSo() {
        when(configuration.getMailServerHost()).thenReturn(HOST);
        when(configuration.getMailServerProjectUuid()).thenReturn("project-uuid");
        MockRestServiceServer server = server();
        server.expect(requestTo(ATTACHMENT_ENDPOINT)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo(PLAIN_ENDPOINT)).andRespond(withStatus(HttpStatus.OK));

        EmailService.EmailDelivery delivery = service.sendTemplateEmail(
                "member@example.com", "Subject", "<p>Hello</p>", List.of(guide()));

        assertThat(delivery.sent()).isTrue();
        assertThat(delivery.attachmentsDropped()).isTrue();
        server.verify();
    }

    /**
     * A 502 means the message was already stored and its send failed — a retry without the
     * attachment could duplicate it, so report the failure instead.
     */
    @Test
    void aServerErrorIsReportedAndNotRetriedWithoutTheAttachment() {
        when(configuration.getMailServerHost()).thenReturn(HOST);
        when(configuration.getMailServerProjectUuid()).thenReturn("project-uuid");
        MockRestServiceServer server = server();
        server.expect(requestTo(ATTACHMENT_ENDPOINT))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        EmailService.EmailDelivery delivery = service.sendTemplateEmail(
                "member@example.com", "Subject", "<p>Hello</p>", List.of(guide()));

        assertThat(delivery.sent()).isFalse();
        assertThat(delivery.reason()).contains("could not confirm");
        server.verify();
    }

    @Test
    void aBodyTooLongForTheAttachmentEndpointFallsBackToAPlainMail() {
        when(configuration.getMailServerHost()).thenReturn(HOST);
        when(configuration.getMailServerProjectUuid()).thenReturn("project-uuid");
        MockRestServiceServer server = server();
        server.expect(requestTo(PLAIN_ENDPOINT)).andRespond(withStatus(HttpStatus.OK));

        EmailService.EmailDelivery delivery = service.sendTemplateEmail(
                "member@example.com", "Subject", "x".repeat(32_001), List.of(guide()));

        assertThat(delivery.sent()).isTrue();
        assertThat(delivery.attachmentsDropped()).isTrue();
        assertThat(delivery.reason()).contains("too long");
        server.verify();
    }

    @Test
    void aMessageWithoutDocumentsUsesThePlainEndpoint() {
        when(configuration.getMailServerHost()).thenReturn(HOST);
        when(configuration.getMailServerProjectUuid()).thenReturn("project-uuid");
        MockRestServiceServer server = server();
        server.expect(requestTo(PLAIN_ENDPOINT)).andRespond(withStatus(HttpStatus.OK));

        EmailService.EmailDelivery delivery = service.sendTemplateEmail(
                "member@example.com", "Subject", "<p>Hello</p>", List.of());

        assertThat(delivery.sent()).isTrue();
        assertThat(delivery.attachmentsDropped()).isFalse();
        server.verify();
    }
}

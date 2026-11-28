package com.mosque.crm.service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;
import com.mosque.crm.dto.EmailAttachment;
import com.mosque.crm.entity.Organization;

/**
 * The member-facing user guide ("everything a member can do") in English and Dutch.
 *
 * <p>The text lives next to the code as {@code manual/member-guide-en.md} and
 * {@code manual/member-guide-nl.md} and is the single source of truth: the same files are
 * rendered to a PDF that is attached to the "membership approved" message, and served by
 * {@code GET /api/public/manuals/member-guide} so an organization can hand out a link.
 *
 * <p>The renderer understands a deliberately small Markdown subset — {@code #}/{@code ##}/
 * {@code ###} headings, {@code -} bullets, {@code 1.} numbered lines, {@code >} notes and
 * {@code **bold**} — so the text stays easy to edit without a layout tool.
 */
@Service
public class MemberGuideService {

    private static final Logger log = LoggerFactory.getLogger(MemberGuideService.class);

    public static final String LANGUAGE_EN = "en";
    public static final String LANGUAGE_NL = "nl";

    private static final String RESOURCE_EN = "manual/member-guide-en.md";
    private static final String RESOURCE_NL = "manual/member-guide-nl.md";

    private static final Color COLOR_PRIMARY = new Color(4, 120, 87);
    private static final Color COLOR_GOLD = new Color(212, 175, 55);
    private static final Color COLOR_TEXT = new Color(28, 25, 23);
    private static final Color COLOR_MUTED = new Color(107, 114, 128);

    /** Resource text is read once per language; the PDF itself is rendered on demand. */
    private final Map<String, String> templateCache = new ConcurrentHashMap<>();

    private final ConfigurationService configurationService;

    public MemberGuideService(ConfigurationService configurationService) {
        this.configurationService = configurationService;
    }

    /** Maps any incoming language tag to the languages the guide exists in. */
    public String supportedLanguage(String language) {
        return LANGUAGE_NL.equalsIgnoreCase(language) ? LANGUAGE_NL : LANGUAGE_EN;
    }

    /** The file name used for the attachment and the download. */
    public String filename(String language) {
        return LANGUAGE_NL.equals(supportedLanguage(language))
                ? "ledenhandleiding.pdf"
                : "member-guide.pdf";
    }

    /**
     * Public download URL for the guide, used as the {@code {{member.guide.url}}} placeholder
     * and as the sample value in the message template editor.
     */
    public String publicUrl(Organization organization, String language) {
        String path = "/api/public/manuals/member-guide?lang=" + supportedLanguage(language);
        String handle = organization == null ? null : trimToNull(organization.getHandle());
        if (handle != null) {
            return configurationService.getFrontendProtocol() + "://" + handle + "."
                    + configurationService.getFrontendBaseDomain() + path + "&handle=" + handle;
        }
        return configurationService.getFrontendProtocol() + "://"
                + configurationService.getFrontendBaseDomain() + path;
    }

    /** The guide rendered to PDF, ready to attach to an email or to serve over HTTP. */
    public byte[] renderPdf(String language, Organization organization) {
        return toPdf(renderText(language, organization), organization, supportedLanguage(language));
    }

    /**
     * The guide with its placeholders filled in, as plain Markdown. Used by the PDF renderer,
     * the tests and any future on-screen preview.
     */
    public String renderText(String language, Organization organization) {
        String lang = supportedLanguage(language);
        return substitute(markdown(lang), variables(organization, lang));
    }

    /** The guide as a mail attachment, or {@code null} when rendering failed. */
    public EmailAttachment attachment(Organization organization, String language) {
        byte[] pdf = renderPdf(language, organization);
        if (pdf == null || pdf.length == 0) {
            return null;
        }
        return new EmailAttachment(filename(language), "application/pdf",
                Base64.getEncoder().encodeToString(pdf));
    }

    /** The raw Markdown for a language, with fallback to English. */
    public String markdown(String language) {
        String lang = supportedLanguage(language);
        return templateCache.computeIfAbsent(lang, this::loadResource);
    }

    private String loadResource(String language) {
        String resource = LANGUAGE_NL.equals(language) ? RESOURCE_NL : RESOURCE_EN;
        try (InputStream in = new ClassPathResource(resource).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.error("Could not read the member guide resource {}: {}", resource, e.getMessage(), e);
            return "# Member guide\n\nThe guide text could not be loaded.\n";
        }
    }

    private Map<String, String> variables(Organization organization, String language) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("app.name", configurationService.getAppName());
        values.put("organization.name", organization == null || trimToNull(organization.getName()) == null
                ? configurationService.getAppName()
                : organization.getName().trim());
        values.put("organization.contact", contactLine(organization, language));
        values.put("login.url", loginUrl(organization));
        return values;
    }

    /** The address a member signs in at: the organization's own subdomain when it has one. */
    private String loginUrl(Organization organization) {
        String handle = organization == null ? null : trimToNull(organization.getHandle());
        if (handle != null) {
            return configurationService.getFrontendProtocol() + "://" + handle + "."
                    + configurationService.getFrontendBaseDomain();
        }
        return configurationService.getAppBaseUrl();
    }

    /**
     * "email, phone or website" of the organization, or a phrase that tells the reader to ask
     * an administrator. Never leaves a dangling separator behind.
     */
    private String contactLine(Organization organization, String language) {
        boolean dutch = LANGUAGE_NL.equals(language);
        String fallback = dutch
                ? "de beheerder van uw organisatie"
                : "your organization's administrator";
        if (organization == null) {
            return fallback;
        }
        StringBuilder sb = new StringBuilder();
        for (String part : new String[] {
                trimToNull(organization.getEmail()),
                trimToNull(organization.getPhone()),
                trimToNull(organization.getWebsite()) }) {
            if (part == null) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(part);
        }
        return sb.length() == 0 ? fallback : sb.toString();
    }

    private String substitute(String text, Map<String, String> values) {
        String result = text == null ? "" : text;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String replacement = entry.getValue() == null ? "" : entry.getValue();
            result = result.replace("{{" + entry.getKey() + "}}", replacement);
        }
        return result;
    }

    // ==================== PDF ====================

    private byte[] toPdf(String content, Organization organization, String language) {
        boolean dutch = LANGUAGE_NL.equals(language);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4, 54, 54, 52, 60);
            PdfWriter writer = PdfWriter.getInstance(doc, out);
            writer.setPageEvent(new PageFooter(
                    configurationService.getAppName() + (dutch ? " — Ledenhandleiding" : " — Member guide"),
                    FontFactory.getFont(FontFactory.HELVETICA, 8, COLOR_MUTED)));
            doc.open();

            Font h1 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 21, COLOR_PRIMARY);
            Font h2 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14, COLOR_PRIMARY);
            Font h3 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11.5f, COLOR_TEXT);
            Font body = FontFactory.getFont(FontFactory.HELVETICA, 10, COLOR_TEXT);
            Font bodyBold = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, COLOR_TEXT);
            Font note = FontFactory.getFont(FontFactory.HELVETICA_OBLIQUE, 9.5f, COLOR_MUTED);
            Font small = FontFactory.getFont(FontFactory.HELVETICA, 8.5f, COLOR_MUTED);

            if (organization != null && trimToNull(organization.getName()) != null) {
                Paragraph org = new Paragraph(organization.getName().trim(),
                        FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9.5f, COLOR_GOLD));
                org.setSpacingAfter(2f);
                doc.add(org);
            }

            boolean firstHeading = true;
            for (String rawLine : content.replace("\r\n", "\n").split("\n")) {
                String line = rawLine.trim();
                if (line.isEmpty() || line.equals("---")) {
                    continue;
                }
                if (line.startsWith("### ")) {
                    Paragraph p = new Paragraph(inline(line.substring(4), h3, h3));
                    p.setSpacingBefore(10f);
                    p.setSpacingAfter(3f);
                    doc.add(p);
                } else if (line.startsWith("## ")) {
                    Paragraph p = new Paragraph(inline(line.substring(3), h2, h2));
                    p.setSpacingBefore(16f);
                    p.setSpacingAfter(5f);
                    doc.add(p);
                } else if (line.startsWith("# ")) {
                    Paragraph p = new Paragraph(inline(line.substring(2), h1, h1));
                    p.setSpacingAfter(4f);
                    doc.add(p);
                    if (firstHeading) {
                        String stamp = (dutch ? "Versie van " : "Version of ")
                                + LocalDate.now().format(DateTimeFormatter.ofPattern(dutch ? "d MMMM yyyy" : "d MMMM yyyy", dutch ? new Locale("nl") : Locale.ENGLISH));
                        Paragraph meta = new Paragraph(stamp, small);
                        meta.setSpacingAfter(10f);
                        doc.add(meta);
                        firstHeading = false;
                    }
                } else if (line.startsWith("> ")) {
                    Paragraph p = new Paragraph(inline(line.substring(2), note, note));
                    p.setIndentationLeft(12f);
                    p.setSpacingBefore(4f);
                    p.setSpacingAfter(6f);
                    doc.add(p);
                } else if (line.startsWith("- ")) {
                    Paragraph p = new Paragraph();
                    p.add(new Chunk("\u2022  ", bodyBold));
                    p.add(inline(line.substring(2), body, bodyBold));
                    p.setIndentationLeft(14f);
                    p.setSpacingAfter(3f);
                    doc.add(p);
                } else if (line.matches("^\\d+\\.\\s.*")) {
                    int dot = line.indexOf(' ');
                    Paragraph p = new Paragraph();
                    p.add(new Chunk(line.substring(0, dot + 1) + "  ", bodyBold));
                    p.add(inline(line.substring(dot + 1), body, bodyBold));
                    p.setIndentationLeft(14f);
                    p.setSpacingAfter(3f);
                    doc.add(p);
                } else {
                    Paragraph p = new Paragraph(inline(line, body, bodyBold));
                    p.setAlignment(Element.ALIGN_JUSTIFIED);
                    p.setSpacingAfter(5f);
                    doc.add(p);
                }
            }

            doc.close();
            return out.toByteArray();
        } catch (Exception e) {
            log.error("Failed to generate the member guide PDF ({}): {}", language, e.getMessage(), e);
            return null;
        }
    }

    /** Splits {@code **bold**} runs out of a line and keeps the rest in the base font. */
    private Phrase inline(String text, Font base, Font bold) {
        Phrase phrase = new Phrase();
        String[] parts = text.split("\\*\\*", -1);
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isEmpty()) {
                continue;
            }
            phrase.add(new Chunk(parts[i], i % 2 == 1 ? bold : base));
        }
        return phrase;
    }

    private static final class PageFooter extends PdfPageEventHelper {

        private final String label;
        private final Font font;

        private PageFooter(String label, Font font) {
            this.label = label;
            this.font = font;
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            String text = label + "  ·  " + writer.getPageNumber();
            ColumnText.showTextAligned(writer.getDirectContent(), Element.ALIGN_CENTER,
                    new Phrase(text, font),
                    (document.left() + document.right()) / 2,
                    document.bottom() - 24, 0);
        }
    }

    private static String trimToNull(String value) {
        String trimmed = trimToEmpty(value).trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value;
    }
}

package com.mosque.crm.service;

import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.lowagie.text.Document;
import com.lowagie.text.pdf.PdfCopy;
import com.lowagie.text.pdf.PdfReader;
import com.mosque.crm.dto.EmailAttachment;

/**
 * Joins several PDF attachments into one document.
 *
 * <p>A WhatsApp message carries a single document, so when a message must deliver both the
 * member guide and the membership terms they travel together as one file. Email keeps the two
 * documents separate, because a mail can carry multiple attachments.
 */
@Service
public class PdfMergeService {

    private static final Logger log = LoggerFactory.getLogger(PdfMergeService.class);

    /**
     * @param filename  name of the combined document
     * @param documents documents to append in order (at least two)
     * @return the merged attachment, or the first document when merging is not possible
     */
    public EmailAttachment merge(String filename, List<EmailAttachment> documents) {
        if (documents == null || documents.isEmpty()) {
            return null;
        }
        if (documents.size() == 1) {
            return documents.get(0);
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document document = new Document();
            PdfCopy copy = new PdfCopy(document, out);
            document.open();
            for (EmailAttachment attachment : documents) {
                byte[] bytes = Base64.getDecoder().decode(attachment.getBase64Content());
                PdfReader reader = new PdfReader(bytes);
                try {
                    for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                        copy.addPage(copy.getImportedPage(reader, page));
                    }
                } finally {
                    reader.close();
                }
            }
            document.close();
            return new EmailAttachment(filename, "application/pdf",
                    Base64.getEncoder().encodeToString(out.toByteArray()));
        } catch (Exception e) {
            // Never lose the message over a failed merge: send the primary document alone.
            log.error("Could not merge the PDF attachments into {}: {}", filename, e.getMessage(), e);
            return documents.get(0);
        }
    }
}

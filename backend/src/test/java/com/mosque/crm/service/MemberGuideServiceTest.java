package com.mosque.crm.service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.mosque.crm.entity.Organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * The member guide is attached to the "membership approved" message, so it must render to a
 * real PDF in both languages and every placeholder must be filled before it leaves the app.
 */
@ExtendWith(MockitoExtension.class)
class MemberGuideServiceTest {

    @Mock private ConfigurationService configuration;
    @InjectMocks private MemberGuideService guideService;

    private Organization organization() {
        Organization org = new Organization();
        org.setName("Moskee Baitur Rochim");
        org.setHandle("baitur");
        org.setEmail("info@baitur.example");
        org.setPhone("+597 400 100");
        org.setWebsite("https://baitur.example");
        return org;
    }

    @Test
    void englishGuideUsesTheOrganisationDetailsAndNoPlaceholders() {
        when(configuration.getAppName()).thenReturn("MemberFlow");

        String text = guideService.renderText("en", organization());

        assertThat(text).contains("Moskee Baitur Rochim");
        assertThat(text).contains("info@baitur.example");
        assertThat(text).contains("**Sign In**");
        assertThat(text).doesNotContain("{{");
    }

    @Test
    void dutchGuideIsDutchAndUsesTheDutchLabels() {
        when(configuration.getAppName()).thenReturn("MemberFlow");

        String text = guideService.renderText("nl", organization());

        assertThat(text).contains("Handleiding voor leden");
        assertThat(text).contains("**Aanmelden**");
        assertThat(text).contains("Mijn bedrijven");
        assertThat(text).doesNotContain("{{");
    }

    @Test
    void unknownLanguageFallsBackToEnglish() {
        assertThat(guideService.supportedLanguage("de")).isEqualTo("en");
        assertThat(guideService.filename("de")).isEqualTo("member-guide.pdf");
        assertThat(guideService.filename("nl")).isEqualTo("ledenhandleiding.pdf");
    }

    @Test
    void missingContactDetailsReadAsAPhraseInsteadOfAnEmptyList() {
        when(configuration.getAppName()).thenReturn("MemberFlow");
        Organization bare = new Organization();
        bare.setName("Small Mosque");

        assertThat(guideService.renderText("en", bare))
                .contains("your organization's administrator")
                .doesNotContain("{{");
        assertThat(guideService.renderText("nl", bare))
                .contains("de beheerder van uw organisatie");
    }

    @Test
    void bothLanguagesRenderToARealPdf() throws Exception {
        when(configuration.getAppName()).thenReturn("MemberFlow");

        for (String language : new String[] { "en", "nl" }) {
            byte[] pdf = guideService.renderPdf(language, organization());

            assertThat(pdf).isNotNull();
            assertThat(pdf.length).isGreaterThan(2000);
            assertThat(new String(pdf, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");

            PdfReader reader = new PdfReader(pdf);
            try {
                assertThat(reader.getNumberOfPages()).isGreaterThanOrEqualTo(2);
                String firstPage = new PdfTextExtractor(reader).getTextFromPage(1);
                assertThat(firstPage).contains("Moskee Baitur Rochim");
                assertThat(firstPage).doesNotContain("{{");
            } finally {
                reader.close();
            }
        }
    }

    @Test
    void publicUrlPointsAtTheOrganisationSubdomain() {
        when(configuration.getFrontendProtocol()).thenReturn("https");
        when(configuration.getFrontendBaseDomain()).thenReturn("memberflow.io");

        assertThat(guideService.publicUrl(organization(), "nl"))
                .isEqualTo("https://baitur.memberflow.io/api/public/manuals/member-guide?lang=nl&handle=baitur");
    }

    /**
     * Writes stand-alone copies of both guides (no organisation, so the generic fallbacks are
     * used) into the folder given by {@code -Dguide.out.dir}. This is how the PDFs in
     * {@code docs/user-manual/} are regenerated; it is skipped during a normal test run.
     */
    @Test
    @EnabledIfSystemProperty(named = "guide.out.dir", matches = ".+")
    void writePdfCopiesToTheGivenFolder() throws Exception {
        when(configuration.getAppName()).thenReturn("MemberFlow");
        when(configuration.getAppBaseUrl()).thenReturn("https://app.memberflow.io");

        Path folder = Paths.get(System.getProperty("guide.out.dir"));
        Files.createDirectories(folder);

        for (String language : new String[] { "en", "nl" }) {
            byte[] pdf = guideService.renderPdf(language, null);
            assertThat(pdf).isNotNull();
            Path target = folder.resolve(language.equals("nl") ? "member-guide-nl.pdf" : "member-guide-en.pdf");
            Files.write(target, pdf);
            assertThat(Files.size(target)).isGreaterThan(2000);
        }
    }
}

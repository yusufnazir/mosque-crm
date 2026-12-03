package com.mosque.crm.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PersonPhoneNumbersTest {

    @ParameterizedTest
    @ValueSource(strings = { "8408194 / 442091", "8408194/442091", "8408194 /442091", "8408194/ 442091" })
    void splitsMobileAndLandlineWrittenWithAnySpacing(String raw) {
        var split = PersonPhoneNumbers.split(raw);

        assertThat(split.primary()).isEqualTo("+5978408194");
        assertThat(split.secondary()).isEqualTo("+597442091");
        assertThat(split.problem()).isNull();
    }

    @Test
    void splitsForeignNumberAfterLandline() {
        var split = PersonPhoneNumbers.split("454525/31645464297");

        assertThat(split.primary()).isEqualTo("+597454525");
        assertThat(split.secondary()).isEqualTo("+31645464297");
    }

    @Test
    void promotesOnlyNumberWhenTheFirstPartIsEmpty() {
        var split = PersonPhoneNumbers.split("/+31643218851");

        assertThat(split.primary()).isEqualTo("+31643218851");
        assertThat(split.secondary()).isNull();
        assertThat(split.problem()).isNull();
    }

    @Test
    void keepsAlreadyInternationalSurinameNumberUnchanged() {
        var split = PersonPhoneNumbers.split("+5978518550");

        assertThat(split.primary()).isEqualTo("+5978518550");
        assertThat(split.secondary()).isNull();
    }

    @Test
    void prefixesBareNetherlandsMobile() {
        assertThat(PersonPhoneNumbers.split("31626551275").primary()).isEqualTo("+31626551275");
    }

    @Test
    void keepsUnparseableNumberAsTypedAndReportsIt() {
        var split = PersonPhoneNumbers.split("72155083/8508112");

        assertThat(split.primary()).isEqualTo("72155083");
        assertThat(split.secondary()).isEqualTo("+5978508112");
        assertThat(split.problem()).isEqualTo("number kept as typed");
    }

    @Test
    void dropsDuplicateSecondNumber() {
        var split = PersonPhoneNumbers.split("8518550 / 8518550");

        assertThat(split.primary()).isEqualTo("+5978518550");
        assertThat(split.secondary()).isNull();
    }

    @Test
    void stripsFormattingCharactersFromNationalNumber() {
        assertThat(PersonPhoneNumbers.normalize("(851) 855-0")).isEqualTo("+5978518550");
        assertThat(PersonPhoneNumbers.normalize("851 8550")).isEqualTo("+5978518550");
    }

    @ParameterizedTest
    @CsvSource({
        "+5978811931, +5978811931",
        "5978811931, +5978811931",
        "8811931, +5978811931",
        "881931, +597881931",
        "31614125358, +31614125358",
    })
    void normalizesToE164(String raw, String expected) {
        assertThat(PersonPhoneNumbers.normalize(raw)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = { "0612345678", "623939617", "72155083", "1111111", "call me", "" })
    void rejectsAmbiguousValues(String raw) {
        assertThat(PersonPhoneNumbers.normalize(raw)).isNull();
    }

    @Test
    void emptyInputProducesNoNumbers() {
        assertThat(PersonPhoneNumbers.split(null).isEmpty()).isTrue();
        assertThat(PersonPhoneNumbers.split("   ").isEmpty()).isTrue();
        assertThat(PersonPhoneNumbers.split(" / ").isEmpty()).isTrue();
    }
}

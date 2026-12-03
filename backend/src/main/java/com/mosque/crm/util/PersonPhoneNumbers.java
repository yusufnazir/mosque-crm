package com.mosque.crm.util;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Splitting and normalizing of the free-form phone value stored on a person.
 *
 * <p>People routinely typed two numbers into the single phone field
 * ({@code "8408194 / 442091"}) — usually a mobile plus a landline. This helper splits
 * such values into a primary and a secondary number and normalizes each one to E.164
 * where that is unambiguous ({@code +597} is the default country).</p>
 *
 * <p>Values that cannot be normalized are returned exactly as typed, so a backfill can
 * store them without losing what was entered.</p>
 */
public final class PersonPhoneNumbers {

    /** Suriname calling code; the default for national numbers in this database. */
    public static final String DEFAULT_COUNTRY_CODE = "597";

    /** Separators seen in the data: slash, semicolon and comma, with optional spaces. */
    private static final Pattern SEPARATORS = Pattern.compile("\\s*[/;,]\\s*");

    /** Characters a human may use inside one number. */
    private static final Pattern ALLOWED_CHARACTERS = Pattern.compile("^[0-9+().\\- ]+$");

    private static final Pattern E164 = Pattern.compile("^\\+[1-9][0-9]{6,14}$");
    /** Suriname national number: 6 digits (landline) or 7 digits (mobile / district). */
    private static final Pattern NATIONAL_SURINAME = Pattern.compile("^[1-9][0-9]{5,6}$");
    /** Bare Suriname number without the plus: 597 + 6 or 7 digits. */
    private static final Pattern BARE_SURINAME = Pattern.compile("^597[1-9][0-9]{5,6}$");
    /** Netherlands number without the plus: 31 + 9 digits (e.g. 31626551275). */
    private static final Pattern BARE_NETHERLANDS = Pattern.compile("^31[1-9][0-9]{8}$");

    private PersonPhoneNumbers() {
    }

    /**
     * Result of splitting one stored value.
     *
     * @param primary   first number, normalized when possible, otherwise as typed
     * @param secondary second number, normalized when possible, otherwise as typed
     * @param problem   null when everything was understood; otherwise a short reason
     *                  for the log (the numbers are still filled in where they parsed)
     */
    public record Split(String primary, String secondary, String problem) {
        public boolean isEmpty() {
            return primary == null && secondary == null;
        }
    }

    /** Splits a stored value into up to two numbers. Never throws. */
    public static Split split(String raw) {
        if (raw == null || raw.isBlank()) {
            return new Split(null, null, null);
        }
        String trimmed = raw.trim();
        List<String> parts = new ArrayList<>();
        for (String part : SEPARATORS.split(trimmed, -1)) {
            if (!part.isBlank()) {
                parts.add(part.trim());
            }
        }
        if (parts.isEmpty()) {
            return new Split(null, null, null);
        }
        String first = parts.get(0);
        String primary = normalize(first);
        String problem = primary == null ? "number kept as typed" : null;
        String secondary = null;
        if (parts.size() > 1) {
            String second = parts.get(1);
            secondary = normalize(second);
            if (secondary == null) {
                secondary = second;
                problem = "second number kept as typed";
            }
            if (secondary.equals(primary)) {
                secondary = null;
            }
            if (parts.size() > 2) {
                problem = "more than two numbers; extra parts left out";
            }
        }
        return new Split(primary != null ? primary : first, secondary, problem);
    }

    /**
     * Normalizes one number to E.164.
     *
     * @return the E.164 number, or {@code null} when the input is ambiguous or malformed
     */
    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (!ALLOWED_CHARACTERS.matcher(trimmed).matches()) {
            return null;
        }
        String compact = trimmed.replaceAll("[ ().\\-]", "");
        if (compact.length() < 4) {
            return null;
        }
        if (compact.startsWith("+")) {
            return isE164(compact) ? compact : null;
        }
        if (compact.startsWith("00")) {
            String international = "+" + compact.substring(2);
            return isE164(international) ? international : null;
        }
        if (compact.startsWith("0")) {
            // Suriname has no trunk prefix, so a leading zero means another country's
            // national format; guessing would create wrong numbers.
            return null;
        }
        String candidate;
        String national;
        if (NATIONAL_SURINAME.matcher(compact).matches()) {
            national = compact;
            candidate = "+" + DEFAULT_COUNTRY_CODE + compact;
        } else if (BARE_SURINAME.matcher(compact).matches()) {
            national = compact.substring(DEFAULT_COUNTRY_CODE.length());
            candidate = "+" + compact;
        } else if (BARE_NETHERLANDS.matcher(compact).matches()) {
            national = compact.substring(2);
            candidate = "+" + compact;
        } else {
            return null;
        }
        if (isRepeatedPlaceholder(national)) {
            return null;
        }
        return isE164(candidate) ? candidate : null;
    }

    private static boolean isE164(String value) {
        return E164.matcher(value).matches();
    }

    private static boolean isRepeatedPlaceholder(String digits) {
        if (digits.isEmpty()) {
            return true;
        }
        char first = digits.charAt(0);
        for (int i = 1; i < digits.length(); i++) {
            if (digits.charAt(i) != first) {
                return false;
            }
        }
        return true;
    }
}

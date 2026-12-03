import { isValidPhoneNumber as isValidByMetadata, parsePhoneNumber } from 'react-phone-number-input';

/**
 * Suriname's numbering-plan metadata in libphonenumber only declares six or seven national
 * digits, but Digicel also issues eight-digit mobile numbers beginning with 7
 * (e.g. +597 72155083). Those real numbers must not be rejected as invalid.
 */
const SURINAME_EIGHT_DIGIT_MOBILE = /^7\d{7}$/;

/** `isValidPhoneNumber` plus the Suriname Digicel numbers the metadata does not know yet. */
export function isValidPhoneNumber(value?: string | null): boolean {
  if (!value) return false;
  if (isValidByMetadata(value)) return true;

  const parsed = parsePhoneNumber(value);
  return parsed?.country === 'SR' && SURINAME_EIGHT_DIGIT_MOBILE.test(parsed.nationalNumber);
}

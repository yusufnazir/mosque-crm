package com.mosque.crm.enums;

/**
 * Preferred channel for delivering account activation / setup links.
 *
 * The other channel is always used as a fallback when the preferred one is not possible
 * (no usable contact, WhatsApp not configured, mail service rejects the message, ...).
 */
public enum AccountDeliveryChannel {

    /** Try email first; WhatsApp is only used when email is unavailable or rejected. */
    EMAIL,

    /** Try WhatsApp first; email is used when WhatsApp is unavailable or the number is missing. */
    WHATSAPP
}

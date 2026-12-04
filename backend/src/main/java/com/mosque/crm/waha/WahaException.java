package com.mosque.crm.waha;

/**
 * Signals a WAHA failure.
 *
 * {@code retryable} drives whether the outbound queue tries the message again: client errors
 * (bad number, session not working) are permanent, transport and 5xx errors are not.
 * {@code accountRestricted} separates "this number may not send" from "this message is bad".
 */
public class WahaException extends RuntimeException {

    private final boolean retryable;
    /** true when WAHA's own WhatsApp connection failed, so nothing was sent (hold, don't burn attempts). */
    private final boolean sessionUnavailable;
    /**
     * true when WhatsApp refused because the number itself is restricted. The message is fine,
     * so the queue must be held for that number instead of the row being marked failed.
     */
    private final boolean accountRestricted;

    public WahaException(String message, boolean retryable, Throwable cause) {
        this(message, retryable, false, null);
    }

    public WahaException(String message, boolean retryable) {
        this(message, retryable, false, null);
    }

    public WahaException(String message, boolean retryable, boolean sessionUnavailable, Throwable cause) {
        this(message, retryable, sessionUnavailable, false, cause);
    }

    public WahaException(String message, boolean retryable, boolean sessionUnavailable,
                         boolean accountRestricted, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
        this.sessionUnavailable = sessionUnavailable;
        this.accountRestricted = accountRestricted;
    }

    public boolean isRetryable() {
        return retryable;
    }

    /**
     * {@code true} when the failure came from WAHA's WhatsApp socket (Connection Closed,
     * stream errored, WAHA unreachable). Nothing left the phone, so the dispatcher puts the
     * message back without counting a delivery attempt.
     */
    public boolean isSessionUnavailable() {
        return sessionUnavailable;
    }

    /**
     * {@code true} when WhatsApp reported the sending number itself as restricted. Nothing is
     * wrong with the message, so the dispatcher holds that number's queue and restarts its
     * warm-up instead of spending a delivery attempt.
     */
    public boolean isAccountRestricted() {
        return accountRestricted;
    }
}

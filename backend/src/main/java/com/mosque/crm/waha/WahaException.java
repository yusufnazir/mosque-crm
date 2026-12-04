package com.mosque.crm.waha;

/**
 * Signals a WAHA failure.
 *
 * {@code retryable} drives whether the outbound queue tries the message again: client errors
 * (bad number, session not working) are permanent, transport and 5xx errors are not.
 */
public class WahaException extends RuntimeException {

    private final boolean retryable;
    /** true when WAHA's own WhatsApp connection failed, so nothing was sent (hold, don't burn attempts). */
    private final boolean sessionUnavailable;

    public WahaException(String message, boolean retryable, Throwable cause) {
        this(message, retryable, false, cause);
    }

    public WahaException(String message, boolean retryable) {
        this(message, retryable, false, null);
    }

    public WahaException(String message, boolean retryable, boolean sessionUnavailable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
        this.sessionUnavailable = sessionUnavailable;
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
}

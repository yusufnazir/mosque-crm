package com.mosque.crm.service;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.mosque.crm.config.WahaProperties;
import com.mosque.crm.entity.ScheduledJobConfig;
import com.mosque.crm.entity.WhatsAppChannel;
import com.mosque.crm.entity.WhatsAppOutboundMessage;
import com.mosque.crm.repository.WhatsAppOptOutRepository;
import com.mosque.crm.scheduler.ScheduledJob;
import com.mosque.crm.util.PhoneUtils;
import com.mosque.crm.waha.WahaChatId;
import com.mosque.crm.waha.WahaClient;
import com.mosque.crm.waha.WahaException;
import com.mosque.crm.waha.WahaSessionStatus;

/**
 * Sends queued WhatsApp messages — one at a time, never in a loop, never from a request.
 *
 * Every row already carries the channel it was queued for, so this worker never chooses a
 * number: it reads {@code channel_id} plus the session snapshot, confirms that channel is still
 * enabled, and sends through exactly that session. A retry reuses the same session, so a
 * message can never drift to another number.
 *
 * Every tick:
 * <ol>
 *   <li>asks the rate limiter whether sending is allowed right now (quiet hours, hourly and
 *       warm-up daily caps). If not, the whole queue is pushed to the next permitted moment;</li>
 *   <li>claims exactly one due message from an enabled channel (pessimistic lock, so instances
 *       cannot double-send) — never sooner than one randomized delay after the previous
 *       send, even when a backlog is overdue;</li>
 *   <li>checks that this message's session is connected (cached briefly per session) — a number
 *       that is offline holds its messages instead of burning delivery attempts;</li>
 *   <li>shows a typing indicator for 2–4 s scaled to the message length, sends it, then re-paces
 *       the whole waiting queue by randomized delays from the real send moment.</li>
 * </ol>
 *
 * Registered as a {@link ScheduledJob} so the platform admin can pause sending, change the
 * poll interval or trigger a tick from the Schedulers view without a restart.
 */
@Component
public class WhatsAppDispatcher implements ScheduledJob {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppDispatcher.class);

    public static final String JOB_KEY = "whatsapp.dispatcher";
    public static final int DEFAULT_POLL_SECONDS = 5;
    private static final long DEFAULT_INITIAL_DELAY_SECONDS = 15L;

    /** A session whose state is known is not polled more often than this. */
    private static final long SESSION_CACHE_MILLIS = 60_000L;

    /** Used when the effective settings cannot be read (a broken settings row must not stop recovery). */
    private static final int DEFAULT_STALE_SENDING_MINUTES = 10;

    private final WhatsAppOutboundService outboundService;
    private final WhatsAppRateLimiter rateLimiter;
    private final WhatsAppOptOutRepository optOutRepository;
    private final WhatsAppChannelService channelService;
    private final WahaClient wahaClient;
    private final WahaSettingsService wahaSettings;
    private final ActivationLinkService activationLinkService;

    /** Last known state per WAHA session, so an offline number is not polled every tick. */
    private final Map<String, CachedStatus> sessionStates = new ConcurrentHashMap<>();

    private record CachedStatus(WahaSessionStatus status, long checkedAt) {
    }

    public WhatsAppDispatcher(WhatsAppOutboundService outboundService,
                              WhatsAppRateLimiter rateLimiter,
                              WhatsAppOptOutRepository optOutRepository,
                              WhatsAppChannelService channelService,
                              WahaClient wahaClient,
                              WahaSettingsService wahaSettings,
                              ActivationLinkService activationLinkService) {
        this.outboundService = outboundService;
        this.rateLimiter = rateLimiter;
        this.optOutRepository = optOutRepository;
        this.channelService = channelService;
        this.wahaClient = wahaClient;
        this.wahaSettings = wahaSettings;
        this.activationLinkService = activationLinkService;
    }

    // ─── ScheduledJob ─────────────────────────────────────────────────────────

    @Override
    public String key() {
        return JOB_KEY;
    }

    @Override
    public String label() {
        return "WhatsApp queue dispatcher";
    }

    @Override
    public String description() {
        return "Sends one queued WhatsApp message per tick from the channel it was queued for, respecting the pacing, caps and quiet hours configured in Settings → WhatsApp.";
    }

    @Override
    public String defaultTriggerType() {
        return ScheduledJobConfig.TriggerType.FIXED_DELAY;
    }

    @Override
    public Integer defaultFixedDelaySeconds() {
        return DEFAULT_POLL_SECONDS;
    }

    @Override
    public long initialDelaySeconds() {
        return DEFAULT_INITIAL_DELAY_SECONDS;
    }

    @Override
    public void run() {
        tick();
    }

    /** One dispatch pass. Kept public so it can be invoked directly in tests. */
    public void tick() {
        recoverStaleClaims();
        if (!wahaClient.isConfigured()) {
            return;
        }
        try {
            LocalDateTime now = LocalDateTime.now();
            WhatsAppRateLimiter.Decision decision = rateLimiter.check(now);
            if (!decision.allowed()) {
                if (WhatsAppRateLimiter.REASON_QUIET_HOURS.equals(decision.reason())) {
                    // Rows an administrator released with "Start sending now" may go out around
                    // the clock; the hourly/daily caps still apply to them, and everything else
                    // waits for the quiet window to end.
                    WhatsAppRateLimiter.Decision caps = rateLimiter.checkCaps(now);
                    if (!caps.allowed()) {
                        int deferred = outboundService.deferDue(caps.retryAt());
                        if (deferred > 0) {
                            log.info("WhatsApp sending paused ({}), {} message(s) moved to {}",
                                    caps.reason(), deferred, caps.retryAt());
                        }
                        return;
                    }
                    outboundService.claimNextIgnoringQuietHours().ifPresent(this::send);
                    return;
                }
                int deferred = outboundService.deferDue(decision.retryAt());
                if (deferred > 0) {
                    log.info("WhatsApp sending paused ({}), {} message(s) moved to {}",
                            decision.reason(), deferred, decision.retryAt());
                }
                return;
            }

            Optional<WhatsAppOutboundMessage> claimed = outboundService.claimNext();
            if (claimed.isEmpty()) {
                return;
            }
            send(claimed.get());
        } catch (Exception e) {
            // The poller must survive anything, otherwise the queue silently stops
            log.error("WhatsApp dispatcher tick failed: {}", e.getMessage(), e);
        }
    }

    /**
     * Repairs rows a previous worker claimed and never finished. Runs before the configured-check,
     * so an installation whose WAHA is not set up (or a queue inside quiet hours) still recovers
     * from an interrupted send instead of carrying a phantom SENDING row forever. Only the job
     * itself has to be enabled.
     *
     * A failure here must never stop the poller, so it is caught separately from the tick body.
     */
    private void recoverStaleClaims() {
        try {
            WahaProperties settings = wahaSettings.effective();
            int minutes = settings == null
                    ? DEFAULT_STALE_SENDING_MINUTES
                    : settings.getStaleSendingMinutes();
            int recovered = outboundService.reapStaleSending(minutes);
            if (recovered > 0) {
                log.warn("WhatsApp queue recovery: {} message(s) had been left in SENDING and are now FAILED",
                        recovered);
            }
        } catch (Exception e) {
            log.warn("WhatsApp queue recovery failed, leaving the queue untouched: {}", e.getMessage());
        }
    }

    private void send(WhatsAppOutboundMessage message) {
        String phone = message.getRecipientPhone();

        // Which number must this leave from? Read from the row, never re-resolved.
        WhatsAppChannel channel = channelService.findById(message.getChannelId()).orElse(null);
        if (channel == null) {
            outboundService.markSkipped(message.getId(),
                    "The WhatsApp channel for this message no longer exists");
            log.warn("Skipped WhatsApp message {}: channel {} is gone", message.getId(), message.getChannelId());
            return;
        }
        if (!channel.isEnabled()) {
            outboundService.markSkipped(message.getId(),
                    "The WhatsApp channel '" + channel.getLabel() + "' is disabled");
            log.info("Skipped WhatsApp message {}: channel '{}' is disabled", message.getId(), channel.getLabel());
            return;
        }
        String session = message.getWahaSession() != null && !message.getWahaSession().isBlank()
                ? message.getWahaSession()
                : channel.getWahaSession();

        // Nothing can be sent while this number is logged out or scanning
        WahaSessionStatus status = status(session);
        if (!status.isWorking()) {
            int holdMinutes = Math.max(1, wahaSettings.effective().getOfflineRetryMinutes());
            LocalDateTime retryAt = LocalDateTime.now().plusMinutes(holdMinutes);
            outboundService.release(message.getId(), retryAt,
                    "WAHA session '" + session + "' is " + status.name());
            log.info("WhatsApp message {} held: session '{}' is {} (retry at {})",
                    message.getId(), session, status, retryAt);
            return;
        }

        // Last-moment opt-out check: a STOP reply may have arrived while this was queued
        if (optOutRepository.existsByChannelIdAndPhoneE164(channel.getId(), phone)
                || optOutRepository.existsByPhoneE164AndChannelIdIsNull(phone)) {
            outboundService.markSkipped(message.getId(), "Recipient opted out before sending");
            log.info("Skipped WhatsApp message {}: {} opted out", message.getId(), PhoneUtils.mask(phone));
            return;
        }

        // An activation message may have waited days in the paced queue, so the token it carries
        // can have expired meanwhile. Refresh it now; never deliver a dead set-password link.
        if (!ensureUsableActivationLink(message)) {
            return;
        }

        String chatId = WahaChatId.toChatId(phone);
        try {
            simulateHumanPreparation(session, chatId, message.getRenderedBody(), message.hasMedia());
            String waMessageId = message.hasMedia()
                    ? wahaClient.sendFile(session, chatId,
                            message.getMediaFilename() == null ? "attachment" : message.getMediaFilename(),
                            message.getMediaMimetype() == null ? "application/octet-stream" : message.getMediaMimetype(),
                            message.getMediaData(),
                            message.getRenderedBody())
                    : wahaClient.sendText(session, chatId, message.getRenderedBody());

            outboundService.markSent(message.getId(), waMessageId);
            outboundService.resequenceQueueAfterSend(LocalDateTime.now());

            log.info("WhatsApp message {} sent to {} via session '{}' (campaign {})",
                    message.getId(), PhoneUtils.mask(phone), session, message.getCampaignId());
        } catch (WahaException e) {
            invalidate(session);
            if (e.isSessionUnavailable()) {
                // WAHA's WhatsApp socket dropped before anything left the phone. Hold the
                // message like an offline session: no delivery attempt is used up, watchdog will
                // retry once the number is back.
                int holdMinutes = Math.max(1, wahaSettings.effective().getOfflineRetryMinutes());
                LocalDateTime retryAt = LocalDateTime.now().plusMinutes(holdMinutes);
                outboundService.release(message.getId(), retryAt, e.getMessage());
                log.warn("WhatsApp message {} held: session '{}' dropped the connection (retry at {}): {}",
                        message.getId(), session, retryAt, e.getMessage());
                return;
            }
            if (e.isAccountRestricted()) {
                holdRestrictedChannel(message, channel, e);
                return;
            }
            outboundService.markAttemptFailed(message.getId(), e.getMessage(), e.isRetryable());
            log.warn("WhatsApp message {} to {} via session '{}' failed (retryable={}): {}",
                    message.getId(), PhoneUtils.mask(phone), session, e.isRetryable(), e.getMessage());
        }
    }

    /**
     * WhatsApp reports a restricted number only in the send response. The message itself is fine,
     * so: put it back, hold the whole number's queue, and restart the warm-up ramp — otherwise
     * every tick would probe the restricted number and spend the backlog's attempts.
     */
    private void holdRestrictedChannel(WhatsAppOutboundMessage message, WhatsAppChannel channel,
                                       WahaException cause) {
        int holdMinutes = Math.max(1, wahaSettings.effective().getRestrictedHoldMinutes());
        LocalDateTime retryAt = LocalDateTime.now().plusMinutes(holdMinutes);

        outboundService.release(message.getId(), retryAt, cause.getMessage());
        int held = outboundService.holdChannel(channel.getId(), retryAt, cause.getMessage());
        wahaSettings.armWarmupReset(LocalDateTime.now());

        log.warn("WhatsApp number '{}' looks restricted: message {} and {} other queued message(s) "
                        + "held until {}, warm-up restarted ({})",
                channel.getLabel(), message.getId(), Math.max(0, held - 1), retryAt, cause.getMessage());
    }

    /** Session state, cached briefly per session so an offline number is not polled every tick. */
    private WahaSessionStatus status(String session) {
        long now = System.currentTimeMillis();
        CachedStatus cached = sessionStates.get(session);
        if (cached != null && now - cached.checkedAt() <= SESSION_CACHE_MILLIS) {
            return cached.status();
        }
        WahaSessionStatus status = wahaClient.status(session);
        sessionStates.put(session, new CachedStatus(status, now));
        return status;
    }

    private void invalidate(String session) {
        sessionStates.remove(session);
    }

    /**
     * Makes sure an account-activation message carries a link that still works.
     *
     * <p>The link and its token were fixed when the account was created, while the row can wait
     * days in the rate-limited queue. When the token has expired, a fresh one is issued and the
     * URL is rewritten in the stored text just before the message leaves.</p>
     *
     * @return {@code false} when the message must not be sent (its account no longer exists, or
     *         the expired link could not be rewritten); {@code true} otherwise
     */
    private boolean ensureUsableActivationLink(WhatsAppOutboundMessage message) {
        if (message.getActivationUrl() == null || message.getActivationUrl().isBlank()) {
            return true;
        }
        try {
            ActivationLinkService.RefreshResult result = activationLinkService.refresh(
                    message.getActivationUrl(), message.getAccountUsername());
            if (result.outcome() == ActivationLinkService.Outcome.USER_UNKNOWN) {
                outboundService.markSkipped(message.getId(),
                        "The activation link was not refreshed: the account it belongs to no longer exists");
                log.warn("Skipped WhatsApp message {}: activation account '{}' no longer exists",
                        message.getId(), message.getAccountUsername());
                return false;
            }
            if (result.outcome() == ActivationLinkService.Outcome.REFRESHED) {
                String oldUrl = message.getActivationUrl();
                String rewritten = rewriteActivationUrl(message.getRenderedBody(), oldUrl, result.url());
                if (rewritten == null) {
                    outboundService.markSkipped(message.getId(),
                            "The activation link expired and could not be updated in the message text");
                    log.warn("Skipped WhatsApp message {}: its expired activation link is not in the body",
                            message.getId());
                    return false;
                }
                message.setActivationUrl(result.url());
                message.setRenderedBody(rewritten);
                outboundService.saveMessage(message);
                log.info("WhatsApp message {} carries a refreshed activation link (the queued one had expired)",
                        message.getId());
            }
            return true;
        } catch (Exception e) {
            // A refresh problem must never stop the queue: the message goes out as it was queued.
            log.warn("Could not refresh the activation link of WhatsApp message {}: {}",
                    message.getId(), e.getMessage());
            return true;
        }
    }

    /**
     * Rewrites the set-password URL inside the message text.
     *
     * @return the updated text, or {@code null} when the old link cannot be found (in which case
     *         sending the message would deliver a dead link)
     */
    private static String rewriteActivationUrl(String body, String oldUrl, String newUrl) {
        if (body == null) {
            return null;
        }
        if (body.contains(oldUrl)) {
            return body.replace(oldUrl, newUrl);
        }
        String oldToken = ActivationLinkService.tokenOf(oldUrl);
        String newToken = ActivationLinkService.tokenOf(newUrl);
        if (oldToken != null && newToken != null && body.contains(oldToken)) {
            return body.replace(oldToken, newToken);
        }
        return null;
    }

    /**
     * WhatsApp's anti-spam heuristics expect a human typing before a message appears:
     * startTyping → wait (scaled by length) → stopTyping → send.
     */
    private void simulateHumanPreparation(String session, String chatId, String text, boolean hasMedia) {
        ThreadLocalRandom random = ThreadLocalRandom.current();

        // Search for and open the contact before the typing indicator starts.
        int lookupSeconds = random.nextInt(3, 9);
        if (waitBeforeSend(lookupSeconds * 1000L)) {
            return;
        }

        int min = wahaSettings.effective().getTypingMinSeconds();
        int max = wahaSettings.effective().getTypingMaxSeconds();
        if (min > 0 && max > 0) {
            wahaClient.startTyping(session, chatId);

            int length = text == null ? 0 : text.length();
            int estimatedEditingSeconds = 8 + Math.min(52, length / 18);
            int editingSeconds = random.nextInt(
                    Math.max(5, estimatedEditingSeconds - 6),
                    Math.min(75, estimatedEditingSeconds + 7));
            int typingSeconds = Math.min(75, Math.max(min, editingSeconds));

            if (waitBeforeSend(typingSeconds * 1000L)) {
                wahaClient.stopTyping(session, chatId);
                return;
            }
            wahaClient.stopTyping(session, chatId);
        }

        // A file is selected and attached separately from composing the caption.
        if (hasMedia) {
            int attachmentSeconds = random.nextInt(8, 21);
            waitBeforeSend(attachmentSeconds * 1000L);
        }
    }

    private boolean waitBeforeSend(long milliseconds) {
        try {
            Thread.sleep(milliseconds);
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return true;
        }
    }
}

package com.mosque.crm.service;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mosque.crm.entity.PasswordResetToken;
import com.mosque.crm.entity.User;
import com.mosque.crm.repository.PasswordResetTokenRepository;
import com.mosque.crm.repository.UserRepository;

/**
 * Keeps account-activation links usable when they leave the queue late.
 *
 * <p>An activation link is minted when the account is created, but on WhatsApp it can wait days
 * in the paced outbox. Before such a message is sent, the dispatcher asks this service whether
 * the link still works; when it does not, a fresh token is issued and the URL in the message is
 * rewritten, so the recipient never receives a dead link.</p>
 *
 * <p>This is deliberately separate from {@link PasswordResetService}: a forgotten-password link
 * stays short-lived (30 minutes), while an activation link has to outlive a rate-limited queue.
 * Activation tokens are the only ones minted with {@link #ACTIVATION_TOKEN_TTL_DAYS}.</p>
 */
@Service
public class ActivationLinkService {

    private static final Logger log = LoggerFactory.getLogger(ActivationLinkService.class);

    /**
     * How long a set-password (activation) link stays valid. Activation links travel through a
     * rate-limited WhatsApp queue that can take days, so they must outlive the queue — unlike a
     * forgotten-password link, which stays at 30 minutes in {@link PasswordResetService}.
     */
    public static final int ACTIVATION_TOKEN_TTL_DAYS = 30;

    /** Old activation tokens are revived up to this many days from the moment they are revived. */
    public static final int REVIVAL_TTL_DAYS = 30;

    private static final Pattern TOKEN_PARAM = Pattern.compile("[?&]token=([^&\\s]+)");

    private final PasswordResetTokenRepository tokenRepository;
    private final UserRepository userRepository;

    public ActivationLinkService(PasswordResetTokenRepository tokenRepository,
                                 UserRepository userRepository) {
        this.tokenRepository = tokenRepository;
        this.userRepository = userRepository;
    }

    /** What happened to the link. */
    public enum Outcome {
        /** The message carries no activation link; nothing to do. */
        NOT_ACTIVATION,
        /** The token in the link is still valid; the message can be sent unchanged. */
        ALREADY_VALID,
        /** An expired or unknown token was replaced by a fresh one. */
        REFRESHED,
        /** The account named in the message no longer exists. */
        USER_UNKNOWN
    }

    /**
     * @param outcome what happened
     * @param url     the URL to put in the message ({@code null} / unchanged when not refreshed)
     */
    public record RefreshResult(Outcome outcome, String url) {
    }

    /**
     * Returns a link that is guaranteed to work for the given account: the original URL while its
     * token is still valid, a rewritten URL with a fresh token otherwise.
     *
     * @param activationUrl the link stored on the queued message
     * @param username      the login stored on the queued message ({@code accountUsername})
     */
    @Transactional
    public RefreshResult refresh(String activationUrl, String username) {
        if (activationUrl == null || activationUrl.isBlank()) {
            return new RefreshResult(Outcome.NOT_ACTIVATION, activationUrl);
        }
        if (username == null || username.isBlank()) {
            return new RefreshResult(Outcome.USER_UNKNOWN, activationUrl);
        }
        Optional<User> userOpt = userRepository.findByUsername(username.trim());
        if (userOpt.isEmpty()) {
            return new RefreshResult(Outcome.USER_UNKNOWN, activationUrl);
        }
        User user = userOpt.get();

        String currentToken = tokenOf(activationUrl);
        if (currentToken != null) {
            Optional<PasswordResetToken> existing = tokenRepository.findByToken(currentToken);
            if (existing.isPresent() && existing.get().isValid() && belongsTo(existing.get(), user)) {
                return new RefreshResult(Outcome.ALREADY_VALID, activationUrl);
            }
        }

        String freshToken = UUID.randomUUID().toString();
        tokenRepository.save(new PasswordResetToken(user, freshToken,
                LocalDateTime.now().plusDays(ACTIVATION_TOKEN_TTL_DAYS)));
        String freshUrl = replaceToken(activationUrl, currentToken, freshToken);
        log.info("Refreshed the activation link for user '{}' before sending it", user.getUsername());
        return new RefreshResult(Outcome.REFRESHED, freshUrl);
    }

    /** The token value of a set-password URL, or {@code null} when there is none. */
    public static String tokenOf(String url) {
        if (url == null) {
            return null;
        }
        Matcher matcher = TOKEN_PARAM.matcher(url);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String replaceToken(String url, String oldToken, String newToken) {
        if (oldToken != null && !oldToken.isEmpty()) {
            return url.replace(oldToken, newToken);
        }
        return url + (url.contains("?") ? "&" : "?") + "token=" + newToken;
    }

    private static boolean belongsTo(PasswordResetToken token, User user) {
        return token.getUser() != null && Objects.equals(token.getUser().getId(), user.getId());
    }
}

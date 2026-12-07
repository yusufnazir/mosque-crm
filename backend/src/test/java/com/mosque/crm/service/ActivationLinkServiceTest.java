package com.mosque.crm.service;

import java.time.LocalDateTime;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.mosque.crm.entity.PasswordResetToken;
import com.mosque.crm.entity.User;
import com.mosque.crm.repository.PasswordResetTokenRepository;
import com.mosque.crm.repository.UserRepository;
import com.mosque.crm.service.ActivationLinkService.Outcome;
import com.mosque.crm.service.ActivationLinkService.RefreshResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ActivationLinkServiceTest {

    private static final String BASE = "https://auth.example.test/reset-password?token=";

    @Mock private PasswordResetTokenRepository tokenRepository;
    @Mock private UserRepository userRepository;

    private ActivationLinkService service() {
        return new ActivationLinkService(tokenRepository, userRepository);
    }

    @Test
    void aMessageWithoutActivationLinkNeedsNoWork() {
        RefreshResult result = service().refresh(null, null);

        assertThat(result.outcome()).isEqualTo(Outcome.NOT_ACTIVATION);
        verify(userRepository, never()).findByUsername(any());
    }

    @Test
    void anUnknownAccountIsReportedInsteadOfRefreshing() {
        when(userRepository.findByUsername("ghost")).thenReturn(Optional.empty());

        RefreshResult result = service().refresh(BASE + "abc", "ghost");

        assertThat(result.outcome()).isEqualTo(Outcome.USER_UNKNOWN);
        verify(tokenRepository, never()).save(any());
    }

    @Test
    void aStillValidTokenIsLeftUntouched() {
        User user = user(7L, "member");
        String token = "still-valid-token";
        when(userRepository.findByUsername("member")).thenReturn(Optional.of(user));
        when(tokenRepository.findByToken(token)).thenReturn(Optional.of(
                new PasswordResetToken(user, token, LocalDateTime.now().plusDays(2))));

        RefreshResult result = service().refresh(BASE + token, "member");

        assertThat(result.outcome()).isEqualTo(Outcome.ALREADY_VALID);
        assertThat(result.url()).isEqualTo(BASE + token);
        verify(tokenRepository, never()).save(any());
    }

    @Test
    void anExpiredTokenIsReplacedWithAFreshThirtyDayToken() {
        User user = user(7L, "member");
        String token = "expired-token";
        when(userRepository.findByUsername("member")).thenReturn(Optional.of(user));
        when(tokenRepository.findByToken(token)).thenReturn(Optional.of(
                new PasswordResetToken(user, token, LocalDateTime.now().minusDays(1))));
        LocalDateTime before = LocalDateTime.now();

        RefreshResult result = service().refresh(BASE + token, "member");

        assertThat(result.outcome()).isEqualTo(Outcome.REFRESHED);
        assertThat(result.url()).startsWith(BASE).isNotEqualTo(BASE + token);
        ArgumentCaptor<PasswordResetToken> captor = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokenRepository).save(captor.capture());
        PasswordResetToken saved = captor.getValue();
        assertThat(saved.getToken()).isEqualTo(result.url().substring(BASE.length()));
        assertThat(saved.getExpiresAt()).isAfterOrEqualTo(
                before.plusDays(ActivationLinkService.ACTIVATION_TOKEN_TTL_DAYS));
    }

    @Test
    void aTokenRowAlreadyPurgedIsReplacedToo() {
        User user = user(7L, "member");
        when(userRepository.findByUsername("member")).thenReturn(Optional.of(user));
        when(tokenRepository.findByToken("deleted-token")).thenReturn(Optional.empty());

        RefreshResult result = service().refresh(BASE + "deleted-token", "member");

        assertThat(result.outcome()).isEqualTo(Outcome.REFRESHED);
        verify(tokenRepository).save(any(PasswordResetToken.class));
    }

    @Test
    void aLinkWithoutTokenGetsOneAppended() {
        User user = user(7L, "member");
        when(userRepository.findByUsername("member")).thenReturn(Optional.of(user));

        RefreshResult result = service().refresh("https://auth.example.test/reset-password", "member");

        assertThat(result.outcome()).isEqualTo(Outcome.REFRESHED);
        assertThat(result.url()).startsWith("https://auth.example.test/reset-password?token=");
    }

    @Test
    void tokenOfReadsTheQueryParameter() {
        assertThat(ActivationLinkService.tokenOf(BASE + "abc-123")).isEqualTo("abc-123");
        assertThat(ActivationLinkService.tokenOf("https://x/reset-password?lang=nl&token=def-456"))
                .isEqualTo("def-456");
        assertThat(ActivationLinkService.tokenOf("https://x/reset-password")).isNull();
    }

    private static User user(Long id, String username) {
        User user = new User();
        user.setId(id);
        user.setUsername(username);
        return user;
    }
}

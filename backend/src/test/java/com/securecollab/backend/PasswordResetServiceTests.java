package com.securecollab.backend;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mail.MailSendException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.securecollab.backend.auth.EmailSenderService;
import com.securecollab.backend.auth.InvalidPasswordResetTokenException;
import com.securecollab.backend.auth.PasswordChangedEmailEvent;
import com.securecollab.backend.auth.PasswordResetEmailListener;
import com.securecollab.backend.auth.PasswordResetEmailRequestedEvent;
import com.securecollab.backend.auth.PasswordResetService;
import com.securecollab.backend.auth.PasswordResetToken;
import com.securecollab.backend.auth.PasswordResetTokenRepository;
import com.securecollab.backend.auth.RefreshTokenRepository;
import com.securecollab.backend.auth.RefreshTokenService;
import com.securecollab.backend.auth.TwoFactorChallengeRepository;
import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

class PasswordResetServiceTests {

	private PasswordResetTokenRepository tokenRepository;
	private UserRepository userRepository;
	private RefreshTokenRepository refreshTokenRepository;
	private TwoFactorChallengeRepository twoFactorChallengeRepository;
	private PasswordEncoder passwordEncoder;
	private ApplicationEventPublisher eventPublisher;
	private PasswordResetService resetService;

	@BeforeEach
	void setUp() {
		tokenRepository = mock(PasswordResetTokenRepository.class);
		userRepository = mock(UserRepository.class);
		refreshTokenRepository = mock(RefreshTokenRepository.class);
		twoFactorChallengeRepository = mock(TwoFactorChallengeRepository.class);
		passwordEncoder = new BCryptPasswordEncoder();
		eventPublisher = mock(ApplicationEventPublisher.class);
		resetService = new PasswordResetService(
			tokenRepository,
			userRepository,
			refreshTokenRepository,
			twoFactorChallengeRepository,
			passwordEncoder,
			eventPublisher,
			"http://localhost:5173",
			30
		);
	}

	@Test
	void requestResetCancelsOlderTokensStoresHashWith30MinExpiryAndPublishesEvent() throws Exception {
		UUID userId = UUID.randomUUID();
		User user = createUser(userId, "Alice", "alice@example.com", "OldPass123!", true);
		when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));
		when(tokenRepository.saveAndFlush(any(PasswordResetToken.class)))
			.thenAnswer(invocation -> invocation.getArgument(0));

		Instant before = Instant.now();
		resetService.requestPasswordReset("  ALICE@Example.com ");
		Instant after = Instant.now();

		verify(tokenRepository).markAllUnusedAsUsedForUser(eq(userId), any(Instant.class));

		ArgumentCaptor<PasswordResetToken> tokenCaptor = ArgumentCaptor.forClass(PasswordResetToken.class);
		verify(tokenRepository).saveAndFlush(tokenCaptor.capture());

		ArgumentCaptor<PasswordResetEmailRequestedEvent> eventCaptor =
			ArgumentCaptor.forClass(PasswordResetEmailRequestedEvent.class);
		verify(eventPublisher).publishEvent(eventCaptor.capture());

		String link = eventCaptor.getValue().resetLink();
		assertTrue(link.startsWith("http://localhost:5173/?resetToken="));
		String rawToken = link.substring("http://localhost:5173/?resetToken=".length());
		PasswordResetToken saved = tokenCaptor.getValue();
		assertNotEquals(rawToken, saved.getTokenHash());
		assertEquals(RefreshTokenService.hashToken(rawToken), saved.getTokenHash());
		assertTrue(!saved.getExpiresAt().isBefore(before.plus(Duration.ofMinutes(30)).minusSeconds(2)));
		assertTrue(!saved.getExpiresAt().isAfter(after.plus(Duration.ofMinutes(30)).plusSeconds(2)));
	}

	@Test
	void requestResetSilentlyIgnoresUnknownEmail() {
		when(userRepository.findByEmail("missing@example.com")).thenReturn(Optional.empty());
		resetService.requestPasswordReset("missing@example.com");
		verify(tokenRepository, never()).saveAndFlush(any());
		verify(eventPublisher, never()).publishEvent(any());
	}

	@Test
	void resetPasswordUpdatesHashRevokesSessionsAnd2faChallengesKeeps2faEnabledAndQueuesChangedEmail() throws Exception {
		UUID userId = UUID.randomUUID();
		UUID tokenId = UUID.randomUUID();
		User user = createUser(userId, "Alice", "alice@example.com", "OldPass123!", true);
		String rawToken = "valid-reset-token";

		PasswordResetToken token = createToken(
			tokenId,
			user,
			RefreshTokenService.hashToken(rawToken),
			Instant.now().plus(Duration.ofMinutes(20)),
			null
		);
		when(tokenRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(rawToken)))
			.thenReturn(Optional.of(token));
		when(tokenRepository.markUsedIfActive(eq(tokenId), any(Instant.class))).thenReturn(1);

		String email = resetService.resetPassword(rawToken, "NewStrongPass456!");

		assertEquals("alice@example.com", email);
		assertTrue(passwordEncoder.matches("NewStrongPass456!", user.getPasswordHash()));
		assertTrue(user.isTotpEnabled()); // Must NOT disable 2FA
		verify(userRepository).saveAndFlush(user);
		verify(tokenRepository).markAllUnusedAsUsedForUser(eq(userId), any(Instant.class));
		verify(refreshTokenRepository).revokeAllSessionsForUser(eq(userId), any(Instant.class));
		verify(twoFactorChallengeRepository).markAllUnusedAsCompletedForUser(eq(userId), any(Instant.class));

		ArgumentCaptor<PasswordChangedEmailEvent> changedEvent = ArgumentCaptor.forClass(PasswordChangedEmailEvent.class);
		verify(eventPublisher).publishEvent(changedEvent.capture());
		assertEquals("alice@example.com", changedEvent.getValue().recipientEmail());
		assertEquals("Alice", changedEvent.getValue().recipientName());
		assertFalse(changedEvent.getValue().toString().contains("NewStrongPass456!"));
		assertFalse(changedEvent.getValue().toString().contains(rawToken));
	}

	@Test
	void resetPasswordRejectsUsedAndExpiredTokens() throws Exception {
		User user = createUser(UUID.randomUUID(), "Alice", "alice@example.com", "OldPass123!", false);

		String usedRaw = "used-token";
		PasswordResetToken usedToken = createToken(
			UUID.randomUUID(), user, RefreshTokenService.hashToken(usedRaw),
			Instant.now().plus(Duration.ofMinutes(10)), Instant.now().minusSeconds(5)
		);
		when(tokenRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(usedRaw)))
			.thenReturn(Optional.of(usedToken));
		assertThrows(InvalidPasswordResetTokenException.class, () -> resetService.resetPassword(usedRaw, "NewPass123!"));

		String expiredRaw = "expired-token";
		PasswordResetToken expiredToken = createToken(
			UUID.randomUUID(), user, RefreshTokenService.hashToken(expiredRaw),
			Instant.now().minusSeconds(5), null
		);
		when(tokenRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(expiredRaw)))
			.thenReturn(Optional.of(expiredToken));
		assertThrows(InvalidPasswordResetTokenException.class, () -> resetService.resetPassword(expiredRaw, "NewPass123!"));

		verify(refreshTokenRepository, never()).revokeAllSessionsForUser(any(), any());
	}

	@Test
	void passwordResetEmailListenerHandlesMailFailuresAndRedactsEvents() {
		EmailSenderService emailSenderService = mock(EmailSenderService.class);
		PasswordResetEmailListener listener = new PasswordResetEmailListener(emailSenderService);

		String secretToken = "secret-reset-token";
		String link = "http://localhost:5173/?resetToken=" + secretToken;
		PasswordResetEmailRequestedEvent resetEvent = new PasswordResetEmailRequestedEvent("alice@example.com", "Alice", link);
		PasswordChangedEmailEvent changedEvent = new PasswordChangedEmailEvent("alice@example.com", "Alice");

		doThrow(new MailSendException("Mailpit down"))
			.when(emailSenderService).sendPasswordResetEmail("alice@example.com", "Alice", link);
		doThrow(new MailSendException("Mailpit down"))
			.when(emailSenderService).sendPasswordChangedEmail("alice@example.com", "Alice");

		assertDoesNotThrow(() -> listener.handlePasswordResetRequested(resetEvent));
		assertDoesNotThrow(() -> listener.handlePasswordChanged(changedEvent));
		assertFalse(resetEvent.toString().contains(secretToken));
		assertFalse(resetEvent.toString().contains("alice@example.com"));
	}

	private User createUser(UUID id, String name, String email, String rawPassword, boolean totpEnabled) throws Exception {
		User user = new User(name, email, passwordEncoder.encode(rawPassword));
		setField(user, "id", id);
		if (totpEnabled) {
			user.enableTotp(Instant.now().minusSeconds(60), 1L);
		}
		return user;
	}

	private PasswordResetToken createToken(
		UUID id, User user, String tokenHash, Instant expiresAt, Instant usedAt
	) throws Exception {
		PasswordResetToken token = new PasswordResetToken(user, tokenHash, expiresAt);
		setField(token, "id", id);
		setField(token, "usedAt", usedAt);
		return token;
	}

	private void setField(Object target, String fieldName, Object value) throws Exception {
		Field field = target.getClass().getDeclaredField(fieldName);
		field.setAccessible(true);
		field.set(target, value);
	}
}

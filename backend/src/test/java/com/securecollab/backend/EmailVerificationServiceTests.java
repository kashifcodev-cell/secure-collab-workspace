package com.securecollab.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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

import com.securecollab.backend.auth.EmailVerificationService;
import com.securecollab.backend.auth.EmailVerificationToken;
import com.securecollab.backend.auth.EmailVerificationTokenRepository;
import com.securecollab.backend.auth.InvalidVerificationTokenException;
import com.securecollab.backend.auth.RefreshTokenService;
import com.securecollab.backend.auth.VerificationEmailRequestedEvent;
import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

class EmailVerificationServiceTests {

	private EmailVerificationTokenRepository tokenRepository;
	private UserRepository userRepository;
	private ApplicationEventPublisher eventPublisher;
	private EmailVerificationService verificationService;

	@BeforeEach
	void setUp() {
		tokenRepository = mock(EmailVerificationTokenRepository.class);
		userRepository = mock(UserRepository.class);
		eventPublisher = mock(ApplicationEventPublisher.class);
		verificationService = new EmailVerificationService(
			tokenRepository,
			userRepository,
			eventPublisher,
			"http://localhost:5173",
			24,
			60
		);
	}

	@Test
	void issueAndQueueVerificationEmailStoresHashWith24hExpiryAndPublishesLocalhostLink() throws Exception {
		UUID userId = UUID.randomUUID();
		User user = createUser(userId, "Alice", "alice@example.com", false);
		when(tokenRepository.saveAndFlush(any(EmailVerificationToken.class)))
			.thenAnswer(invocation -> invocation.getArgument(0));

		Instant before = Instant.now();
		verificationService.issueAndQueueVerificationEmail(user);
		Instant after = Instant.now();

		ArgumentCaptor<EmailVerificationToken> tokenCaptor = ArgumentCaptor.forClass(EmailVerificationToken.class);
		verify(tokenRepository).saveAndFlush(tokenCaptor.capture());

		ArgumentCaptor<VerificationEmailRequestedEvent> eventCaptor =
			ArgumentCaptor.forClass(VerificationEmailRequestedEvent.class);
		verify(eventPublisher).publishEvent(eventCaptor.capture());

		VerificationEmailRequestedEvent event = eventCaptor.getValue();
		assertEquals("alice@example.com", event.recipientEmail());
		assertEquals("Alice", event.recipientName());
		assertTrue(event.verificationLink().startsWith("http://localhost:5173/?verifyToken="));

		String rawToken = event.verificationLink().substring("http://localhost:5173/?verifyToken=".length());
		EmailVerificationToken saved = tokenCaptor.getValue();
		assertNotEquals(rawToken, saved.getTokenHash());
		assertEquals(RefreshTokenService.hashToken(rawToken), saved.getTokenHash());
		assertEquals(64, saved.getTokenHash().length());
		assertTrue(!saved.getExpiresAt().isBefore(before.plus(Duration.ofHours(24)).minusSeconds(2)));
		assertTrue(!saved.getExpiresAt().isAfter(after.plus(Duration.ofHours(24)).plusSeconds(2)));
	}

	@Test
	void verifyEmailMarksTokenUsedAndMarksUserVerified() throws Exception {
		UUID userId = UUID.randomUUID();
		UUID tokenId = UUID.randomUUID();
		User user = createUser(userId, "Alice", "alice@example.com", false);
		String rawToken = "valid-raw-verification-token";

		EmailVerificationToken token = createToken(
			tokenId,
			user,
			RefreshTokenService.hashToken(rawToken),
			Instant.now().plus(Duration.ofHours(12)),
			null,
			Instant.now().minusSeconds(60)
		);

		when(tokenRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(rawToken)))
			.thenReturn(Optional.of(token));
		when(tokenRepository.markUsedIfActive(eq(tokenId), any(Instant.class))).thenReturn(1);

		verificationService.verifyEmail(rawToken);

		assertTrue(user.isEmailVerified());
		assertNotNull(user.getEmailVerifiedAt());
		verify(userRepository).saveAndFlush(user);
		verify(tokenRepository).markAllUnusedAsUsedForUser(eq(userId), any(Instant.class));
	}

	@Test
	void verifyEmailRejectsUsedOrExpiredToken() throws Exception {
		User user = createUser(UUID.randomUUID(), "Alice", "alice@example.com", false);
		String usedRaw = "used-token";
		EmailVerificationToken usedToken = createToken(
			UUID.randomUUID(),
			user,
			RefreshTokenService.hashToken(usedRaw),
			Instant.now().plus(Duration.ofHours(12)),
			Instant.now().minusSeconds(10),
			Instant.now().minusSeconds(60)
		);
		when(tokenRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(usedRaw)))
			.thenReturn(Optional.of(usedToken));

		assertThrows(InvalidVerificationTokenException.class, () -> verificationService.verifyEmail(usedRaw));

		String expiredRaw = "expired-token";
		EmailVerificationToken expiredToken = createToken(
			UUID.randomUUID(),
			user,
			RefreshTokenService.hashToken(expiredRaw),
			Instant.now().minusSeconds(5),
			null,
			Instant.now().minus(Duration.ofHours(25))
		);
		when(tokenRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(expiredRaw)))
			.thenReturn(Optional.of(expiredToken));

		assertThrows(InvalidVerificationTokenException.class, () -> verificationService.verifyEmail(expiredRaw));
		verify(userRepository, never()).saveAndFlush(any(User.class));
	}

	@Test
	void resendVerificationEnforcesCooldownAndIgnoresUnknownOrVerifiedUsers() throws Exception {
		when(userRepository.findByEmail("unknown@example.com")).thenReturn(Optional.empty());
		verificationService.resendVerification("unknown@example.com");

		User verifiedUser = createUser(UUID.randomUUID(), "Bob", "bob@example.com", true);
		when(userRepository.findByEmail("bob@example.com")).thenReturn(Optional.of(verifiedUser));
		verificationService.resendVerification("bob@example.com");

		UUID aliceId = UUID.randomUUID();
		User unverifiedUser = createUser(aliceId, "Alice", "alice@example.com", false);
		when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(unverifiedUser));
		EmailVerificationToken recentToken = createToken(
			UUID.randomUUID(),
			unverifiedUser,
			"hash",
			Instant.now().plus(Duration.ofHours(23)),
			null,
			Instant.now().minusSeconds(15)
		);
		when(tokenRepository.findTopByUserIdOrderByCreatedAtDesc(aliceId))
			.thenReturn(Optional.of(recentToken));

		verificationService.resendVerification("alice@example.com");
		verify(eventPublisher, never()).publishEvent(any());

		// Outside 60s cooldown: should issue a new token and queue email
		EmailVerificationToken olderToken = createToken(
			UUID.randomUUID(),
			unverifiedUser,
			"old-hash",
			Instant.now().plus(Duration.ofHours(23)),
			null,
			Instant.now().minusSeconds(120)
		);
		when(tokenRepository.findTopByUserIdOrderByCreatedAtDesc(aliceId))
			.thenReturn(Optional.of(olderToken));
		when(tokenRepository.saveAndFlush(any(EmailVerificationToken.class)))
			.thenAnswer(invocation -> invocation.getArgument(0));

		verificationService.resendVerification("  ALICE@Example.com ");
		verify(eventPublisher).publishEvent(any(VerificationEmailRequestedEvent.class));
		assertFalse(unverifiedUser.isEmailVerified());
	}

	private User createUser(UUID id, String name, String email, boolean verified) throws Exception {
		User user = new User(name, email, "hash");
		setField(user, "id", id);
		if (verified) {
			user.markEmailVerified(Instant.now().minusSeconds(100));
		}
		return user;
	}

	private EmailVerificationToken createToken(
		UUID id,
		User user,
		String tokenHash,
		Instant expiresAt,
		Instant usedAt,
		Instant createdAt
	) throws Exception {
		EmailVerificationToken token = new EmailVerificationToken(user, tokenHash, expiresAt);
		setField(token, "id", id);
		setField(token, "usedAt", usedAt);
		setField(token, "createdAt", createdAt);
		return token;
	}

	private void setField(Object target, String fieldName, Object value) throws Exception {
		Field field = target.getClass().getDeclaredField(fieldName);
		field.setAccessible(true);
		field.set(target, value);
	}
}

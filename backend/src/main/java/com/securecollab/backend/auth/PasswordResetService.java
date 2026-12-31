package com.securecollab.backend.auth;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

@Service
public class PasswordResetService {

	private static final int TOKEN_BYTE_LENGTH = 32;

	private final PasswordResetTokenRepository tokenRepository;
	private final UserRepository userRepository;
	private final RefreshTokenRepository refreshTokenRepository;
	private final TwoFactorChallengeRepository twoFactorChallengeRepository;
	private final PasswordEncoder passwordEncoder;
	private final ApplicationEventPublisher eventPublisher;
	private final String frontendUrl;
	private final Duration expiration;
	private final SecureRandom secureRandom = new SecureRandom();

	public PasswordResetService(
		PasswordResetTokenRepository tokenRepository,
		UserRepository userRepository,
		RefreshTokenRepository refreshTokenRepository,
		TwoFactorChallengeRepository twoFactorChallengeRepository,
		PasswordEncoder passwordEncoder,
		ApplicationEventPublisher eventPublisher,
		@Value("${app.verification.frontend-url:http://localhost:5173}") String frontendUrl,
		@Value("${app.password-reset.expiration-minutes:30}") long expirationMinutes
	) {
		this.tokenRepository = tokenRepository;
		this.userRepository = userRepository;
		this.refreshTokenRepository = refreshTokenRepository;
		this.twoFactorChallengeRepository = twoFactorChallengeRepository;
		this.passwordEncoder = passwordEncoder;
		this.eventPublisher = eventPublisher;
		this.frontendUrl = frontendUrl.endsWith("/")
			? frontendUrl.substring(0, frontendUrl.length() - 1)
			: frontendUrl;
		this.expiration = Duration.ofMinutes(expirationMinutes);
	}

	/**
	 * Always completes silently for unknown emails so callers never reveal account existence.
	 * Cancels older unused tokens and sends the reset email AFTER_COMMIT.
	 */
	@Transactional
	public void requestPasswordReset(String rawEmail) {
		if (rawEmail == null || rawEmail.isBlank()) {
			return;
		}
		String normalizedEmail = rawEmail.trim().toLowerCase(Locale.ROOT);
		Optional<User> userOptional = userRepository.findByEmail(normalizedEmail);
		if (userOptional.isEmpty()) {
			return;
		}

		User user = userOptional.get();
		Instant now = Instant.now();
		tokenRepository.markAllUnusedAsUsedForUser(user.getId(), now);

		String rawToken = generateRawToken();
		PasswordResetToken token = new PasswordResetToken(
			user,
			RefreshTokenService.hashToken(rawToken),
			now.plus(expiration)
		);
		tokenRepository.saveAndFlush(token);

		String encodedToken = URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
		String resetLink = frontendUrl + "/?resetToken=" + encodedToken;
		eventPublisher.publishEvent(
			new PasswordResetEmailRequestedEvent(user.getEmail(), user.getName(), resetLink)
		);
	}

	/**
	 * Atomically consumes the reset token, updates the password hash, revokes all refresh
	 * sessions, cancels all pending 2FA login challenges, keeps 2FA enabled, and queues a
	 * password-changed confirmation email AFTER_COMMIT.
	 *
	 * @return the normalized email address whose password was changed (for clearing per-email rate limit)
	 */
	@Transactional
	public String resetPassword(String rawToken, String newPassword) {
		if (rawToken == null || rawToken.isBlank()) {
			throw new InvalidPasswordResetTokenException();
		}

		Instant now = Instant.now();
		PasswordResetToken token = tokenRepository
			.findByTokenHashForUpdate(RefreshTokenService.hashToken(rawToken.trim()))
			.orElseThrow(InvalidPasswordResetTokenException::new);

		if (token.isUsed() || token.isExpired(now)) {
			throw new InvalidPasswordResetTokenException();
		}

		int updated = tokenRepository.markUsedIfActive(token.getId(), now);
		if (updated != 1) {
			throw new InvalidPasswordResetTokenException();
		}

		User user = token.getUser();
		user.updatePasswordHash(passwordEncoder.encode(newPassword));
		userRepository.saveAndFlush(user);

		// Cancel any remaining unused reset tokens, all refresh sessions, and pending 2FA challenges.
		// Intentionally does NOT disable 2FA.
		tokenRepository.markAllUnusedAsUsedForUser(user.getId(), now);
		refreshTokenRepository.revokeAllSessionsForUser(user.getId(), now);
		twoFactorChallengeRepository.markAllUnusedAsCompletedForUser(user.getId(), now);

		eventPublisher.publishEvent(new PasswordChangedEmailEvent(user.getEmail(), user.getName()));
		return user.getEmail();
	}

	private String generateRawToken() {
		byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
		secureRandom.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}
}

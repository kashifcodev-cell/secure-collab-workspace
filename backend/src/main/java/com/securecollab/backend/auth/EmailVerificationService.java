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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

@Service
public class EmailVerificationService {

	private static final int TOKEN_BYTE_LENGTH = 32;

	private final EmailVerificationTokenRepository tokenRepository;
	private final UserRepository userRepository;
	private final ApplicationEventPublisher eventPublisher;
	private final String frontendUrl;
	private final Duration expiration;
	private final Duration resendCooldown;
	private final SecureRandom secureRandom = new SecureRandom();

	public EmailVerificationService(
		EmailVerificationTokenRepository tokenRepository,
		UserRepository userRepository,
		ApplicationEventPublisher eventPublisher,
		@Value("${app.verification.frontend-url:http://localhost:5173}") String frontendUrl,
		@Value("${app.verification.expiration-hours:24}") long expirationHours,
		@Value("${app.verification.resend-cooldown-seconds:60}") long resendCooldownSeconds
	) {
		this.tokenRepository = tokenRepository;
		this.userRepository = userRepository;
		this.eventPublisher = eventPublisher;
		this.frontendUrl = frontendUrl.endsWith("/")
			? frontendUrl.substring(0, frontendUrl.length() - 1)
			: frontendUrl;
		this.expiration = Duration.ofHours(expirationHours);
		this.resendCooldown = Duration.ofSeconds(resendCooldownSeconds);
	}

	/**
	 * Must be called inside a transaction so the email event is dispatched only AFTER_COMMIT.
	 */
	@Transactional
	public void issueAndQueueVerificationEmail(User user) {
		Instant now = Instant.now();
		tokenRepository.markAllUnusedAsUsedForUser(user.getId(), now);

		String rawToken = generateRawToken();
		String tokenHash = RefreshTokenService.hashToken(rawToken);
		EmailVerificationToken token = new EmailVerificationToken(
			user,
			tokenHash,
			now.plus(expiration)
		);
		tokenRepository.saveAndFlush(token);

		String encodedToken = URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
		String verificationLink = frontendUrl + "/?verifyToken=" + encodedToken;
		eventPublisher.publishEvent(
			new VerificationEmailRequestedEvent(user.getEmail(), user.getName(), verificationLink)
		);
	}

	@Transactional
	public void verifyEmail(String rawToken) {
		if (rawToken == null || rawToken.isBlank()) {
			throw new InvalidVerificationTokenException();
		}

		Instant now = Instant.now();
		String tokenHash = RefreshTokenService.hashToken(rawToken.trim());
		EmailVerificationToken token = tokenRepository.findByTokenHashForUpdate(tokenHash)
			.orElseThrow(InvalidVerificationTokenException::new);

		if (token.isUsed() || token.isExpired(now)) {
			throw new InvalidVerificationTokenException();
		}

		int updated = tokenRepository.markUsedIfActive(token.getId(), now);
		if (updated != 1) {
			throw new InvalidVerificationTokenException();
		}

		User user = token.getUser();
		user.markEmailVerified(now);
		userRepository.saveAndFlush(user);
		tokenRepository.markAllUnusedAsUsedForUser(user.getId(), now);
	}

	/**
	 * Silently does nothing if the email does not exist, is already verified, or is within
	 * the resend cooldown window, so callers never reveal whether an email is registered.
	 */
	@Transactional
	public void resendVerification(String email) {
		if (email == null || email.isBlank()) {
			return;
		}
		String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
		Optional<User> userOptional = userRepository.findByEmail(normalizedEmail);
		if (userOptional.isEmpty()) {
			return;
		}

		User user = userOptional.get();
		if (user.isEmailVerified()) {
			return;
		}

		Instant now = Instant.now();
		Optional<EmailVerificationToken> latestToken = tokenRepository
			.findTopByUserIdOrderByCreatedAtDesc(user.getId());
		if (latestToken.isPresent() && latestToken.get().getCreatedAt().plus(resendCooldown).isAfter(now)) {
			return;
		}

		issueAndQueueVerificationEmail(user);
	}

	private String generateRawToken() {
		byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
		secureRandom.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}
}

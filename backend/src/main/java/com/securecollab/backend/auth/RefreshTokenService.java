package com.securecollab.backend.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.securecollab.backend.user.User;

@Service
public class RefreshTokenService {

	private static final int TOKEN_BYTE_LENGTH = 32;

	private final RefreshTokenRepository refreshTokenRepository;
	private final Duration expiration;
	private final SecureRandom secureRandom = new SecureRandom();

	public RefreshTokenService(
		RefreshTokenRepository refreshTokenRepository,
		@Value("${app.refresh.expiration-days:7}") long expirationDays
	) {
		this.refreshTokenRepository = refreshTokenRepository;
		this.expiration = Duration.ofDays(expirationDays);
	}

	@Transactional
	public String createSessionToken(User user) {
		Instant now = Instant.now();
		UUID sessionId = UUID.randomUUID();
		String rawToken = generateRawToken();
		RefreshToken entity = new RefreshToken(
			sessionId,
			user,
			hashToken(rawToken),
			now.plus(expiration)
		);
		refreshTokenRepository.saveAndFlush(entity);
		return rawToken;
	}

	/**
	 * Atomically rotates a refresh token using a row lock and a conditional update.
	 * If token reuse is detected (already replaced or revoked), the entire session is
	 * revoked and the transaction MUST commit even though InvalidRefreshTokenException is thrown.
	 */
	@Transactional(noRollbackFor = InvalidRefreshTokenException.class)
	public RotatedRefreshToken rotateToken(String rawToken) {
		if (rawToken == null || rawToken.isBlank()) {
			throw new InvalidRefreshTokenException();
		}

		Instant now = Instant.now();
		String tokenHash = hashToken(rawToken);
		RefreshToken existing = refreshTokenRepository.findByTokenHashForUpdate(tokenHash)
			.orElseThrow(InvalidRefreshTokenException::new);

		if (existing.isReplaced() || existing.isRevoked()) {
			refreshTokenRepository.revokeSession(existing.getSessionId(), now);
			throw new InvalidRefreshTokenException();
		}

		if (existing.isExpired(now)) {
			refreshTokenRepository.revokeSession(existing.getSessionId(), now);
			throw new InvalidRefreshTokenException();
		}

		String newRawToken = generateRawToken();
		RefreshToken replacement = refreshTokenRepository.saveAndFlush(
			new RefreshToken(
				existing.getSessionId(),
				existing.getUser(),
				hashToken(newRawToken),
				now.plus(expiration)
			)
		);

		int updated = refreshTokenRepository.markRotatedIfActive(existing.getId(), now, replacement);
		if (updated != 1) {
			// Concurrent request already rotated or revoked this token; revoke the whole session
			// (including the replacement row we just inserted) and commit the revocation.
			refreshTokenRepository.revokeSession(existing.getSessionId(), now);
			throw new InvalidRefreshTokenException();
		}

		return new RotatedRefreshToken(existing.getUser(), newRawToken);
	}

	@Transactional
	public void revokeSessionByToken(String rawToken) {
		if (rawToken == null || rawToken.isBlank()) {
			return;
		}
		Instant now = Instant.now();
		Optional<RefreshToken> existing = refreshTokenRepository.findByTokenHashForUpdate(hashToken(rawToken));
		existing.ifPresent(token -> refreshTokenRepository.revokeSession(token.getSessionId(), now));
	}

	@Transactional
	public void revokeOtherSessionsForUser(UUID userId, String currentRawRefreshToken) {
		Instant now = Instant.now();
		if (currentRawRefreshToken == null || currentRawRefreshToken.isBlank()) {
			refreshTokenRepository.revokeAllSessionsForUser(userId, now);
			return;
		}

		Optional<RefreshToken> current = refreshTokenRepository.findByTokenHash(hashToken(currentRawRefreshToken));
		if (current.isPresent() && current.get().getUser().getId().equals(userId)) {
			refreshTokenRepository.revokeAllSessionsForUserExcept(userId, current.get().getSessionId(), now);
		} else {
			refreshTokenRepository.revokeAllSessionsForUser(userId, now);
		}
	}

	public static String hashToken(String rawToken) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] hash = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 algorithm is not available", ex);
		}
	}

	private String generateRawToken() {
		byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
		secureRandom.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	public record RotatedRefreshToken(User user, String rawRefreshToken) {
	}
}

package com.securecollab.backend.auth;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

@Service
public class TwoFactorService {

	private static final int CHALLENGE_TOKEN_BYTES = 32;
	private static final int RECOVERY_CODE_COUNT = 10;
	private static final int RECOVERY_CODE_BYTES = 10; // 80 bits of randomness per code
	private static final int MAX_BCRYPT_UTF8_BYTES = 72;

	private final UserRepository userRepository;
	private final TwoFactorChallengeRepository challengeRepository;
	private final TwoFactorRecoveryCodeRepository recoveryCodeRepository;
	private final TotpService totpService;
	private final TotpEncryptionService encryptionService;
	private final RefreshTokenService refreshTokenService;
	private final PasswordEncoder passwordEncoder;
	private final Duration challengeExpiration;
	private final int maxChallengeAttempts;
	private final int accountMaxFailedAttempts;
	private final long accountLockoutMinutes;
	private final SecureRandom secureRandom = new SecureRandom();

	public TwoFactorService(
		UserRepository userRepository,
		TwoFactorChallengeRepository challengeRepository,
		TwoFactorRecoveryCodeRepository recoveryCodeRepository,
		TotpService totpService,
		TotpEncryptionService encryptionService,
		RefreshTokenService refreshTokenService,
		PasswordEncoder passwordEncoder,
		@Value("${app.totp.challenge-expiration-minutes:5}") long challengeExpirationMinutes,
		@Value("${app.totp.max-challenge-attempts:5}") int maxChallengeAttempts,
		@Value("${app.totp.account-max-failed-attempts:10}") int accountMaxFailedAttempts,
		@Value("${app.totp.account-lockout-minutes:15}") long accountLockoutMinutes
	) {
		this.userRepository = userRepository;
		this.challengeRepository = challengeRepository;
		this.recoveryCodeRepository = recoveryCodeRepository;
		this.totpService = totpService;
		this.encryptionService = encryptionService;
		this.refreshTokenService = refreshTokenService;
		this.passwordEncoder = passwordEncoder;
		this.challengeExpiration = Duration.ofMinutes(challengeExpirationMinutes);
		this.maxChallengeAttempts = maxChallengeAttempts;
		this.accountMaxFailedAttempts = accountMaxFailedAttempts;
		this.accountLockoutMinutes = accountLockoutMinutes;
	}

	@Transactional
	public TotpSetupResponse setup(UUID userId, String password) {
		User user = userRepository.findByIdForUpdate(userId)
			.orElseThrow(InvalidCredentialsException::new);

		if (!matchesPassword(password, user.getPasswordHash())) {
			throw new InvalidCredentialsException();
		}

		if (user.isTotpEnabled()) {
			throw new TwoFactorAlreadyEnabledException();
		}

		String secret = totpService.generateSecret();
		user.setPendingTotpSecret(encryptionService.encrypt(secret));
		userRepository.saveAndFlush(user);

		String otpauthUri = totpService.buildOtpAuthUri(user.getEmail(), secret);
		String qrCodeDataUrl = totpService.generateQrCodeDataUrl(otpauthUri);
		return new TotpSetupResponse(secret, otpauthUri, qrCodeDataUrl);
	}

	@Transactional(noRollbackFor = { InvalidTwoFactorCodeException.class, TooManyTwoFactorAttemptsException.class })
	public List<String> enable(UUID userId, String code, String currentRawRefreshToken) {
		User user = userRepository.findByIdForUpdate(userId)
			.orElseThrow(InvalidCredentialsException::new);

		if (user.isTotpEnabled()) {
			throw new TwoFactorAlreadyEnabledException();
		}
		if (user.getTotpSecretEncrypted() == null || user.getTotpSecretEncrypted().isBlank()) {
			throw new TwoFactorStateException("Two-factor setup has not been started.");
		}

		Instant now = Instant.now();
		ensureNotLockedOut(user, now);

		String secret = encryptionService.decrypt(user.getTotpSecretEncrypted());
		OptionalLong matchedStep = totpService.verifyCode(secret, code != null ? code.trim() : "", now, user.getTotpLastUsedStep());
		if (matchedStep.isEmpty()) {
			recordAccountFailureAndThrow(user, now);
		}

		user.resetTotpFailures();
		user.enableTotp(now, matchedStep.getAsLong());
		userRepository.saveAndFlush(user);

		recoveryCodeRepository.deleteAllByUserId(user.getId());
		List<String> plaintextCodes = generateRecoveryCodes();
		List<TwoFactorRecoveryCode> entities = new ArrayList<>(plaintextCodes.size());
		for (String rawCode : plaintextCodes) {
			entities.add(new TwoFactorRecoveryCode(user, hashRecoveryCode(rawCode)));
		}
		recoveryCodeRepository.saveAll(entities);
		recoveryCodeRepository.flush();

		refreshTokenService.revokeOtherSessionsForUser(user.getId(), currentRawRefreshToken);
		return plaintextCodes;
	}

	@Transactional(noRollbackFor = { InvalidTwoFactorCodeException.class, TooManyTwoFactorAttemptsException.class })
	public void disable(UUID userId, String password, String code, String currentRawRefreshToken) {
		User user = userRepository.findByIdForUpdate(userId)
			.orElseThrow(InvalidCredentialsException::new);

		if (!matchesPassword(password, user.getPasswordHash())) {
			throw new InvalidCredentialsException();
		}

		if (!user.isTotpEnabled() || user.getTotpSecretEncrypted() == null) {
			throw new TwoFactorStateException("Two-factor authentication is not enabled.");
		}

		Instant now = Instant.now();
		ensureNotLockedOut(user, now);

		if (!verifyTotpOrRecoveryCode(user, code, now)) {
			recordAccountFailureAndThrow(user, now);
		}

		user.resetTotpFailures();
		user.disableTotp();
		userRepository.saveAndFlush(user);
		recoveryCodeRepository.deleteAllByUserId(user.getId());
		refreshTokenService.revokeOtherSessionsForUser(user.getId(), currentRawRefreshToken);
	}

	@Transactional
	public String createLoginChallenge(User user) {
		Instant now = Instant.now();
		challengeRepository.markAllUnusedAsCompletedForUser(user.getId(), now);

		byte[] rawBytes = new byte[CHALLENGE_TOKEN_BYTES];
		secureRandom.nextBytes(rawBytes);
		String rawChallengeToken = Base64.getUrlEncoder().withoutPadding().encodeToString(rawBytes);

		TwoFactorChallenge challenge = new TwoFactorChallenge(
			user,
			RefreshTokenService.hashToken(rawChallengeToken),
			now.plus(challengeExpiration),
			maxChallengeAttempts
		);
		challengeRepository.saveAndFlush(challenge);
		return rawChallengeToken;
	}

	@Transactional(noRollbackFor = { InvalidTwoFactorCodeException.class, TooManyTwoFactorAttemptsException.class })
	public User verifyLoginChallenge(String rawChallengeToken, String code) {
		if (rawChallengeToken == null || rawChallengeToken.isBlank()) {
			throw new InvalidTwoFactorCodeException();
		}

		Instant now = Instant.now();
		TwoFactorChallenge challenge = challengeRepository
			.findByTokenHashForUpdate(RefreshTokenService.hashToken(rawChallengeToken.trim()))
			.orElseThrow(InvalidTwoFactorCodeException::new);

		if (challenge.isCompleted() || challenge.isExpired(now) || challenge.hasReachedMaxAttempts()) {
			throw new InvalidTwoFactorCodeException();
		}

		User user = userRepository.findByIdForUpdate(challenge.getUser().getId())
			.orElseThrow(InvalidTwoFactorCodeException::new);

		if (!user.isTotpEnabled() || user.getTotpSecretEncrypted() == null) {
			throw new InvalidTwoFactorCodeException();
		}

		ensureNotLockedOut(user, now);

		if (!verifyTotpOrRecoveryCode(user, code, now)) {
			challenge.incrementFailedAttempts();
			if (challenge.hasReachedMaxAttempts()) {
				challenge.markCompleted(now);
			}
			challengeRepository.saveAndFlush(challenge);
			recordAccountFailureAndThrow(user, now);
		}

		user.resetTotpFailures();
		userRepository.saveAndFlush(user);
		challenge.markCompleted(now);
		challengeRepository.saveAndFlush(challenge);
		return user;
	}

	private boolean verifyTotpOrRecoveryCode(User user, String rawInput, Instant now) {
		if (rawInput == null || rawInput.isBlank()) {
			return false;
		}
		String trimmed = rawInput.trim();

		if (trimmed.matches("^\\d{6}$")) {
			String secret = encryptionService.decrypt(user.getTotpSecretEncrypted());
			OptionalLong matchedStep = totpService.verifyCode(secret, trimmed, now, user.getTotpLastUsedStep());
			if (matchedStep.isPresent()) {
				user.updateTotpLastUsedStep(matchedStep.getAsLong());
				userRepository.saveAndFlush(user);
				return true;
			}
			return false;
		}

		String normalizedRecovery = normalizeRecoveryCode(trimmed);
		if (normalizedRecovery.isEmpty()) {
			return false;
		}
		String hash = RefreshTokenService.hashToken(normalizedRecovery);
		int used = recoveryCodeRepository.markUsedIfUnused(user.getId(), hash, now);
		return used == 1;
	}

	private void ensureNotLockedOut(User user, Instant now) {
		if (user.getTotpLockedUntil() != null && user.getTotpLockedUntil().isAfter(now)) {
			throw new TooManyTwoFactorAttemptsException();
		}
	}

	private void recordAccountFailureAndThrow(User user, Instant now) {
		user.recordTotpFailure(now, accountMaxFailedAttempts, accountLockoutMinutes, accountLockoutMinutes);
		userRepository.saveAndFlush(user);
		if (user.getTotpLockedUntil() != null && user.getTotpLockedUntil().isAfter(now)) {
			throw new TooManyTwoFactorAttemptsException();
		}
		throw new InvalidTwoFactorCodeException();
	}

	private boolean matchesPassword(String rawPassword, String passwordHash) {
		if (rawPassword == null || rawPassword.isBlank()) {
			return false;
		}
		if (rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_UTF8_BYTES) {
			return false;
		}
		return passwordEncoder.matches(rawPassword, passwordHash);
	}

	private List<String> generateRecoveryCodes() {
		List<String> codes = new ArrayList<>(RECOVERY_CODE_COUNT);
		for (int i = 0; i < RECOVERY_CODE_COUNT; i++) {
			byte[] bytes = new byte[RECOVERY_CODE_BYTES];
			secureRandom.nextBytes(bytes);
			String encoded = TotpService.encodeBase32(bytes); // 16 chars, 80 bits of randomness
			codes.add(
				encoded.substring(0, 4) + "-"
					+ encoded.substring(4, 8) + "-"
					+ encoded.substring(8, 12) + "-"
					+ encoded.substring(12, 16)
			);
		}
		return codes;
	}

	public static String normalizeRecoveryCode(String input) {
		return input.trim()
			.replace("-", "")
			.replace(" ", "")
			.toUpperCase(Locale.ROOT);
	}

	public static String hashRecoveryCode(String rawCode) {
		return RefreshTokenService.hashToken(normalizeRecoveryCode(rawCode));
	}
}

package com.securecollab.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.securecollab.backend.auth.InvalidCredentialsException;
import com.securecollab.backend.auth.InvalidTwoFactorCodeException;
import com.securecollab.backend.auth.RefreshTokenService;
import com.securecollab.backend.auth.TooManyTwoFactorAttemptsException;
import com.securecollab.backend.auth.TotpEncryptionService;
import com.securecollab.backend.auth.TotpService;
import com.securecollab.backend.auth.TotpSetupResponse;
import com.securecollab.backend.auth.TwoFactorAlreadyEnabledException;
import com.securecollab.backend.auth.TwoFactorChallenge;
import com.securecollab.backend.auth.TwoFactorChallengeRepository;
import com.securecollab.backend.auth.TwoFactorRecoveryCode;
import com.securecollab.backend.auth.TwoFactorRecoveryCodeRepository;
import com.securecollab.backend.auth.TwoFactorService;
import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

class TwoFactorServiceTests {

	private static final String VALID_BASE64_KEY = "dGVzdC1vbmx5LXRvdHAtZW5jcnlwdGlvbi1rZXktMzI=";

	private UserRepository userRepository;
	private TwoFactorChallengeRepository challengeRepository;
	private TwoFactorRecoveryCodeRepository recoveryCodeRepository;
	private TotpService totpService;
	private TotpEncryptionService encryptionService;
	private RefreshTokenService refreshTokenService;
	private PasswordEncoder passwordEncoder;
	private TwoFactorService twoFactorService;

	@BeforeEach
	void setUp() {
		userRepository = mock(UserRepository.class);
		challengeRepository = mock(TwoFactorChallengeRepository.class);
		recoveryCodeRepository = mock(TwoFactorRecoveryCodeRepository.class);
		totpService = new TotpService("TrioEngineer");
		encryptionService = new TotpEncryptionService(VALID_BASE64_KEY);
		refreshTokenService = mock(RefreshTokenService.class);
		passwordEncoder = new BCryptPasswordEncoder();
		twoFactorService = new TwoFactorService(
			userRepository,
			challengeRepository,
			recoveryCodeRepository,
			totpService,
			encryptionService,
			refreshTokenService,
			passwordEncoder,
			5,
			5,
			10,
			15
		);
	}

	@Test
	void setupRequiresCurrentPasswordAndRejectsWhenAlreadyEnabled() throws Exception {
		UUID userId = UUID.randomUUID();
		User user = createUser(userId, "Str0ngPass!", false);
		when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.of(user));

		assertThrows(InvalidCredentialsException.class, () -> twoFactorService.setup(userId, "WrongPass!"));

		TotpSetupResponse setup = twoFactorService.setup(userId, "Str0ngPass!");
		assertNotNull(setup.manualKey());
		assertTrue(setup.otpauthUri().startsWith("otpauth://totp/"));
		assertTrue(setup.qrCodeDataUrl().startsWith("data:image/png;base64,"));
		assertFalse(user.isTotpEnabled());
		assertNotNull(user.getTotpSecretEncrypted());
		assertNotEquals(setup.manualKey(), user.getTotpSecretEncrypted());

		user.enableTotp(Instant.now(), 100L);
		assertThrows(TwoFactorAlreadyEnabledException.class, () -> twoFactorService.setup(userId, "Str0ngPass!"));
	}

	@Test
	void enableGeneratesTen80BitHashedRecoveryCodesAndRevokesOtherSessions() throws Exception {
		UUID userId = UUID.randomUUID();
		User user = createUser(userId, "Str0ngPass!", false);
		String secret = totpService.generateSecret();
		user.setPendingTotpSecret(encryptionService.encrypt(secret));

		when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.of(user));

		long step = Math.floorDiv(Instant.now().getEpochSecond(), 30L);
		String validCode = totpService.generateCodeForStep(TotpService.decodeBase32(secret), step);

		List<String> recoveryCodes = twoFactorService.enable(userId, validCode, "current-refresh-cookie");

		assertTrue(user.isTotpEnabled());
		assertEquals(10, recoveryCodes.size());
		Set<String> unique = new HashSet<>(recoveryCodes);
		assertEquals(10, unique.size());

		for (String rc : recoveryCodes) {
			String normalized = TwoFactorService.normalizeRecoveryCode(rc);
			// 16 Base32 characters = 80 bits of randomness
			assertEquals(16, normalized.length());
		}

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<TwoFactorRecoveryCode>> savedCodesCaptor = ArgumentCaptor.forClass(List.class);
		verify(recoveryCodeRepository).saveAll(savedCodesCaptor.capture());
		List<TwoFactorRecoveryCode> savedEntities = savedCodesCaptor.getValue();
		assertEquals(10, savedEntities.size());
		for (int i = 0; i < 10; i++) {
			assertEquals(TwoFactorService.hashRecoveryCode(recoveryCodes.get(i)), savedEntities.get(i).getCodeHash());
			assertNotEquals(recoveryCodes.get(i), savedEntities.get(i).getCodeHash());
		}

		verify(refreshTokenService).revokeOtherSessionsForUser(userId, "current-refresh-cookie");
	}

	@Test
	void disableRequiresPasswordAndValidCodeAndRevokesOtherSessions() throws Exception {
		UUID userId = UUID.randomUUID();
		User user = createUser(userId, "Str0ngPass!", true);
		String secret = totpService.generateSecret();
		user.setPendingTotpSecret(encryptionService.encrypt(secret));
		user.enableTotp(Instant.now().minusSeconds(120), 1L);

		when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.of(user));

		// Wrong password fails before code check
		assertThrows(
			InvalidCredentialsException.class,
			() -> twoFactorService.disable(userId, "WrongPass!", "123456", "current-cookie")
		);

		// Wrong code fails
		assertThrows(
			InvalidTwoFactorCodeException.class,
			() -> twoFactorService.disable(userId, "Str0ngPass!", "000000", "current-cookie")
		);
		assertTrue(user.isTotpEnabled());

		// Valid recovery code succeeds
		String recoveryCode = "ABCD-EFGH-IJKL-MNOP";
		when(recoveryCodeRepository.markUsedIfUnused(eq(userId), eq(TwoFactorService.hashRecoveryCode(recoveryCode)), any(Instant.class)))
			.thenReturn(1);

		twoFactorService.disable(userId, "Str0ngPass!", recoveryCode, "current-cookie");

		assertFalse(user.isTotpEnabled());
		assertNull(user.getTotpSecretEncrypted());
		verify(recoveryCodeRepository).deleteAllByUserId(userId);
		verify(refreshTokenService).revokeOtherSessionsForUser(userId, "current-cookie");
	}

	@Test
	void createLoginChallengeInvalidatesOlderChallengesAndSetsFiveMinuteExpiry() throws Exception {
		UUID userId = UUID.randomUUID();
		User user = createUser(userId, "Str0ngPass!", true);
		when(challengeRepository.saveAndFlush(any(TwoFactorChallenge.class)))
			.thenAnswer(invocation -> invocation.getArgument(0));

		Instant before = Instant.now();
		String rawChallenge = twoFactorService.createLoginChallenge(user);
		Instant after = Instant.now();

		verify(challengeRepository).markAllUnusedAsCompletedForUser(eq(userId), any(Instant.class));

		ArgumentCaptor<TwoFactorChallenge> captor = ArgumentCaptor.forClass(TwoFactorChallenge.class);
		verify(challengeRepository).saveAndFlush(captor.capture());
		TwoFactorChallenge saved = captor.getValue();

		assertNotEquals(rawChallenge, saved.getTokenHash());
		assertEquals(RefreshTokenService.hashToken(rawChallenge), saved.getTokenHash());
		assertTrue(!saved.getExpiresAt().isBefore(before.plus(Duration.ofMinutes(5)).minusSeconds(2)));
		assertTrue(!saved.getExpiresAt().isAfter(after.plus(Duration.ofMinutes(5)).plusSeconds(2)));
	}

	@Test
	void accountLocksOutAfterTenWrongCodesAcrossChallengesAndCommitsFailure() throws Exception {
		UUID userId = UUID.randomUUID();
		User user = createUser(userId, "Str0ngPass!", true);
		String secret = totpService.generateSecret();
		user.setPendingTotpSecret(encryptionService.encrypt(secret));
		user.enableTotp(Instant.now().minusSeconds(120), 1L);

		String challenge1Raw = "challenge-one";
		String challenge2Raw = "challenge-two";
		String challenge3Raw = "challenge-three";

		TwoFactorChallenge challenge1 = new TwoFactorChallenge(
			user, RefreshTokenService.hashToken(challenge1Raw), Instant.now().plus(Duration.ofMinutes(5)), 5
		);
		TwoFactorChallenge challenge2 = new TwoFactorChallenge(
			user, RefreshTokenService.hashToken(challenge2Raw), Instant.now().plus(Duration.ofMinutes(5)), 5
		);
		TwoFactorChallenge challenge3 = new TwoFactorChallenge(
			user, RefreshTokenService.hashToken(challenge3Raw), Instant.now().plus(Duration.ofMinutes(5)), 5
		);

		when(challengeRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(challenge1Raw)))
			.thenReturn(Optional.of(challenge1));
		when(challengeRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(challenge2Raw)))
			.thenReturn(Optional.of(challenge2));
		when(challengeRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(challenge3Raw)))
			.thenReturn(Optional.of(challenge3));
		when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.of(user));

		PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
		TransactionStatus txStatus = new SimpleTransactionStatus();
		when(txManager.getTransaction(any())).thenReturn(txStatus);

		TransactionInterceptor interceptor = new TransactionInterceptor();
		interceptor.setTransactionManager(txManager);
		interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
		ProxyFactory proxyFactory = new ProxyFactory(twoFactorService);
		proxyFactory.setProxyTargetClass(true);
		proxyFactory.addAdvice(interceptor);
		TwoFactorService proxiedService = (TwoFactorService) proxyFactory.getProxy();

		// 5 wrong attempts on challenge 1, 4 wrong attempts on challenge 2 (9 total)
		for (int i = 0; i < 5; i++) {
			assertThrows(InvalidTwoFactorCodeException.class, () -> proxiedService.verifyLoginChallenge(challenge1Raw, "000000"));
		}
		for (int i = 0; i < 4; i++) {
			assertThrows(InvalidTwoFactorCodeException.class, () -> proxiedService.verifyLoginChallenge(challenge2Raw, "000000"));
		}

		// 10th wrong attempt on a brand-new challenge triggers 15-minute account lockout
		assertThrows(TooManyTwoFactorAttemptsException.class, () -> proxiedService.verifyLoginChallenge(challenge3Raw, "000000"));
		assertNotNull(user.getTotpLockedUntil());

		// Subsequent attempts on enable or disable are also blocked for 15 minutes
		assertThrows(TooManyTwoFactorAttemptsException.class, () -> proxiedService.disable(userId, "Str0ngPass!", "000000", null));

		// Even a valid challenge is blocked while locked out
		assertThrows(TooManyTwoFactorAttemptsException.class, () -> proxiedService.verifyLoginChallenge(challenge2Raw, "000000"));

		// Failed attempts and lockout must be committed, never rolled back
		verify(txManager, never()).rollback(any());
	}

	@Test
	void expiredChallengeIsRejected() throws Exception {
		UUID userId = UUID.randomUUID();
		User user = createUser(userId, "Str0ngPass!", true);
		String rawChallenge = "expired-challenge";
		TwoFactorChallenge expired = new TwoFactorChallenge(
			user, RefreshTokenService.hashToken(rawChallenge), Instant.now().minusSeconds(10), 5
		);
		when(challengeRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(rawChallenge)))
			.thenReturn(Optional.of(expired));

		assertThrows(InvalidTwoFactorCodeException.class, () -> twoFactorService.verifyLoginChallenge(rawChallenge, "123456"));
		verify(recoveryCodeRepository, never()).saveAll(anyList());
	}

	private User createUser(UUID id, String rawPassword, boolean verified) throws Exception {
		User user = new User("Alice", "alice@example.com", passwordEncoder.encode(rawPassword));
		Field idField = User.class.getDeclaredField("id");
		idField.setAccessible(true);
		idField.set(user, id);
		if (verified) {
			user.markEmailVerified(Instant.now().minusSeconds(60));
		}
		return user;
	}
}

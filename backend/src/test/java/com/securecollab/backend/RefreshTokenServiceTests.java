package com.securecollab.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.securecollab.backend.auth.InvalidRefreshTokenException;
import com.securecollab.backend.auth.RefreshToken;
import com.securecollab.backend.auth.RefreshTokenRepository;
import com.securecollab.backend.auth.RefreshTokenService;
import com.securecollab.backend.user.User;

class RefreshTokenServiceTests {

	private RefreshTokenRepository refreshTokenRepository;
	private RefreshTokenService refreshTokenService;

	@BeforeEach
	void setUp() {
		refreshTokenRepository = mock(RefreshTokenRepository.class);
		refreshTokenService = new RefreshTokenService(refreshTokenRepository, 7);
	}

	@Test
	void createSessionTokenStoresOnlySha256HashWithSevenDayExpiry() throws Exception {
		User user = createUserWithId(UUID.randomUUID(), "Alice", "alice@example.com");
		when(refreshTokenRepository.saveAndFlush(any(RefreshToken.class)))
			.thenAnswer(invocation -> invocation.getArgument(0));

		Instant before = Instant.now();
		String rawToken = refreshTokenService.createSessionToken(user);
		Instant after = Instant.now();

		ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
		verify(refreshTokenRepository).saveAndFlush(captor.capture());

		RefreshToken saved = captor.getValue();
		assertNotEquals(rawToken, saved.getTokenHash());
		assertEquals(RefreshTokenService.hashToken(rawToken), saved.getTokenHash());
		assertEquals(64, saved.getTokenHash().length());
		assertEquals(user, saved.getUser());
		assertTrue(!saved.getExpiresAt().isBefore(before.plus(Duration.ofDays(7)).minusSeconds(2)));
		assertTrue(!saved.getExpiresAt().isAfter(after.plus(Duration.ofDays(7)).plusSeconds(2)));
	}

	@Test
	void rotateTokenIssuesNewTokenInSameSessionUsingAtomicConditionalUpdate() throws Exception {
		User user = createUserWithId(UUID.randomUUID(), "Alice", "alice@example.com");
		UUID sessionId = UUID.randomUUID();
		UUID oldTokenId = UUID.randomUUID();
		String oldRawToken = "old-raw-token";
		RefreshToken existing = createToken(
			oldTokenId,
			sessionId,
			user,
			RefreshTokenService.hashToken(oldRawToken),
			Instant.now().plus(Duration.ofDays(3)),
			null,
			null
		);

		when(refreshTokenRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(oldRawToken)))
			.thenReturn(Optional.of(existing));
		when(refreshTokenRepository.saveAndFlush(any(RefreshToken.class)))
			.thenAnswer(invocation -> {
				RefreshToken rt = invocation.getArgument(0);
				setField(rt, "id", UUID.randomUUID());
				return rt;
			});
		when(refreshTokenRepository.markRotatedIfActive(eq(oldTokenId), any(Instant.class), any(RefreshToken.class)))
			.thenReturn(1);

		RefreshTokenService.RotatedRefreshToken rotated = refreshTokenService.rotateToken(oldRawToken);

		assertEquals(user, rotated.user());
		assertNotEquals(oldRawToken, rotated.rawRefreshToken());

		ArgumentCaptor<RefreshToken> savedCaptor = ArgumentCaptor.forClass(RefreshToken.class);
		verify(refreshTokenRepository).saveAndFlush(savedCaptor.capture());
		RefreshToken replacement = savedCaptor.getValue();
		assertEquals(sessionId, replacement.getSessionId());
		assertEquals(RefreshTokenService.hashToken(rotated.rawRefreshToken()), replacement.getTokenHash());
		verify(refreshTokenRepository).markRotatedIfActive(eq(oldTokenId), any(Instant.class), eq(replacement));
		verify(refreshTokenRepository, never()).revokeSession(any(UUID.class), any(Instant.class));
	}

	@Test
	void concurrentRaceWhereConditionalUpdateAffectsZeroRowsRevokesWholeSession() throws Exception {
		User user = createUserWithId(UUID.randomUUID(), "Alice", "alice@example.com");
		UUID sessionId = UUID.randomUUID();
		UUID oldTokenId = UUID.randomUUID();
		String rawToken = "contested-raw-token";
		RefreshToken existing = createToken(
			oldTokenId,
			sessionId,
			user,
			RefreshTokenService.hashToken(rawToken),
			Instant.now().plus(Duration.ofDays(3)),
			null,
			null
		);

		when(refreshTokenRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(rawToken)))
			.thenReturn(Optional.of(existing));
		when(refreshTokenRepository.saveAndFlush(any(RefreshToken.class)))
			.thenAnswer(invocation -> {
				RefreshToken rt = invocation.getArgument(0);
				setField(rt, "id", UUID.randomUUID());
				return rt;
			});
		// Simulate another request winning the atomic update first
		when(refreshTokenRepository.markRotatedIfActive(eq(oldTokenId), any(Instant.class), any(RefreshToken.class)))
			.thenReturn(0);

		assertThrows(InvalidRefreshTokenException.class, () -> refreshTokenService.rotateToken(rawToken));
		verify(refreshTokenRepository).revokeSession(eq(sessionId), any(Instant.class));
	}

	@Test
	void reusingRotatedTokenRevokesEntireSessionAndCommitsTransaction() throws Exception {
		User user = createUserWithId(UUID.randomUUID(), "Alice", "alice@example.com");
		UUID sessionId = UUID.randomUUID();
		UUID oldTokenId = UUID.randomUUID();
		String reusedRawToken = "reused-old-token";

		RefreshToken replacement = createToken(
			UUID.randomUUID(),
			sessionId,
			user,
			RefreshTokenService.hashToken("newer-token"),
			Instant.now().plus(Duration.ofDays(7)),
			null,
			null
		);
		RefreshToken alreadyRotated = createToken(
			oldTokenId,
			sessionId,
			user,
			RefreshTokenService.hashToken(reusedRawToken),
			Instant.now().plus(Duration.ofDays(6)),
			Instant.now().minusSeconds(30),
			replacement
		);

		when(refreshTokenRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(reusedRawToken)))
			.thenReturn(Optional.of(alreadyRotated));

		PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
		TransactionStatus txStatus = new SimpleTransactionStatus();
		when(txManager.getTransaction(any())).thenReturn(txStatus);

		TransactionInterceptor interceptor = new TransactionInterceptor();
		interceptor.setTransactionManager(txManager);
		interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
		ProxyFactory proxyFactory = new ProxyFactory(refreshTokenService);
		proxyFactory.setProxyTargetClass(true);
		proxyFactory.addAdvice(interceptor);
		RefreshTokenService proxiedService = (RefreshTokenService) proxyFactory.getProxy();

		assertThrows(InvalidRefreshTokenException.class, () -> proxiedService.rotateToken(reusedRawToken));

		// Session revocation must execute AND commit despite InvalidRefreshTokenException being thrown
		verify(refreshTokenRepository).revokeSession(eq(sessionId), any(Instant.class));
		verify(txManager).commit(txStatus);
		verify(txManager, never()).rollback(any());
	}

	@Test
	void expiredTokenRevokesSessionAndThrowsInvalidRefreshToken() throws Exception {
		User user = createUserWithId(UUID.randomUUID(), "Alice", "alice@example.com");
		UUID sessionId = UUID.randomUUID();
		String rawToken = "expired-token";
		RefreshToken expired = createToken(
			UUID.randomUUID(),
			sessionId,
			user,
			RefreshTokenService.hashToken(rawToken),
			Instant.now().minusSeconds(10),
			null,
			null
		);

		when(refreshTokenRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(rawToken)))
			.thenReturn(Optional.of(expired));

		assertThrows(InvalidRefreshTokenException.class, () -> refreshTokenService.rotateToken(rawToken));
		verify(refreshTokenRepository).revokeSession(eq(sessionId), any(Instant.class));
	}

	@Test
	void revokeSessionByTokenRevokesEntireSession() throws Exception {
		User user = createUserWithId(UUID.randomUUID(), "Alice", "alice@example.com");
		UUID sessionId = UUID.randomUUID();
		String rawToken = "active-token";
		RefreshToken active = createToken(
			UUID.randomUUID(),
			sessionId,
			user,
			RefreshTokenService.hashToken(rawToken),
			Instant.now().plus(Duration.ofDays(5)),
			null,
			null
		);

		when(refreshTokenRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(rawToken)))
			.thenReturn(Optional.of(active));

		refreshTokenService.revokeSessionByToken(rawToken);
		verify(refreshTokenRepository).revokeSession(eq(sessionId), any(Instant.class));
	}

	private User createUserWithId(UUID id, String name, String email) throws Exception {
		User user = new User(name, email, "hashed-password");
		setField(user, "id", id);
		return user;
	}

	private RefreshToken createToken(
		UUID id,
		UUID sessionId,
		User user,
		String tokenHash,
		Instant expiresAt,
		Instant revokedAt,
		RefreshToken replacedBy
	) throws Exception {
		RefreshToken token = new RefreshToken(sessionId, user, tokenHash, expiresAt);
		setField(token, "id", id);
		setField(token, "revokedAt", revokedAt);
		setField(token, "replacedBy", replacedBy);
		return token;
	}

	private void setField(Object target, String fieldName, Object value) throws Exception {
		Field field = target.getClass().getDeclaredField(fieldName);
		field.setAccessible(true);
		field.set(target, value);
	}
}

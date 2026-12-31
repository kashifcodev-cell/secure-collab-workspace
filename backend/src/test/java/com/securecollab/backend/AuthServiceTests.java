package com.securecollab.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.securecollab.backend.auth.AuthService;
import com.securecollab.backend.auth.EmailAlreadyUsedException;
import com.securecollab.backend.auth.EmailNotVerifiedException;
import com.securecollab.backend.auth.EmailVerificationService;
import com.securecollab.backend.auth.InvalidCredentialsException;
import com.securecollab.backend.auth.JwtService;
import com.securecollab.backend.auth.LoginRequest;
import com.securecollab.backend.auth.RefreshTokenService;
import com.securecollab.backend.auth.RegisterRequest;
import com.securecollab.backend.auth.TwoFactorService;
import com.securecollab.backend.auth.UserResponse;
import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

class AuthServiceTests {

	private static final String TEST_SECRET = "test-only-dummy-secret-key-at-least-32-bytes-long";

	private UserRepository userRepository;
	private RefreshTokenService refreshTokenService;
	private EmailVerificationService emailVerificationService;
	private TwoFactorService twoFactorService;
	private PasswordEncoder passwordEncoder;
	private JwtDecoder jwtDecoder;
	private AuthService authService;

	@BeforeEach
	void setUp() {
		userRepository = mock(UserRepository.class);
		refreshTokenService = mock(RefreshTokenService.class);
		emailVerificationService = mock(EmailVerificationService.class);
		twoFactorService = mock(TwoFactorService.class);
		passwordEncoder = new BCryptPasswordEncoder();
		SecretKeySpec key = new SecretKeySpec(TEST_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
		JwtEncoder jwtEncoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
		jwtDecoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
		JwtService jwtService = new JwtService(jwtEncoder, 15);
		authService = new AuthService(
			userRepository,
			passwordEncoder,
			jwtService,
			refreshTokenService,
			emailVerificationService,
			twoFactorService
		);
	}

	@Test
	void registerNormalizesEmailStoresBcryptHashAndQueuesVerificationEmail() {
		when(userRepository.existsByEmail("alice@example.com")).thenReturn(false);
		when(userRepository.saveAndFlush(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

		RegisterRequest request = new RegisterRequest("  Alice  ", "  Alice@Example.COM ", "Str0ngPass!");
		UserResponse response = authService.register(request);

		ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
		verify(userRepository).saveAndFlush(captor.capture());

		User saved = captor.getValue();
		assertEquals("Alice", saved.getName());
		assertEquals("alice@example.com", saved.getEmail());
		assertNotEquals("Str0ngPass!", saved.getPasswordHash());
		assertTrue(saved.getPasswordHash().startsWith("$2"));
		assertTrue(passwordEncoder.matches("Str0ngPass!", saved.getPasswordHash()));
		verify(emailVerificationService).issueAndQueueVerificationEmail(saved);

		assertEquals("Alice", response.name());
		assertEquals("alice@example.com", response.email());
	}

	@Test
	void registerRejectsDuplicateEmail() {
		when(userRepository.existsByEmail("alice@example.com")).thenReturn(true);

		RegisterRequest request = new RegisterRequest("Alice", "ALICE@example.com", "Str0ngPass!");

		assertThrows(EmailAlreadyUsedException.class, () -> authService.register(request));
		verify(userRepository, never()).saveAndFlush(any(User.class));
		verify(emailVerificationService, never()).issueAndQueueVerificationEmail(any(User.class));
	}

	@Test
	void loginReturnsShortLivedBearerJwtUserAndRefreshTokenForVerifiedUser() throws Exception {
		UUID userId = UUID.randomUUID();
		User user = createUserWithId(userId, "Alice", "alice@example.com", passwordEncoder.encode("Str0ngPass!"), true);
		when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));
		when(refreshTokenService.createSessionToken(user)).thenReturn("raw-refresh-token");

		AuthService.AuthSessionResult result = authService.login(new LoginRequest("  Alice@Example.com ", "Str0ngPass!"));

		assertEquals("Bearer", result.loginResponse().tokenType());
		assertEquals(900L, result.loginResponse().expiresIn());
		assertEquals(userId, result.loginResponse().user().id());
		assertEquals("alice@example.com", result.loginResponse().user().email());
		assertEquals("raw-refresh-token", result.rawRefreshToken());

		Jwt decoded = jwtDecoder.decode(result.loginResponse().accessToken());
		assertEquals(userId.toString(), decoded.getSubject());
		assertEquals(JwtService.ISSUER, decoded.getClaimAsString("iss"));
	}

	@Test
	void loginRejectsUnverifiedUserOnlyAfterCorrectPassword() throws Exception {
		User unverified = createUserWithId(
			UUID.randomUUID(),
			"Alice",
			"alice@example.com",
			passwordEncoder.encode("Str0ngPass!"),
			false
		);
		when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(unverified));

		assertThrows(
			InvalidCredentialsException.class,
			() -> authService.login(new LoginRequest("alice@example.com", "WrongPassword123!"))
		);

		assertThrows(
			EmailNotVerifiedException.class,
			() -> authService.login(new LoginRequest("alice@example.com", "Str0ngPass!"))
		);
		verify(refreshTokenService, never()).createSessionToken(any(User.class));
		verify(twoFactorService, never()).createLoginChallenge(any(User.class));
	}

	@Test
	void emailVerificationCheckedBeforeTwoFactorChallenge() throws Exception {
		User unverifiedWith2fa = createUserWithId(
			UUID.randomUUID(),
			"Alice",
			"alice@example.com",
			passwordEncoder.encode("Str0ngPass!"),
			false
		);
		unverifiedWith2fa.enableTotp(Instant.now(), 1L);
		when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(unverifiedWith2fa));

		assertThrows(
			EmailNotVerifiedException.class,
			() -> authService.login(new LoginRequest("alice@example.com", "Str0ngPass!"))
		);
		verify(twoFactorService, never()).createLoginChallenge(any(User.class));
	}

	@Test
	void loginWithTwoFactorEnabledReturnsChallengeWithoutIssuingTokens() throws Exception {
		UUID userId = UUID.randomUUID();
		User user = createUserWithId(userId, "Alice", "alice@example.com", passwordEncoder.encode("Str0ngPass!"), true);
		user.enableTotp(Instant.now(), 1L);
		when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));
		when(twoFactorService.createLoginChallenge(user)).thenReturn("raw-challenge-token");

		AuthService.AuthSessionResult result = authService.login(new LoginRequest("alice@example.com", "Str0ngPass!"));

		assertTrue(result.loginResponse().requiresTwoFactor());
		assertEquals("raw-challenge-token", result.loginResponse().challengeToken());
		assertEquals(null, result.loginResponse().accessToken());
		assertEquals(null, result.rawRefreshToken());
		verify(refreshTokenService, never()).createSessionToken(any(User.class));
	}

	@Test
	void completeTwoFactorLoginIssuesAccessAndRefreshTokens() throws Exception {
		UUID userId = UUID.randomUUID();
		User user = createUserWithId(userId, "Alice", "alice@example.com", "hash", true);
		when(twoFactorService.verifyLoginChallenge("raw-challenge-token", "123456")).thenReturn(user);
		when(refreshTokenService.createSessionToken(user)).thenReturn("new-refresh-token");

		AuthService.AuthSessionResult result = authService.completeTwoFactorLogin("raw-challenge-token", "123456");

		assertEquals("new-refresh-token", result.rawRefreshToken());
		assertEquals(userId, result.loginResponse().user().id());
		Jwt decoded = jwtDecoder.decode(result.loginResponse().accessToken());
		assertEquals(userId.toString(), decoded.getSubject());
	}

	@Test
	void wrongEmailAndWrongPasswordThrowSameErrorMessage() throws Exception {
		User user = createUserWithId(UUID.randomUUID(), "Alice", "alice@example.com", passwordEncoder.encode("Str0ngPass!"), true);
		when(userRepository.findByEmail("missing@example.com")).thenReturn(Optional.empty());
		when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));

		InvalidCredentialsException wrongEmail = assertThrows(
			InvalidCredentialsException.class,
			() -> authService.login(new LoginRequest("missing@example.com", "Str0ngPass!"))
		);
		InvalidCredentialsException wrongPassword = assertThrows(
			InvalidCredentialsException.class,
			() -> authService.login(new LoginRequest("alice@example.com", "WrongPass123!"))
		);

		assertEquals("Invalid email or password", wrongEmail.getMessage());
		assertEquals(wrongEmail.getMessage(), wrongPassword.getMessage());
	}

	@Test
	void refreshRotatesTokenAndReturnsNewAccessToken() throws Exception {
		UUID userId = UUID.randomUUID();
		User user = createUserWithId(userId, "Alice", "alice@example.com", "hash", true);
		when(refreshTokenService.rotateToken("old-refresh-token"))
			.thenReturn(new RefreshTokenService.RotatedRefreshToken(user, "new-refresh-token"));

		AuthService.AuthSessionResult result = authService.refresh("old-refresh-token");

		assertEquals("new-refresh-token", result.rawRefreshToken());
		assertEquals(userId, result.loginResponse().user().id());
		Jwt decoded = jwtDecoder.decode(result.loginResponse().accessToken());
		assertEquals(userId.toString(), decoded.getSubject());
	}

	@Test
	void logoutDelegatesToRefreshTokenService() {
		authService.logout("active-refresh-token");
		verify(refreshTokenService).revokeSessionByToken("active-refresh-token");
	}

	@Test
	void getCurrentUserReturnsUserWithoutPasswordHash() throws Exception {
		UUID userId = UUID.randomUUID();
		User user = createUserWithId(userId, "Alice", "alice@example.com", passwordEncoder.encode("Str0ngPass!"), true);
		when(userRepository.findById(userId)).thenReturn(Optional.of(user));

		UserResponse response = authService.getCurrentUser(userId);

		assertEquals(userId, response.id());
		assertEquals("Alice", response.name());
		assertEquals("alice@example.com", response.email());
	}

	private User createUserWithId(UUID id, String name, String email, String passwordHash, boolean verified) throws Exception {
		User user = new User(name, email, passwordHash);
		Field idField = User.class.getDeclaredField("id");
		idField.setAccessible(true);
		idField.set(user, id);
		if (verified) {
			user.markEmailVerified(Instant.now().minusSeconds(60));
		}
		return user;
	}
}

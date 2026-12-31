package com.securecollab.backend;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.securecollab.backend.auth.AuthController;
import com.securecollab.backend.auth.AuthRateLimitService;
import com.securecollab.backend.auth.AuthService;
import com.securecollab.backend.auth.EmailAlreadyUsedException;
import com.securecollab.backend.auth.EmailNotVerifiedException;
import com.securecollab.backend.auth.InvalidCredentialsException;
import com.securecollab.backend.auth.InvalidPasswordResetTokenException;
import com.securecollab.backend.auth.InvalidRefreshTokenException;
import com.securecollab.backend.auth.InvalidVerificationTokenException;
import com.securecollab.backend.auth.JwtService;
import com.securecollab.backend.auth.LoginRequest;
import com.securecollab.backend.auth.LoginResponse;
import com.securecollab.backend.auth.PasswordResetService;
import com.securecollab.backend.auth.RefreshTokenCookieHelper;
import com.securecollab.backend.auth.RegisterRequest;
import com.securecollab.backend.auth.TooManyTwoFactorAttemptsException;
import com.securecollab.backend.auth.TotpSetupResponse;
import com.securecollab.backend.auth.TwoFactorAlreadyEnabledException;
import com.securecollab.backend.auth.TwoFactorService;
import com.securecollab.backend.auth.UserResponse;
import com.securecollab.backend.common.GlobalExceptionHandler;
import com.securecollab.backend.common.RateLimitExceededException;
import com.securecollab.backend.common.RateLimiterUnavailableException;
import com.securecollab.backend.config.SecurityConfig;

@WebMvcTest(AuthController.class)
@Import({ SecurityConfig.class, GlobalExceptionHandler.class, RefreshTokenCookieHelper.class })
class AuthControllerTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JwtEncoder jwtEncoder;

	@MockitoBean
	private AuthService authService;

	@MockitoBean
	private TwoFactorService twoFactorService;

	@MockitoBean
	private AuthRateLimitService authRateLimitService;

	@MockitoBean
	private PasswordResetService passwordResetService;

	@Test
	void registerReturnsCreatedUserWithoutPasswordHash() throws Exception {
		UUID id = UUID.randomUUID();
		Instant createdAt = Instant.parse("2026-12-29T12:00:00Z");
		when(authService.register(any(RegisterRequest.class)))
			.thenReturn(new UserResponse(id, "Alice", "alice@example.com", createdAt));

		String payload = """
			{
			  "name": "Alice",
			  "email": "alice@example.com",
			  "password": "StrongPassword123!"
			}
			""";

		mockMvc.perform(post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.id").value(id.toString()))
			.andExpect(jsonPath("$.name").value("Alice"))
			.andExpect(jsonPath("$.email").value("alice@example.com"))
			.andExpect(jsonPath("$.createdAt").value("2026-12-29T12:00:00Z"))
			.andExpect(jsonPath("$.passwordHash").doesNotExist())
			.andExpect(jsonPath("$.password").doesNotExist())
			.andExpect(content().string(not(containsString("StrongPassword123!"))));
	}

	@Test
	void registerRejectsInvalidEmail() throws Exception {
		String payload = """
			{
			  "name": "Alice",
			  "email": "not-an-email",
			  "password": "StrongPassword123!"
			}
			""";

		mockMvc.perform(post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.details.email").exists());
	}

	@Test
	void registerRejectsShortPassword() throws Exception {
		String payload = """
			{
			  "name": "Alice",
			  "email": "alice@example.com",
			  "password": "short"
			}
			""";

		mockMvc.perform(post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.details.password").exists());
	}

	@Test
	void registerRejectsPasswordOver72Utf8BytesEvenWhenUnder72Characters() throws Exception {
		String overLimitPassword = "\uD83D\uDE00".repeat(19);
		String payload = """
			{
			  "name": "Alice",
			  "email": "alice@example.com",
			  "password": "%s"
			}
			""".formatted(overLimitPassword);

		mockMvc.perform(post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.details.password").value("Password must be at most 72 bytes (UTF-8)"));
	}

	@Test
	void registerAcceptsPasswordOfExactly72Utf8Bytes() throws Exception {
		String exactLimitPassword = "é".repeat(36);
		UUID id = UUID.randomUUID();
		Instant createdAt = Instant.parse("2026-12-29T12:00:00Z");
		when(authService.register(any(RegisterRequest.class)))
			.thenReturn(new UserResponse(id, "Alice", "alice@example.com", createdAt));

		String payload = """
			{
			  "name": "Alice",
			  "email": "alice@example.com",
			  "password": "%s"
			}
			""".formatted(exactLimitPassword);

		mockMvc.perform(post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.id").value(id.toString()));
	}

	@Test
	void registerReturnsConflictWhenEmailAlreadyUsed() throws Exception {
		when(authService.register(any(RegisterRequest.class)))
			.thenThrow(new EmailAlreadyUsedException());

		String payload = """
			{
			  "name": "Alice",
			  "email": "alice@example.com",
			  "password": "StrongPassword123!"
			}
			""";

		mockMvc.perform(post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.error").value("Email is already registered"));
	}

	@Test
	void loginReturnsBearerTokenAndSetsHttpOnlySameSiteStrictRefreshCookie() throws Exception {
		UUID id = UUID.randomUUID();
		Instant createdAt = Instant.parse("2026-12-29T12:00:00Z");
		UserResponse user = new UserResponse(id, "Alice", "alice@example.com", createdAt);
		when(authService.login(any(LoginRequest.class)))
			.thenReturn(new AuthService.AuthSessionResult(
				LoginResponse.bearer("sample-jwt-token", 900L, user),
				"sample-raw-refresh-token"
			));

		String payload = """
			{
			  "email": "alice@example.com",
			  "password": "StrongPassword123!"
			}
			""";

		mockMvc.perform(post("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
				containsString("refresh_token=sample-raw-refresh-token"),
				containsString("HttpOnly"),
				containsString("SameSite=Strict"),
				containsString("Path=/api/auth"),
				containsString("Max-Age=604800")
			)))
			.andExpect(jsonPath("$.accessToken").value("sample-jwt-token"))
			.andExpect(jsonPath("$.tokenType").value("Bearer"))
			.andExpect(jsonPath("$.expiresIn").value(900))
			.andExpect(jsonPath("$.refreshToken").doesNotExist())
			.andExpect(content().string(not(containsString("sample-raw-refresh-token"))))
			.andExpect(jsonPath("$.user.id").value(id.toString()))
			.andExpect(jsonPath("$.user.email").value("alice@example.com"))
			.andExpect(jsonPath("$.user.passwordHash").doesNotExist())
			.andExpect(jsonPath("$.user.password").doesNotExist());

		verify(authRateLimitService).resetLoginIpAndEmail(any(), any());
	}

	@Test
	void loginReturnsSameUnauthorizedMessageForInvalidCredentials() throws Exception {
		when(authService.login(any(LoginRequest.class)))
			.thenThrow(new InvalidCredentialsException());

		String payload = """
			{
			  "email": "alice@example.com",
			  "password": "WrongPassword123!"
			}
			""";

		mockMvc.perform(post("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.error").value("Invalid email or password"));
	}

	@Test
	void loginReturns429WhenRateLimitedAnd503WhenRedisUnavailable() throws Exception {
		String payload = """
			{
			  "email": "alice@example.com",
			  "password": "StrongPassword123!"
			}
			""";

		doThrow(new RateLimitExceededException(AuthRateLimitService.GENERIC_LIMIT_MESSAGE))
			.when(authRateLimitService)
			.checkLogin(any(), any());

		mockMvc.perform(post("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isTooManyRequests())
			.andExpect(jsonPath("$.error").value(AuthRateLimitService.GENERIC_LIMIT_MESSAGE));

		doThrow(new RateLimiterUnavailableException())
			.when(authRateLimitService)
			.checkLogin(any(), any());

		mockMvc.perform(post("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.error").value("Service temporarily unavailable. Please try again later."));
	}

	@Test
	void loginReturnsForbiddenWithCodeWhenEmailNotVerified() throws Exception {
		when(authService.login(any(LoginRequest.class)))
			.thenThrow(new EmailNotVerifiedException());

		String payload = """
			{
			  "email": "alice@example.com",
			  "password": "StrongPassword123!"
			}
			""";

		mockMvc.perform(post("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.error").value("Please verify your email address before logging in."))
			.andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));
	}

	@Test
	void loginForTwoFactorUserReturnsChallengeWithoutAccessTokenOrRefreshCookie() throws Exception {
		when(authService.login(any(LoginRequest.class)))
			.thenReturn(new AuthService.AuthSessionResult(
				LoginResponse.twoFactorChallenge("challenge-123"),
				null
			));

		String payload = """
			{
			  "email": "alice@example.com",
			  "password": "StrongPassword123!"
			}
			""";

		mockMvc.perform(post("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isOk())
			.andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
			.andExpect(jsonPath("$.requiresTwoFactor").value(true))
			.andExpect(jsonPath("$.challengeToken").value("challenge-123"))
			.andExpect(jsonPath("$.accessToken").doesNotExist());
	}

	@Test
	void completeTwoFactorLoginIssuesAccessTokenAndRefreshCookie() throws Exception {
		UUID id = UUID.randomUUID();
		Instant createdAt = Instant.parse("2026-12-31T03:00:00Z");
		UserResponse user = new UserResponse(id, "Alice", "alice@example.com", true, createdAt);
		when(authService.completeTwoFactorLogin("challenge-123", "123456"))
			.thenReturn(new AuthService.AuthSessionResult(
				LoginResponse.bearer("jwt-after-2fa", 900L, user),
				"refresh-after-2fa"
			));

		mockMvc.perform(post("/api/auth/login/2fa")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"challengeToken\":\"challenge-123\",\"code\":\"123456\"}"))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
				containsString("refresh_token=refresh-after-2fa"),
				containsString("HttpOnly"),
				containsString("SameSite=Strict")
			)))
			.andExpect(jsonPath("$.accessToken").value("jwt-after-2fa"))
			.andExpect(jsonPath("$.user.twoFactorEnabled").value(true));
	}

	@Test
	void twoFactorLoginReturnsTooManyRequestsWhenAccountLocked() throws Exception {
		when(authService.completeTwoFactorLogin("challenge-123", "000000"))
			.thenThrow(new TooManyTwoFactorAttemptsException());

		mockMvc.perform(post("/api/auth/login/2fa")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"challengeToken\":\"challenge-123\",\"code\":\"000000\"}"))
			.andExpect(status().isTooManyRequests())
			.andExpect(jsonPath("$.error").value("Too many failed verification attempts. Please try again in 15 minutes."));
	}

	@Test
	void twoFactorSetupEnableAndDisableEndpointsWorkAndPassCurrentRefreshCookie() throws Exception {
		UUID userId = UUID.randomUUID();
		Instant now = Instant.now();
		String validToken = createToken(userId, now, now.plusSeconds(900));

		when(twoFactorService.setup(userId, "StrongPassword123!"))
			.thenReturn(new TotpSetupResponse("MANUALKEY", "otpauth://totp/test", "data:image/png;base64,abc"));

		mockMvc.perform(post("/api/auth/2fa/setup")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"password\":\"StrongPassword123!\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.manualKey").value("MANUALKEY"))
			.andExpect(jsonPath("$.qrCodeDataUrl").value("data:image/png;base64,abc"));

		when(twoFactorService.setup(userId, "StrongPassword123!"))
			.thenThrow(new TwoFactorAlreadyEnabledException());

		mockMvc.perform(post("/api/auth/2fa/setup")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"password\":\"StrongPassword123!\"}"))
			.andExpect(status().isConflict());

		when(twoFactorService.enable(userId, "123456", "active-refresh"))
			.thenReturn(List.of("CODE-1", "CODE-2"));

		mockMvc.perform(post("/api/auth/2fa/enable")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken)
				.cookie(new Cookie("refresh_token", "active-refresh"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"code\":\"123456\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.recoveryCodes.length()").value(2));

		mockMvc.perform(post("/api/auth/2fa/disable")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken)
				.cookie(new Cookie("refresh_token", "active-refresh"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"password\":\"StrongPassword123!\",\"code\":\"123456\"}"))
			.andExpect(status().isNoContent());

		verify(twoFactorService).disable(userId, "StrongPassword123!", "123456", "active-refresh");
	}

	@Test
	void verifyEmailReturnsOkForValidTokenAndBadRequestForInvalidToken() throws Exception {
		mockMvc.perform(post("/api/auth/verify-email")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"valid-token\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.message").value("Email verified successfully. You can now log in."));

		verify(authService).verifyEmail("valid-token");

		doThrow(new InvalidVerificationTokenException())
			.when(authService)
			.verifyEmail("expired-token");

		mockMvc.perform(post("/api/auth/verify-email")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"expired-token\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.error").value("Invalid or expired verification link."));
	}

	@Test
	void resendVerificationAlwaysReturnsGenericSuccessMessage() throws Exception {
		mockMvc.perform(post("/api/auth/resend-verification")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"alice@example.com\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.message").value(
				"If an unverified account exists for that email, a verification link has been sent."
			));

		verify(authService).resendVerification("alice@example.com");
	}

	@Test
	void forgotPasswordAlwaysReturnsGenericSuccessAndRespectsRateLimits() throws Exception {
		mockMvc.perform(post("/api/auth/forgot-password")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"missing@example.com\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.message").value(
				"If an account exists for that email, a password reset link has been sent."
			));

		verify(passwordResetService).requestPasswordReset("missing@example.com");

		doThrow(new RateLimitExceededException(AuthRateLimitService.GENERIC_LIMIT_MESSAGE))
			.when(authRateLimitService).checkForgotPassword(any(), any());

		mockMvc.perform(post("/api/auth/forgot-password")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"missing@example.com\"}"))
			.andExpect(status().isTooManyRequests());
	}

	@Test
	void resetPasswordValidatesPasswordRulesClearsEmailLimitAndRejectsInvalidToken() throws Exception {
		// Too short
		mockMvc.perform(post("/api/auth/reset-password")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"tok-1\",\"password\":\"short\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.details.password").exists());

		// Over 72 UTF-8 bytes
		String overLimit = "\uD83D\uDE00".repeat(19);
		mockMvc.perform(post("/api/auth/reset-password")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"tok-1\",\"password\":\"" + overLimit + "\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.details.password").value("Password must be at most 72 bytes (UTF-8)"));

		// Invalid token -> 400
		when(passwordResetService.resetPassword("bad-tok", "ValidNewPass123!"))
			.thenThrow(new InvalidPasswordResetTokenException());
		mockMvc.perform(post("/api/auth/reset-password")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"bad-tok\",\"password\":\"ValidNewPass123!\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.error").value("Invalid or expired password reset link."));

		// Valid token -> 200 and clears per-email login rate limit
		when(passwordResetService.resetPassword("good-tok", "ValidNewPass123!"))
			.thenReturn("alice@example.com");
		mockMvc.perform(post("/api/auth/reset-password")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"good-tok\",\"password\":\"ValidNewPass123!\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.message").value("Your password has been reset. Please log in with your new password."));

		verify(authRateLimitService).resetLoginForPasswordReset(any(), eq("alice@example.com"));
	}

	@Test
	void csrfEndpointIssuesXsrfTokenCookie() throws Exception {
		mockMvc.perform(get("/api/auth/csrf"))
			.andExpect(status().isNoContent())
			.andExpect(cookie().exists("XSRF-TOKEN"))
			.andExpect(cookie().path("XSRF-TOKEN", "/"))
			.andExpect(cookie().httpOnly("XSRF-TOKEN", false))
			.andExpect(cookie().attribute("XSRF-TOKEN", "SameSite", "Strict"));
	}

	@Test
	void refreshRequiresCsrfToken() throws Exception {
		mockMvc.perform(post("/api/auth/refresh")
				.cookie(new Cookie("refresh_token", "old-token")))
			.andExpect(status().isForbidden());

		mockMvc.perform(post("/api/auth/refresh")
				.cookie(new Cookie("refresh_token", "old-token"), new Cookie("XSRF-TOKEN", "csrf-1"))
				.header("X-XSRF-TOKEN", "wrong-csrf"))
			.andExpect(status().isForbidden());
	}

	@Test
	void refreshRotatesCookieAndReturnsNewAccessToken() throws Exception {
		UUID id = UUID.randomUUID();
		Instant createdAt = Instant.parse("2026-12-29T12:00:00Z");
		UserResponse user = new UserResponse(id, "Alice", "alice@example.com", createdAt);
		when(authService.refresh("old-token"))
			.thenReturn(new AuthService.AuthSessionResult(
				LoginResponse.bearer("new-access-token", 900L, user),
				"new-refresh-token"
			));

		mockMvc.perform(post("/api/auth/refresh")
				.cookie(new Cookie("refresh_token", "old-token"), new Cookie("XSRF-TOKEN", "csrf-1"))
				.header("X-XSRF-TOKEN", "csrf-1"))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
				containsString("refresh_token=new-refresh-token"),
				containsString("HttpOnly"),
				containsString("SameSite=Strict"),
				containsString("Path=/api/auth"),
				containsString("Max-Age=604800")
			)))
			.andExpect(jsonPath("$.accessToken").value("new-access-token"))
			.andExpect(jsonPath("$.user.id").value(id.toString()));
	}

	@Test
	void refreshWithInvalidOrReusedTokenReturnsUnauthorizedAndClearsCookie() throws Exception {
		when(authService.refresh("reused-token"))
			.thenThrow(new InvalidRefreshTokenException());

		mockMvc.perform(post("/api/auth/refresh")
				.cookie(new Cookie("refresh_token", "reused-token"), new Cookie("XSRF-TOKEN", "csrf-1"))
				.header("X-XSRF-TOKEN", "csrf-1"))
			.andExpect(status().isUnauthorized())
			.andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
				containsString("refresh_token="),
				containsString("Max-Age=0"),
				containsString("Path=/api/auth"),
				containsString("HttpOnly"),
				containsString("SameSite=Strict")
			)))
			.andExpect(jsonPath("$.error").value("Invalid or expired refresh token"));
	}

	@Test
	void logoutRequiresCsrfToken() throws Exception {
		mockMvc.perform(post("/api/auth/logout")
				.cookie(new Cookie("refresh_token", "active-token")))
			.andExpect(status().isForbidden());
	}

	@Test
	void logoutRevokesSessionAndClearsRefreshCookie() throws Exception {
		mockMvc.perform(post("/api/auth/logout")
				.cookie(new Cookie("refresh_token", "active-token"), new Cookie("XSRF-TOKEN", "csrf-1"))
				.header("X-XSRF-TOKEN", "csrf-1"))
			.andExpect(status().isNoContent())
			.andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
				containsString("refresh_token="),
				containsString("Max-Age=0"),
				containsString("Path=/api/auth"),
				containsString("HttpOnly"),
				containsString("SameSite=Strict")
			)));

		verify(authService).logout("active-token");
	}

	@Test
	void meRequiresAuthentication() throws Exception {
		mockMvc.perform(get("/api/auth/me"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void meRejectsInvalidOrExpiredToken() throws Exception {
		UUID userId = UUID.randomUUID();
		String expiredToken = createToken(userId, Instant.now().minusSeconds(1200), Instant.now().minusSeconds(300));

		mockMvc.perform(get("/api/auth/me")
				.header(HttpHeaders.AUTHORIZATION, "Bearer not-a-valid-token"))
			.andExpect(status().isUnauthorized());

		mockMvc.perform(get("/api/auth/me")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void meReturnsCurrentUserWithoutPasswordHash() throws Exception {
		UUID userId = UUID.randomUUID();
		Instant createdAt = Instant.parse("2026-12-29T12:00:00Z");
		when(authService.getCurrentUser(userId))
			.thenReturn(new UserResponse(userId, "Alice", "alice@example.com", createdAt));

		Instant now = Instant.now();
		String validToken = createToken(userId, now, now.plusSeconds(900));

		mockMvc.perform(get("/api/auth/me")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(userId.toString()))
			.andExpect(jsonPath("$.name").value("Alice"))
			.andExpect(jsonPath("$.email").value("alice@example.com"))
			.andExpect(jsonPath("$.passwordHash").doesNotExist())
			.andExpect(jsonPath("$.password").doesNotExist());
	}

	@Test
	void otherEndpointsRemainProtected() throws Exception {
		mockMvc.perform(get("/api/private"))
			.andExpect(status().isUnauthorized());
	}

	private String createToken(UUID userId, Instant issuedAt, Instant expiresAt) {
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer(JwtService.ISSUER)
			.issuedAt(issuedAt)
			.expiresAt(expiresAt)
			.subject(userId.toString())
			.build();
		return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}
}

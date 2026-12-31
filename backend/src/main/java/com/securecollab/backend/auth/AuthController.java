package com.securecollab.backend.auth;

import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

	private final AuthService authService;
	private final TwoFactorService twoFactorService;
	private final PasswordResetService passwordResetService;
	private final RefreshTokenCookieHelper cookieHelper;
	private final AuthRateLimitService rateLimitService;

	public AuthController(
		AuthService authService,
		TwoFactorService twoFactorService,
		PasswordResetService passwordResetService,
		RefreshTokenCookieHelper cookieHelper,
		AuthRateLimitService rateLimitService
	) {
		this.authService = authService;
		this.twoFactorService = twoFactorService;
		this.passwordResetService = passwordResetService;
		this.cookieHelper = cookieHelper;
		this.rateLimitService = rateLimitService;
	}

	@GetMapping("/csrf")
	public ResponseEntity<Void> csrf(CsrfToken csrfToken) {
		// Accessing the token forces Spring Security to emit the XSRF-TOKEN cookie
		csrfToken.getToken();
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/register")
	@ResponseStatus(HttpStatus.CREATED)
	public UserResponse register(
		@Valid @RequestBody RegisterRequest request,
		HttpServletRequest httpRequest
	) {
		rateLimitService.checkRegister(httpRequest.getRemoteAddr(), request.email());
		return authService.register(request);
	}

	@PostMapping("/verify-email")
	public ResponseEntity<Map<String, String>> verifyEmail(@Valid @RequestBody VerifyEmailRequest request) {
		authService.verifyEmail(request.token());
		return ResponseEntity.ok(Map.of("message", "Email verified successfully. You can now log in."));
	}

	@PostMapping("/resend-verification")
	public ResponseEntity<Map<String, String>> resendVerification(
		@Valid @RequestBody ResendVerificationRequest request,
		HttpServletRequest httpRequest
	) {
		rateLimitService.checkResendVerification(httpRequest.getRemoteAddr(), request.email());
		authService.resendVerification(request.email());
		return ResponseEntity.ok(Map.of(
			"message",
			"If an unverified account exists for that email, a verification link has been sent."
		));
	}

	@PostMapping("/forgot-password")
	public ResponseEntity<Map<String, String>> forgotPassword(
		@Valid @RequestBody ForgotPasswordRequest request,
		HttpServletRequest httpRequest
	) {
		rateLimitService.checkForgotPassword(httpRequest.getRemoteAddr(), request.email());
		passwordResetService.requestPasswordReset(request.email());
		return ResponseEntity.ok(Map.of(
			"message",
			"If an account exists for that email, a password reset link has been sent."
		));
	}

	@PostMapping("/reset-password")
	public ResponseEntity<Map<String, String>> resetPassword(
		@Valid @RequestBody ResetPasswordRequest request,
		HttpServletRequest httpRequest
	) {
		String clientIp = httpRequest.getRemoteAddr();
		rateLimitService.checkResetPassword(clientIp, request.token());
		String resetEmail = passwordResetService.resetPassword(request.token(), request.password());
		rateLimitService.resetLoginForPasswordReset(clientIp, resetEmail);
		return ResponseEntity.ok(Map.of(
			"message",
			"Your password has been reset. Please log in with your new password."
		));
	}

	@PostMapping("/login")
	public ResponseEntity<LoginResponse> login(
		@Valid @RequestBody LoginRequest request,
		HttpServletRequest httpRequest
	) {
		String clientIp = httpRequest.getRemoteAddr();
		rateLimitService.checkLogin(clientIp, request.email());
		AuthService.AuthSessionResult result = authService.login(request);
		rateLimitService.resetLoginIpAndEmail(clientIp, request.email());
		if (result.loginResponse().requiresTwoFactor()) {
			return ResponseEntity.ok(result.loginResponse());
		}
		return ResponseEntity.ok()
			.header(HttpHeaders.SET_COOKIE, cookieHelper.createCookie(result.rawRefreshToken()).toString())
			.body(result.loginResponse());
	}

	@PostMapping("/login/2fa")
	public ResponseEntity<LoginResponse> completeTwoFactorLogin(
		@Valid @RequestBody TwoFactorLoginRequest request,
		HttpServletRequest httpRequest
	) {
		rateLimitService.checkTwoFactorLogin(httpRequest.getRemoteAddr(), request.challengeToken());
		AuthService.AuthSessionResult result = authService.completeTwoFactorLogin(
			request.challengeToken(),
			request.code()
		);
		rateLimitService.resetTwoFactorChallenge(request.challengeToken());
		return ResponseEntity.ok()
			.header(HttpHeaders.SET_COOKIE, cookieHelper.createCookie(result.rawRefreshToken()).toString())
			.body(result.loginResponse());
	}

	@PostMapping("/2fa/setup")
	public TotpSetupResponse setupTwoFactor(
		@AuthenticationPrincipal Jwt jwt,
		@Valid @RequestBody TotpSetupRequest request
	) {
		return twoFactorService.setup(extractUserId(jwt), request.password());
	}

	@PostMapping("/2fa/enable")
	public TotpEnableResponse enableTwoFactor(
		@AuthenticationPrincipal Jwt jwt,
		@Valid @RequestBody TotpEnableRequest request,
		@CookieValue(name = RefreshTokenCookieHelper.COOKIE_NAME, required = false) String rawRefreshToken
	) {
		return new TotpEnableResponse(
			twoFactorService.enable(extractUserId(jwt), request.code(), rawRefreshToken)
		);
	}

	@PostMapping("/2fa/disable")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void disableTwoFactor(
		@AuthenticationPrincipal Jwt jwt,
		@Valid @RequestBody TotpDisableRequest request,
		@CookieValue(name = RefreshTokenCookieHelper.COOKIE_NAME, required = false) String rawRefreshToken
	) {
		twoFactorService.disable(extractUserId(jwt), request.password(), request.code(), rawRefreshToken);
	}

	@PostMapping("/refresh")
	public ResponseEntity<?> refresh(
		@CookieValue(name = RefreshTokenCookieHelper.COOKIE_NAME, required = false) String rawRefreshToken
	) {
		try {
			AuthService.AuthSessionResult result = authService.refresh(rawRefreshToken);
			return ResponseEntity.ok()
				.header(HttpHeaders.SET_COOKIE, cookieHelper.createCookie(result.rawRefreshToken()).toString())
				.body(result.loginResponse());
		}
		catch (InvalidRefreshTokenException ex) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
				.header(HttpHeaders.SET_COOKIE, cookieHelper.clearCookie().toString())
				.body(Map.of("error", ex.getMessage()));
		}
	}

	@PostMapping("/logout")
	public ResponseEntity<Void> logout(
		@CookieValue(name = RefreshTokenCookieHelper.COOKIE_NAME, required = false) String rawRefreshToken
	) {
		authService.logout(rawRefreshToken);
		return ResponseEntity.noContent()
			.header(HttpHeaders.SET_COOKIE, cookieHelper.clearCookie().toString())
			.build();
	}

	@GetMapping("/me")
	public UserResponse me(@AuthenticationPrincipal Jwt jwt) {
		return authService.getCurrentUser(extractUserId(jwt));
	}

	private UUID extractUserId(Jwt jwt) {
		try {
			return UUID.fromString(jwt.getSubject());
		}
		catch (IllegalArgumentException ex) {
			throw new InvalidCredentialsException();
		}
	}
}

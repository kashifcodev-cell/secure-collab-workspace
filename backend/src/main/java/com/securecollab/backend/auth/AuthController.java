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

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

	private final AuthService authService;
	private final RefreshTokenCookieHelper cookieHelper;

	public AuthController(AuthService authService, RefreshTokenCookieHelper cookieHelper) {
		this.authService = authService;
		this.cookieHelper = cookieHelper;
	}

	@GetMapping("/csrf")
	public ResponseEntity<Void> csrf(CsrfToken csrfToken) {
		// Accessing the token forces Spring Security to emit the XSRF-TOKEN cookie
		csrfToken.getToken();
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/register")
	@ResponseStatus(HttpStatus.CREATED)
	public UserResponse register(@Valid @RequestBody RegisterRequest request) {
		return authService.register(request);
	}

	@PostMapping("/verify-email")
	public ResponseEntity<Map<String, String>> verifyEmail(@Valid @RequestBody VerifyEmailRequest request) {
		authService.verifyEmail(request.token());
		return ResponseEntity.ok(Map.of("message", "Email verified successfully. You can now log in."));
	}

	@PostMapping("/resend-verification")
	public ResponseEntity<Map<String, String>> resendVerification(
		@Valid @RequestBody ResendVerificationRequest request
	) {
		authService.resendVerification(request.email());
		return ResponseEntity.ok(Map.of(
			"message",
			"If an unverified account exists for that email, a verification link has been sent."
		));
	}

	@PostMapping("/login")
	public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
		AuthService.AuthSessionResult result = authService.login(request);
		return ResponseEntity.ok()
			.header(HttpHeaders.SET_COOKIE, cookieHelper.createCookie(result.rawRefreshToken()).toString())
			.body(result.loginResponse());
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
		UUID userId;
		try {
			userId = UUID.fromString(jwt.getSubject());
		}
		catch (IllegalArgumentException ex) {
			throw new InvalidCredentialsException();
		}
		return authService.getCurrentUser(userId);
	}
}

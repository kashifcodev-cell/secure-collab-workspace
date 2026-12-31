package com.securecollab.backend.auth;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

@Component
public class RefreshTokenCookieHelper {

	public static final String COOKIE_NAME = "refresh_token";
	public static final String COOKIE_PATH = "/api/auth";

	private final long maxAgeSeconds;
	private final boolean secure;

	public RefreshTokenCookieHelper(
		@Value("${app.refresh.expiration-days:7}") long expirationDays,
		@Value("${app.refresh.cookie-secure:false}") boolean secure
	) {
		this.maxAgeSeconds = Duration.ofDays(expirationDays).toSeconds();
		this.secure = secure;
	}

	public ResponseCookie createCookie(String rawToken) {
		return ResponseCookie.from(COOKIE_NAME, rawToken)
			.httpOnly(true)
			.secure(secure)
			.sameSite("Strict")
			.path(COOKIE_PATH)
			.maxAge(maxAgeSeconds)
			.build();
	}

	public ResponseCookie clearCookie() {
		return ResponseCookie.from(COOKIE_NAME, "")
			.httpOnly(true)
			.secure(secure)
			.sameSite("Strict")
			.path(COOKIE_PATH)
			.maxAge(0)
			.build();
	}
}

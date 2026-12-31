package com.securecollab.backend.auth;

import java.time.Duration;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.securecollab.backend.common.RateLimiterService;

/**
 * Redis-backed rate limits for authentication endpoints.
 * Uses a single generic 429 message so account existence is never revealed.
 */
@Service
public class AuthRateLimitService {

	public static final String GENERIC_LIMIT_MESSAGE = "Too many requests. Please try again later.";

	private final RateLimiterService rateLimiter;
	private final Duration window;
	private final int loginMaxPerIp;
	private final int loginMaxPerIpAndEmail;
	private final int loginMaxPerEmail;
	private final int registerMaxPerIp;
	private final int registerMaxPerEmail;
	private final int resendMaxPerIp;
	private final int resendMaxPerEmail;
	private final int twoFaLoginMaxPerIp;
	private final int twoFaLoginMaxPerChallenge;
	private final int forgotMaxPerIp;
	private final int forgotMaxPerEmail;
	private final int resetMaxPerIp;
	private final int resetMaxPerToken;

	public AuthRateLimitService(
		RateLimiterService rateLimiter,
		@Value("${app.auth.rate-limit-window-minutes:15}") long windowMinutes,
		@Value("${app.auth.login-max-per-ip:20}") int loginMaxPerIp,
		@Value("${app.auth.login-max-per-ip-and-email:10}") int loginMaxPerIpAndEmail,
		@Value("${app.auth.login-max-per-email:50}") int loginMaxPerEmail,
		@Value("${app.auth.register-max-per-ip:10}") int registerMaxPerIp,
		@Value("${app.auth.register-max-per-email:5}") int registerMaxPerEmail,
		@Value("${app.auth.resend-max-per-ip:10}") int resendMaxPerIp,
		@Value("${app.auth.resend-max-per-email:3}") int resendMaxPerEmail,
		@Value("${app.auth.twofa-login-max-per-ip:15}") int twoFaLoginMaxPerIp,
		@Value("${app.auth.twofa-login-max-per-challenge:10}") int twoFaLoginMaxPerChallenge,
		@Value("${app.auth.forgot-max-per-ip:10}") int forgotMaxPerIp,
		@Value("${app.auth.forgot-max-per-email:3}") int forgotMaxPerEmail,
		@Value("${app.auth.reset-max-per-ip:10}") int resetMaxPerIp,
		@Value("${app.auth.reset-max-per-token:5}") int resetMaxPerToken
	) {
		this.rateLimiter = rateLimiter;
		this.window = Duration.ofMinutes(windowMinutes);
		this.loginMaxPerIp = loginMaxPerIp;
		this.loginMaxPerIpAndEmail = loginMaxPerIpAndEmail;
		this.loginMaxPerEmail = loginMaxPerEmail;
		this.registerMaxPerIp = registerMaxPerIp;
		this.registerMaxPerEmail = registerMaxPerEmail;
		this.resendMaxPerIp = resendMaxPerIp;
		this.resendMaxPerEmail = resendMaxPerEmail;
		this.twoFaLoginMaxPerIp = twoFaLoginMaxPerIp;
		this.twoFaLoginMaxPerChallenge = twoFaLoginMaxPerChallenge;
		this.forgotMaxPerIp = forgotMaxPerIp;
		this.forgotMaxPerEmail = forgotMaxPerEmail;
		this.resetMaxPerIp = resetMaxPerIp;
		this.resetMaxPerToken = resetMaxPerToken;
	}

	public void checkLogin(String ipAddress, String rawEmail) {
		String ipHash = hashIp(ipAddress);
		String emailHash = hashEmail(rawEmail);
		rateLimiter.checkAndConsume("auth:login:ip:" + ipHash, loginMaxPerIp, window, GENERIC_LIMIT_MESSAGE);
		rateLimiter.checkAndConsume(
			"auth:login:ip_email:" + ipHash + ":" + emailHash,
			loginMaxPerIpAndEmail,
			window,
			GENERIC_LIMIT_MESSAGE
		);
		rateLimiter.checkAndConsume("auth:login:email:" + emailHash, loginMaxPerEmail, window, GENERIC_LIMIT_MESSAGE);
	}

	/**
	 * Clears only the IP + email counter on successful login; never clears IP-wide or per-email counters.
	 */
	public void resetLoginIpAndEmail(String ipAddress, String rawEmail) {
		rateLimiter.reset("auth:login:ip_email:" + hashIp(ipAddress) + ":" + hashEmail(rawEmail));
	}

	/**
	 * Clears the per-email login counter (and the requester's IP+email counter) after a successful
	 * password reset, without clearing the IP-wide limit.
	 */
	public void resetLoginForPasswordReset(String ipAddress, String rawEmail) {
		String emailHash = hashEmail(rawEmail);
		rateLimiter.reset("auth:login:email:" + emailHash);
		rateLimiter.reset("auth:login:ip_email:" + hashIp(ipAddress) + ":" + emailHash);
	}

	public void checkRegister(String ipAddress, String rawEmail) {
		String ipHash = hashIp(ipAddress);
		String emailHash = hashEmail(rawEmail);
		rateLimiter.checkAndConsume("auth:register:ip:" + ipHash, registerMaxPerIp, window, GENERIC_LIMIT_MESSAGE);
		rateLimiter.checkAndConsume("auth:register:email:" + emailHash, registerMaxPerEmail, window, GENERIC_LIMIT_MESSAGE);
	}

	public void checkResendVerification(String ipAddress, String rawEmail) {
		String ipHash = hashIp(ipAddress);
		String emailHash = hashEmail(rawEmail);
		rateLimiter.checkAndConsume("auth:resend:ip:" + ipHash, resendMaxPerIp, window, GENERIC_LIMIT_MESSAGE);
		rateLimiter.checkAndConsume("auth:resend:email:" + emailHash, resendMaxPerEmail, window, GENERIC_LIMIT_MESSAGE);
	}

	public void checkTwoFactorLogin(String ipAddress, String rawChallengeToken) {
		String ipHash = hashIp(ipAddress);
		String challengeHash = hashToken(rawChallengeToken);
		rateLimiter.checkAndConsume("auth:2fa:ip:" + ipHash, twoFaLoginMaxPerIp, window, GENERIC_LIMIT_MESSAGE);
		rateLimiter.checkAndConsume(
			"auth:2fa:challenge:" + challengeHash,
			twoFaLoginMaxPerChallenge,
			window,
			GENERIC_LIMIT_MESSAGE
		);
	}

	public void resetTwoFactorChallenge(String rawChallengeToken) {
		rateLimiter.reset("auth:2fa:challenge:" + hashToken(rawChallengeToken));
	}

	public void checkForgotPassword(String ipAddress, String rawEmail) {
		String ipHash = hashIp(ipAddress);
		String emailHash = hashEmail(rawEmail);
		rateLimiter.checkAndConsume("auth:forgot:ip:" + ipHash, forgotMaxPerIp, window, GENERIC_LIMIT_MESSAGE);
		rateLimiter.checkAndConsume("auth:forgot:email:" + emailHash, forgotMaxPerEmail, window, GENERIC_LIMIT_MESSAGE);
	}

	public void checkResetPassword(String ipAddress, String rawToken) {
		String ipHash = hashIp(ipAddress);
		String tokenHash = hashToken(rawToken);
		rateLimiter.checkAndConsume("auth:reset:ip:" + ipHash, resetMaxPerIp, window, GENERIC_LIMIT_MESSAGE);
		rateLimiter.checkAndConsume("auth:reset:token:" + tokenHash, resetMaxPerToken, window, GENERIC_LIMIT_MESSAGE);
	}

	public static String hashIp(String ipAddress) {
		String normalized = (ipAddress == null || ipAddress.isBlank()) ? "unknown" : ipAddress.trim();
		return RateLimiterService.hashIdentifier(normalized);
	}

	public static String hashEmail(String rawEmail) {
		String normalized = rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT);
		return RateLimiterService.hashIdentifier(normalized);
	}

	public static String hashToken(String rawToken) {
		String normalized = rawToken == null ? "" : rawToken.trim();
		return RateLimiterService.hashIdentifier(normalized);
	}
}

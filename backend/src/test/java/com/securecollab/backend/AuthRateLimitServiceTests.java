package com.securecollab.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.securecollab.backend.auth.AuthRateLimitService;
import com.securecollab.backend.common.RateLimitExceededException;
import com.securecollab.backend.common.RateLimiterService;

class AuthRateLimitServiceTests {

	private Map<String, Integer> counts;
	private List<String> consumedKeys;
	private RateLimiterService rateLimiter;
	private AuthRateLimitService authRateLimitService;

	@BeforeEach
	void setUp() {
		counts = new HashMap<>();
		consumedKeys = new ArrayList<>();

		rateLimiter = mock(RateLimiterService.class);
		org.mockito.Mockito.doAnswer(invocation -> {
			String key = invocation.getArgument(0);
			int max = invocation.getArgument(1);
			String msg = invocation.getArgument(3);
			consumedKeys.add(key);
			int next = counts.getOrDefault(key, 0) + 1;
			counts.put(key, next);
			if (next > max) {
				throw new RateLimitExceededException(msg);
			}
			return null;
		}).when(rateLimiter).checkAndConsume(anyString(), anyInt(), any(Duration.class), anyString());

		authRateLimitService = new AuthRateLimitService(
			rateLimiter,
			15,
			20, // loginMaxPerIp
			10, // loginMaxPerIpAndEmail
			50, // loginMaxPerEmail across all IPs
			10, // registerMaxPerIp
			5,  // registerMaxPerEmail
			10, // resendMaxPerIp
			3,  // resendMaxPerEmail
			15, // twoFaLoginMaxPerIp
			10, // twoFaLoginMaxPerChallenge
			10, // forgotMaxPerIp
			3,  // forgotMaxPerEmail
			10, // resetMaxPerIp
			5   // resetMaxPerToken
		);
	}

	@Test
	void perEmailLoginLimitBlocksAfter50AttemptsAcrossManyIps() {
		String email = "victim@example.com";
		for (int i = 0; i < 50; i++) {
			String ip = "198.51.100." + (i % 250);
			authRateLimitService.checkLogin(ip, email);
		}

		RateLimitExceededException ex = assertThrows(
			RateLimitExceededException.class,
			() -> authRateLimitService.checkLogin("203.0.113.99", email)
		);
		assertEquals(AuthRateLimitService.GENERIC_LIMIT_MESSAGE, ex.getMessage());

		// Ensure raw email and IPs never appear in Redis keys
		for (String key : consumedKeys) {
			assertFalse(key.contains(email));
			assertFalse(key.contains("198.51.100."));
			assertFalse(key.contains("203.0.113.99"));
		}
	}

	@Test
	void successfulLoginResetsOnlyIpAndEmailCounterNeverIpOrEmailWideCounters() {
		String ip = "203.0.113.10";
		String email = "alice@example.com";
		String expectedIpEmailKey =
			"auth:login:ip_email:" + AuthRateLimitService.hashIp(ip) + ":" + AuthRateLimitService.hashEmail(email);

		authRateLimitService.resetLoginIpAndEmail(ip, email);

		ArgumentCaptor<String> resetCaptor = ArgumentCaptor.forClass(String.class);
		verify(rateLimiter).reset(resetCaptor.capture());
		assertEquals(expectedIpEmailKey, resetCaptor.getValue());
		verify(rateLimiter, never()).reset(eq("auth:login:ip:" + AuthRateLimitService.hashIp(ip)));
		verify(rateLimiter, never()).reset(eq("auth:login:email:" + AuthRateLimitService.hashEmail(email)));
	}

	@Test
	void passwordResetClearsEmailLimitAndIpEmailButNeverIpWideLimit() {
		String ip = "203.0.113.20";
		String email = "alice@example.com";
		String expectedEmailKey = "auth:login:email:" + AuthRateLimitService.hashEmail(email);
		String expectedIpEmailKey =
			"auth:login:ip_email:" + AuthRateLimitService.hashIp(ip) + ":" + AuthRateLimitService.hashEmail(email);

		authRateLimitService.resetLoginForPasswordReset(ip, email);

		verify(rateLimiter).reset(expectedEmailKey);
		verify(rateLimiter).reset(expectedIpEmailKey);
		verify(rateLimiter, never()).reset(eq("auth:login:ip:" + AuthRateLimitService.hashIp(ip)));
	}

	@Test
	void registerResendAndTwoFactorLoginUseGenericMessageAndHashSensitiveValues() {
		String ip = "192.0.2.5";
		String email = "test@example.com";
		String challenge = "secret-challenge-token";

		for (int i = 0; i < 3; i++) {
			authRateLimitService.checkResendVerification(ip, email);
		}
		RateLimitExceededException resendEx = assertThrows(
			RateLimitExceededException.class,
			() -> authRateLimitService.checkResendVerification(ip, email)
		);
		assertEquals(AuthRateLimitService.GENERIC_LIMIT_MESSAGE, resendEx.getMessage());

		for (int i = 0; i < 10; i++) {
			authRateLimitService.checkTwoFactorLogin(ip, challenge);
		}
		RateLimitExceededException twoFaEx = assertThrows(
			RateLimitExceededException.class,
			() -> authRateLimitService.checkTwoFactorLogin(ip, challenge)
		);
		assertEquals(AuthRateLimitService.GENERIC_LIMIT_MESSAGE, twoFaEx.getMessage());

		for (String key : consumedKeys) {
			assertFalse(key.contains(email));
			assertFalse(key.contains(challenge));
		}
	}
}

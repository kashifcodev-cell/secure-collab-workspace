package com.securecollab.backend;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.context.ActiveProfiles;

import com.securecollab.backend.common.RateLimitExceededException;
import com.securecollab.backend.common.RateLimiterService;
import com.securecollab.backend.common.RateLimiterUnavailableException;

@SpringBootTest
@ActiveProfiles("integration")
class RedisRateLimiterIntegrationTests {

	@Autowired
	private RateLimiterService rateLimiterService;

	@Autowired
	private StringRedisTemplate redisTemplate;

	private String testKeySuffix;

	@AfterEach
	void cleanup() {
		if (testKeySuffix != null) {
			redisTemplate.delete("rl:" + testKeySuffix);
		}
	}

	@Test
	void redisEnforcesLimitSetsExpiringTtlAndResetClearsCounter() throws Exception {
		testKeySuffix = "itest:" + UUID.randomUUID();
		Duration window = Duration.ofMillis(700);

		rateLimiterService.checkAndConsume(testKeySuffix, 2, window, "Too many requests.");
		rateLimiterService.checkAndConsume(testKeySuffix, 2, window, "Too many requests.");

		RateLimitExceededException ex = assertThrows(
			RateLimitExceededException.class,
			() -> rateLimiterService.checkAndConsume(testKeySuffix, 2, window, "Too many requests.")
		);
		assertEquals("Too many requests.", ex.getMessage());

		Long ttlMs = redisTemplate.getExpire("rl:" + testKeySuffix, java.util.concurrent.TimeUnit.MILLISECONDS);
		assertTrue(ttlMs != null && ttlMs > 0 && ttlMs <= 700);

		// After window expires, the user is no longer blocked (no permanent lockout)
		Thread.sleep(800);
		assertDoesNotThrow(() -> rateLimiterService.checkAndConsume(testKeySuffix, 2, window, "Too many requests."));

		// Explicit reset clears the counter immediately
		rateLimiterService.reset(testKeySuffix);
		assertFalse(Boolean.TRUE.equals(redisTemplate.hasKey("rl:" + testKeySuffix)));
	}

	@Test
	@SuppressWarnings("unchecked")
	void failsClosedWithUnavailableExceptionWhenRedisIsDown() {
		StringRedisTemplate brokenTemplate = mock(StringRedisTemplate.class);
		when(brokenTemplate.execute(any(RedisScript.class), anyList(), any()))
			.thenThrow(new RedisConnectionFailureException("Redis connection refused"));

		RateLimiterService failingService = new RateLimiterService(brokenTemplate);

		RateLimiterUnavailableException ex = assertThrows(
			RateLimiterUnavailableException.class,
			() -> failingService.checkAndConsume("auth:login:ip:hash", 10, Duration.ofMinutes(15), "Too many requests.")
		);
		assertEquals("Service temporarily unavailable. Please try again later.", ex.getMessage());
	}
}

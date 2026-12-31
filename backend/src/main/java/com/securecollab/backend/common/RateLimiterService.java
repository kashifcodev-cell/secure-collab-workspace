package com.securecollab.backend.common;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

/**
 * Atomic Redis fixed-window rate limiter using a Lua script (INCR + PEXPIRE on first hit).
 * Always fails closed with {@link RateLimiterUnavailableException} when Redis is unavailable.
 */
@Service
public class RateLimiterService {

	private static final Logger log = LoggerFactory.getLogger(RateLimiterService.class);
	private static final String KEY_PREFIX = "rl:";

	// Atomically increments the counter and ensures TTL is always set so no key can lock permanently.
	private static final DefaultRedisScript<Long> INCREMENT_SCRIPT;

	static {
		INCREMENT_SCRIPT = new DefaultRedisScript<>();
		INCREMENT_SCRIPT.setScriptText("""
			local current = redis.call('INCR', KEYS[1])
			if current == 1 then
			    redis.call('PEXPIRE', KEYS[1], ARGV[1])
			else
			    local ttl = redis.call('PTTL', KEYS[1])
			    if ttl < 0 then
			        redis.call('PEXPIRE', KEYS[1], ARGV[1])
			    end
			end
			return current
			""");
		INCREMENT_SCRIPT.setResultType(Long.class);
	}

	private final StringRedisTemplate redisTemplate;

	public RateLimiterService(StringRedisTemplate redisTemplate) {
		this.redisTemplate = redisTemplate;
	}

	public void checkAndConsume(String key, int maxRequests, Duration window, String errorMessage) {
		String redisKey = KEY_PREFIX + key;
		Long count;
		try {
			count = redisTemplate.execute(
				INCREMENT_SCRIPT,
				List.of(redisKey),
				String.valueOf(window.toMillis())
			);
		}
		catch (RuntimeException ex) {
			// Never log keys, identifiers, or Redis credentials.
			log.warn("Rate limiter backend unavailable (error={})", ex.getClass().getSimpleName());
			throw new RateLimiterUnavailableException();
		}

		if (count == null) {
			log.warn("Rate limiter backend returned null count");
			throw new RateLimiterUnavailableException();
		}

		if (count > maxRequests) {
			throw new RateLimitExceededException(errorMessage);
		}
	}

	public void reset(String key) {
		String redisKey = KEY_PREFIX + key;
		try {
			redisTemplate.delete(redisKey);
		}
		catch (RedisConnectionFailureException ex) {
			log.warn("Rate limiter reset failed (error={})", ex.getClass().getSimpleName());
			throw new RateLimiterUnavailableException();
		}
		catch (RuntimeException ex) {
			log.warn("Rate limiter reset failed (error={})", ex.getClass().getSimpleName());
			throw new RateLimiterUnavailableException();
		}
	}

	public static String hashIdentifier(String raw) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 algorithm is not available", ex);
		}
	}
}

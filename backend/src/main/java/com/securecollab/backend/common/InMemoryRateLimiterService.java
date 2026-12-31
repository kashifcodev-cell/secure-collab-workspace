package com.securecollab.backend.common;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;

/**
 * Thread-safe in-memory sliding-window rate limiter.
 * Used because the backend does not currently depend on Spring Data Redis.
 */
@Service
public class InMemoryRateLimiterService {

	private final ConcurrentHashMap<String, Deque<Instant>> buckets = new ConcurrentHashMap<>();

	public void checkAndConsume(String key, int maxRequests, Duration window, String errorMessage) {
		Instant now = Instant.now();
		Instant cutoff = now.minus(window);
		Deque<Instant> timestamps = buckets.computeIfAbsent(key, k -> new ArrayDeque<>());

		synchronized (timestamps) {
			while (!timestamps.isEmpty() && !timestamps.peekFirst().isAfter(cutoff)) {
				timestamps.pollFirst();
			}
			if (timestamps.size() >= maxRequests) {
				throw new RateLimitExceededException(errorMessage);
			}
			timestamps.addLast(now);
		}
	}
}

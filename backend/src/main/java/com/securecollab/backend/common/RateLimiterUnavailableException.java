package com.securecollab.backend.common;

public class RateLimiterUnavailableException extends RuntimeException {

	public RateLimiterUnavailableException() {
		super("Service temporarily unavailable. Please try again later.");
	}
}

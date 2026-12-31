package com.securecollab.backend.auth;

public class TooManyTwoFactorAttemptsException extends RuntimeException {

	public TooManyTwoFactorAttemptsException() {
		super("Too many failed verification attempts. Please try again in 15 minutes.");
	}
}

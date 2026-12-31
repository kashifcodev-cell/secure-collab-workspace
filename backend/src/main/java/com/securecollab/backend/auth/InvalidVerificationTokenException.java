package com.securecollab.backend.auth;

public class InvalidVerificationTokenException extends RuntimeException {

	public InvalidVerificationTokenException() {
		super("Invalid or expired verification link.");
	}
}

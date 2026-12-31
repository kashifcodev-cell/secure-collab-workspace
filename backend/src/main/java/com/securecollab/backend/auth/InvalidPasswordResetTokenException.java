package com.securecollab.backend.auth;

public class InvalidPasswordResetTokenException extends RuntimeException {

	public InvalidPasswordResetTokenException() {
		super("Invalid or expired password reset link.");
	}
}

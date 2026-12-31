package com.securecollab.backend.auth;

public class InvalidTwoFactorCodeException extends RuntimeException {

	public InvalidTwoFactorCodeException() {
		super("Invalid or expired verification code.");
	}
}

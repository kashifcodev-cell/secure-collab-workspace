package com.securecollab.backend.auth;

public class TwoFactorStateException extends RuntimeException {

	public TwoFactorStateException(String message) {
		super(message);
	}
}

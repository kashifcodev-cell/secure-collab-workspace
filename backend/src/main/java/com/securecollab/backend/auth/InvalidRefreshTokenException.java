package com.securecollab.backend.auth;

public class InvalidRefreshTokenException extends RuntimeException {

	public InvalidRefreshTokenException() {
		super("Invalid or expired refresh token");
	}
}

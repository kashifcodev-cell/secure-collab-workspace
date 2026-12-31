package com.securecollab.backend.auth;

public class TwoFactorAlreadyEnabledException extends RuntimeException {

	public TwoFactorAlreadyEnabledException() {
		super("Two-factor authentication is already enabled.");
	}
}

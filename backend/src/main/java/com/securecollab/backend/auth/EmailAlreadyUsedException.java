package com.securecollab.backend.auth;

public class EmailAlreadyUsedException extends RuntimeException {

	public EmailAlreadyUsedException() {
		super("Email is already registered");
	}
}

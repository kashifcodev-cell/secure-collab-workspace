package com.securecollab.backend.auth;

public class EmailNotVerifiedException extends RuntimeException {

	public static final String ERROR_CODE = "EMAIL_NOT_VERIFIED";

	public EmailNotVerifiedException() {
		super("Please verify your email address before logging in.");
	}
}

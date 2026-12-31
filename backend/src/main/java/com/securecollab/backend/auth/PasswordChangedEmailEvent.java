package com.securecollab.backend.auth;

public record PasswordChangedEmailEvent(
	String recipientEmail,
	String recipientName
) {

	@Override
	public String toString() {
		return "PasswordChangedEmailEvent[redacted]";
	}
}

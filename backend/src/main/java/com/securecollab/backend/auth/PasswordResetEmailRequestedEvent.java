package com.securecollab.backend.auth;

public record PasswordResetEmailRequestedEvent(
	String recipientEmail,
	String recipientName,
	String resetLink
) {

	@Override
	public String toString() {
		return "PasswordResetEmailRequestedEvent[redacted]";
	}
}

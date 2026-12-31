package com.securecollab.backend.auth;

public record VerificationEmailRequestedEvent(
	String recipientEmail,
	String recipientName,
	String verificationLink
) {

	@Override
	public String toString() {
		return "VerificationEmailRequestedEvent[redacted]";
	}
}

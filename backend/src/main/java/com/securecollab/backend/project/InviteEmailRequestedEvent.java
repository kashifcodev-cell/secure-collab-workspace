package com.securecollab.backend.project;

public record InviteEmailRequestedEvent(
	String recipientEmail,
	String projectName,
	String inviterName,
	String roleName,
	String inviteLink
) {

	@Override
	public String toString() {
		return "InviteEmailRequestedEvent[redacted]";
	}
}

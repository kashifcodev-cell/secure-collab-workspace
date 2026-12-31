package com.securecollab.backend.project;

import java.time.Instant;
import java.util.UUID;

public record InviteResponse(
	UUID id,
	UUID projectId,
	String invitedEmail,
	ProjectRole role,
	InviteStatus status,
	String invitedByEmail,
	Instant expiresAt,
	Instant createdAt
) {

	public static InviteResponse from(ProjectInvite invite) {
		return new InviteResponse(
			invite.getId(),
			invite.getProject().getId(),
			invite.getInvitedEmail(),
			invite.getRole(),
			invite.getStatus(),
			invite.getInvitedBy().getEmail(),
			invite.getExpiresAt(),
			invite.getCreatedAt()
		);
	}
}

package com.securecollab.backend.project;

import java.time.Instant;
import java.util.UUID;

public record JoinRequestResponse(
	UUID id,
	UUID projectId,
	String projectName,
	UUID userId,
	String userName,
	String userEmail,
	JoinRequestStatus status,
	ProjectRole assignedRole,
	Instant reviewedAt,
	Instant createdAt
) {

	public static JoinRequestResponse from(ProjectJoinRequest request) {
		return new JoinRequestResponse(
			request.getId(),
			request.getProject().getId(),
			request.getProject().getName(),
			request.getUser().getId(),
			request.getUser().getName(),
			request.getUser().getEmail(),
			request.getStatus(),
			request.getAssignedRole(),
			request.getReviewedAt(),
			request.getCreatedAt()
		);
	}
}

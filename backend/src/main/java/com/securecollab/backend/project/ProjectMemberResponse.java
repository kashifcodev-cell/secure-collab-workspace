package com.securecollab.backend.project;

import java.time.Instant;
import java.util.UUID;

public record ProjectMemberResponse(
	UUID memberId,
	UUID userId,
	String name,
	String email,
	ProjectRole role,
	Instant joinedAt
) {

	public static ProjectMemberResponse from(ProjectMember member) {
		return new ProjectMemberResponse(
			member.getId(),
			member.getUser().getId(),
			member.getUser().getName(),
			member.getUser().getEmail(),
			member.getRole(),
			member.getJoinedAt()
		);
	}
}

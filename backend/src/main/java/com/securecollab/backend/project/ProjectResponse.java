package com.securecollab.backend.project;

import java.time.Instant;
import java.util.UUID;

public record ProjectResponse(
	UUID id,
	String name,
	String description,
	ProjectRole role,
	UUID createdBy,
	Instant createdAt,
	String joinCode
) {

	public ProjectResponse(
		UUID id,
		String name,
		String description,
		ProjectRole role,
		UUID createdBy,
		Instant createdAt
	) {
		this(id, name, description, role, createdBy, createdAt, null);
	}

	public static ProjectResponse from(ProjectMember membership) {
		Project project = membership.getProject();
		String visibleJoinCode = membership.getRole().isOwnerOrAdmin() ? project.getJoinCode() : null;
		return new ProjectResponse(
			project.getId(),
			project.getName(),
			project.getDescription(),
			membership.getRole(),
			project.getCreatedBy().getId(),
			project.getCreatedAt(),
			visibleJoinCode
		);
	}
}

package com.securecollab.backend.project;

import jakarta.validation.constraints.NotNull;

public record ApproveJoinRequest(
	@NotNull(message = "Role is required")
	ProjectRole role
) {
}

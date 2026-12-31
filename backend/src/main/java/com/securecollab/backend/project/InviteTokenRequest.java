package com.securecollab.backend.project;

import jakarta.validation.constraints.NotBlank;

public record InviteTokenRequest(
	@NotBlank(message = "Invite token is required")
	String token
) {
}

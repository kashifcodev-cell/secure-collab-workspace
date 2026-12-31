package com.securecollab.backend.project;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SubmitJoinRequest(
	@NotBlank(message = "Join code is required")
	@Size(max = 64, message = "Invalid join code")
	String joinCode
) {
}

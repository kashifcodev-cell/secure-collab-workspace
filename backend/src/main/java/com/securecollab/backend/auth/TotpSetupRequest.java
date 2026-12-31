package com.securecollab.backend.auth;

import jakarta.validation.constraints.NotBlank;

public record TotpSetupRequest(
	@NotBlank(message = "Current password is required")
	String password
) {
}

package com.securecollab.backend.auth;

import jakarta.validation.constraints.NotBlank;

public record TwoFactorLoginRequest(
	@NotBlank(message = "Challenge token is required")
	String challengeToken,

	@NotBlank(message = "Verification or recovery code is required")
	String code
) {
}

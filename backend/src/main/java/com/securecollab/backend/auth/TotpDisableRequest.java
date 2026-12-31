package com.securecollab.backend.auth;

import jakarta.validation.constraints.NotBlank;

public record TotpDisableRequest(
	@NotBlank(message = "Current password is required")
	String password,

	@NotBlank(message = "Verification or recovery code is required")
	String code
) {
}

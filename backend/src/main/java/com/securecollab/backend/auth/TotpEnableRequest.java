package com.securecollab.backend.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record TotpEnableRequest(
	@NotBlank(message = "6-digit code is required")
	@Pattern(regexp = "^\\d{6}$", message = "Code must be 6 digits")
	String code
) {
}

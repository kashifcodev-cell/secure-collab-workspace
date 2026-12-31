package com.securecollab.backend.auth;

import com.securecollab.backend.auth.validation.MaxUtf8Bytes;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(
	@NotBlank(message = "Reset token is required")
	String token,

	@NotBlank(message = "Password is required")
	@Size(min = 8, message = "Password must be at least 8 characters")
	@MaxUtf8Bytes(value = 72, message = "Password must be at most 72 bytes (UTF-8)")
	String password
) {

	@Override
	public String toString() {
		return "ResetPasswordRequest[redacted]";
	}
}

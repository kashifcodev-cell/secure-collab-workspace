package com.securecollab.backend.auth;

import com.securecollab.backend.auth.validation.MaxUtf8Bytes;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
	@NotBlank(message = "Name is required")
	@Size(max = 100, message = "Name must be at most 100 characters")
	String name,

	@NotBlank(message = "Email is required")
	@Email(message = "Please provide a valid email address")
	@Size(max = 255, message = "Email must be at most 255 characters")
	String email,

	@NotBlank(message = "Password is required")
	@Size(min = 8, message = "Password must be at least 8 characters")
	@MaxUtf8Bytes(value = 72, message = "Password must be at most 72 bytes (UTF-8)")
	String password
) {
}

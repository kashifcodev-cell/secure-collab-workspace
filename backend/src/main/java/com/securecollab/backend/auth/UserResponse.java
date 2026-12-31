package com.securecollab.backend.auth;

import java.time.Instant;
import java.util.UUID;

import com.securecollab.backend.user.User;

public record UserResponse(
	UUID id,
	String name,
	String email,
	boolean twoFactorEnabled,
	Instant createdAt
) {

	public UserResponse(UUID id, String name, String email, Instant createdAt) {
		this(id, name, email, false, createdAt);
	}

	public static UserResponse from(User user) {
		return new UserResponse(
			user.getId(),
			user.getName(),
			user.getEmail(),
			user.isTotpEnabled(),
			user.getCreatedAt()
		);
	}
}

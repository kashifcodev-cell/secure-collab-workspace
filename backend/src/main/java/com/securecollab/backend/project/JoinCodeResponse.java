package com.securecollab.backend.project;

import java.time.Instant;

public record JoinCodeResponse(
	String joinCode,
	Instant updatedAt
) {

	@Override
	public String toString() {
		return "JoinCodeResponse[redacted]";
	}
}

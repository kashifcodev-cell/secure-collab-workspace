package com.securecollab.backend.auth;

public record LoginResponse(
	String accessToken,
	String tokenType,
	long expiresIn,
	UserResponse user,
	boolean requiresTwoFactor,
	String challengeToken
) {

	public static LoginResponse bearer(String accessToken, long expiresIn, UserResponse user) {
		return new LoginResponse(accessToken, "Bearer", expiresIn, user, false, null);
	}

	public static LoginResponse twoFactorChallenge(String challengeToken) {
		return new LoginResponse(null, null, 0, null, true, challengeToken);
	}

	@Override
	public String toString() {
		return "LoginResponse[redacted]";
	}
}

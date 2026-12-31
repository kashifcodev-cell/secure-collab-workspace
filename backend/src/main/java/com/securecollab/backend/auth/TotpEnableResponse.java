package com.securecollab.backend.auth;

import java.util.List;

public record TotpEnableResponse(
	List<String> recoveryCodes
) {

	@Override
	public String toString() {
		return "TotpEnableResponse[redacted]";
	}
}

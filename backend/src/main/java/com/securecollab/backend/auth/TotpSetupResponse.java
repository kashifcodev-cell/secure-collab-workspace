package com.securecollab.backend.auth;

public record TotpSetupResponse(
	String manualKey,
	String otpauthUri,
	String qrCodeDataUrl
) {

	@Override
	public String toString() {
		return "TotpSetupResponse[redacted]";
	}
}

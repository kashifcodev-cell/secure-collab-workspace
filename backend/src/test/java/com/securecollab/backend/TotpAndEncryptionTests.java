package com.securecollab.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Base64;
import java.util.OptionalLong;

import org.junit.jupiter.api.Test;

import com.securecollab.backend.auth.TotpEncryptionService;
import com.securecollab.backend.auth.TotpService;

class TotpAndEncryptionTests {

	private static final String VALID_BASE64_KEY = "dGVzdC1vbmx5LXRvdHAtZW5jcnlwdGlvbi1rZXktMzI=";

	@Test
	void encryptionServiceRejectsMissingOrInvalidKeysWithoutPrintingKey() {
		IllegalStateException blankEx = assertThrows(
			IllegalStateException.class,
			() -> new TotpEncryptionService("   ")
		);
		assertTrue(blankEx.getMessage().contains("TOTP_ENCRYPTION_KEY"));

		String shortKey = Base64.getEncoder().encodeToString("too-short-secret".getBytes());
		IllegalStateException shortEx = assertThrows(
			IllegalStateException.class,
			() -> new TotpEncryptionService(shortKey)
		);
		assertTrue(shortEx.getMessage().contains("32 bytes"));
		assertFalse(shortEx.getMessage().contains(shortKey));

		String badBase64 = "not!valid!base64!secret";
		IllegalStateException badEx = assertThrows(
			IllegalStateException.class,
			() -> new TotpEncryptionService(badBase64)
		);
		assertFalse(badEx.getMessage().contains(badBase64));
	}

	@Test
	void encryptionServiceEncryptsWithRandomIvAndDecryptsSecret() {
		TotpEncryptionService encryptionService = new TotpEncryptionService(VALID_BASE64_KEY);
		String secret = "JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP";

		String cipher1 = encryptionService.encrypt(secret);
		String cipher2 = encryptionService.encrypt(secret);

		assertNotEquals(secret, cipher1);
		assertNotEquals(cipher1, cipher2);
		assertEquals(secret, encryptionService.decrypt(cipher1));
		assertEquals(secret, encryptionService.decrypt(cipher2));
	}

	@Test
	void totpServiceVerifiesValidCodeAndRejectsReplayInSameOrEarlierStep() {
		TotpService totpService = new TotpService("TrioEngineer");
		String secret = totpService.generateSecret();
		String uri = totpService.buildOtpAuthUri("alice@example.com", secret);
		String qr = totpService.generateQrCodeDataUrl(uri);

		assertTrue(uri.startsWith("otpauth://totp/"));
		assertTrue(qr.startsWith("data:image/png;base64,"));

		Instant now = Instant.ofEpochSecond(1_700_000_010L);
		long step = Math.floorDiv(now.getEpochSecond(), 30L);
		String code = totpService.generateCodeForStep(TotpService.decodeBase32(secret), step);

		OptionalLong firstUse = totpService.verifyCode(secret, code, now, null);
		assertTrue(firstUse.isPresent());
		assertEquals(step, firstUse.getAsLong());

		// Replaying the same code in the same step (or earlier) must be rejected
		OptionalLong replaySameStep = totpService.verifyCode(secret, code, now, firstUse.getAsLong());
		assertTrue(replaySameStep.isEmpty());
	}
}

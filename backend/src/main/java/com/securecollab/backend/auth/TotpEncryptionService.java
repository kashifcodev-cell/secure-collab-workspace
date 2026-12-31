package com.securecollab.backend.auth;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class TotpEncryptionService {

	private static final int KEY_BYTES = 32;
	private static final int IV_BYTES = 12;
	private static final int TAG_BITS = 128;
	private static final String ALGORITHM = "AES/GCM/NoPadding";

	private final SecretKey secretKey;
	private final SecureRandom secureRandom = new SecureRandom();

	public TotpEncryptionService(@Value("${app.totp.encryption-key}") String base64Key) {
		if (base64Key == null || base64Key.isBlank()) {
			throw new IllegalStateException("TOTP_ENCRYPTION_KEY must be set to a Base64-encoded 32-byte key");
		}
		byte[] decoded;
		try {
			decoded = Base64.getDecoder().decode(base64Key.trim());
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalStateException("TOTP_ENCRYPTION_KEY must be valid Base64 encoding a 32-byte key");
		}
		if (decoded.length != KEY_BYTES) {
			throw new IllegalStateException("TOTP_ENCRYPTION_KEY must decode to exactly 32 bytes");
		}
		this.secretKey = new SecretKeySpec(decoded, "AES");
	}

	public String encrypt(String plaintext) {
		try {
			byte[] iv = new byte[IV_BYTES];
			secureRandom.nextBytes(iv);

			Cipher cipher = Cipher.getInstance(ALGORITHM);
			cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(TAG_BITS, iv));
			byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

			ByteBuffer buffer = ByteBuffer.allocate(iv.length + ciphertext.length);
			buffer.put(iv);
			buffer.put(ciphertext);
			return Base64.getEncoder().encodeToString(buffer.array());
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Failed to encrypt TOTP secret", ex);
		}
	}

	public String decrypt(String encryptedPayload) {
		try {
			byte[] allBytes = Base64.getDecoder().decode(encryptedPayload);
			if (allBytes.length <= IV_BYTES) {
				throw new IllegalStateException("Invalid encrypted TOTP payload");
			}
			byte[] iv = new byte[IV_BYTES];
			byte[] ciphertext = new byte[allBytes.length - IV_BYTES];
			System.arraycopy(allBytes, 0, iv, 0, IV_BYTES);
			System.arraycopy(allBytes, IV_BYTES, ciphertext, 0, ciphertext.length);

			Cipher cipher = Cipher.getInstance(ALGORITHM);
			cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(TAG_BITS, iv));
			byte[] plaintext = cipher.doFinal(ciphertext);
			return new String(plaintext, StandardCharsets.UTF_8);
		}
		catch (GeneralSecurityException | IllegalArgumentException ex) {
			throw new IllegalStateException("Failed to decrypt TOTP secret", ex);
		}
	}
}

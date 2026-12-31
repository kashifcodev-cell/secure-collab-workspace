package com.securecollab.backend.auth;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.OptionalLong;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

@Service
public class TotpService {

	private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
	private static final int SECRET_BYTES = 20;
	private static final int TIME_STEP_SECONDS = 30;
	private static final int DIGITS = 6;
	private static final int ALLOWED_DRIFT_STEPS = 1;
	private static final int QR_SIZE = 220;

	private final String issuer;
	private final SecureRandom secureRandom = new SecureRandom();

	public TotpService(@Value("${app.totp.issuer:TrioEngineer}") String issuer) {
		this.issuer = issuer;
	}

	public String generateSecret() {
		byte[] bytes = new byte[SECRET_BYTES];
		secureRandom.nextBytes(bytes);
		return encodeBase32(bytes);
	}

	public String buildOtpAuthUri(String userEmail, String base32Secret) {
		String encodedIssuer = urlEncode(issuer);
		String encodedLabel = urlEncode(issuer + ":" + userEmail);
		return "otpauth://totp/" + encodedLabel
			+ "?secret=" + base32Secret
			+ "&issuer=" + encodedIssuer
			+ "&algorithm=SHA1&digits=" + DIGITS
			+ "&period=" + TIME_STEP_SECONDS;
	}

	public String generateQrCodeDataUrl(String otpauthUri) {
		try {
			QRCodeWriter writer = new QRCodeWriter();
			BitMatrix matrix = writer.encode(otpauthUri, BarcodeFormat.QR_CODE, QR_SIZE, QR_SIZE);
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			MatrixToImageWriter.writeToStream(matrix, "PNG", output);
			return "data:image/png;base64," + Base64.getEncoder().encodeToString(output.toByteArray());
		}
		catch (WriterException | IOException ex) {
			throw new IllegalStateException("Failed to generate QR code", ex);
		}
	}

	/**
	 * Verifies a 6-digit TOTP code against the given Base32 secret.
	 * Rejects any time step less than or equal to lastUsedStep to prevent code replay.
	 *
	 * @return the matched time step if valid, or empty if invalid/replayed
	 */
	public OptionalLong verifyCode(String base32Secret, String code, Instant now, Long lastUsedStep) {
		if (code == null || !code.matches("^\\d{6}$")) {
			return OptionalLong.empty();
		}

		byte[] key = decodeBase32(base32Secret);
		long currentStep = Math.floorDiv(now.getEpochSecond(), TIME_STEP_SECONDS);

		for (long offset = -ALLOWED_DRIFT_STEPS; offset <= ALLOWED_DRIFT_STEPS; offset++) {
			long candidateStep = currentStep + offset;
			if (candidateStep < 0) {
				continue;
			}
			if (lastUsedStep != null && candidateStep <= lastUsedStep) {
				continue;
			}
			String expected = generateCodeForStep(key, candidateStep);
			if (constantTimeEquals(expected, code)) {
				return OptionalLong.of(candidateStep);
			}
		}
		return OptionalLong.empty();
	}

	public String generateCodeForStep(byte[] key, long step) {
		try {
			byte[] data = ByteBuffer.allocate(8).putLong(step).array();
			Mac mac = Mac.getInstance("HmacSHA1");
			mac.init(new SecretKeySpec(key, "HmacSHA1"));
			byte[] hmac = mac.doFinal(data);

			int offset = hmac[hmac.length - 1] & 0x0F;
			int binary = ((hmac[offset] & 0x7F) << 24)
				| ((hmac[offset + 1] & 0xFF) << 16)
				| ((hmac[offset + 2] & 0xFF) << 8)
				| (hmac[offset + 3] & 0xFF);
			int otp = binary % 1_000_000;
			return String.format("%06d", otp);
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Failed to compute TOTP code", ex);
		}
	}

	public static String encodeBase32(byte[] data) {
		StringBuilder sb = new StringBuilder((data.length * 8 + 4) / 5);
		int buffer = 0;
		int bitsLeft = 0;
		for (byte b : data) {
			buffer = (buffer << 8) | (b & 0xFF);
			bitsLeft += 8;
			while (bitsLeft >= 5) {
				sb.append(BASE32_ALPHABET.charAt((buffer >> (bitsLeft - 5)) & 0x1F));
				bitsLeft -= 5;
			}
		}
		if (bitsLeft > 0) {
			sb.append(BASE32_ALPHABET.charAt((buffer << (5 - bitsLeft)) & 0x1F));
		}
		return sb.toString();
	}

	public static byte[] decodeBase32(String base32) {
		String normalized = base32.trim().replace("=", "").replace(" ", "").toUpperCase();
		byte[] output = new byte[normalized.length() * 5 / 8];
		int buffer = 0;
		int bitsLeft = 0;
		int index = 0;
		for (int i = 0; i < normalized.length(); i++) {
			int val = BASE32_ALPHABET.indexOf(normalized.charAt(i));
			if (val < 0) {
				throw new IllegalArgumentException("Invalid Base32 character");
			}
			buffer = (buffer << 5) | val;
			bitsLeft += 5;
			if (bitsLeft >= 8) {
				output[index++] = (byte) ((buffer >> (bitsLeft - 8)) & 0xFF);
				bitsLeft -= 8;
			}
		}
		return output;
	}

	private static boolean constantTimeEquals(String a, String b) {
		if (a.length() != b.length()) {
			return false;
		}
		int result = 0;
		for (int i = 0; i < a.length(); i++) {
			result |= a.charAt(i) ^ b.charAt(i);
		}
		return result == 0;
	}

	private static String urlEncode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
	}
}

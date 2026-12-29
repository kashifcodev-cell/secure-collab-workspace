package com.securecollab.backend.auth;

import java.time.Instant;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

	public static final String ISSUER = "secure-collab-backend";

	private final JwtEncoder jwtEncoder;
	private final long expirationSeconds;

	public JwtService(
			JwtEncoder jwtEncoder,
			@Value("${app.jwt.expiration-minutes:15}") long expirationMinutes) {
		this.jwtEncoder = jwtEncoder;
		this.expirationSeconds = expirationMinutes * 60L;
	}

	public String generateAccessToken(UUID userId) {
		Instant now = Instant.now();
		Instant expiresAt = now.plusSeconds(expirationSeconds);

		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer(ISSUER)
			.issuedAt(now)
			.expiresAt(expiresAt)
			.subject(userId.toString())
			.build();

		return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}

	public long getExpirationSeconds() {
		return expirationSeconds;
	}
}

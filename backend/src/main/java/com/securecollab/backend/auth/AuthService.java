package com.securecollab.backend.auth;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

@Service
public class AuthService {

	private static final int MAX_BCRYPT_UTF8_BYTES = 72;

	private final UserRepository userRepository;
	private final PasswordEncoder passwordEncoder;
	private final JwtService jwtService;
	private final RefreshTokenService refreshTokenService;
	private final EmailVerificationService emailVerificationService;
	private final TwoFactorService twoFactorService;
	private final String dummyPasswordHash;

	public AuthService(
		UserRepository userRepository,
		PasswordEncoder passwordEncoder,
		JwtService jwtService,
		RefreshTokenService refreshTokenService,
		EmailVerificationService emailVerificationService,
		TwoFactorService twoFactorService
	) {
		this.userRepository = userRepository;
		this.passwordEncoder = passwordEncoder;
		this.jwtService = jwtService;
		this.refreshTokenService = refreshTokenService;
		this.emailVerificationService = emailVerificationService;
		this.twoFactorService = twoFactorService;
		this.dummyPasswordHash = passwordEncoder.encode("timing-dummy-value-not-a-real-password");
	}

	@Transactional
	public UserResponse register(RegisterRequest request) {
		String normalizedName = request.name().trim();
		String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);

		if (userRepository.existsByEmail(normalizedEmail)) {
			throw new EmailAlreadyUsedException();
		}

		String passwordHash = passwordEncoder.encode(request.password());
		User user = new User(normalizedName, normalizedEmail, passwordHash);

		try {
			User saved = userRepository.saveAndFlush(user);
			emailVerificationService.issueAndQueueVerificationEmail(saved);
			return UserResponse.from(saved);
		}
		catch (DataIntegrityViolationException ex) {
			throw new EmailAlreadyUsedException();
		}
	}

	@Transactional
	public AuthSessionResult login(LoginRequest request) {
		String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
		String rawPassword = request.password();
		boolean withinByteLimit = rawPassword.getBytes(StandardCharsets.UTF_8).length <= MAX_BCRYPT_UTF8_BYTES;

		User user = userRepository.findByEmail(normalizedEmail).orElse(null);
		if (user == null) {
			// Perform a dummy hash check so timing is closer to an existing-user lookup
			if (withinByteLimit) {
				passwordEncoder.matches(rawPassword, dummyPasswordHash);
			}
			throw new InvalidCredentialsException();
		}

		if (!withinByteLimit || !passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
			throw new InvalidCredentialsException();
		}

		if (!user.isEmailVerified()) {
			throw new EmailNotVerifiedException();
		}

		if (user.isTotpEnabled()) {
			String challengeToken = twoFactorService.createLoginChallenge(user);
			return new AuthSessionResult(LoginResponse.twoFactorChallenge(challengeToken), null);
		}

		String accessToken = jwtService.generateAccessToken(user.getId());
		String rawRefreshToken = refreshTokenService.createSessionToken(user);
		LoginResponse response = LoginResponse.bearer(
			accessToken,
			jwtService.getExpirationSeconds(),
			UserResponse.from(user)
		);
		return new AuthSessionResult(response, rawRefreshToken);
	}

	public AuthSessionResult completeTwoFactorLogin(String challengeToken, String code) {
		User user = twoFactorService.verifyLoginChallenge(challengeToken, code);
		String accessToken = jwtService.generateAccessToken(user.getId());
		String rawRefreshToken = refreshTokenService.createSessionToken(user);
		LoginResponse response = LoginResponse.bearer(
			accessToken,
			jwtService.getExpirationSeconds(),
			UserResponse.from(user)
		);
		return new AuthSessionResult(response, rawRefreshToken);
	}

	public AuthSessionResult refresh(String rawRefreshToken) {
		RefreshTokenService.RotatedRefreshToken rotated = refreshTokenService.rotateToken(rawRefreshToken);
		User user = rotated.user();
		String accessToken = jwtService.generateAccessToken(user.getId());
		LoginResponse response = LoginResponse.bearer(
			accessToken,
			jwtService.getExpirationSeconds(),
			UserResponse.from(user)
		);
		return new AuthSessionResult(response, rotated.rawRefreshToken());
	}

	public void logout(String rawRefreshToken) {
		refreshTokenService.revokeSessionByToken(rawRefreshToken);
	}

	public void verifyEmail(String token) {
		emailVerificationService.verifyEmail(token);
	}

	public void resendVerification(String email) {
		emailVerificationService.resendVerification(email);
	}

	@Transactional(readOnly = true)
	public UserResponse getCurrentUser(UUID userId) {
		User user = userRepository.findById(userId)
			.orElseThrow(InvalidCredentialsException::new);
		return UserResponse.from(user);
	}

	public record AuthSessionResult(LoginResponse loginResponse, String rawRefreshToken) {
	}
}

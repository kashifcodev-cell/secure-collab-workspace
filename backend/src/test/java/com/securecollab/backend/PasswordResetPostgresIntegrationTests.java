package com.securecollab.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.securecollab.backend.auth.PasswordResetToken;
import com.securecollab.backend.auth.PasswordResetTokenRepository;
import com.securecollab.backend.auth.RefreshToken;
import com.securecollab.backend.auth.RefreshTokenRepository;
import com.securecollab.backend.auth.RefreshTokenService;
import com.securecollab.backend.auth.TwoFactorChallenge;
import com.securecollab.backend.auth.TwoFactorChallengeRepository;
import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
class PasswordResetPostgresIntegrationTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private PasswordResetTokenRepository resetTokenRepository;

	@Autowired
	private RefreshTokenRepository refreshTokenRepository;

	@Autowired
	private TwoFactorChallengeRepository twoFactorChallengeRepository;

	@Autowired
	private PasswordEncoder passwordEncoder;

	private final List<UUID> createdUserIds = new ArrayList<>();

	@AfterEach
	void cleanup() {
		for (UUID userId : createdUserIds) {
			userRepository.deleteById(userId);
		}
		createdUserIds.clear();
	}

	@Test
	void resetPasswordUpdatesPasswordRevokesSessionsCancelsChallengesKeeps2faAndRejectsReuse() throws Exception {
		User user = new User(
			"Reset Test",
			"reset-itest-" + UUID.randomUUID() + "@example.com",
			passwordEncoder.encode("OldStrongPass123!")
		);
		user.markEmailVerified(Instant.now());
		user.setPendingTotpSecret("encrypted-dummy-secret");
		user.enableTotp(Instant.now(), 1L);
		user = userRepository.saveAndFlush(user);
		createdUserIds.add(user.getId());

		RefreshToken refreshToken = refreshTokenRepository.saveAndFlush(new RefreshToken(
			UUID.randomUUID(),
			user,
			RefreshTokenService.hashToken("rt-" + UUID.randomUUID()),
			Instant.now().plus(Duration.ofDays(7))
		));
		TwoFactorChallenge challenge = twoFactorChallengeRepository.saveAndFlush(new TwoFactorChallenge(
			user,
			RefreshTokenService.hashToken("ch-" + UUID.randomUUID()),
			Instant.now().plus(Duration.ofMinutes(5)),
			5
		));

		String rawResetToken = "reset-raw-" + UUID.randomUUID();
		resetTokenRepository.saveAndFlush(new PasswordResetToken(
			user,
			RefreshTokenService.hashToken(rawResetToken),
			Instant.now().plus(Duration.ofMinutes(30))
		));

		// First reset succeeds
		mockMvc.perform(post("/api/auth/reset-password")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"" + rawResetToken + "\",\"password\":\"NewStrongPass456!\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.message").value("Your password has been reset. Please log in with your new password."));

		User reloaded = userRepository.findById(user.getId()).orElseThrow();
		assertTrue(passwordEncoder.matches("NewStrongPass456!", reloaded.getPasswordHash()));
		assertTrue(reloaded.isTotpEnabled());
		assertNotNull(refreshTokenRepository.findById(refreshToken.getId()).orElseThrow().getRevokedAt());
		assertNotNull(twoFactorChallengeRepository.findById(challenge.getId()).orElseThrow().getCompletedAt());

		// Reusing the same reset token fails with 400
		mockMvc.perform(post("/api/auth/reset-password")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"" + rawResetToken + "\",\"password\":\"AnotherPass789!\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.error").value("Invalid or expired password reset link."));

		assertEquals(
			reloaded.getPasswordHash(),
			userRepository.findById(user.getId()).orElseThrow().getPasswordHash()
		);
	}
}

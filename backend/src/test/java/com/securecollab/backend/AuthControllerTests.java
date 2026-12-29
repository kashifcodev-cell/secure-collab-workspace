package com.securecollab.backend;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.securecollab.backend.auth.AuthController;
import com.securecollab.backend.auth.AuthService;
import com.securecollab.backend.auth.EmailAlreadyUsedException;
import com.securecollab.backend.auth.InvalidCredentialsException;
import com.securecollab.backend.auth.JwtService;
import com.securecollab.backend.auth.LoginRequest;
import com.securecollab.backend.auth.LoginResponse;
import com.securecollab.backend.auth.RegisterRequest;
import com.securecollab.backend.auth.UserResponse;
import com.securecollab.backend.common.GlobalExceptionHandler;
import com.securecollab.backend.config.SecurityConfig;

@WebMvcTest(AuthController.class)
@Import({ SecurityConfig.class, GlobalExceptionHandler.class })
class AuthControllerTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JwtEncoder jwtEncoder;

	@MockitoBean
	private AuthService authService;

	@Test
	void registerReturnsCreatedUserWithoutPasswordHash() throws Exception {
		UUID id = UUID.randomUUID();
		Instant createdAt = Instant.parse("2026-12-29T12:00:00Z");
		when(authService.register(any(RegisterRequest.class)))
			.thenReturn(new UserResponse(id, "Alice", "alice@example.com", createdAt));

		String payload = """
			{
			  "name": "Alice",
			  "email": "alice@example.com",
			  "password": "StrongPassword123!"
			}
			""";

		mockMvc.perform(post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.id").value(id.toString()))
			.andExpect(jsonPath("$.name").value("Alice"))
			.andExpect(jsonPath("$.email").value("alice@example.com"))
			.andExpect(jsonPath("$.createdAt").value("2026-12-29T12:00:00Z"))
			.andExpect(jsonPath("$.passwordHash").doesNotExist())
			.andExpect(jsonPath("$.password").doesNotExist())
			.andExpect(content().string(not(containsString("StrongPassword123!"))));
	}

	@Test
	void registerRejectsInvalidEmail() throws Exception {
		String payload = """
			{
			  "name": "Alice",
			  "email": "not-an-email",
			  "password": "StrongPassword123!"
			}
			""";

		mockMvc.perform(post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.details.email").exists());
	}

	@Test
	void registerRejectsShortPassword() throws Exception {
		String payload = """
			{
			  "name": "Alice",
			  "email": "alice@example.com",
			  "password": "short"
			}
			""";

		mockMvc.perform(post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.details.password").exists());
	}

	@Test
	void registerRejectsPasswordOver72Utf8BytesEvenWhenUnder72Characters() throws Exception {
		// 19 emoji characters = 38 UTF-16 chars (< 72 chars) but 76 UTF-8 bytes (> 72 bytes)
		String overLimitPassword = "\uD83D\uDE00".repeat(19);
		String payload = """
			{
			  "name": "Alice",
			  "email": "alice@example.com",
			  "password": "%s"
			}
			""".formatted(overLimitPassword);

		mockMvc.perform(post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.details.password").value("Password must be at most 72 bytes (UTF-8)"));
	}

	@Test
	void registerAcceptsPasswordOfExactly72Utf8Bytes() throws Exception {
		// 36 'é' characters = 36 chars and exactly 72 UTF-8 bytes
		String exactLimitPassword = "é".repeat(36);
		UUID id = UUID.randomUUID();
		Instant createdAt = Instant.parse("2026-12-29T12:00:00Z");
		when(authService.register(any(RegisterRequest.class)))
			.thenReturn(new UserResponse(id, "Alice", "alice@example.com", createdAt));

		String payload = """
			{
			  "name": "Alice",
			  "email": "alice@example.com",
			  "password": "%s"
			}
			""".formatted(exactLimitPassword);

		mockMvc.perform(post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.id").value(id.toString()));
	}

	@Test
	void registerReturnsConflictWhenEmailAlreadyUsed() throws Exception {
		when(authService.register(any(RegisterRequest.class)))
			.thenThrow(new EmailAlreadyUsedException());

		String payload = """
			{
			  "name": "Alice",
			  "email": "alice@example.com",
			  "password": "StrongPassword123!"
			}
			""";

		mockMvc.perform(post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.error").value("Email is already registered"));
	}

	@Test
	void loginReturnsBearerTokenAndUserWithoutPasswordHash() throws Exception {
		UUID id = UUID.randomUUID();
		Instant createdAt = Instant.parse("2026-12-29T12:00:00Z");
		UserResponse user = new UserResponse(id, "Alice", "alice@example.com", createdAt);
		when(authService.login(any(LoginRequest.class)))
			.thenReturn(LoginResponse.bearer("sample-jwt-token", 900L, user));

		String payload = """
			{
			  "email": "alice@example.com",
			  "password": "StrongPassword123!"
			}
			""";

		mockMvc.perform(post("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.accessToken").value("sample-jwt-token"))
			.andExpect(jsonPath("$.tokenType").value("Bearer"))
			.andExpect(jsonPath("$.expiresIn").value(900))
			.andExpect(jsonPath("$.user.id").value(id.toString()))
			.andExpect(jsonPath("$.user.email").value("alice@example.com"))
			.andExpect(jsonPath("$.user.passwordHash").doesNotExist())
			.andExpect(jsonPath("$.user.password").doesNotExist());
	}

	@Test
	void loginReturnsSameUnauthorizedMessageForInvalidCredentials() throws Exception {
		when(authService.login(any(LoginRequest.class)))
			.thenThrow(new InvalidCredentialsException());

		String payload = """
			{
			  "email": "alice@example.com",
			  "password": "WrongPassword123!"
			}
			""";

		mockMvc.perform(post("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.error").value("Invalid email or password"));
	}

	@Test
	void meRequiresAuthentication() throws Exception {
		mockMvc.perform(get("/api/auth/me"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void meRejectsInvalidOrExpiredToken() throws Exception {
		UUID userId = UUID.randomUUID();
		String expiredToken = createToken(userId, Instant.now().minusSeconds(1200), Instant.now().minusSeconds(300));

		mockMvc.perform(get("/api/auth/me")
				.header(HttpHeaders.AUTHORIZATION, "Bearer not-a-valid-token"))
			.andExpect(status().isUnauthorized());

		mockMvc.perform(get("/api/auth/me")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void meReturnsCurrentUserWithoutPasswordHash() throws Exception {
		UUID userId = UUID.randomUUID();
		Instant createdAt = Instant.parse("2026-12-29T12:00:00Z");
		when(authService.getCurrentUser(userId))
			.thenReturn(new UserResponse(userId, "Alice", "alice@example.com", createdAt));

		Instant now = Instant.now();
		String validToken = createToken(userId, now, now.plusSeconds(900));

		mockMvc.perform(get("/api/auth/me")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(userId.toString()))
			.andExpect(jsonPath("$.name").value("Alice"))
			.andExpect(jsonPath("$.email").value("alice@example.com"))
			.andExpect(jsonPath("$.passwordHash").doesNotExist())
			.andExpect(jsonPath("$.password").doesNotExist());
	}

	@Test
	void otherEndpointsRemainProtected() throws Exception {
		mockMvc.perform(get("/api/private"))
			.andExpect(status().isUnauthorized());
	}

	private String createToken(UUID userId, Instant issuedAt, Instant expiresAt) {
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer(JwtService.ISSUER)
			.issuedAt(issuedAt)
			.expiresAt(expiresAt)
			.subject(userId.toString())
			.build();
		return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}
}

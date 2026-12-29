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
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.securecollab.backend.auth.AuthController;
import com.securecollab.backend.auth.AuthService;
import com.securecollab.backend.auth.EmailAlreadyUsedException;
import com.securecollab.backend.auth.RegisterRequest;
import com.securecollab.backend.auth.UserResponse;
import com.securecollab.backend.common.GlobalExceptionHandler;
import com.securecollab.backend.config.SecurityConfig;

@WebMvcTest(AuthController.class)
@Import({ SecurityConfig.class, GlobalExceptionHandler.class })
class AuthControllerTests {

	@Autowired
	private MockMvc mockMvc;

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
	void otherEndpointsRemainProtected() throws Exception {
		mockMvc.perform(get("/api/private"))
			.andExpect(status().isUnauthorized());
	}
}

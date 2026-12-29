package com.securecollab.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.securecollab.backend.auth.AuthService;
import com.securecollab.backend.auth.EmailAlreadyUsedException;
import com.securecollab.backend.auth.RegisterRequest;
import com.securecollab.backend.auth.UserResponse;
import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

class AuthServiceTests {

	private UserRepository userRepository;
	private PasswordEncoder passwordEncoder;
	private AuthService authService;

	@BeforeEach
	void setUp() {
		userRepository = mock(UserRepository.class);
		passwordEncoder = new BCryptPasswordEncoder();
		authService = new AuthService(userRepository, passwordEncoder);
	}

	@Test
	void registerNormalizesEmailAndStoresBcryptHash() {
		when(userRepository.existsByEmail("alice@example.com")).thenReturn(false);
		when(userRepository.saveAndFlush(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

		RegisterRequest request = new RegisterRequest("  Alice  ", "  Alice@Example.COM ", "Str0ngPass!");
		UserResponse response = authService.register(request);

		ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
		verify(userRepository).saveAndFlush(captor.capture());

		User saved = captor.getValue();
		assertEquals("Alice", saved.getName());
		assertEquals("alice@example.com", saved.getEmail());
		assertNotEquals("Str0ngPass!", saved.getPasswordHash());
		assertTrue(saved.getPasswordHash().startsWith("$2"));
		assertTrue(passwordEncoder.matches("Str0ngPass!", saved.getPasswordHash()));

		assertEquals("Alice", response.name());
		assertEquals("alice@example.com", response.email());
	}

	@Test
	void registerRejectsDuplicateEmail() {
		when(userRepository.existsByEmail("alice@example.com")).thenReturn(true);

		RegisterRequest request = new RegisterRequest("Alice", "ALICE@example.com", "Str0ngPass!");

		assertThrows(EmailAlreadyUsedException.class, () -> authService.register(request));
		verify(userRepository, never()).saveAndFlush(any(User.class));
	}
}

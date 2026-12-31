package com.securecollab.backend.common;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.securecollab.backend.auth.EmailAlreadyUsedException;
import com.securecollab.backend.auth.EmailNotVerifiedException;
import com.securecollab.backend.auth.InvalidCredentialsException;
import com.securecollab.backend.auth.InvalidPasswordResetTokenException;
import com.securecollab.backend.auth.InvalidTwoFactorCodeException;
import com.securecollab.backend.auth.InvalidVerificationTokenException;
import com.securecollab.backend.auth.TooManyTwoFactorAttemptsException;
import com.securecollab.backend.auth.TwoFactorAlreadyEnabledException;
import com.securecollab.backend.auth.TwoFactorStateException;
import com.securecollab.backend.project.InvalidInviteException;
import com.securecollab.backend.project.InvalidJoinCodeException;
import com.securecollab.backend.project.JoinRequestConflictException;
import com.securecollab.backend.project.JoinRequestNotFoundException;
import com.securecollab.backend.project.ProjectAccessDeniedException;
import com.securecollab.backend.project.ProjectNotFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(InvalidCredentialsException.class)
	public ResponseEntity<Map<String, String>> handleInvalidCredentials(InvalidCredentialsException ex) {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
			.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(EmailAlreadyUsedException.class)
	public ResponseEntity<Map<String, String>> handleEmailAlreadyUsed(EmailAlreadyUsedException ex) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
			.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(EmailNotVerifiedException.class)
	public ResponseEntity<Map<String, String>> handleEmailNotVerified(EmailNotVerifiedException ex) {
		return ResponseEntity.status(HttpStatus.FORBIDDEN)
			.body(Map.of(
				"error", ex.getMessage(),
				"code", EmailNotVerifiedException.ERROR_CODE
			));
	}

	@ExceptionHandler({ InvalidVerificationTokenException.class, InvalidPasswordResetTokenException.class })
	public ResponseEntity<Map<String, String>> handleInvalidVerificationToken(RuntimeException ex) {
		return ResponseEntity.badRequest()
			.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(TwoFactorAlreadyEnabledException.class)
	public ResponseEntity<Map<String, String>> handleTwoFactorAlreadyEnabled(TwoFactorAlreadyEnabledException ex) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
			.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(TwoFactorStateException.class)
	public ResponseEntity<Map<String, String>> handleTwoFactorState(TwoFactorStateException ex) {
		return ResponseEntity.badRequest()
			.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(InvalidTwoFactorCodeException.class)
	public ResponseEntity<Map<String, String>> handleInvalidTwoFactorCode(InvalidTwoFactorCodeException ex) {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
			.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(TooManyTwoFactorAttemptsException.class)
	public ResponseEntity<Map<String, String>> handleTooManyTwoFactorAttempts(TooManyTwoFactorAttemptsException ex) {
		return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
			.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(ProjectNotFoundException.class)
	public ResponseEntity<Map<String, String>> handleProjectNotFound(ProjectNotFoundException ex) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND)
			.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(ProjectAccessDeniedException.class)
	public ResponseEntity<Map<String, String>> handleProjectAccessDenied(ProjectAccessDeniedException ex) {
		return ResponseEntity.status(HttpStatus.FORBIDDEN)
			.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler({ InvalidInviteException.class, InvalidJoinCodeException.class })
	public ResponseEntity<Map<String, String>> handleInvalidProjectTokenOrCode(RuntimeException ex) {
		return ResponseEntity.badRequest()
			.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(JoinRequestConflictException.class)
	public ResponseEntity<Map<String, String>> handleJoinRequestConflict(JoinRequestConflictException ex) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
			.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(JoinRequestNotFoundException.class)
	public ResponseEntity<Map<String, String>> handleJoinRequestNotFound(JoinRequestNotFoundException ex) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND)
			.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(RateLimitExceededException.class)
	public ResponseEntity<Map<String, String>> handleRateLimitExceeded(RateLimitExceededException ex) {
		return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
			.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(RateLimiterUnavailableException.class)
	public ResponseEntity<Map<String, String>> handleRateLimiterUnavailable(RateLimiterUnavailableException ex) {
		return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
			.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<Map<String, Object>> handleValidationErrors(MethodArgumentNotValidException ex) {
		Map<String, String> details = new LinkedHashMap<>();
		for (FieldError error : ex.getBindingResult().getFieldErrors()) {
			details.putIfAbsent(error.getField(), error.getDefaultMessage());
		}

		Map<String, Object> body = new LinkedHashMap<>();
		body.put("error", "Validation failed");
		body.put("details", details);
		return ResponseEntity.badRequest().body(body);
	}
}

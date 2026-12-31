package com.securecollab.backend;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;

import com.securecollab.backend.auth.EmailSenderService;
import com.securecollab.backend.auth.VerificationEmailListener;
import com.securecollab.backend.auth.VerificationEmailRequestedEvent;

class VerificationEmailListenerTests {

	@Test
	void mailFailureDoesNotThrowAndEventToStringRedactsSensitiveData() {
		EmailSenderService emailSenderService = mock(EmailSenderService.class);
		VerificationEmailListener listener = new VerificationEmailListener(emailSenderService);

		String secretToken = "super-secret-verification-token";
		String link = "http://localhost:5173/?verifyToken=" + secretToken;
		VerificationEmailRequestedEvent event = new VerificationEmailRequestedEvent(
			"alice@example.com",
			"Alice",
			link
		);

		doThrow(new MailSendException("Mailpit connection refused"))
			.when(emailSenderService)
			.sendVerificationEmail("alice@example.com", "Alice", link);

		assertDoesNotThrow(() -> listener.handleVerificationEmailRequested(event));
		verify(emailSenderService).sendVerificationEmail("alice@example.com", "Alice", link);
		assertFalse(event.toString().contains(secretToken));
		assertFalse(event.toString().contains("alice@example.com"));
	}
}

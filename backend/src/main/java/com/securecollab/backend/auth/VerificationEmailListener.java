package com.securecollab.backend.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class VerificationEmailListener {

	private static final Logger log = LoggerFactory.getLogger(VerificationEmailListener.class);

	private final EmailSenderService emailSenderService;

	public VerificationEmailListener(EmailSenderService emailSenderService) {
		this.emailSenderService = emailSenderService;
	}

	@Async("mailExecutor")
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void handleVerificationEmailRequested(VerificationEmailRequestedEvent event) {
		try {
			emailSenderService.sendVerificationEmail(
				event.recipientEmail(),
				event.recipientName(),
				event.verificationLink()
			);
		}
		catch (Exception ex) {
			// Never log the token, verification link, or SMTP payload.
			log.warn("Failed to deliver verification email (error={})", ex.getClass().getSimpleName());
		}
	}
}

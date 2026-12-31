package com.securecollab.backend.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class PasswordResetEmailListener {

	private static final Logger log = LoggerFactory.getLogger(PasswordResetEmailListener.class);

	private final EmailSenderService emailSenderService;

	public PasswordResetEmailListener(EmailSenderService emailSenderService) {
		this.emailSenderService = emailSenderService;
	}

	@Async("mailExecutor")
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void handlePasswordResetRequested(PasswordResetEmailRequestedEvent event) {
		try {
			emailSenderService.sendPasswordResetEmail(
				event.recipientEmail(),
				event.recipientName(),
				event.resetLink()
			);
		}
		catch (Exception ex) {
			// Never log passwords, tokens, links, or SMTP payload.
			log.warn("Failed to deliver password reset email (error={})", ex.getClass().getSimpleName());
		}
	}

	@Async("mailExecutor")
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void handlePasswordChanged(PasswordChangedEmailEvent event) {
		try {
			emailSenderService.sendPasswordChangedEmail(
				event.recipientEmail(),
				event.recipientName()
			);
		}
		catch (Exception ex) {
			log.warn("Failed to deliver password changed notification (error={})", ex.getClass().getSimpleName());
		}
	}
}

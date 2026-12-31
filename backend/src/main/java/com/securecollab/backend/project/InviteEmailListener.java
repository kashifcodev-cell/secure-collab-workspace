package com.securecollab.backend.project;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.securecollab.backend.auth.EmailSenderService;

@Component
public class InviteEmailListener {

	private static final Logger log = LoggerFactory.getLogger(InviteEmailListener.class);

	private final EmailSenderService emailSenderService;

	public InviteEmailListener(EmailSenderService emailSenderService) {
		this.emailSenderService = emailSenderService;
	}

	@Async("mailExecutor")
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void handleInviteEmailRequested(InviteEmailRequestedEvent event) {
		try {
			emailSenderService.sendProjectInviteEmail(
				event.recipientEmail(),
				event.projectName(),
				event.inviterName(),
				event.roleName(),
				event.inviteLink()
			);
		}
		catch (Exception ex) {
			// Never log the invite token, link, or email payload.
			log.warn("Failed to deliver project invite email (error={})", ex.getClass().getSimpleName());
		}
	}
}

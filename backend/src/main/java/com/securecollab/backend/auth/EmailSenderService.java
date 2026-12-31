package com.securecollab.backend.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class EmailSenderService {

	private final JavaMailSender mailSender;
	private final String fromAddress;

	public EmailSenderService(
		JavaMailSender mailSender,
		@Value("${app.verification.from:no-reply@trioengineer.local}") String fromAddress
	) {
		this.mailSender = mailSender;
		this.fromAddress = fromAddress;
	}

	public void sendVerificationEmail(String recipientEmail, String recipientName, String verificationLink) {
		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom(fromAddress);
		message.setTo(recipientEmail);
		message.setSubject("Verify your TrioEngineer email");
		message.setText("""
			Hi %s,

			Welcome to TrioEngineer! Please verify your email address by opening the link below:

			%s

			This link expires in 24 hours and can only be used once.

			If you did not create an account, you can safely ignore this email.
			""".formatted(recipientName, verificationLink));
		mailSender.send(message);
	}
}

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

	public void sendProjectInviteEmail(
		String recipientEmail,
		String projectName,
		String inviterName,
		String roleName,
		String inviteLink
	) {
		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom(fromAddress);
		message.setTo(recipientEmail);
		message.setSubject("You're invited to join " + projectName + " on TrioEngineer");
		message.setText("""
			Hi,

			%s has invited you to join the project "%s" as %s on TrioEngineer.

			Open the link below to accept or decline the invitation:

			%s

			This link expires in 7 days and can only be used once by %s.
			""".formatted(inviterName, projectName, roleName, inviteLink, recipientEmail));
		mailSender.send(message);
	}

	public void sendPasswordResetEmail(String recipientEmail, String recipientName, String resetLink) {
		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom(fromAddress);
		message.setTo(recipientEmail);
		message.setSubject("Reset your TrioEngineer password");
		message.setText("""
			Hi %s,

			We received a request to reset your TrioEngineer password. Open the link below to choose a new password:

			%s

			This link expires in 30 minutes and can only be used once.

			If you did not request a password reset, you can safely ignore this email.
			""".formatted(recipientName, resetLink));
		mailSender.send(message);
	}

	public void sendPasswordChangedEmail(String recipientEmail, String recipientName) {
		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom(fromAddress);
		message.setTo(recipientEmail);
		message.setSubject("Your TrioEngineer password was changed");
		message.setText("""
			Hi %s,

			Your TrioEngineer account password was just changed.

			For your security, all active sessions and pending two-factor login challenges have been signed out and canceled. Your two-factor authentication settings were not changed.

			If you did not make this change, please contact support immediately.
			""".formatted(recipientName));
		mailSender.send(message);
	}
}

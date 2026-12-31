package com.securecollab.backend.user;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

@Entity
@Table(name = "users")
public class User {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(nullable = false, length = 100)
	private String name;

	@Column(nullable = false, unique = true, length = 255)
	private String email;

	@Column(name = "password_hash", nullable = false, length = 255)
	private String passwordHash;

	@Column(name = "email_verified", nullable = false)
	private boolean emailVerified;

	@Column(name = "email_verified_at")
	private Instant emailVerifiedAt;

	@Column(name = "totp_enabled", nullable = false)
	private boolean totpEnabled;

	@Column(name = "totp_secret_encrypted")
	private String totpSecretEncrypted;

	@Column(name = "totp_enabled_at")
	private Instant totpEnabledAt;

	@Column(name = "totp_last_used_step")
	private Long totpLastUsedStep;

	@Column(name = "totp_failed_attempts", nullable = false)
	private int totpFailedAttempts;

	@Column(name = "totp_failed_window_started_at")
	private Instant totpFailedWindowStartedAt;

	@Column(name = "totp_locked_until")
	private Instant totpLockedUntil;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected User() {
	}

	public User(String name, String email, String passwordHash) {
		this.name = name;
		this.email = email;
		this.passwordHash = passwordHash;
		this.emailVerified = false;
	}

	@PrePersist
	void onCreate() {
		if (this.createdAt == null) {
			this.createdAt = Instant.now();
		}
	}

	public UUID getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public String getEmail() {
		return email;
	}

	public String getPasswordHash() {
		return passwordHash;
	}

	public void updatePasswordHash(String newPasswordHash) {
		this.passwordHash = newPasswordHash;
	}

	public boolean isEmailVerified() {
		return emailVerified;
	}

	public Instant getEmailVerifiedAt() {
		return emailVerifiedAt;
	}

	public void markEmailVerified(Instant verifiedAt) {
		this.emailVerified = true;
		this.emailVerifiedAt = verifiedAt;
	}

	public boolean isTotpEnabled() {
		return totpEnabled;
	}

	public String getTotpSecretEncrypted() {
		return totpSecretEncrypted;
	}

	public Instant getTotpEnabledAt() {
		return totpEnabledAt;
	}

	public Long getTotpLastUsedStep() {
		return totpLastUsedStep;
	}

	public int getTotpFailedAttempts() {
		return totpFailedAttempts;
	}

	public Instant getTotpFailedWindowStartedAt() {
		return totpFailedWindowStartedAt;
	}

	public Instant getTotpLockedUntil() {
		return totpLockedUntil;
	}

	public void setPendingTotpSecret(String encryptedSecret) {
		this.totpSecretEncrypted = encryptedSecret;
		this.totpEnabled = false;
		this.totpEnabledAt = null;
		this.totpLastUsedStep = null;
	}

	public void enableTotp(Instant enabledAt, long initialStep) {
		this.totpEnabled = true;
		this.totpEnabledAt = enabledAt;
		this.totpLastUsedStep = initialStep;
	}

	public void disableTotp() {
		this.totpEnabled = false;
		this.totpSecretEncrypted = null;
		this.totpEnabledAt = null;
		this.totpLastUsedStep = null;
	}

	public void updateTotpLastUsedStep(long step) {
		this.totpLastUsedStep = step;
	}

	public void recordTotpFailure(Instant now, int maxAttempts, long windowMinutes, long lockoutMinutes) {
		if (this.totpFailedWindowStartedAt == null
			|| this.totpFailedWindowStartedAt.plusSeconds(windowMinutes * 60L).isBefore(now)) {
			this.totpFailedWindowStartedAt = now;
			this.totpFailedAttempts = 1;
		} else {
			this.totpFailedAttempts += 1;
		}

		if (this.totpFailedAttempts >= maxAttempts) {
			this.totpLockedUntil = now.plusSeconds(lockoutMinutes * 60L);
			this.totpFailedAttempts = 0;
			this.totpFailedWindowStartedAt = null;
		}
	}

	public void resetTotpFailures() {
		this.totpFailedAttempts = 0;
		this.totpFailedWindowStartedAt = null;
		this.totpLockedUntil = null;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}

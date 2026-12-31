package com.securecollab.backend.auth;

import java.time.Instant;
import java.util.UUID;

import com.securecollab.backend.user.User;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(
	name = "two_factor_challenges",
	uniqueConstraints = @UniqueConstraint(
		name = "uq_two_factor_challenges_token_hash",
		columnNames = "token_hash"
	)
)
public class TwoFactorChallenge {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false, updatable = false)
	private User user;

	@Column(name = "token_hash", nullable = false, unique = true, length = 64, updatable = false)
	private String tokenHash;

	@Column(name = "expires_at", nullable = false, updatable = false)
	private Instant expiresAt;

	@Column(name = "failed_attempts", nullable = false)
	private int failedAttempts;

	@Column(name = "max_attempts", nullable = false, updatable = false)
	private int maxAttempts;

	@Column(name = "completed_at")
	private Instant completedAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected TwoFactorChallenge() {
	}

	public TwoFactorChallenge(User user, String tokenHash, Instant expiresAt, int maxAttempts) {
		this.user = user;
		this.tokenHash = tokenHash;
		this.expiresAt = expiresAt;
		this.maxAttempts = maxAttempts;
		this.failedAttempts = 0;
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

	public User getUser() {
		return user;
	}

	public String getTokenHash() {
		return tokenHash;
	}

	public Instant getExpiresAt() {
		return expiresAt;
	}

	public int getFailedAttempts() {
		return failedAttempts;
	}

	public int getMaxAttempts() {
		return maxAttempts;
	}

	public Instant getCompletedAt() {
		return completedAt;
	}

	public boolean isCompleted() {
		return completedAt != null;
	}

	public boolean isExpired(Instant now) {
		return !expiresAt.isAfter(now);
	}

	public boolean hasReachedMaxAttempts() {
		return failedAttempts >= maxAttempts;
	}

	public void incrementFailedAttempts() {
		this.failedAttempts += 1;
	}

	public void markCompleted(Instant now) {
		this.completedAt = now;
	}
}

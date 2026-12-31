package com.securecollab.backend.project;

import java.time.Instant;
import java.util.UUID;

import com.securecollab.backend.user.User;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
	name = "project_invites",
	uniqueConstraints = @UniqueConstraint(name = "uq_project_invites_token_hash", columnNames = "token_hash")
)
public class ProjectInvite {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "project_id", nullable = false, updatable = false)
	private Project project;

	@Column(name = "invited_email", nullable = false, length = 255, updatable = false)
	private String invitedEmail;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20, updatable = false)
	private ProjectRole role;

	@Column(name = "token_hash", nullable = false, unique = true, length = 64, updatable = false)
	private String tokenHash;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "invited_by", nullable = false, updatable = false)
	private User invitedBy;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private InviteStatus status;

	@Column(name = "expires_at", nullable = false, updatable = false)
	private Instant expiresAt;

	@Column(name = "responded_at")
	private Instant respondedAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected ProjectInvite() {
	}

	public ProjectInvite(
		Project project,
		String invitedEmail,
		ProjectRole role,
		String tokenHash,
		User invitedBy,
		Instant expiresAt
	) {
		this.project = project;
		this.invitedEmail = invitedEmail;
		this.role = role;
		this.tokenHash = tokenHash;
		this.invitedBy = invitedBy;
		this.status = InviteStatus.PENDING;
		this.expiresAt = expiresAt;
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

	public Project getProject() {
		return project;
	}

	public String getInvitedEmail() {
		return invitedEmail;
	}

	public ProjectRole getRole() {
		return role;
	}

	public String getTokenHash() {
		return tokenHash;
	}

	public User getInvitedBy() {
		return invitedBy;
	}

	public InviteStatus getStatus() {
		return status;
	}

	public Instant getExpiresAt() {
		return expiresAt;
	}

	public Instant getRespondedAt() {
		return respondedAt;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public boolean isExpired(Instant now) {
		return !expiresAt.isAfter(now);
	}
}

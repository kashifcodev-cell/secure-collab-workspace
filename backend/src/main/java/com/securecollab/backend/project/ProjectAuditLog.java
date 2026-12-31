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

@Entity
@Table(name = "project_audit_logs")
public class ProjectAuditLog {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "project_id", nullable = false, updatable = false)
	private Project project;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "actor_id", nullable = false, updatable = false)
	private User actor;

	@Column(name = "actor_email", nullable = false, length = 255, updatable = false)
	private String actorEmail;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 40, updatable = false)
	private AuditAction action;

	@Column(name = "target_type", nullable = false, length = 40, updatable = false)
	private String targetType;

	@Column(name = "target_id", length = 64, updatable = false)
	private String targetId;

	@Column(name = "target_label", length = 255, updatable = false)
	private String targetLabel;

	@Column(length = 500, updatable = false)
	private String details;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected ProjectAuditLog() {
	}

	public ProjectAuditLog(
		Project project,
		User actor,
		AuditAction action,
		String targetType,
		String targetId,
		String targetLabel,
		String details
	) {
		this.project = project;
		this.actor = actor;
		this.actorEmail = actor.getEmail();
		this.action = action;
		this.targetType = targetType;
		this.targetId = targetId;
		this.targetLabel = targetLabel;
		this.details = details;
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

	public User getActor() {
		return actor;
	}

	public String getActorEmail() {
		return actorEmail;
	}

	public AuditAction getAction() {
		return action;
	}

	public String getTargetType() {
		return targetType;
	}

	public String getTargetId() {
		return targetId;
	}

	public String getTargetLabel() {
		return targetLabel;
	}

	public String getDetails() {
		return details;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}

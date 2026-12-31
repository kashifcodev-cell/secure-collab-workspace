package com.securecollab.backend.project;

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

@Entity
@Table(name = "projects")
public class Project {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(nullable = false, length = 120)
	private String name;

	@Column(length = 1000)
	private String description;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "created_by", nullable = false, updatable = false)
	private User createdBy;

	@Column(name = "join_code", nullable = false, unique = true, length = 32)
	private String joinCode;

	@Column(name = "join_code_updated_at", nullable = false)
	private Instant joinCodeUpdatedAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected Project() {
	}

	public Project(String name, String description, User createdBy, String joinCode) {
		this.name = name;
		this.description = description;
		this.createdBy = createdBy;
		this.joinCode = joinCode;
		this.joinCodeUpdatedAt = Instant.now();
	}

	@PrePersist
	void onCreate() {
		Instant now = Instant.now();
		if (this.createdAt == null) {
			this.createdAt = now;
		}
		if (this.joinCodeUpdatedAt == null) {
			this.joinCodeUpdatedAt = now;
		}
	}

	public UUID getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public String getDescription() {
		return description;
	}

	public User getCreatedBy() {
		return createdBy;
	}

	public String getJoinCode() {
		return joinCode;
	}

	public Instant getJoinCodeUpdatedAt() {
		return joinCodeUpdatedAt;
	}

	public void rotateJoinCode(String newJoinCode, Instant now) {
		this.joinCode = newJoinCode;
		this.joinCodeUpdatedAt = now;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}

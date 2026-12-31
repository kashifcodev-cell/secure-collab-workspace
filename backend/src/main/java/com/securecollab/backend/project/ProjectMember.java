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
	name = "project_members",
	uniqueConstraints = @UniqueConstraint(
		name = "uq_project_members_project_user",
		columnNames = { "project_id", "user_id" }
	)
)
public class ProjectMember {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "project_id", nullable = false, updatable = false)
	private Project project;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false, updatable = false)
	private User user;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private ProjectRole role;

	@Column(name = "joined_at", nullable = false, updatable = false)
	private Instant joinedAt;

	protected ProjectMember() {
	}

	public ProjectMember(Project project, User user, ProjectRole role) {
		this.project = project;
		this.user = user;
		this.role = role;
	}

	@PrePersist
	void onJoin() {
		if (this.joinedAt == null) {
			this.joinedAt = Instant.now();
		}
	}

	public UUID getId() {
		return id;
	}

	public Project getProject() {
		return project;
	}

	public User getUser() {
		return user;
	}

	public ProjectRole getRole() {
		return role;
	}

	public void changeRole(ProjectRole newRole) {
		this.role = newRole;
	}

	public Instant getJoinedAt() {
		return joinedAt;
	}
}

package com.securecollab.backend.project;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface ProjectInviteRepository extends JpaRepository<ProjectInvite, UUID> {

	@EntityGraph(attributePaths = "invitedBy")
	List<ProjectInvite> findByProjectIdOrderByCreatedAtDesc(UUID projectId);

	@EntityGraph(attributePaths = { "project", "invitedBy" })
	Optional<ProjectInvite> findByIdAndProjectId(UUID id, UUID projectId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT i FROM ProjectInvite i JOIN FETCH i.project JOIN FETCH i.invitedBy WHERE i.tokenHash = :tokenHash")
	Optional<ProjectInvite> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

	@Modifying(flushAutomatically = true)
	@Query("""
		UPDATE ProjectInvite i
		SET i.status = com.securecollab.backend.project.InviteStatus.REVOKED, i.respondedAt = :now
		WHERE i.project.id = :projectId
		  AND i.invitedEmail = :invitedEmail
		  AND i.status = com.securecollab.backend.project.InviteStatus.PENDING
		""")
	int revokePendingInvitesForEmail(
		@Param("projectId") UUID projectId,
		@Param("invitedEmail") String invitedEmail,
		@Param("now") Instant now
	);

	@Modifying(flushAutomatically = true)
	@Query("""
		UPDATE ProjectInvite i
		SET i.status = :newStatus, i.respondedAt = :now
		WHERE i.id = :id AND i.status = com.securecollab.backend.project.InviteStatus.PENDING
		""")
	int updateStatusIfPending(
		@Param("id") UUID id,
		@Param("newStatus") InviteStatus newStatus,
		@Param("now") Instant now
	);
}

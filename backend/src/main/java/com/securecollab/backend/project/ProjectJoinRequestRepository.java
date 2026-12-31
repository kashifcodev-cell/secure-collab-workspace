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

import com.securecollab.backend.user.User;

import jakarta.persistence.LockModeType;

public interface ProjectJoinRequestRepository extends JpaRepository<ProjectJoinRequest, UUID> {

	@EntityGraph(attributePaths = { "user", "reviewedBy" })
	List<ProjectJoinRequest> findByProjectIdOrderByCreatedAtDesc(UUID projectId);

	boolean existsByProjectIdAndUserIdAndStatus(UUID projectId, UUID userId, JoinRequestStatus status);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("""
		SELECT r FROM ProjectJoinRequest r
		JOIN FETCH r.project
		JOIN FETCH r.user
		WHERE r.id = :id AND r.project.id = :projectId
		""")
	Optional<ProjectJoinRequest> findByIdAndProjectIdForUpdate(
		@Param("id") UUID id,
		@Param("projectId") UUID projectId
	);

	@Modifying(flushAutomatically = true)
	@Query("""
		UPDATE ProjectJoinRequest r
		SET r.status = :status, r.assignedRole = :assignedRole, r.reviewedBy = :reviewedBy, r.reviewedAt = :now
		WHERE r.id = :id AND r.status = com.securecollab.backend.project.JoinRequestStatus.PENDING
		""")
	int updateStatusIfPending(
		@Param("id") UUID id,
		@Param("status") JoinRequestStatus status,
		@Param("assignedRole") ProjectRole assignedRole,
		@Param("reviewedBy") User reviewedBy,
		@Param("now") Instant now
	);
}

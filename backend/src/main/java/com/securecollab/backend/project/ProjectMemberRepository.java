package com.securecollab.backend.project;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectMemberRepository extends JpaRepository<ProjectMember, UUID> {

	@EntityGraph(attributePaths = "project")
	List<ProjectMember> findByUserIdOrderByJoinedAtDesc(UUID userId);

	@EntityGraph(attributePaths = { "project", "user" })
	Optional<ProjectMember> findByProjectIdAndUserId(UUID projectId, UUID userId);

	@EntityGraph(attributePaths = "user")
	List<ProjectMember> findByProjectIdOrderByJoinedAtAsc(UUID projectId);

	@EntityGraph(attributePaths = "user")
	Optional<ProjectMember> findByIdAndProjectId(UUID id, UUID projectId);

	boolean existsByProjectIdAndUserId(UUID projectId, UUID userId);
}

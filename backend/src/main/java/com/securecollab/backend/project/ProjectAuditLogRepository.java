package com.securecollab.backend.project;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectAuditLogRepository extends JpaRepository<ProjectAuditLog, UUID> {

	Page<ProjectAuditLog> findByProjectIdOrderByCreatedAtDesc(UUID projectId, Pageable pageable);
}

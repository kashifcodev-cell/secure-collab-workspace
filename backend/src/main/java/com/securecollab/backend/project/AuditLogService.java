package com.securecollab.backend.project;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.securecollab.backend.user.User;

@Service
public class AuditLogService {

	private final ProjectAuditLogRepository auditLogRepository;

	public AuditLogService(ProjectAuditLogRepository auditLogRepository) {
		this.auditLogRepository = auditLogRepository;
	}

	@Transactional(propagation = Propagation.REQUIRED)
	public void record(
		Project project,
		User actor,
		AuditAction action,
		String targetType,
		String targetId,
		String targetLabel,
		String details
	) {
		ProjectAuditLog entry = new ProjectAuditLog(
			project,
			actor,
			action,
			targetType,
			targetId,
			targetLabel,
			details
		);
		auditLogRepository.saveAndFlush(entry);
	}

	@Transactional(readOnly = true)
	public Page<AuditLogResponse> listForProject(UUID projectId, int page, int size) {
		int safePage = Math.max(0, page);
		int safeSize = Math.min(Math.max(1, size), 100);
		return auditLogRepository
			.findByProjectIdOrderByCreatedAtDesc(projectId, PageRequest.of(safePage, safeSize))
			.map(AuditLogResponse::from);
	}
}

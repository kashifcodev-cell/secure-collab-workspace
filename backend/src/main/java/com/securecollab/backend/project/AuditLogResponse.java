package com.securecollab.backend.project;

import java.time.Instant;
import java.util.UUID;

public record AuditLogResponse(
	UUID id,
	UUID actorId,
	String actorEmail,
	AuditAction action,
	String targetType,
	String targetId,
	String targetLabel,
	String details,
	Instant createdAt
) {

	public static AuditLogResponse from(ProjectAuditLog log) {
		return new AuditLogResponse(
			log.getId(),
			log.getActor().getId(),
			log.getActorEmail(),
			log.getAction(),
			log.getTargetType(),
			log.getTargetId(),
			log.getTargetLabel(),
			log.getDetails(),
			log.getCreatedAt()
		);
	}
}

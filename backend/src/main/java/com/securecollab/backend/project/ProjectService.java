package com.securecollab.backend.project;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.securecollab.backend.auth.InvalidCredentialsException;
import com.securecollab.backend.auth.TotpService;
import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

@Service
public class ProjectService {

	private static final int JOIN_CODE_BYTES = 10; // 80 bits of randomness

	private final ProjectRepository projectRepository;
	private final ProjectMemberRepository projectMemberRepository;
	private final UserRepository userRepository;
	private final AuditLogService auditLogService;
	private final SecureRandom secureRandom = new SecureRandom();

	public ProjectService(
		ProjectRepository projectRepository,
		ProjectMemberRepository projectMemberRepository,
		UserRepository userRepository,
		AuditLogService auditLogService
	) {
		this.projectRepository = projectRepository;
		this.projectMemberRepository = projectMemberRepository;
		this.userRepository = userRepository;
		this.auditLogService = auditLogService;
	}

	@Transactional
	public ProjectResponse createProject(UUID userId, CreateProjectRequest request) {
		User creator = userRepository.findById(userId)
			.orElseThrow(InvalidCredentialsException::new);

		String normalizedName = request.name().trim();
		String normalizedDescription = normalizeDescription(request.description());

		Project project = projectRepository.saveAndFlush(
			new Project(normalizedName, normalizedDescription, creator, generateJoinCode())
		);
		ProjectMember ownerMembership = projectMemberRepository.saveAndFlush(
			new ProjectMember(project, creator, ProjectRole.OWNER)
		);
		return ProjectResponse.from(ownerMembership);
	}

	@Transactional(readOnly = true)
	public List<ProjectResponse> listProjectsForUser(UUID userId) {
		return projectMemberRepository.findByUserIdOrderByJoinedAtDesc(userId)
			.stream()
			.map(ProjectResponse::from)
			.toList();
	}

	@Transactional(readOnly = true)
	public ProjectResponse getProjectForUser(UUID userId, UUID projectId) {
		ProjectMember membership = projectMemberRepository.findByProjectIdAndUserId(projectId, userId)
			.orElseThrow(ProjectNotFoundException::new);
		return ProjectResponse.from(membership);
	}

	@Transactional
	public JoinCodeResponse resetJoinCode(UUID actorUserId, UUID projectId) {
		ProjectMember actorMembership = projectMemberRepository.findByProjectIdAndUserId(projectId, actorUserId)
			.orElseThrow(ProjectNotFoundException::new);

		if (actorMembership.getRole() != ProjectRole.OWNER) {
			throw new ProjectAccessDeniedException("Only the project Owner can reset the join code.");
		}

		Project project = actorMembership.getProject();
		Instant now = Instant.now();
		String newCode = generateJoinCode();
		project.rotateJoinCode(newCode, now);
		projectRepository.saveAndFlush(project);

		auditLogService.record(
			project,
			actorMembership.getUser(),
			AuditAction.JOIN_CODE_RESET,
			"PROJECT",
			project.getId().toString(),
			project.getName(),
			"Join code rotated"
		);

		return new JoinCodeResponse(newCode, now);
	}

	@Transactional(readOnly = true)
	public List<ProjectMemberResponse> listMembers(UUID actorUserId, UUID projectId) {
		projectMemberRepository.findByProjectIdAndUserId(projectId, actorUserId)
			.orElseThrow(ProjectNotFoundException::new);

		return projectMemberRepository.findByProjectIdOrderByJoinedAtAsc(projectId)
			.stream()
			.map(ProjectMemberResponse::from)
			.toList();
	}

	@Transactional
	public ProjectMemberResponse changeMemberRole(
		UUID actorUserId,
		UUID projectId,
		UUID memberId,
		ProjectRole newRole
	) {
		ProjectMember actorMembership = projectMemberRepository.findByProjectIdAndUserId(projectId, actorUserId)
			.orElseThrow(ProjectNotFoundException::new);

		if (!actorMembership.getRole().canGrant(newRole)) {
			throw new ProjectAccessDeniedException("You do not have permission to assign this role.");
		}

		ProjectMember target = projectMemberRepository.findByIdAndProjectId(memberId, projectId)
			.orElseThrow(ProjectNotFoundException::new);

		if (!actorMembership.getRole().canManageMember(target.getRole())) {
			throw new ProjectAccessDeniedException("You do not have permission to change this member's role.");
		}

		ProjectRole oldRole = target.getRole();
		target.changeRole(newRole);
		projectMemberRepository.saveAndFlush(target);

		auditLogService.record(
			actorMembership.getProject(),
			actorMembership.getUser(),
			AuditAction.MEMBER_ROLE_CHANGED,
			"MEMBER",
			target.getUser().getId().toString(),
			target.getUser().getEmail(),
			oldRole.name() + " -> " + newRole.name()
		);

		return ProjectMemberResponse.from(target);
	}

	@Transactional
	public void removeMember(UUID actorUserId, UUID projectId, UUID memberId) {
		ProjectMember actorMembership = projectMemberRepository.findByProjectIdAndUserId(projectId, actorUserId)
			.orElseThrow(ProjectNotFoundException::new);

		ProjectMember target = projectMemberRepository.findByIdAndProjectId(memberId, projectId)
			.orElseThrow(ProjectNotFoundException::new);

		if (!actorMembership.getRole().canManageMember(target.getRole())) {
			throw new ProjectAccessDeniedException("You do not have permission to remove this member.");
		}

		projectMemberRepository.delete(target);
		projectMemberRepository.flush();

		auditLogService.record(
			actorMembership.getProject(),
			actorMembership.getUser(),
			AuditAction.MEMBER_REMOVED,
			"MEMBER",
			target.getUser().getId().toString(),
			target.getUser().getEmail(),
			"Removed role " + target.getRole().name()
		);
	}

	@Transactional(readOnly = true)
	public Page<AuditLogResponse> listAuditLogs(UUID actorUserId, UUID projectId, int page, int size) {
		ProjectMember actorMembership = projectMemberRepository.findByProjectIdAndUserId(projectId, actorUserId)
			.orElseThrow(ProjectNotFoundException::new);

		if (!actorMembership.getRole().isOwnerOrAdmin()) {
			throw new ProjectAccessDeniedException("Only Owner and Admin can view the audit log.");
		}

		return auditLogService.listForProject(projectId, page, size);
	}

	public String generateJoinCode() {
		byte[] bytes = new byte[JOIN_CODE_BYTES];
		secureRandom.nextBytes(bytes);
		String raw = TotpService.encodeBase32(bytes); // 16 uppercase Base32 chars = 80 bits
		return formatJoinCode(raw);
	}

	public static String normalizeJoinCode(String input) {
		if (input == null) {
			return "";
		}
		String stripped = input.trim().replace("-", "").replace(" ", "").toUpperCase(Locale.ROOT);
		if (stripped.length() != 16) {
			return input.trim().toUpperCase(Locale.ROOT);
		}
		return formatJoinCode(stripped);
	}

	private static String formatJoinCode(String raw16) {
		return raw16.substring(0, 4) + "-"
			+ raw16.substring(4, 8) + "-"
			+ raw16.substring(8, 12) + "-"
			+ raw16.substring(12, 16);
	}

	private String normalizeDescription(String description) {
		if (description == null) {
			return null;
		}
		String trimmed = description.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}
}

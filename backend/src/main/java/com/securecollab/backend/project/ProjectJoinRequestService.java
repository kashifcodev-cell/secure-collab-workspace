package com.securecollab.backend.project;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.securecollab.backend.auth.InvalidCredentialsException;
import com.securecollab.backend.common.InMemoryRateLimiterService;
import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

@Service
public class ProjectJoinRequestService {

	private final ProjectRepository projectRepository;
	private final ProjectMemberRepository memberRepository;
	private final ProjectJoinRequestRepository joinRequestRepository;
	private final UserRepository userRepository;
	private final AuditLogService auditLogService;
	private final InMemoryRateLimiterService rateLimiter;
	private final Duration rateLimitWindow;
	private final int maxAttemptsPerUser;

	public ProjectJoinRequestService(
		ProjectRepository projectRepository,
		ProjectMemberRepository memberRepository,
		ProjectJoinRequestRepository joinRequestRepository,
		UserRepository userRepository,
		AuditLogService auditLogService,
		InMemoryRateLimiterService rateLimiter,
		@Value("${app.project.join-rate-limit-window-minutes:15}") long rateLimitWindowMinutes,
		@Value("${app.project.join-max-attempts-per-user:5}") int maxAttemptsPerUser
	) {
		this.projectRepository = projectRepository;
		this.memberRepository = memberRepository;
		this.joinRequestRepository = joinRequestRepository;
		this.userRepository = userRepository;
		this.auditLogService = auditLogService;
		this.rateLimiter = rateLimiter;
		this.rateLimitWindow = Duration.ofMinutes(rateLimitWindowMinutes);
		this.maxAttemptsPerUser = maxAttemptsPerUser;
	}

	@Transactional
	public JoinRequestResponse submitJoinRequest(UUID userId, String rawJoinCode) {
		rateLimiter.checkAndConsume(
			"join:user:" + userId,
			maxAttemptsPerUser,
			rateLimitWindow,
			"Too many join code attempts. Please try again later."
		);

		String normalizedCode = ProjectService.normalizeJoinCode(rawJoinCode);
		if (normalizedCode.isEmpty()) {
			throw new InvalidJoinCodeException();
		}

		Project project = projectRepository.findByJoinCode(normalizedCode)
			.orElseThrow(InvalidJoinCodeException::new);

		User user = userRepository.findById(userId)
			.orElseThrow(InvalidCredentialsException::new);

		if (memberRepository.existsByProjectIdAndUserId(project.getId(), userId)) {
			throw new JoinRequestConflictException("You are already a member of this project.");
		}

		if (joinRequestRepository.existsByProjectIdAndUserIdAndStatus(
			project.getId(),
			userId,
			JoinRequestStatus.PENDING
		)) {
			throw new JoinRequestConflictException("You already have a pending join request for this project.");
		}

		ProjectJoinRequest saved = joinRequestRepository.saveAndFlush(new ProjectJoinRequest(project, user));

		auditLogService.record(
			project,
			user,
			AuditAction.JOIN_REQUEST_SUBMITTED,
			"JOIN_REQUEST",
			saved.getId().toString(),
			user.getEmail(),
			"Requested to join project"
		);

		return JoinRequestResponse.from(saved);
	}

	@Transactional(readOnly = true)
	public List<JoinRequestResponse> listJoinRequests(UUID actorUserId, UUID projectId) {
		ProjectMember actorMembership = memberRepository.findByProjectIdAndUserId(projectId, actorUserId)
			.orElseThrow(ProjectNotFoundException::new);

		if (!actorMembership.getRole().isOwnerOrAdmin()) {
			throw new ProjectAccessDeniedException("Only Owner and Admin can view join requests.");
		}

		return joinRequestRepository.findByProjectIdOrderByCreatedAtDesc(projectId)
			.stream()
			.map(JoinRequestResponse::from)
			.toList();
	}

	@Transactional
	public JoinRequestResponse approveJoinRequest(
		UUID actorUserId,
		UUID projectId,
		UUID requestId,
		ProjectRole assignedRole
	) {
		ProjectMember actorMembership = memberRepository.findByProjectIdAndUserId(projectId, actorUserId)
			.orElseThrow(ProjectNotFoundException::new);

		if (!actorMembership.getRole().canGrant(assignedRole)) {
			throw new ProjectAccessDeniedException("You do not have permission to assign this role.");
		}

		ProjectJoinRequest request = joinRequestRepository.findByIdAndProjectIdForUpdate(requestId, projectId)
			.orElseThrow(JoinRequestNotFoundException::new);

		if (request.getStatus() != JoinRequestStatus.PENDING) {
			throw new JoinRequestConflictException("This join request has already been handled.");
		}

		Instant now = Instant.now();
		Optional<ProjectMember> existingMember = memberRepository
			.findByProjectIdAndUserId(projectId, request.getUser().getId());

		if (existingMember.isPresent()) {
			int closed = joinRequestRepository.updateStatusIfPending(
				request.getId(),
				JoinRequestStatus.CLOSED,
				null,
				actorMembership.getUser(),
				now
			);
			if (closed != 1) {
				throw new JoinRequestConflictException("This join request has already been handled.");
			}
			return new JoinRequestResponse(
				request.getId(),
				projectId,
				request.getProject().getName(),
				request.getUser().getId(),
				request.getUser().getName(),
				request.getUser().getEmail(),
				JoinRequestStatus.CLOSED,
				null,
				now,
				request.getCreatedAt()
			);
		}

		int updated = joinRequestRepository.updateStatusIfPending(
			request.getId(),
			JoinRequestStatus.APPROVED,
			assignedRole,
			actorMembership.getUser(),
			now
		);
		if (updated != 1) {
			throw new JoinRequestConflictException("This join request has already been handled.");
		}

		memberRepository.saveAndFlush(
			new ProjectMember(actorMembership.getProject(), request.getUser(), assignedRole)
		);

		auditLogService.record(
			actorMembership.getProject(),
			actorMembership.getUser(),
			AuditAction.JOIN_REQUEST_APPROVED,
			"JOIN_REQUEST",
			request.getId().toString(),
			request.getUser().getEmail(),
			"Approved as " + assignedRole.name()
		);

		return new JoinRequestResponse(
			request.getId(),
			projectId,
			request.getProject().getName(),
			request.getUser().getId(),
			request.getUser().getName(),
			request.getUser().getEmail(),
			JoinRequestStatus.APPROVED,
			assignedRole,
			now,
			request.getCreatedAt()
		);
	}

	@Transactional
	public JoinRequestResponse rejectJoinRequest(UUID actorUserId, UUID projectId, UUID requestId) {
		ProjectMember actorMembership = memberRepository.findByProjectIdAndUserId(projectId, actorUserId)
			.orElseThrow(ProjectNotFoundException::new);

		if (!actorMembership.getRole().isOwnerOrAdmin()) {
			throw new ProjectAccessDeniedException("Only Owner and Admin can reject join requests.");
		}

		ProjectJoinRequest request = joinRequestRepository.findByIdAndProjectIdForUpdate(requestId, projectId)
			.orElseThrow(JoinRequestNotFoundException::new);

		if (request.getStatus() != JoinRequestStatus.PENDING) {
			throw new JoinRequestConflictException("This join request has already been handled.");
		}

		Instant now = Instant.now();
		int updated = joinRequestRepository.updateStatusIfPending(
			request.getId(),
			JoinRequestStatus.REJECTED,
			null,
			actorMembership.getUser(),
			now
		);
		if (updated != 1) {
			throw new JoinRequestConflictException("This join request has already been handled.");
		}

		auditLogService.record(
			actorMembership.getProject(),
			actorMembership.getUser(),
			AuditAction.JOIN_REQUEST_REJECTED,
			"JOIN_REQUEST",
			request.getId().toString(),
			request.getUser().getEmail(),
			"Rejected"
		);

		return new JoinRequestResponse(
			request.getId(),
			projectId,
			request.getProject().getName(),
			request.getUser().getId(),
			request.getUser().getName(),
			request.getUser().getEmail(),
			JoinRequestStatus.REJECTED,
			null,
			now,
			request.getCreatedAt()
		);
	}
}

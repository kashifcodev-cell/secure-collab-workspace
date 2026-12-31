package com.securecollab.backend.project;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.securecollab.backend.auth.InvalidCredentialsException;
import com.securecollab.backend.auth.RefreshTokenService;
import com.securecollab.backend.common.RateLimiterService;
import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

@Service
public class ProjectInviteService {

	private static final int TOKEN_BYTE_LENGTH = 32;

	private final ProjectInviteRepository inviteRepository;
	private final ProjectMemberRepository memberRepository;
	private final UserRepository userRepository;
	private final AuditLogService auditLogService;
	private final RateLimiterService rateLimiter;
	private final ApplicationEventPublisher eventPublisher;
	private final String frontendUrl;
	private final Duration inviteExpiration;
	private final Duration rateLimitWindow;
	private final int maxPerSender;
	private final int maxPerProject;
	private final int maxPerRecipient;
	private final SecureRandom secureRandom = new SecureRandom();

	public ProjectInviteService(
		ProjectInviteRepository inviteRepository,
		ProjectMemberRepository memberRepository,
		UserRepository userRepository,
		AuditLogService auditLogService,
		RateLimiterService rateLimiter,
		ApplicationEventPublisher eventPublisher,
		@Value("${app.verification.frontend-url:http://localhost:5173}") String frontendUrl,
		@Value("${app.project.invite-expiration-days:7}") long inviteExpirationDays,
		@Value("${app.project.invite-rate-limit-window-minutes:15}") long rateLimitWindowMinutes,
		@Value("${app.project.invite-max-per-sender:10}") int maxPerSender,
		@Value("${app.project.invite-max-per-project:20}") int maxPerProject,
		@Value("${app.project.invite-max-per-recipient:3}") int maxPerRecipient
	) {
		this.inviteRepository = inviteRepository;
		this.memberRepository = memberRepository;
		this.userRepository = userRepository;
		this.auditLogService = auditLogService;
		this.rateLimiter = rateLimiter;
		this.eventPublisher = eventPublisher;
		this.frontendUrl = frontendUrl.endsWith("/")
			? frontendUrl.substring(0, frontendUrl.length() - 1)
			: frontendUrl;
		this.inviteExpiration = Duration.ofDays(inviteExpirationDays);
		this.rateLimitWindow = Duration.ofMinutes(rateLimitWindowMinutes);
		this.maxPerSender = maxPerSender;
		this.maxPerProject = maxPerProject;
		this.maxPerRecipient = maxPerRecipient;
	}

	@Transactional
	public InviteResponse createInvite(UUID actorUserId, UUID projectId, CreateInviteRequest request) {
		ProjectMember actorMembership = memberRepository.findByProjectIdAndUserId(projectId, actorUserId)
			.orElseThrow(ProjectNotFoundException::new);

		if (!actorMembership.getRole().canGrant(request.role())) {
			throw new ProjectAccessDeniedException("You do not have permission to invite with this role.");
		}

		String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
		enforceInviteRateLimits(actorUserId, projectId, normalizedEmail);

		Optional<User> existingUser = userRepository.findByEmail(normalizedEmail);
		if (existingUser.isPresent()
			&& memberRepository.existsByProjectIdAndUserId(projectId, existingUser.get().getId())) {
			throw new JoinRequestConflictException("That user is already a member of this project.");
		}

		Instant now = Instant.now();
		int revokedCount = inviteRepository.revokePendingInvitesForEmail(projectId, normalizedEmail, now);
		if (revokedCount > 0) {
			auditLogService.record(
				actorMembership.getProject(),
				actorMembership.getUser(),
				AuditAction.INVITE_REVOKED,
				"INVITE",
				null,
				normalizedEmail,
				"Superseded by a new invite"
			);
		}

		String rawToken = generateRawToken();
		ProjectInvite invite = inviteRepository.saveAndFlush(
			new ProjectInvite(
				actorMembership.getProject(),
				normalizedEmail,
				request.role(),
				RefreshTokenService.hashToken(rawToken),
				actorMembership.getUser(),
				now.plus(inviteExpiration)
			)
		);

		auditLogService.record(
			actorMembership.getProject(),
			actorMembership.getUser(),
			AuditAction.INVITE_SENT,
			"INVITE",
			invite.getId().toString(),
			normalizedEmail,
			"Role " + request.role().name()
		);

		String encodedToken = URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
		String inviteLink = frontendUrl + "/?inviteToken=" + encodedToken;
		eventPublisher.publishEvent(
			new InviteEmailRequestedEvent(
				normalizedEmail,
				actorMembership.getProject().getName(),
				actorMembership.getUser().getName(),
				request.role().name(),
				inviteLink
			)
		);

		return InviteResponse.from(invite);
	}

	@Transactional(readOnly = true)
	public List<InviteResponse> listInvites(UUID actorUserId, UUID projectId) {
		ProjectMember actorMembership = memberRepository.findByProjectIdAndUserId(projectId, actorUserId)
			.orElseThrow(ProjectNotFoundException::new);

		if (!actorMembership.getRole().isOwnerOrAdmin()) {
			throw new ProjectAccessDeniedException("Only Owner and Admin can view project invites.");
		}

		return inviteRepository.findByProjectIdOrderByCreatedAtDesc(projectId)
			.stream()
			.map(InviteResponse::from)
			.toList();
	}

	@Transactional
	public void revokeInvite(UUID actorUserId, UUID projectId, UUID inviteId) {
		ProjectMember actorMembership = memberRepository.findByProjectIdAndUserId(projectId, actorUserId)
			.orElseThrow(ProjectNotFoundException::new);

		if (!actorMembership.getRole().isOwnerOrAdmin()) {
			throw new ProjectAccessDeniedException("Only Owner and Admin can revoke invites.");
		}

		ProjectInvite invite = inviteRepository.findByIdAndProjectId(inviteId, projectId)
			.orElseThrow(() -> new InvalidInviteException("Invite not found."));

		if (invite.getStatus() != InviteStatus.PENDING) {
			throw new InvalidInviteException("Only pending invites can be revoked.");
		}

		Instant now = Instant.now();
		int updated = inviteRepository.updateStatusIfPending(invite.getId(), InviteStatus.REVOKED, now);
		if (updated != 1) {
			throw new InvalidInviteException("Invite is no longer pending.");
		}

		auditLogService.record(
			actorMembership.getProject(),
			actorMembership.getUser(),
			AuditAction.INVITE_REVOKED,
			"INVITE",
			invite.getId().toString(),
			invite.getInvitedEmail(),
			"Revoked by " + actorMembership.getRole().name()
		);
	}

	@Transactional
	public ProjectResponse acceptInvite(UUID userId, String rawToken) {
		if (rawToken == null || rawToken.isBlank()) {
			throw new InvalidInviteException("Invalid or expired invite.");
		}

		User user = userRepository.findById(userId)
			.orElseThrow(InvalidCredentialsException::new);

		Instant now = Instant.now();
		ProjectInvite invite = inviteRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(rawToken.trim()))
			.orElseThrow(() -> new InvalidInviteException("Invalid or expired invite."));

		validateInviteForUser(invite, user, now);

		// Re-check that the inviter is still a member with permission to grant this role.
		ProjectMember inviterMembership = memberRepository
			.findByProjectIdAndUserId(invite.getProject().getId(), invite.getInvitedBy().getId())
			.orElseThrow(() -> new InvalidInviteException(
				"This invite is no longer valid because the inviter is no longer a member."
			));

		if (!inviterMembership.getRole().canGrant(invite.getRole())) {
			throw new InvalidInviteException(
				"This invite is no longer valid because the inviter no longer has permission to grant that role."
			);
		}

		int updated = inviteRepository.updateStatusIfPending(invite.getId(), InviteStatus.ACCEPTED, now);
		if (updated != 1) {
			throw new InvalidInviteException("This invite has already been used or revoked.");
		}

		Optional<ProjectMember> existingMember = memberRepository
			.findByProjectIdAndUserId(invite.getProject().getId(), user.getId());

		ProjectMember membership = existingMember.orElseGet(() ->
			memberRepository.saveAndFlush(new ProjectMember(invite.getProject(), user, invite.getRole()))
		);

		auditLogService.record(
			invite.getProject(),
			user,
			AuditAction.INVITE_ACCEPTED,
			"INVITE",
			invite.getId().toString(),
			user.getEmail(),
			"Joined as " + membership.getRole().name()
		);

		return ProjectResponse.from(membership);
	}

	@Transactional
	public void declineInvite(UUID userId, String rawToken) {
		if (rawToken == null || rawToken.isBlank()) {
			throw new InvalidInviteException("Invalid or expired invite.");
		}

		User user = userRepository.findById(userId)
			.orElseThrow(InvalidCredentialsException::new);

		Instant now = Instant.now();
		ProjectInvite invite = inviteRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(rawToken.trim()))
			.orElseThrow(() -> new InvalidInviteException("Invalid or expired invite."));

		validateInviteForUser(invite, user, now);

		int updated = inviteRepository.updateStatusIfPending(invite.getId(), InviteStatus.DECLINED, now);
		if (updated != 1) {
			throw new InvalidInviteException("This invite has already been used or revoked.");
		}

		auditLogService.record(
			invite.getProject(),
			user,
			AuditAction.INVITE_DECLINED,
			"INVITE",
			invite.getId().toString(),
			user.getEmail(),
			"Declined role " + invite.getRole().name()
		);
	}

	private void validateInviteForUser(ProjectInvite invite, User user, Instant now) {
		if (invite.getStatus() != InviteStatus.PENDING || invite.isExpired(now)) {
			throw new InvalidInviteException("Invalid or expired invite.");
		}
		if (!user.isEmailVerified() || !user.getEmail().equalsIgnoreCase(invite.getInvitedEmail())) {
			throw new ProjectAccessDeniedException(
				"Only the logged-in user with the matching verified email can respond to this invite."
			);
		}
	}

	private void enforceInviteRateLimits(UUID senderId, UUID projectId, String recipientEmail) {
		rateLimiter.checkAndConsume(
			"invite:sender:" + senderId,
			maxPerSender,
			rateLimitWindow,
			"You have sent too many invites recently. Please try again later."
		);
		rateLimiter.checkAndConsume(
			"invite:project:" + projectId,
			maxPerProject,
			rateLimitWindow,
			"This project has reached its invite limit for now. Please try again later."
		);
		rateLimiter.checkAndConsume(
			"invite:recipient:" + RateLimiterService.hashIdentifier(recipientEmail),
			maxPerRecipient,
			rateLimitWindow,
			"Too many invites have been sent to this email recently. Please try again later."
		);
	}

	private String generateRawToken() {
		byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
		secureRandom.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}
}

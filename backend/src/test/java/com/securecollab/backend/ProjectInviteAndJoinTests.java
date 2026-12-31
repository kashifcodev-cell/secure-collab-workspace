package com.securecollab.backend;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mail.MailSendException;

import com.securecollab.backend.auth.EmailSenderService;
import com.securecollab.backend.auth.RefreshTokenService;
import com.securecollab.backend.common.RateLimitExceededException;
import com.securecollab.backend.common.RateLimiterService;
import com.securecollab.backend.project.AuditAction;
import com.securecollab.backend.project.AuditLogService;
import com.securecollab.backend.project.CreateInviteRequest;
import com.securecollab.backend.project.InvalidInviteException;
import com.securecollab.backend.project.InvalidJoinCodeException;
import com.securecollab.backend.project.InviteEmailListener;
import com.securecollab.backend.project.InviteEmailRequestedEvent;
import com.securecollab.backend.project.InviteStatus;
import com.securecollab.backend.project.JoinRequestConflictException;
import com.securecollab.backend.project.JoinRequestResponse;
import com.securecollab.backend.project.JoinRequestStatus;
import com.securecollab.backend.project.Project;
import com.securecollab.backend.project.ProjectAccessDeniedException;
import com.securecollab.backend.project.ProjectInvite;
import com.securecollab.backend.project.ProjectInviteRepository;
import com.securecollab.backend.project.ProjectInviteService;
import com.securecollab.backend.project.ProjectJoinRequest;
import com.securecollab.backend.project.ProjectJoinRequestRepository;
import com.securecollab.backend.project.ProjectJoinRequestService;
import com.securecollab.backend.project.ProjectMember;
import com.securecollab.backend.project.ProjectMemberRepository;
import com.securecollab.backend.project.ProjectRepository;
import com.securecollab.backend.project.ProjectResponse;
import com.securecollab.backend.project.ProjectRole;
import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

class ProjectInviteAndJoinTests {

	private ProjectInviteRepository inviteRepository;
	private ProjectMemberRepository memberRepository;
	private ProjectRepository projectRepository;
	private ProjectJoinRequestRepository joinRequestRepository;
	private UserRepository userRepository;
	private AuditLogService auditLogService;
	private RateLimiterService rateLimiter;
	private ApplicationEventPublisher eventPublisher;
	private ProjectInviteService inviteService;
	private ProjectJoinRequestService joinRequestService;

	@BeforeEach
	void setUp() {
		inviteRepository = mock(ProjectInviteRepository.class);
		memberRepository = mock(ProjectMemberRepository.class);
		projectRepository = mock(ProjectRepository.class);
		joinRequestRepository = mock(ProjectJoinRequestRepository.class);
		userRepository = mock(UserRepository.class);
		auditLogService = mock(AuditLogService.class);
		rateLimiter = mock(RateLimiterService.class);
		java.util.Map<String, Integer> counts = new java.util.HashMap<>();
		org.mockito.Mockito.doAnswer(invocation -> {
			String key = invocation.getArgument(0);
			int max = invocation.getArgument(1);
			String msg = invocation.getArgument(3);
			int next = counts.getOrDefault(key, 0) + 1;
			counts.put(key, next);
			if (next > max) {
				throw new RateLimitExceededException(msg);
			}
			return null;
		}).when(rateLimiter).checkAndConsume(anyString(), anyInt(), any(Duration.class), anyString());
		eventPublisher = mock(ApplicationEventPublisher.class);

		inviteService = new ProjectInviteService(
			inviteRepository,
			memberRepository,
			userRepository,
			auditLogService,
			rateLimiter,
			eventPublisher,
			"http://localhost:5173",
			7,
			15,
			10,
			20,
			2
		);
		joinRequestService = new ProjectJoinRequestService(
			projectRepository,
			memberRepository,
			joinRequestRepository,
			userRepository,
			auditLogService,
			rateLimiter,
			15,
			3
		);
	}

	@Test
	void createInviteRevokesOlderPendingInviteStoresHashAndRateLimitsRecipient() throws Exception {
		UUID ownerId = UUID.randomUUID();
		UUID projectId = UUID.randomUUID();
		User owner = createUser(ownerId, "Alice", "alice@example.com", true);
		Project project = createProject(projectId, "Alpha", owner);

		when(memberRepository.findByProjectIdAndUserId(projectId, ownerId))
			.thenReturn(Optional.of(new ProjectMember(project, owner, ProjectRole.OWNER)));
		when(userRepository.findByEmail("bob@example.com")).thenReturn(Optional.empty());
		when(inviteRepository.revokePendingInvitesForEmail(eq(projectId), eq("bob@example.com"), any(Instant.class)))
			.thenReturn(1);
		when(inviteRepository.saveAndFlush(any(ProjectInvite.class))).thenAnswer(invocation -> {
			ProjectInvite inv = invocation.getArgument(0);
			setField(inv, "id", UUID.randomUUID());
			return inv;
		});

		inviteService.createInvite(ownerId, projectId, new CreateInviteRequest("Bob@Example.com", ProjectRole.DEVELOPER));

		ArgumentCaptor<ProjectInvite> inviteCaptor = ArgumentCaptor.forClass(ProjectInvite.class);
		verify(inviteRepository).saveAndFlush(inviteCaptor.capture());
		ArgumentCaptor<InviteEmailRequestedEvent> eventCaptor = ArgumentCaptor.forClass(InviteEmailRequestedEvent.class);
		verify(eventPublisher).publishEvent(eventCaptor.capture());

		String link = eventCaptor.getValue().inviteLink();
		assertTrue(link.startsWith("http://localhost:5173/?inviteToken="));
		String rawToken = link.substring("http://localhost:5173/?inviteToken=".length());
		assertNotEquals(rawToken, inviteCaptor.getValue().getTokenHash());
		assertEquals(RefreshTokenService.hashToken(rawToken), inviteCaptor.getValue().getTokenHash());

		verify(auditLogService).record(
			eq(project), eq(owner), eq(AuditAction.INVITE_REVOKED), eq("INVITE"), any(), eq("bob@example.com"), any()
		);
		verify(auditLogService).record(
			eq(project), eq(owner), eq(AuditAction.INVITE_SENT), eq("INVITE"), any(), eq("bob@example.com"), any()
		);

		// Second invite succeeds; third to same recipient within 15m hits recipient rate limit (max=2)
		inviteService.createInvite(ownerId, projectId, new CreateInviteRequest("bob@example.com", ProjectRole.ADMIN));
		assertThrows(
			RateLimitExceededException.class,
			() -> inviteService.createInvite(ownerId, projectId, new CreateInviteRequest("bob@example.com", ProjectRole.VIEWER))
		);
	}

	@Test
	void acceptInviteChecksEmailMatchAndReChecksInviterPermission() throws Exception {
		UUID inviterId = UUID.randomUUID();
		UUID inviteeId = UUID.randomUUID();
		UUID wrongUserId = UUID.randomUUID();
		UUID projectId = UUID.randomUUID();

		User inviter = createUser(inviterId, "Alice", "alice@example.com", true);
		User invitee = createUser(inviteeId, "Bob", "bob@example.com", true);
		User wrongUser = createUser(wrongUserId, "Eve", "eve@example.com", true);
		Project project = createProject(projectId, "Alpha", inviter);

		String rawToken = "invite-token-1";
		ProjectInvite invite = new ProjectInvite(
			project,
			"bob@example.com",
			ProjectRole.ADMIN,
			RefreshTokenService.hashToken(rawToken),
			inviter,
			Instant.now().plus(Duration.ofDays(7))
		);
		setField(invite, "id", UUID.randomUUID());

		when(inviteRepository.findByTokenHashForUpdate(RefreshTokenService.hashToken(rawToken)))
			.thenReturn(Optional.of(invite));
		when(userRepository.findById(wrongUserId)).thenReturn(Optional.of(wrongUser));
		when(userRepository.findById(inviteeId)).thenReturn(Optional.of(invitee));

		// Wrong logged-in user cannot accept
		assertThrows(ProjectAccessDeniedException.class, () -> inviteService.acceptInvite(wrongUserId, rawToken));

		// Inviter was demoted to DEVELOPER before accept -> reject
		when(memberRepository.findByProjectIdAndUserId(projectId, inviterId))
			.thenReturn(Optional.of(new ProjectMember(project, inviter, ProjectRole.DEVELOPER)));
		assertThrows(InvalidInviteException.class, () -> inviteService.acceptInvite(inviteeId, rawToken));

		// Inviter still ADMIN -> accept succeeds
		when(memberRepository.findByProjectIdAndUserId(projectId, inviterId))
			.thenReturn(Optional.of(new ProjectMember(project, inviter, ProjectRole.ADMIN)));
		when(inviteRepository.updateStatusIfPending(invite.getId(), InviteStatus.ACCEPTED, Instant.now()))
			.thenReturn(1);
		when(inviteRepository.updateStatusIfPending(eq(invite.getId()), eq(InviteStatus.ACCEPTED), any(Instant.class)))
			.thenReturn(1);
		when(memberRepository.findByProjectIdAndUserId(projectId, inviteeId)).thenReturn(Optional.empty());
		when(memberRepository.saveAndFlush(any(ProjectMember.class))).thenAnswer(invocation -> invocation.getArgument(0));

		ProjectResponse joined = inviteService.acceptInvite(inviteeId, rawToken);
		assertEquals(ProjectRole.ADMIN, joined.role());
	}

	@Test
	void submitJoinRequestRejectsWrongCodeExistingMemberDuplicatePendingAndRateLimits() throws Exception {
		UUID userId = UUID.randomUUID();
		UUID projectId = UUID.randomUUID();
		User owner = createUser(UUID.randomUUID(), "Alice", "alice@example.com", true);
		User requester = createUser(userId, "Bob", "bob@example.com", true);
		Project project = createProject(projectId, "Alpha", owner);

		when(projectRepository.findByJoinCode("WRONG-CODE")).thenReturn(Optional.empty());
		InvalidJoinCodeException wrongEx = assertThrows(
			InvalidJoinCodeException.class,
			() -> joinRequestService.submitJoinRequest(userId, "wrong-code")
		);
		assertEquals("Invalid join code.", wrongEx.getMessage());

		// Already a member
		when(projectRepository.findByJoinCode("ABCD-EFGH-IJKL-MNOP")).thenReturn(Optional.of(project));
		when(userRepository.findById(userId)).thenReturn(Optional.of(requester));
		when(memberRepository.existsByProjectIdAndUserId(projectId, userId)).thenReturn(true);
		assertThrows(
			JoinRequestConflictException.class,
			() -> joinRequestService.submitJoinRequest(userId, "abcdefghijklmnop")
		);

		// Duplicate pending request
		when(memberRepository.existsByProjectIdAndUserId(projectId, userId)).thenReturn(false);
		when(joinRequestRepository.existsByProjectIdAndUserIdAndStatus(projectId, userId, JoinRequestStatus.PENDING))
			.thenReturn(true);
		assertThrows(
			JoinRequestConflictException.class,
			() -> joinRequestService.submitJoinRequest(userId, "ABCD-EFGH-IJKL-MNOP")
		);

		// 4th attempt within window hits user join-code rate limit (max=3)
		assertThrows(
			RateLimitExceededException.class,
			() -> joinRequestService.submitJoinRequest(userId, "ABCD-EFGH-IJKL-MNOP")
		);
	}

	@Test
	void approveJoinRequestClosesWithoutChangingRoleIfUserBecameMemberMeanwhile() throws Exception {
		UUID adminId = UUID.randomUUID();
		UUID requesterId = UUID.randomUUID();
		UUID projectId = UUID.randomUUID();
		UUID requestId = UUID.randomUUID();

		User admin = createUser(adminId, "Alice", "alice@example.com", true);
		User requester = createUser(requesterId, "Bob", "bob@example.com", true);
		Project project = createProject(projectId, "Alpha", admin);
		ProjectJoinRequest joinRequest = new ProjectJoinRequest(project, requester);
		setField(joinRequest, "id", requestId);

		when(memberRepository.findByProjectIdAndUserId(projectId, adminId))
			.thenReturn(Optional.of(new ProjectMember(project, admin, ProjectRole.ADMIN)));
		when(joinRequestRepository.findByIdAndProjectIdForUpdate(requestId, projectId))
			.thenReturn(Optional.of(joinRequest));
		when(memberRepository.findByProjectIdAndUserId(projectId, requesterId))
			.thenReturn(Optional.of(new ProjectMember(project, requester, ProjectRole.VIEWER)));
		when(joinRequestRepository.updateStatusIfPending(
			eq(requestId), eq(JoinRequestStatus.CLOSED), eq(null), eq(admin), any(Instant.class)
		)).thenReturn(1);

		JoinRequestResponse response = joinRequestService.approveJoinRequest(
			adminId, projectId, requestId, ProjectRole.DEVELOPER
		);

		assertEquals(JoinRequestStatus.CLOSED, response.status());
		verify(memberRepository, never()).saveAndFlush(any(ProjectMember.class));
	}

	@Test
	void inviteEmailListenerCatchesMailFailureAndRedactsEventToString() {
		EmailSenderService emailSenderService = mock(EmailSenderService.class);
		InviteEmailListener listener = new InviteEmailListener(emailSenderService);

		String secretToken = "secret-invite-token";
		String link = "http://localhost:5173/?inviteToken=" + secretToken;
		InviteEmailRequestedEvent event = new InviteEmailRequestedEvent(
			"bob@example.com", "Alpha", "Alice", "DEVELOPER", link
		);

		doThrow(new MailSendException("Mailpit down"))
			.when(emailSenderService)
			.sendProjectInviteEmail("bob@example.com", "Alpha", "Alice", "DEVELOPER", link);

		assertDoesNotThrow(() -> listener.handleInviteEmailRequested(event));
		assertFalse(event.toString().contains(secretToken));
		assertFalse(event.toString().contains("bob@example.com"));
	}

	private User createUser(UUID id, String name, String email, boolean verified) throws Exception {
		User user = new User(name, email, "hash");
		setField(user, "id", id);
		if (verified) {
			user.markEmailVerified(Instant.now().minusSeconds(60));
		}
		return user;
	}

	private Project createProject(UUID id, String name, User creator) throws Exception {
		Project project = new Project(name, "Desc", creator, "ABCD-EFGH-IJKL-MNOP");
		setField(project, "id", id);
		return project;
	}

	private void setField(Object target, String fieldName, Object value) throws Exception {
		Field field = target.getClass().getDeclaredField(fieldName);
		field.setAccessible(true);
		field.set(target, value);
	}
}

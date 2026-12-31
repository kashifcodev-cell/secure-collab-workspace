package com.securecollab.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.securecollab.backend.auth.JwtService;
import com.securecollab.backend.auth.RefreshTokenService;
import com.securecollab.backend.project.CreateProjectRequest;
import com.securecollab.backend.project.InviteStatus;
import com.securecollab.backend.project.JoinRequestResponse;
import com.securecollab.backend.project.JoinRequestStatus;
import com.securecollab.backend.project.Project;
import com.securecollab.backend.project.ProjectInvite;
import com.securecollab.backend.project.ProjectInviteRepository;
import com.securecollab.backend.project.ProjectJoinRequestRepository;
import com.securecollab.backend.project.ProjectJoinRequestService;
import com.securecollab.backend.project.ProjectMember;
import com.securecollab.backend.project.ProjectMemberRepository;
import com.securecollab.backend.project.ProjectNotFoundException;
import com.securecollab.backend.project.ProjectRepository;
import com.securecollab.backend.project.ProjectResponse;
import com.securecollab.backend.project.ProjectRole;
import com.securecollab.backend.project.ProjectService;
import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
class ProjectPostgresIntegrationTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private ProjectRepository projectRepository;

	@Autowired
	private ProjectMemberRepository memberRepository;

	@Autowired
	private ProjectInviteRepository inviteRepository;

	@Autowired
	private ProjectJoinRequestRepository joinRequestRepository;

	@Autowired
	private ProjectService projectService;

	@Autowired
	private ProjectJoinRequestService joinRequestService;

	@Autowired
	private JwtService jwtService;

	@Autowired
	private PasswordEncoder passwordEncoder;

	private final List<UUID> createdProjectIds = new ArrayList<>();
	private final List<UUID> createdUserIds = new ArrayList<>();

	@AfterEach
	void cleanup() {
		for (UUID projectId : createdProjectIds) {
			projectRepository.deleteById(projectId);
		}
		createdProjectIds.clear();
		for (UUID userId : createdUserIds) {
			userRepository.deleteById(userId);
		}
		createdUserIds.clear();
	}

	@Test
	void approveJoinRequestWorksAgainstRealPostgres() throws Exception {
		User owner = createVerifiedUser("Owner");
		User requester = createVerifiedUser("Requester One");

		ProjectResponse project = projectService.createProject(
			owner.getId(),
			new CreateProjectRequest("PG Approve Project", "Test")
		);
		createdProjectIds.add(project.id());

		JoinRequestResponse req = joinRequestService.submitJoinRequest(requester.getId(), project.joinCode());
		String ownerToken = jwtService.generateAccessToken(owner.getId());

		mockMvc.perform(post("/api/projects/{projectId}/join-requests/{requestId}/approve", project.id(), req.id())
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"role\":\"DEVELOPER\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("APPROVED"))
			.andExpect(jsonPath("$.assignedRole").value("DEVELOPER"));

		var persisted = joinRequestRepository.findById(req.id()).orElseThrow();
		assertEquals(JoinRequestStatus.APPROVED, persisted.getStatus());
		assertEquals(ProjectRole.DEVELOPER, persisted.getAssignedRole());
		assertEquals(
			ProjectRole.DEVELOPER,
			memberRepository.findByProjectIdAndUserId(project.id(), requester.getId()).orElseThrow().getRole()
		);
	}

	@Test
	void rejectJoinRequestWorksAgainstRealPostgres() throws Exception {
		User owner = createVerifiedUser("Owner");
		User requester = createVerifiedUser("Requester Two");

		ProjectResponse project = projectService.createProject(
			owner.getId(),
			new CreateProjectRequest("PG Reject Project", "Test")
		);
		createdProjectIds.add(project.id());

		JoinRequestResponse req = joinRequestService.submitJoinRequest(requester.getId(), project.joinCode());
		String ownerToken = jwtService.generateAccessToken(owner.getId());

		mockMvc.perform(post("/api/projects/{projectId}/join-requests/{requestId}/reject", project.id(), req.id())
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("REJECTED"));

		var persisted = joinRequestRepository.findById(req.id()).orElseThrow();
		assertEquals(JoinRequestStatus.REJECTED, persisted.getStatus());
	}

	@Test
	void adminRevokeOfAnotherUsersInviteAndSupersedingInviteWorkAgainstRealPostgres() throws Exception {
		User owner = createVerifiedUser("Owner");
		User admin = createVerifiedUser("Admin");
		User invitee = createVerifiedUser("Invitee");

		ProjectResponse projectResponse = projectService.createProject(
			owner.getId(),
			new CreateProjectRequest("PG Admin Revoke Project", "Test")
		);
		createdProjectIds.add(projectResponse.id());
		Project project = projectRepository.findById(projectResponse.id()).orElseThrow();
		memberRepository.saveAndFlush(new ProjectMember(project, admin, ProjectRole.ADMIN));

		ProjectInvite ownerInvite = inviteRepository.saveAndFlush(new ProjectInvite(
			project,
			invitee.getEmail(),
			ProjectRole.VIEWER,
			RefreshTokenService.hashToken("pg-owner-inv-" + UUID.randomUUID()),
			owner,
			Instant.now().plus(Duration.ofDays(7))
		));

		String adminJwt = jwtService.generateAccessToken(admin.getId());

		// Admin revokes an invite created by Owner (actor != invitedBy)
		mockMvc.perform(post("/api/projects/{projectId}/invites/{inviteId}/revoke", project.getId(), ownerInvite.getId())
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
			.andExpect(status().isNoContent());

		assertEquals(InviteStatus.REVOKED, inviteRepository.findById(ownerInvite.getId()).orElseThrow().getStatus());

		// Create a pending invite then supersede it via POST /api/projects/{id}/invites
		inviteRepository.saveAndFlush(new ProjectInvite(
			project,
			invitee.getEmail(),
			ProjectRole.VIEWER,
			RefreshTokenService.hashToken("pg-old-inv-" + UUID.randomUUID()),
			owner,
			Instant.now().plus(Duration.ofDays(7))
		));
		String ownerJwt = jwtService.generateAccessToken(owner.getId());
		mockMvc.perform(post("/api/projects/{projectId}/invites", project.getId())
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerJwt)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + invitee.getEmail() + "\",\"role\":\"DEVELOPER\"}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.role").value("DEVELOPER"));
	}

	@Test
	void inviteAcceptDeclineRevokeAndMemberRoleChangeAndRemoveWorkAgainstRealPostgres() throws Exception {
		User owner = createVerifiedUser("Owner");
		User inviteeAccept = createVerifiedUser("Invitee Accept");
		User inviteeDecline = createVerifiedUser("Invitee Decline");
		User inviteeRevoke = createVerifiedUser("Invitee Revoke");

		ProjectResponse projectResponse = projectService.createProject(
			owner.getId(),
			new CreateProjectRequest("PG Invite & Member Project", "Test")
		);
		createdProjectIds.add(projectResponse.id());
		Project project = projectRepository.findById(projectResponse.id()).orElseThrow();

		String acceptToken = "pg-accept-" + UUID.randomUUID();
		String declineToken = "pg-decline-" + UUID.randomUUID();
		String revokeToken = "pg-revoke-" + UUID.randomUUID();

		inviteRepository.saveAndFlush(new ProjectInvite(
			project,
			inviteeAccept.getEmail(),
			ProjectRole.DEVELOPER,
			RefreshTokenService.hashToken(acceptToken),
			owner,
			Instant.now().plus(Duration.ofDays(7))
		));
		inviteRepository.saveAndFlush(new ProjectInvite(
			project,
			inviteeDecline.getEmail(),
			ProjectRole.VIEWER,
			RefreshTokenService.hashToken(declineToken),
			owner,
			Instant.now().plus(Duration.ofDays(7))
		));
		ProjectInvite toRevoke = inviteRepository.saveAndFlush(new ProjectInvite(
			project,
			inviteeRevoke.getEmail(),
			ProjectRole.FREELANCER,
			RefreshTokenService.hashToken(revokeToken),
			owner,
			Instant.now().plus(Duration.ofDays(7))
		));

		String ownerJwt = jwtService.generateAccessToken(owner.getId());
		String acceptJwt = jwtService.generateAccessToken(inviteeAccept.getId());
		String declineJwt = jwtService.generateAccessToken(inviteeDecline.getId());

		// Accept
		mockMvc.perform(post("/api/invites/accept")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + acceptJwt)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"" + acceptToken + "\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.role").value("DEVELOPER"));

		// Decline
		mockMvc.perform(post("/api/invites/decline")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + declineJwt)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"" + declineToken + "\"}"))
			.andExpect(status().isNoContent());

		// Revoke
		mockMvc.perform(post("/api/projects/{projectId}/invites/{inviteId}/revoke", project.getId(), toRevoke.getId())
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerJwt))
			.andExpect(status().isNoContent());
		assertEquals(InviteStatus.REVOKED, inviteRepository.findById(toRevoke.getId()).orElseThrow().getStatus());

		// Role change
		ProjectMember member = memberRepository.findByProjectIdAndUserId(project.getId(), inviteeAccept.getId()).orElseThrow();
		mockMvc.perform(patch("/api/projects/{projectId}/members/{memberId}/role", project.getId(), member.getId())
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerJwt)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"role\":\"ADMIN\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.role").value("ADMIN"));

		// Remove member
		mockMvc.perform(delete("/api/projects/{projectId}/members/{memberId}", project.getId(), member.getId())
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerJwt))
			.andExpect(status().isNoContent());

		assertThrows(
			ProjectNotFoundException.class,
			() -> projectService.getProjectForUser(inviteeAccept.getId(), project.getId())
		);
	}

	private User createVerifiedUser(String name) {
		User user = new User(
			name,
			"pgtest-" + UUID.randomUUID() + "@example.com",
			passwordEncoder.encode("StrongPassword123!")
		);
		user.markEmailVerified(Instant.now());
		User saved = userRepository.saveAndFlush(user);
		createdUserIds.add(saved.getId());
		return saved;
	}
}

package com.securecollab.backend;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.securecollab.backend.auth.JwtService;
import com.securecollab.backend.common.GlobalExceptionHandler;
import com.securecollab.backend.common.RateLimitExceededException;
import com.securecollab.backend.config.SecurityConfig;
import com.securecollab.backend.project.CreateProjectRequest;
import com.securecollab.backend.project.ProjectAccessDeniedException;
import com.securecollab.backend.project.ProjectController;
import com.securecollab.backend.project.ProjectInviteService;
import com.securecollab.backend.project.ProjectJoinRequestService;
import com.securecollab.backend.project.ProjectNotFoundException;
import com.securecollab.backend.project.ProjectResponse;
import com.securecollab.backend.project.ProjectRole;
import com.securecollab.backend.project.ProjectService;

@WebMvcTest(ProjectController.class)
@Import({ SecurityConfig.class, GlobalExceptionHandler.class })
class ProjectControllerTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JwtEncoder jwtEncoder;

	@MockitoBean
	private ProjectService projectService;

	@MockitoBean
	private ProjectInviteService inviteService;

	@MockitoBean
	private ProjectJoinRequestService joinRequestService;

	@Test
	void projectEndpointsRequireAuthentication() throws Exception {
		UUID projectId = UUID.randomUUID();

		mockMvc.perform(post("/api/projects")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Alpha\"}"))
			.andExpect(status().isUnauthorized());

		mockMvc.perform(get("/api/projects"))
			.andExpect(status().isUnauthorized());

		mockMvc.perform(get("/api/projects/{projectId}", projectId))
			.andExpect(status().isUnauthorized());

		mockMvc.perform(get("/api/projects/{projectId}/audit-logs", projectId))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void createProjectReturnsCreatedProjectWithOwnerRole() throws Exception {
		UUID userId = UUID.randomUUID();
		UUID projectId = UUID.randomUUID();
		Instant createdAt = Instant.parse("2026-12-29T13:00:00Z");

		when(projectService.createProject(eq(userId), any(CreateProjectRequest.class)))
			.thenReturn(new ProjectResponse(projectId, "Alpha Workspace", "Team project", ProjectRole.OWNER, userId, createdAt));

		String payload = """
			{
			  "name": "Alpha Workspace",
			  "description": "Team project"
			}
			""";

		mockMvc.perform(post("/api/projects")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + createValidToken(userId))
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.id").value(projectId.toString()))
			.andExpect(jsonPath("$.name").value("Alpha Workspace"))
			.andExpect(jsonPath("$.description").value("Team project"))
			.andExpect(jsonPath("$.role").value("OWNER"))
			.andExpect(jsonPath("$.createdBy").value(userId.toString()))
			.andExpect(jsonPath("$.createdAt").value("2026-12-29T13:00:00Z"));
	}

	@Test
	void createProjectRejectsBlankNameAndOverlongDescription() throws Exception {
		UUID userId = UUID.randomUUID();
		String overlongDescription = "a".repeat(1001);
		String payload = """
			{
			  "name": "   ",
			  "description": "%s"
			}
			""".formatted(overlongDescription);

		mockMvc.perform(post("/api/projects")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + createValidToken(userId))
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.details.name").exists())
			.andExpect(jsonPath("$.details.description").exists());
	}

	@Test
	void listProjectsReturnsOnlyAuthenticatedUsersProjects() throws Exception {
		UUID userId = UUID.randomUUID();
		UUID otherOwnerId = UUID.randomUUID();
		UUID firstId = UUID.randomUUID();
		UUID secondId = UUID.randomUUID();
		Instant createdAt = Instant.parse("2026-12-29T13:00:00Z");

		when(projectService.listProjectsForUser(userId)).thenReturn(List.of(
			new ProjectResponse(firstId, "Project One", "Owned", ProjectRole.OWNER, userId, createdAt),
			new ProjectResponse(secondId, "Project Two", null, ProjectRole.FREELANCER, otherOwnerId, createdAt)
		));

		mockMvc.perform(get("/api/projects")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + createValidToken(userId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(2))
			.andExpect(jsonPath("$[0].id").value(firstId.toString()))
			.andExpect(jsonPath("$[0].role").value("OWNER"))
			.andExpect(jsonPath("$[1].id").value(secondId.toString()))
			.andExpect(jsonPath("$[1].role").value("FREELANCER"));
	}

	@Test
	void getProjectReturnsProjectForMemberAnd404ForNonMemberAcrossProjectEndpoints() throws Exception {
		UUID memberId = UUID.randomUUID();
		UUID outsiderId = UUID.randomUUID();
		UUID ownerId = UUID.randomUUID();
		UUID projectId = UUID.randomUUID();
		Instant createdAt = Instant.parse("2026-12-29T13:00:00Z");

		when(projectService.getProjectForUser(memberId, projectId))
			.thenReturn(new ProjectResponse(projectId, "Team App", "Shared", ProjectRole.ADMIN, ownerId, createdAt));

		mockMvc.perform(get("/api/projects/{projectId}", projectId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + createValidToken(memberId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(projectId.toString()))
			.andExpect(jsonPath("$.name").value("Team App"))
			.andExpect(jsonPath("$.role").value("ADMIN"));

		when(projectService.getProjectForUser(outsiderId, projectId)).thenThrow(new ProjectNotFoundException());
		when(projectService.listMembers(outsiderId, projectId)).thenThrow(new ProjectNotFoundException());
		when(inviteService.listInvites(outsiderId, projectId)).thenThrow(new ProjectNotFoundException());
		when(joinRequestService.listJoinRequests(outsiderId, projectId)).thenThrow(new ProjectNotFoundException());
		when(projectService.listAuditLogs(outsiderId, projectId, 0, 20)).thenThrow(new ProjectNotFoundException());

		String outsiderToken = createValidToken(outsiderId);
		mockMvc.perform(get("/api/projects/{projectId}", projectId).header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
			.andExpect(status().isNotFound());
		mockMvc.perform(get("/api/projects/{projectId}/members", projectId).header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
			.andExpect(status().isNotFound());
		mockMvc.perform(get("/api/projects/{projectId}/invites", projectId).header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
			.andExpect(status().isNotFound());
		mockMvc.perform(get("/api/projects/{projectId}/join-requests", projectId).header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
			.andExpect(status().isNotFound());
		mockMvc.perform(get("/api/projects/{projectId}/audit-logs", projectId).header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
			.andExpect(status().isNotFound());
	}

	@Test
	void auditLogsEnforceOwnerOrAdminAndPagination() throws Exception {
		UUID adminId = UUID.randomUUID();
		UUID devId = UUID.randomUUID();
		UUID projectId = UUID.randomUUID();

		when(projectService.listAuditLogs(devId, projectId, 0, 20))
			.thenThrow(new ProjectAccessDeniedException("Only Owner and Admin can view the audit log."));
		when(projectService.listAuditLogs(adminId, projectId, 1, 10))
			.thenReturn(new PageImpl<>(List.of()));

		mockMvc.perform(get("/api/projects/{projectId}/audit-logs", projectId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + createValidToken(devId)))
			.andExpect(status().isForbidden());

		mockMvc.perform(get("/api/projects/{projectId}/audit-logs?page=1&size=10", projectId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + createValidToken(adminId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.content").isArray());
	}

	@Test
	void rateLimitExceededReturnsTooManyRequests() throws Exception {
		UUID userId = UUID.randomUUID();
		when(joinRequestService.submitJoinRequest(userId, "ABCD-EFGH-IJKL-MNOP"))
			.thenThrow(new RateLimitExceededException("Too many join code attempts."));

		mockMvc.perform(post("/api/projects/join-requests")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + createValidToken(userId))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"joinCode\":\"ABCD-EFGH-IJKL-MNOP\"}"))
			.andExpect(status().isTooManyRequests());
	}

	private String createValidToken(UUID userId) {
		Instant now = Instant.now();
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer(JwtService.ISSUER)
			.issuedAt(now)
			.expiresAt(now.plusSeconds(900))
			.subject(userId.toString())
			.build();
		return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}
}

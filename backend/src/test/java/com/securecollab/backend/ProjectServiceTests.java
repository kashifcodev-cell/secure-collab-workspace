package com.securecollab.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;

import com.securecollab.backend.auth.InvalidCredentialsException;
import com.securecollab.backend.project.AuditAction;
import com.securecollab.backend.project.AuditLogResponse;
import com.securecollab.backend.project.AuditLogService;
import com.securecollab.backend.project.CreateProjectRequest;
import com.securecollab.backend.project.JoinCodeResponse;
import com.securecollab.backend.project.Project;
import com.securecollab.backend.project.ProjectAccessDeniedException;
import com.securecollab.backend.project.ProjectMember;
import com.securecollab.backend.project.ProjectMemberRepository;
import com.securecollab.backend.project.ProjectNotFoundException;
import com.securecollab.backend.project.ProjectRepository;
import com.securecollab.backend.project.ProjectResponse;
import com.securecollab.backend.project.ProjectRole;
import com.securecollab.backend.project.ProjectService;
import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

class ProjectServiceTests {

	private ProjectRepository projectRepository;
	private ProjectMemberRepository projectMemberRepository;
	private UserRepository userRepository;
	private AuditLogService auditLogService;
	private ProjectService projectService;

	@BeforeEach
	void setUp() {
		projectRepository = mock(ProjectRepository.class);
		projectMemberRepository = mock(ProjectMemberRepository.class);
		userRepository = mock(UserRepository.class);
		auditLogService = mock(AuditLogService.class);
		projectService = new ProjectService(
			projectRepository,
			projectMemberRepository,
			userRepository,
			auditLogService
		);
	}

	@Test
	void createProjectTrimsFieldsAssignsOwnerAndGenerates80BitJoinCode() throws Exception {
		UUID userId = UUID.randomUUID();
		UUID projectId = UUID.randomUUID();
		Instant createdAt = Instant.parse("2026-12-29T13:00:00Z");
		User creator = createUserWithId(userId, "Alice", "alice@example.com");

		when(userRepository.findById(userId)).thenReturn(Optional.of(creator));
		when(projectRepository.saveAndFlush(any(Project.class))).thenAnswer(invocation -> {
			Project project = invocation.getArgument(0);
			setField(project, "id", projectId);
			setField(project, "createdAt", createdAt);
			return project;
		});
		when(projectMemberRepository.saveAndFlush(any(ProjectMember.class))).thenAnswer(invocation -> invocation.getArgument(0));

		ProjectResponse response = projectService.createProject(
			userId,
			new CreateProjectRequest("  Alpha Workspace  ", "  First project  ")
		);

		ArgumentCaptor<Project> projectCaptor = ArgumentCaptor.forClass(Project.class);
		verify(projectRepository).saveAndFlush(projectCaptor.capture());
		assertEquals("Alpha Workspace", projectCaptor.getValue().getName());
		assertEquals("First project", projectCaptor.getValue().getDescription());
		assertEquals(creator, projectCaptor.getValue().getCreatedBy());
		assertEquals(16, projectCaptor.getValue().getJoinCode().replace("-", "").length());

		ArgumentCaptor<ProjectMember> memberCaptor = ArgumentCaptor.forClass(ProjectMember.class);
		verify(projectMemberRepository).saveAndFlush(memberCaptor.capture());
		assertEquals(ProjectRole.OWNER, memberCaptor.getValue().getRole());
		assertEquals(creator, memberCaptor.getValue().getUser());

		assertEquals(projectId, response.id());
		assertEquals("Alpha Workspace", response.name());
		assertEquals("First project", response.description());
		assertEquals(ProjectRole.OWNER, response.role());
		assertEquals(userId, response.createdBy());
		assertEquals(createdAt, response.createdAt());
	}

	@Test
	void createProjectNormalizesBlankDescriptionToNull() throws Exception {
		UUID userId = UUID.randomUUID();
		User creator = createUserWithId(userId, "Alice", "alice@example.com");

		when(userRepository.findById(userId)).thenReturn(Optional.of(creator));
		when(projectRepository.saveAndFlush(any(Project.class))).thenAnswer(invocation -> invocation.getArgument(0));
		when(projectMemberRepository.saveAndFlush(any(ProjectMember.class))).thenAnswer(invocation -> invocation.getArgument(0));

		ProjectResponse response = projectService.createProject(
			userId,
			new CreateProjectRequest("Alpha", "   ")
		);

		assertNull(response.description());
	}

	@Test
	void createProjectRejectsUnknownUser() {
		UUID userId = UUID.randomUUID();
		when(userRepository.findById(userId)).thenReturn(Optional.empty());

		assertThrows(
			InvalidCredentialsException.class,
			() -> projectService.createProject(userId, new CreateProjectRequest("Alpha", null))
		);
		verify(projectRepository, never()).saveAndFlush(any(Project.class));
		verify(projectMemberRepository, never()).saveAndFlush(any(ProjectMember.class));
	}

	@Test
	void listProjectsReturnsOnlyCallersMemberships() throws Exception {
		UUID userId = UUID.randomUUID();
		UUID ownerId = UUID.randomUUID();
		User member = createUserWithId(userId, "Bob", "bob@example.com");
		User owner = createUserWithId(ownerId, "Alice", "alice@example.com");

		Project ownedProject = createProjectWithId(UUID.randomUUID(), "Owned App", "Mine", member);
		Project sharedProject = createProjectWithId(UUID.randomUUID(), "Team App", "Shared", owner);

		when(projectMemberRepository.findByUserIdOrderByJoinedAtDesc(userId)).thenReturn(List.of(
			new ProjectMember(ownedProject, member, ProjectRole.OWNER),
			new ProjectMember(sharedProject, member, ProjectRole.DEVELOPER)
		));

		List<ProjectResponse> projects = projectService.listProjectsForUser(userId);

		assertEquals(2, projects.size());
		assertEquals("Owned App", projects.get(0).name());
		assertEquals(ProjectRole.OWNER, projects.get(0).role());
		assertEquals("Team App", projects.get(1).name());
		assertEquals(ProjectRole.DEVELOPER, projects.get(1).role());
		assertNull(projects.get(1).joinCode());
		verify(projectMemberRepository).findByUserIdOrderByJoinedAtDesc(userId);
	}

	@Test
	void getProjectReturnsProjectForMemberAndThrowsNotFoundForNonMember() throws Exception {
		UUID userId = UUID.randomUUID();
		UUID ownerId = UUID.randomUUID();
		UUID projectId = UUID.randomUUID();
		User member = createUserWithId(userId, "Bob", "bob@example.com");
		User owner = createUserWithId(ownerId, "Alice", "alice@example.com");
		Project project = createProjectWithId(projectId, "Team App", "Shared", owner);

		when(projectMemberRepository.findByProjectIdAndUserId(projectId, userId))
			.thenReturn(Optional.of(new ProjectMember(project, member, ProjectRole.VIEWER)));

		ProjectResponse response = projectService.getProjectForUser(userId, projectId);

		assertEquals(projectId, response.id());
		assertEquals("Team App", response.name());
		assertEquals(ProjectRole.VIEWER, response.role());
		assertEquals(ownerId, response.createdBy());

		UUID outsiderId = UUID.randomUUID();
		when(projectMemberRepository.findByProjectIdAndUserId(projectId, outsiderId))
			.thenReturn(Optional.empty());

		assertThrows(
			ProjectNotFoundException.class,
			() -> projectService.getProjectForUser(outsiderId, projectId)
		);
	}

	@Test
	void onlyOwnerCanResetJoinCodeAndActionIsAudited() throws Exception {
		UUID ownerId = UUID.randomUUID();
		UUID adminId = UUID.randomUUID();
		UUID outsiderId = UUID.randomUUID();
		UUID projectId = UUID.randomUUID();
		User owner = createUserWithId(ownerId, "Alice", "alice@example.com");
		User admin = createUserWithId(adminId, "Bob", "bob@example.com");
		Project project = createProjectWithId(projectId, "Team App", "Shared", owner);
		String oldCode = project.getJoinCode();

		when(projectMemberRepository.findByProjectIdAndUserId(projectId, outsiderId)).thenReturn(Optional.empty());
		when(projectMemberRepository.findByProjectIdAndUserId(projectId, adminId))
			.thenReturn(Optional.of(new ProjectMember(project, admin, ProjectRole.ADMIN)));
		when(projectMemberRepository.findByProjectIdAndUserId(projectId, ownerId))
			.thenReturn(Optional.of(new ProjectMember(project, owner, ProjectRole.OWNER)));

		assertThrows(ProjectNotFoundException.class, () -> projectService.resetJoinCode(outsiderId, projectId));
		assertThrows(ProjectAccessDeniedException.class, () -> projectService.resetJoinCode(adminId, projectId));

		JoinCodeResponse response = projectService.resetJoinCode(ownerId, projectId);
		assertNotEquals(oldCode, response.joinCode());
		assertEquals(16, response.joinCode().replace("-", "").length());
		verify(auditLogService).record(
			eq(project),
			eq(owner),
			eq(AuditAction.JOIN_CODE_RESET),
			eq("PROJECT"),
			eq(projectId.toString()),
			eq("Team App"),
			any(String.class)
		);
	}

	@Test
	void roleHierarchyPreventsGrantingOwnerOrManagingHigherOrEqualRoles() throws Exception {
		UUID adminId = UUID.randomUUID();
		UUID targetMemberId = UUID.randomUUID();
		UUID projectId = UUID.randomUUID();
		User admin = createUserWithId(adminId, "Bob", "bob@example.com");
		User otherAdmin = createUserWithId(UUID.randomUUID(), "Carol", "carol@example.com");
		User dev = createUserWithId(UUID.randomUUID(), "Dave", "dave@example.com");
		Project project = createProjectWithId(projectId, "Team App", "Shared", admin);

		ProjectMember adminMembership = new ProjectMember(project, admin, ProjectRole.ADMIN);
		ProjectMember otherAdminMembership = new ProjectMember(project, otherAdmin, ProjectRole.ADMIN);
		ProjectMember devMembership = new ProjectMember(project, dev, ProjectRole.DEVELOPER);

		when(projectMemberRepository.findByProjectIdAndUserId(projectId, adminId))
			.thenReturn(Optional.of(adminMembership));
		when(projectMemberRepository.findByIdAndProjectId(targetMemberId, projectId))
			.thenReturn(Optional.of(otherAdminMembership));

		assertThrows(
			ProjectAccessDeniedException.class,
			() -> projectService.changeMemberRole(adminId, projectId, targetMemberId, ProjectRole.OWNER)
		);
		assertThrows(
			ProjectAccessDeniedException.class,
			() -> projectService.changeMemberRole(adminId, projectId, targetMemberId, ProjectRole.VIEWER)
		);

		UUID devMemberId = UUID.randomUUID();
		when(projectMemberRepository.findByIdAndProjectId(devMemberId, projectId))
			.thenReturn(Optional.of(devMembership));

		projectService.changeMemberRole(adminId, projectId, devMemberId, ProjectRole.FREELANCER);
		assertEquals(ProjectRole.FREELANCER, devMembership.getRole());
		verify(auditLogService).record(
			eq(project),
			eq(admin),
			eq(AuditAction.MEMBER_ROLE_CHANGED),
			eq("MEMBER"),
			any(),
			eq("dave@example.com"),
			any()
		);
	}

	@Test
	void listAuditLogsRequiresOwnerOrAdminAndReturns404ForNonMember() throws Exception {
		UUID adminId = UUID.randomUUID();
		UUID devId = UUID.randomUUID();
		UUID outsiderId = UUID.randomUUID();
		UUID projectId = UUID.randomUUID();
		User admin = createUserWithId(adminId, "Bob", "bob@example.com");
		User dev = createUserWithId(devId, "Dave", "dave@example.com");
		Project project = createProjectWithId(projectId, "Team App", "Shared", admin);

		when(projectMemberRepository.findByProjectIdAndUserId(projectId, outsiderId)).thenReturn(Optional.empty());
		when(projectMemberRepository.findByProjectIdAndUserId(projectId, devId))
			.thenReturn(Optional.of(new ProjectMember(project, dev, ProjectRole.DEVELOPER)));
		when(projectMemberRepository.findByProjectIdAndUserId(projectId, adminId))
			.thenReturn(Optional.of(new ProjectMember(project, admin, ProjectRole.ADMIN)));
		when(auditLogService.listForProject(projectId, 0, 20))
			.thenReturn(new PageImpl<>(List.of()));

		assertThrows(ProjectNotFoundException.class, () -> projectService.listAuditLogs(outsiderId, projectId, 0, 20));
		assertThrows(ProjectAccessDeniedException.class, () -> projectService.listAuditLogs(devId, projectId, 0, 20));

		Page<AuditLogResponse> page = projectService.listAuditLogs(adminId, projectId, 0, 20);
		assertEquals(0, page.getTotalElements());
	}

	@Test
	void projectRolesMatchRequiredSet() {
		Set<ProjectRole> roles = Set.of(ProjectRole.values());
		assertEquals(5, roles.size());
		assertTrue(roles.contains(ProjectRole.OWNER));
		assertTrue(roles.contains(ProjectRole.ADMIN));
		assertTrue(roles.contains(ProjectRole.DEVELOPER));
		assertTrue(roles.contains(ProjectRole.FREELANCER));
		assertTrue(roles.contains(ProjectRole.VIEWER));
	}

	private User createUserWithId(UUID id, String name, String email) throws Exception {
		User user = new User(name, email, "hashed-password");
		setField(user, "id", id);
		return user;
	}

	private Project createProjectWithId(UUID id, String name, String description, User creator) throws Exception {
		Project project = new Project(name, description, creator, "ABCD-EFGH-IJKL-MNOP");
		setField(project, "id", id);
		setField(project, "createdAt", Instant.parse("2026-12-29T13:00:00Z"));
		return project;
	}

	private void setField(Object target, String fieldName, Object value) throws Exception {
		Field field = target.getClass().getDeclaredField(fieldName);
		field.setAccessible(true);
		field.set(target, value);
	}
}

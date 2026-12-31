package com.securecollab.backend.project;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.securecollab.backend.auth.InvalidCredentialsException;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/projects")
public class ProjectController {

	private final ProjectService projectService;
	private final ProjectInviteService inviteService;
	private final ProjectJoinRequestService joinRequestService;

	public ProjectController(
		ProjectService projectService,
		ProjectInviteService inviteService,
		ProjectJoinRequestService joinRequestService
	) {
		this.projectService = projectService;
		this.inviteService = inviteService;
		this.joinRequestService = joinRequestService;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public ProjectResponse createProject(
		@AuthenticationPrincipal Jwt jwt,
		@Valid @RequestBody CreateProjectRequest request
	) {
		return projectService.createProject(extractUserId(jwt), request);
	}

	@GetMapping
	public List<ProjectResponse> listProjects(@AuthenticationPrincipal Jwt jwt) {
		return projectService.listProjectsForUser(extractUserId(jwt));
	}

	@GetMapping("/{projectId}")
	public ProjectResponse getProject(
		@AuthenticationPrincipal Jwt jwt,
		@PathVariable UUID projectId
	) {
		return projectService.getProjectForUser(extractUserId(jwt), projectId);
	}

	@PostMapping("/{projectId}/join-code/reset")
	public JoinCodeResponse resetJoinCode(
		@AuthenticationPrincipal Jwt jwt,
		@PathVariable UUID projectId
	) {
		return projectService.resetJoinCode(extractUserId(jwt), projectId);
	}

	@GetMapping("/{projectId}/members")
	public List<ProjectMemberResponse> listMembers(
		@AuthenticationPrincipal Jwt jwt,
		@PathVariable UUID projectId
	) {
		return projectService.listMembers(extractUserId(jwt), projectId);
	}

	@PatchMapping("/{projectId}/members/{memberId}/role")
	public ProjectMemberResponse changeMemberRole(
		@AuthenticationPrincipal Jwt jwt,
		@PathVariable UUID projectId,
		@PathVariable UUID memberId,
		@Valid @RequestBody ChangeMemberRoleRequest request
	) {
		return projectService.changeMemberRole(extractUserId(jwt), projectId, memberId, request.role());
	}

	@DeleteMapping("/{projectId}/members/{memberId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void removeMember(
		@AuthenticationPrincipal Jwt jwt,
		@PathVariable UUID projectId,
		@PathVariable UUID memberId
	) {
		projectService.removeMember(extractUserId(jwt), projectId, memberId);
	}

	@PostMapping("/{projectId}/invites")
	@ResponseStatus(HttpStatus.CREATED)
	public InviteResponse createInvite(
		@AuthenticationPrincipal Jwt jwt,
		@PathVariable UUID projectId,
		@Valid @RequestBody CreateInviteRequest request
	) {
		return inviteService.createInvite(extractUserId(jwt), projectId, request);
	}

	@GetMapping("/{projectId}/invites")
	public List<InviteResponse> listInvites(
		@AuthenticationPrincipal Jwt jwt,
		@PathVariable UUID projectId
	) {
		return inviteService.listInvites(extractUserId(jwt), projectId);
	}

	@PostMapping("/{projectId}/invites/{inviteId}/revoke")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void revokeInvite(
		@AuthenticationPrincipal Jwt jwt,
		@PathVariable UUID projectId,
		@PathVariable UUID inviteId
	) {
		inviteService.revokeInvite(extractUserId(jwt), projectId, inviteId);
	}

	@PostMapping("/join-requests")
	@ResponseStatus(HttpStatus.CREATED)
	public JoinRequestResponse submitJoinRequest(
		@AuthenticationPrincipal Jwt jwt,
		@Valid @RequestBody SubmitJoinRequest request
	) {
		return joinRequestService.submitJoinRequest(extractUserId(jwt), request.joinCode());
	}

	@GetMapping("/{projectId}/join-requests")
	public List<JoinRequestResponse> listJoinRequests(
		@AuthenticationPrincipal Jwt jwt,
		@PathVariable UUID projectId
	) {
		return joinRequestService.listJoinRequests(extractUserId(jwt), projectId);
	}

	@PostMapping("/{projectId}/join-requests/{requestId}/approve")
	public JoinRequestResponse approveJoinRequest(
		@AuthenticationPrincipal Jwt jwt,
		@PathVariable UUID projectId,
		@PathVariable UUID requestId,
		@Valid @RequestBody ApproveJoinRequest request
	) {
		return joinRequestService.approveJoinRequest(extractUserId(jwt), projectId, requestId, request.role());
	}

	@PostMapping("/{projectId}/join-requests/{requestId}/reject")
	public JoinRequestResponse rejectJoinRequest(
		@AuthenticationPrincipal Jwt jwt,
		@PathVariable UUID projectId,
		@PathVariable UUID requestId
	) {
		return joinRequestService.rejectJoinRequest(extractUserId(jwt), projectId, requestId);
	}

	@GetMapping("/{projectId}/audit-logs")
	public Page<AuditLogResponse> listAuditLogs(
		@AuthenticationPrincipal Jwt jwt,
		@PathVariable UUID projectId,
		@RequestParam(defaultValue = "0") int page,
		@RequestParam(defaultValue = "20") int size
	) {
		return projectService.listAuditLogs(extractUserId(jwt), projectId, page, size);
	}

	private UUID extractUserId(Jwt jwt) {
		try {
			return UUID.fromString(jwt.getSubject());
		}
		catch (IllegalArgumentException ex) {
			throw new InvalidCredentialsException();
		}
	}
}

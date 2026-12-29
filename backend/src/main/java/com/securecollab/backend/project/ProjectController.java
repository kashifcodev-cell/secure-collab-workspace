package com.securecollab.backend.project;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.securecollab.backend.auth.InvalidCredentialsException;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/projects")
public class ProjectController {

	private final ProjectService projectService;

	public ProjectController(ProjectService projectService) {
		this.projectService = projectService;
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

	private UUID extractUserId(Jwt jwt) {
		try {
			return UUID.fromString(jwt.getSubject());
		}
		catch (IllegalArgumentException ex) {
			throw new InvalidCredentialsException();
		}
	}
}

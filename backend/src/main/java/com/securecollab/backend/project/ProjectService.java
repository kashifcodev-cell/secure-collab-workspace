package com.securecollab.backend.project;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.securecollab.backend.auth.InvalidCredentialsException;
import com.securecollab.backend.user.User;
import com.securecollab.backend.user.UserRepository;

@Service
public class ProjectService {

	private final ProjectRepository projectRepository;
	private final ProjectMemberRepository projectMemberRepository;
	private final UserRepository userRepository;

	public ProjectService(
		ProjectRepository projectRepository,
		ProjectMemberRepository projectMemberRepository,
		UserRepository userRepository
	) {
		this.projectRepository = projectRepository;
		this.projectMemberRepository = projectMemberRepository;
		this.userRepository = userRepository;
	}

	@Transactional
	public ProjectResponse createProject(UUID userId, CreateProjectRequest request) {
		User creator = userRepository.findById(userId)
			.orElseThrow(InvalidCredentialsException::new);

		String normalizedName = request.name().trim();
		String normalizedDescription = normalizeDescription(request.description());

		Project project = projectRepository.saveAndFlush(
			new Project(normalizedName, normalizedDescription, creator)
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

	private String normalizeDescription(String description) {
		if (description == null) {
			return null;
		}
		String trimmed = description.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}
}

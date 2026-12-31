package com.securecollab.backend.project;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.securecollab.backend.auth.InvalidCredentialsException;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/invites")
public class ProjectInviteController {

	private final ProjectInviteService inviteService;

	public ProjectInviteController(ProjectInviteService inviteService) {
		this.inviteService = inviteService;
	}

	@PostMapping("/accept")
	public ProjectResponse acceptInvite(
		@AuthenticationPrincipal Jwt jwt,
		@Valid @RequestBody InviteTokenRequest request
	) {
		return inviteService.acceptInvite(extractUserId(jwt), request.token());
	}

	@PostMapping("/decline")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void declineInvite(
		@AuthenticationPrincipal Jwt jwt,
		@Valid @RequestBody InviteTokenRequest request
	) {
		inviteService.declineInvite(extractUserId(jwt), request.token());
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

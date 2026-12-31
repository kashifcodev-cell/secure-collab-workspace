package com.securecollab.backend.project;

public class ProjectAccessDeniedException extends RuntimeException {

	public ProjectAccessDeniedException(String message) {
		super(message);
	}
}

package com.securecollab.backend.project;

public class JoinRequestNotFoundException extends RuntimeException {

	public JoinRequestNotFoundException() {
		super("Join request not found.");
	}
}

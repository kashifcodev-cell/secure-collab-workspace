package com.securecollab.backend.project;

public class InvalidJoinCodeException extends RuntimeException {

	public InvalidJoinCodeException() {
		super("Invalid join code.");
	}
}

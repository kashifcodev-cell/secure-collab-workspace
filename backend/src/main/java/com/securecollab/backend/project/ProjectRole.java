package com.securecollab.backend.project;

public enum ProjectRole {
	OWNER(5),
	ADMIN(4),
	DEVELOPER(3),
	FREELANCER(2),
	VIEWER(1);

	private final int level;

	ProjectRole(int level) {
		this.level = level;
	}

	public int getLevel() {
		return level;
	}

	public boolean isOwnerOrAdmin() {
		return this == OWNER || this == ADMIN;
	}

	/**
	 * Nobody can grant OWNER, and nobody can grant a role higher than their own.
	 */
	public boolean canGrant(ProjectRole targetRole) {
		if (targetRole == null || targetRole == OWNER) {
			return false;
		}
		return this.isOwnerOrAdmin() && targetRole.level <= this.level;
	}

	/**
	 * Owner/Admin can manage members whose role is non-OWNER and not higher than their own
	 * (and an Admin cannot manage another Admin's role/removal unless Owner; only Owner
	 * manages Admins, while Admin manages Developer/Freelancer/Viewer).
	 */
	public boolean canManageMember(ProjectRole targetCurrentRole) {
		if (targetCurrentRole == null || targetCurrentRole == OWNER) {
			return false;
		}
		return this.isOwnerOrAdmin() && this.level > targetCurrentRole.level;
	}
}

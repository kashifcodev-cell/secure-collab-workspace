import { FormEvent, useCallback, useEffect, useState } from 'react';
import { ApiError } from '../api/auth.ts';
import {
  approveJoinRequest,
  type AuditLogResponse,
  changeMemberRole,
  createInvite,
  formatProjectRole,
  getGrantableRoles,
  getProject,
  type InviteResponse,
  type JoinRequestResponse,
  listAuditLogs,
  listInvites,
  listJoinRequests,
  listMembers,
  type PageResponse,
  type ProjectMemberResponse,
  type ProjectResponse,
  type ProjectRole,
  rejectJoinRequest,
  removeMember,
  resetJoinCode,
  revokeInvite,
} from '../api/projects.ts';

interface ProjectDetailsPageProps {
  accessToken: string;
  projectId: string;
  onBack: () => void;
  onUnauthorized: () => void;
  onLogout: () => void;
}

function formatDateTime(isoString: string | null): string {
  if (!isoString) {
    return '—';
  }
  const date = new Date(isoString);
  if (Number.isNaN(date.getTime())) {
    return isoString;
  }
  return new Intl.DateTimeFormat(undefined, {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date);
}

function canManageMember(myRole: ProjectRole, targetRole: ProjectRole): boolean {
  if (targetRole === 'OWNER') {
    return false;
  }
  if (myRole === 'OWNER') {
    return true;
  }
  if (myRole === 'ADMIN') {
    return targetRole !== 'ADMIN';
  }
  return false;
}

export function ProjectDetailsPage({
  accessToken,
  projectId,
  onBack,
  onUnauthorized,
  onLogout,
}: ProjectDetailsPageProps) {
  const [project, setProject] = useState<ProjectResponse | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [errorStatus, setErrorStatus] = useState<number | null>(null);
  const [reloadKey, setReloadKey] = useState(0);

  const [members, setMembers] = useState<ProjectMemberResponse[]>([]);
  const [invites, setInvites] = useState<InviteResponse[]>([]);
  const [joinRequests, setJoinRequests] = useState<JoinRequestResponse[]>([]);
  const [auditPage, setAuditPage] = useState<PageResponse<AuditLogResponse> | null>(null);
  const [auditPageNumber, setAuditPageNumber] = useState(0);

  const [inviteEmail, setInviteEmail] = useState('');
  const [inviteRole, setInviteRole] = useState<ProjectRole>('DEVELOPER');
  const [approvalRoles, setApprovalRoles] = useState<Record<string, ProjectRole>>({});

  const [actionMessage, setActionMessage] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [joinCodeError, setJoinCodeError] = useState<string | null>(null);
  const [membersError, setMembersError] = useState<string | null>(null);
  const [invitesError, setInvitesError] = useState<string | null>(null);
  const [joinRequestsError, setJoinRequestsError] = useState<string | null>(null);
  const [isBusy, setIsBusy] = useState(false);

  const isOwnerOrAdmin = project?.role === 'OWNER' || project?.role === 'ADMIN';
  const isOwner = project?.role === 'OWNER';
  const grantableRoles = project ? getGrantableRoles(project.role) : [];

  function clearFeedback() {
    setActionMessage(null);
    setActionError(null);
    setJoinCodeError(null);
    setMembersError(null);
    setInvitesError(null);
    setJoinRequestsError(null);
  }

  const loadAdminSections = useCallback(
    async (role: ProjectRole, page: number, signal?: AbortSignal) => {
      const membersPromise = listMembers(accessToken, projectId, signal).then(setMembers);
      if (role !== 'OWNER' && role !== 'ADMIN') {
        await membersPromise;
        return;
      }
      await Promise.all([
        membersPromise,
        listInvites(accessToken, projectId, signal).then(setInvites),
        listJoinRequests(accessToken, projectId, signal).then(setJoinRequests),
        listAuditLogs(accessToken, projectId, page, 10, signal).then(setAuditPage),
      ]);
    },
    [accessToken, projectId],
  );

  useEffect(() => {
    const controller = new AbortController();
    setIsLoading(true);
    setError(null);
    setErrorStatus(null);

    getProject(accessToken, projectId, controller.signal)
      .then(async (data) => {
        setProject(data);
        await loadAdminSections(data.role, auditPageNumber, controller.signal);
      })
      .catch((err) => {
        if (err instanceof DOMException && err.name === 'AbortError') {
          return;
        }
        if (err instanceof ApiError && err.status === 401) {
          onUnauthorized();
          return;
        }
        setProject(null);
        setErrorStatus(err instanceof ApiError ? err.status : null);
        setError(
          err instanceof ApiError
            ? err.message
            : 'Could not load project details. Please try again.',
        );
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setIsLoading(false);
        }
      });

    return () => {
      controller.abort();
    };
  }, [accessToken, projectId, reloadKey, auditPageNumber, loadAdminSections, onUnauthorized]);

  async function refreshAll(role: ProjectRole) {
    try {
      await loadAdminSections(role, auditPageNumber);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        onUnauthorized();
        return;
      }
      setActionError(
        err instanceof ApiError
          ? err.message
          : 'Could not refresh project data. Please reload the page.',
      );
    }
  }

  async function handleResetJoinCode() {
    if (!project) {
      return;
    }
    clearFeedback();
    setIsBusy(true);
    try {
      const updated = await resetJoinCode(accessToken, project.id);
      setProject({ ...project, joinCode: updated.joinCode });
      setActionMessage('Join code reset. Share the new code only with trusted people.');
      await refreshAll(project.role);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        onUnauthorized();
        return;
      }
      const message = err instanceof ApiError ? err.message : 'Could not reset join code.';
      setJoinCodeError(message);
      setActionError(message);
    } finally {
      setIsBusy(false);
    }
  }

  async function handleSendInvite(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!project) {
      return;
    }
    clearFeedback();

    if (!inviteEmail.trim()) {
      setInvitesError('Enter an email address to invite.');
      setActionError('Enter an email address to invite.');
      return;
    }

    setIsBusy(true);
    try {
      const created = await createInvite(accessToken, project.id, inviteEmail, inviteRole);
      setInviteEmail('');
      setActionMessage(`Invite sent to ${created.invitedEmail} as ${formatProjectRole(created.role)}.`);
      await refreshAll(project.role);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        onUnauthorized();
        return;
      }
      const message = err instanceof ApiError ? err.message : 'Could not send invite.';
      setInvitesError(message);
      setActionError(message);
    } finally {
      setIsBusy(false);
    }
  }

  async function handleRevokeInvite(inviteId: string) {
    if (!project) {
      return;
    }
    clearFeedback();
    setIsBusy(true);
    try {
      await revokeInvite(accessToken, project.id, inviteId);
      setActionMessage('Invite revoked.');
      await refreshAll(project.role);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        onUnauthorized();
        return;
      }
      const message = err instanceof ApiError ? err.message : 'Could not revoke invite.';
      setInvitesError(message);
      setActionError(message);
    } finally {
      setIsBusy(false);
    }
  }

  async function handleApproveRequest(requestId: string) {
    if (!project) {
      return;
    }
    const role = approvalRoles[requestId] ?? 'DEVELOPER';
    clearFeedback();
    setIsBusy(true);
    try {
      const result = await approveJoinRequest(accessToken, project.id, requestId, role);
      setActionMessage(
        result.status === 'CLOSED'
          ? 'User was already a member; request closed.'
          : `Approved ${result.userEmail} as ${formatProjectRole(role)}.`,
      );
      await refreshAll(project.role);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        onUnauthorized();
        return;
      }
      const message = err instanceof ApiError ? err.message : 'Could not approve join request.';
      setJoinRequestsError(message);
      setActionError(message);
    } finally {
      setIsBusy(false);
    }
  }

  async function handleRejectRequest(requestId: string) {
    if (!project) {
      return;
    }
    clearFeedback();
    setIsBusy(true);
    try {
      await rejectJoinRequest(accessToken, project.id, requestId);
      setActionMessage('Join request rejected.');
      await refreshAll(project.role);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        onUnauthorized();
        return;
      }
      const message = err instanceof ApiError ? err.message : 'Could not reject join request.';
      setJoinRequestsError(message);
      setActionError(message);
    } finally {
      setIsBusy(false);
    }
  }

  async function handleChangeMemberRole(memberId: string, newRole: ProjectRole) {
    if (!project) {
      return;
    }
    clearFeedback();
    setIsBusy(true);
    try {
      const updated = await changeMemberRole(accessToken, project.id, memberId, newRole);
      setActionMessage(`Updated ${updated.email} to ${formatProjectRole(updated.role)}.`);
      await refreshAll(project.role);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        onUnauthorized();
        return;
      }
      const message = err instanceof ApiError ? err.message : 'Could not update role.';
      setMembersError(message);
      setActionError(message);
    } finally {
      setIsBusy(false);
    }
  }

  async function handleRemoveMember(memberId: string, email: string) {
    if (!project) {
      return;
    }
    clearFeedback();
    setIsBusy(true);
    try {
      await removeMember(accessToken, project.id, memberId);
      setActionMessage(`Removed ${email} from the project.`);
      await refreshAll(project.role);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        onUnauthorized();
        return;
      }
      const message = err instanceof ApiError ? err.message : 'Could not remove member.';
      setMembersError(message);
      setActionError(message);
    } finally {
      setIsBusy(false);
    }
  }

  return (
    <section
      className="card dashboard-card project-details-wide"
      aria-labelledby="project-details-heading"
    >
      <div className="details-topbar">
        <button className="btn btn-secondary btn-sm" type="button" onClick={onBack}>
          ← Back to projects
        </button>
        <button className="btn btn-secondary btn-sm" type="button" onClick={onLogout}>
          Log out
        </button>
      </div>

      {isLoading ? (
        <div className="details-state" role="status">
          <p className="eyebrow">TrioEngineer · Project</p>
          <h1 id="project-details-heading">Loading project…</h1>
          <p className="subtitle">Fetching details from the server.</p>
        </div>
      ) : error ? (
        <div className="details-state">
          <p className="eyebrow">TrioEngineer · Project</p>
          <h1 id="project-details-heading">Unable to open project</h1>
          <div className="alert alert-error" role="alert">
            {error}
          </div>
          <div className="details-actions">
            {errorStatus !== 404 && (
              <button
                className="btn btn-primary"
                type="button"
                onClick={() => setReloadKey((prev) => prev + 1)}
              >
                Try again
              </button>
            )}
            <button className="btn btn-secondary" type="button" onClick={onBack}>
              Back to dashboard
            </button>
          </div>
        </div>
      ) : project ? (
        <>
          <header className="details-header">
            <div className="details-title-group">
              <p className="eyebrow">TrioEngineer · Project</p>
              <h1 id="project-details-heading">{project.name}</h1>
            </div>
            <span className={`role-badge role-${project.role.toLowerCase()}`}>
              {formatProjectRole(project.role)}
            </span>
          </header>

          {actionMessage && !actionError && (
            <div className="alert alert-success" role="status">
              {actionMessage}
            </div>
          )}
          {actionError && (
            <div className="alert alert-error" role="alert">
              {actionError}
            </div>
          )}

          <div className="profile-summary">
            <div className="detail-block">
              <span className="profile-label">Description</span>
              <p className={project.description ? 'detail-text' : 'detail-text muted'}>
                {project.description || 'No description provided.'}
              </p>
            </div>
            <div className="profile-row">
              <span className="profile-label">Created</span>
              <span className="profile-value">{formatDateTime(project.createdAt)}</span>
            </div>
            {isOwnerOrAdmin && project.joinCode && (
              <div className="profile-row">
                <span className="profile-label">Join code</span>
                <div className="join-code-actions">
                  <code className="twofa-manual-key">{project.joinCode}</code>
                  {isOwner && (
                    <button
                      className="btn btn-secondary btn-sm"
                      type="button"
                      onClick={() => {
                        void handleResetJoinCode();
                      }}
                      disabled={isBusy}
                    >
                      Reset code
                    </button>
                  )}
                </div>
              </div>
            )}
            {joinCodeError && (
              <div className="alert alert-error" role="alert">
                {joinCodeError}
              </div>
            )}
          </div>

          <div className="panel section-panel" aria-labelledby="members-heading">
            <div className="panel-header">
              <h2 id="members-heading">Members</h2>
              <span className="count-pill">{members.length}</span>
            </div>
            {membersError && (
              <div className="alert alert-error" role="alert">
                {membersError}
              </div>
            )}
            <ul className="item-stack">
              {members.map((member) => (
                <li key={member.memberId} className="item-row">
                  <div className="item-main">
                    <span className="item-title">{member.name}</span>
                    <span className="item-sub">{member.email}</span>
                  </div>
                  <div className="item-controls">
                    <span className={`role-badge role-${member.role.toLowerCase()}`}>
                      {formatProjectRole(member.role)}
                    </span>
                    {canManageMember(project.role, member.role) && (
                      <>
                        <select
                          aria-label={`Change role for ${member.email}`}
                          className="role-select"
                          value={member.role}
                          onChange={(event) => {
                            void handleChangeMemberRole(
                              member.memberId,
                              event.target.value as ProjectRole,
                            );
                          }}
                          disabled={isBusy}
                        >
                          {grantableRoles.map((r) => (
                            <option key={r} value={r}>
                              {formatProjectRole(r)}
                            </option>
                          ))}
                        </select>
                        <button
                          className="btn btn-secondary btn-sm"
                          type="button"
                          onClick={() => {
                            void handleRemoveMember(member.memberId, member.email);
                          }}
                          disabled={isBusy}
                        >
                          Remove
                        </button>
                      </>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          </div>

          {isOwnerOrAdmin && (
            <>
              <div className="dashboard-grid section-grid">
                <div className="panel" aria-labelledby="invites-heading">
                  <div className="panel-header">
                    <h2 id="invites-heading">Invites</h2>
                    <span className="count-pill">{invites.length}</span>
                  </div>

                  {invitesError && (
                    <div className="alert alert-error" role="alert">
                      {invitesError}
                    </div>
                  )}

                  <form className="auth-form invite-form" onSubmit={handleSendInvite} noValidate>
                    <div className="field">
                      <label htmlFor="invite-email">Email</label>
                      <input
                        id="invite-email"
                        type="email"
                        placeholder="teammate@example.com"
                        value={inviteEmail}
                        onChange={(event) => setInviteEmail(event.target.value)}
                        disabled={isBusy}
                      />
                    </div>
                    <div className="field">
                      <label htmlFor="invite-role">Role</label>
                      <select
                        id="invite-role"
                        className="role-select full-width"
                        value={inviteRole}
                        onChange={(event) =>
                          setInviteRole(event.target.value as ProjectRole)
                        }
                        disabled={isBusy}
                      >
                        {grantableRoles.map((r) => (
                          <option key={r} value={r}>
                            {formatProjectRole(r)}
                          </option>
                        ))}
                      </select>
                    </div>
                    <button
                      className="btn btn-primary btn-sm"
                      type="submit"
                      disabled={isBusy}
                    >
                      Send invite
                    </button>
                  </form>

                  {invites.length === 0 ? (
                    <p className="status-text">No invites sent yet.</p>
                  ) : (
                    <ul className="item-stack">
                      {invites.map((invite) => (
                        <li key={invite.id} className="item-row">
                          <div className="item-main">
                            <span className="item-title">{invite.invitedEmail}</span>
                            <span className="item-sub">
                              {formatProjectRole(invite.role)} · {invite.status}
                            </span>
                          </div>
                          {invite.status === 'PENDING' && (
                            <button
                              className="btn btn-secondary btn-sm"
                              type="button"
                              onClick={() => {
                                void handleRevokeInvite(invite.id);
                              }}
                              disabled={isBusy}
                            >
                              Revoke
                            </button>
                          )}
                        </li>
                      ))}
                    </ul>
                  )}
                </div>

                <div className="panel" aria-labelledby="join-requests-heading">
                  <div className="panel-header">
                    <h2 id="join-requests-heading">Join requests</h2>
                    <span className="count-pill">{joinRequests.length}</span>
                  </div>

                  {joinRequestsError && (
                    <div className="alert alert-error" role="alert">
                      {joinRequestsError}
                    </div>
                  )}

                  {joinRequests.length === 0 ? (
                    <p className="status-text">No join requests yet.</p>
                  ) : (
                    <ul className="item-stack">
                      {joinRequests.map((req) => (
                        <li key={req.id} className="item-row item-row-col">
                          <div className="item-main">
                            <span className="item-title">{req.userName}</span>
                            <span className="item-sub">
                              {req.userEmail} · {req.status}
                              {req.assignedRole ? ` (${formatProjectRole(req.assignedRole)})` : ''}
                            </span>
                          </div>
                          {req.status === 'PENDING' && (
                            <div className="item-controls">
                              <select
                                aria-label={`Role for ${req.userEmail}`}
                                className="role-select"
                                value={approvalRoles[req.id] ?? 'DEVELOPER'}
                                onChange={(event) =>
                                  setApprovalRoles((prev) => ({
                                    ...prev,
                                    [req.id]: event.target.value as ProjectRole,
                                  }))
                                }
                                disabled={isBusy}
                              >
                                {grantableRoles.map((r) => (
                                  <option key={r} value={r}>
                                    {formatProjectRole(r)}
                                  </option>
                                ))}
                              </select>
                              <button
                                className="btn btn-primary btn-sm"
                                type="button"
                                onClick={() => {
                                  void handleApproveRequest(req.id);
                                }}
                                disabled={isBusy}
                              >
                                Approve
                              </button>
                              <button
                                className="btn btn-secondary btn-sm"
                                type="button"
                                onClick={() => {
                                  void handleRejectRequest(req.id);
                                }}
                                disabled={isBusy}
                              >
                                Reject
                              </button>
                            </div>
                          )}
                        </li>
                      ))}
                    </ul>
                  )}
                </div>
              </div>

              <div className="panel section-panel" aria-labelledby="audit-heading">
                <div className="panel-header">
                  <h2 id="audit-heading">Audit log</h2>
                  {auditPage && (
                    <span className="count-pill">{auditPage.totalElements}</span>
                  )}
                </div>

                {!auditPage || auditPage.content.length === 0 ? (
                  <p className="status-text">No audit events recorded yet.</p>
                ) : (
                  <>
                    <ul className="item-stack">
                      {auditPage.content.map((entry) => (
                        <li key={entry.id} className="item-row item-row-col">
                          <div className="item-main">
                            <span className="item-title">
                              {entry.action} · {entry.targetLabel ?? entry.targetType}
                            </span>
                            <span className="item-sub">
                              By {entry.actorEmail} · {formatDateTime(entry.createdAt)}
                              {entry.details ? ` · ${entry.details}` : ''}
                            </span>
                          </div>
                        </li>
                      ))}
                    </ul>
                    <div className="pagination-row">
                      <button
                        className="btn btn-secondary btn-sm"
                        type="button"
                        onClick={() => setAuditPageNumber((p) => Math.max(0, p - 1))}
                        disabled={auditPage.first || isBusy}
                      >
                        Previous
                      </button>
                      <span className="item-sub">
                        Page {auditPage.number + 1} of {Math.max(1, auditPage.totalPages)}
                      </span>
                      <button
                        className="btn btn-secondary btn-sm"
                        type="button"
                        onClick={() => setAuditPageNumber((p) => p + 1)}
                        disabled={auditPage.last || isBusy}
                      >
                        Next
                      </button>
                    </div>
                  </>
                )}
              </div>
            </>
          )}
        </>
      ) : null}
    </section>
  );
}

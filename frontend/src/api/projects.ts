import { requestJson } from './auth.ts';

export type ProjectRole =
  | 'OWNER'
  | 'ADMIN'
  | 'DEVELOPER'
  | 'FREELANCER'
  | 'VIEWER';

export type InviteStatus = 'PENDING' | 'ACCEPTED' | 'DECLINED' | 'REVOKED';
export type JoinRequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'CLOSED';

export interface ProjectResponse {
  id: string;
  name: string;
  description: string | null;
  role: ProjectRole;
  createdBy: string;
  createdAt: string;
  joinCode?: string | null;
}

export interface JoinCodeResponse {
  joinCode: string;
  updatedAt: string;
}

export interface ProjectMemberResponse {
  memberId: string;
  userId: string;
  name: string;
  email: string;
  role: ProjectRole;
  joinedAt: string;
}

export interface InviteResponse {
  id: string;
  projectId: string;
  invitedEmail: string;
  role: ProjectRole;
  status: InviteStatus;
  invitedByEmail: string;
  expiresAt: string;
  createdAt: string;
}

export interface JoinRequestResponse {
  id: string;
  projectId: string;
  projectName: string;
  userId: string;
  userName: string;
  userEmail: string;
  status: JoinRequestStatus;
  assignedRole: ProjectRole | null;
  reviewedAt: string | null;
  createdAt: string;
}

export interface AuditLogResponse {
  id: string;
  actorId: string;
  actorEmail: string;
  action: string;
  targetType: string;
  targetId: string | null;
  targetLabel: string | null;
  details: string | null;
  createdAt: string;
}

export interface PageResponse<T> {
  content: T[];
  number: number;
  size: number;
  totalElements: number;
  totalPages: number;
  first: boolean;
  last: boolean;
}

const ROLE_LABELS: Record<ProjectRole, string> = {
  OWNER: 'Owner',
  ADMIN: 'Admin',
  DEVELOPER: 'Developer',
  FREELANCER: 'Freelancer',
  VIEWER: 'Viewer',
};

export function formatProjectRole(role: ProjectRole): string {
  return ROLE_LABELS[role] ?? role;
}

export function getGrantableRoles(myRole: ProjectRole): ProjectRole[] {
  if (myRole === 'OWNER') {
    return ['ADMIN', 'DEVELOPER', 'FREELANCER', 'VIEWER'];
  }
  if (myRole === 'ADMIN') {
    return ['ADMIN', 'DEVELOPER', 'FREELANCER', 'VIEWER'];
  }
  return [];
}

export function listProjects(
  accessToken: string,
  signal?: AbortSignal,
): Promise<ProjectResponse[]> {
  return requestJson<ProjectResponse[]>('/api/projects', {
    method: 'GET',
    headers: { Authorization: `Bearer ${accessToken}` },
    signal,
  });
}

export function createProject(
  accessToken: string,
  name: string,
  description: string,
): Promise<ProjectResponse> {
  const trimmedDescription = description.trim();
  return requestJson<ProjectResponse>('/api/projects', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify({
      name: name.trim(),
      description: trimmedDescription ? trimmedDescription : null,
    }),
  });
}

export function getProject(
  accessToken: string,
  projectId: string,
  signal?: AbortSignal,
): Promise<ProjectResponse> {
  return requestJson<ProjectResponse>(
    `/api/projects/${encodeURIComponent(projectId)}`,
    {
      method: 'GET',
      headers: { Authorization: `Bearer ${accessToken}` },
      signal,
    },
  );
}

export function resetJoinCode(
  accessToken: string,
  projectId: string,
): Promise<JoinCodeResponse> {
  return requestJson<JoinCodeResponse>(
    `/api/projects/${encodeURIComponent(projectId)}/join-code/reset`,
    {
      method: 'POST',
      headers: { Authorization: `Bearer ${accessToken}` },
    },
  );
}

export function listMembers(
  accessToken: string,
  projectId: string,
  signal?: AbortSignal,
): Promise<ProjectMemberResponse[]> {
  return requestJson<ProjectMemberResponse[]>(
    `/api/projects/${encodeURIComponent(projectId)}/members`,
    {
      method: 'GET',
      headers: { Authorization: `Bearer ${accessToken}` },
      signal,
    },
  );
}

export function changeMemberRole(
  accessToken: string,
  projectId: string,
  memberId: string,
  role: ProjectRole,
): Promise<ProjectMemberResponse> {
  return requestJson<ProjectMemberResponse>(
    `/api/projects/${encodeURIComponent(projectId)}/members/${encodeURIComponent(memberId)}/role`,
    {
      method: 'PATCH',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${accessToken}`,
      },
      body: JSON.stringify({ role }),
    },
  );
}

export function removeMember(
  accessToken: string,
  projectId: string,
  memberId: string,
): Promise<void> {
  return requestJson<void>(
    `/api/projects/${encodeURIComponent(projectId)}/members/${encodeURIComponent(memberId)}`,
    {
      method: 'DELETE',
      headers: { Authorization: `Bearer ${accessToken}` },
    },
  );
}

export function createInvite(
  accessToken: string,
  projectId: string,
  email: string,
  role: ProjectRole,
): Promise<InviteResponse> {
  return requestJson<InviteResponse>(
    `/api/projects/${encodeURIComponent(projectId)}/invites`,
    {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${accessToken}`,
      },
      body: JSON.stringify({ email: email.trim(), role }),
    },
  );
}

export function listInvites(
  accessToken: string,
  projectId: string,
  signal?: AbortSignal,
): Promise<InviteResponse[]> {
  return requestJson<InviteResponse[]>(
    `/api/projects/${encodeURIComponent(projectId)}/invites`,
    {
      method: 'GET',
      headers: { Authorization: `Bearer ${accessToken}` },
      signal,
    },
  );
}

export function revokeInvite(
  accessToken: string,
  projectId: string,
  inviteId: string,
): Promise<void> {
  return requestJson<void>(
    `/api/projects/${encodeURIComponent(projectId)}/invites/${encodeURIComponent(inviteId)}/revoke`,
    {
      method: 'POST',
      headers: { Authorization: `Bearer ${accessToken}` },
    },
  );
}

export function acceptInvite(
  accessToken: string,
  token: string,
): Promise<ProjectResponse> {
  return requestJson<ProjectResponse>('/api/invites/accept', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify({ token }),
  });
}

export function declineInvite(
  accessToken: string,
  token: string,
): Promise<void> {
  return requestJson<void>('/api/invites/decline', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify({ token }),
  });
}

export function submitJoinRequest(
  accessToken: string,
  joinCode: string,
): Promise<JoinRequestResponse> {
  return requestJson<JoinRequestResponse>('/api/projects/join-requests', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify({ joinCode: joinCode.trim() }),
  });
}

export function listJoinRequests(
  accessToken: string,
  projectId: string,
  signal?: AbortSignal,
): Promise<JoinRequestResponse[]> {
  return requestJson<JoinRequestResponse[]>(
    `/api/projects/${encodeURIComponent(projectId)}/join-requests`,
    {
      method: 'GET',
      headers: { Authorization: `Bearer ${accessToken}` },
      signal,
    },
  );
}

export function approveJoinRequest(
  accessToken: string,
  projectId: string,
  requestId: string,
  role: ProjectRole,
): Promise<JoinRequestResponse> {
  return requestJson<JoinRequestResponse>(
    `/api/projects/${encodeURIComponent(projectId)}/join-requests/${encodeURIComponent(requestId)}/approve`,
    {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${accessToken}`,
      },
      body: JSON.stringify({ role }),
    },
  );
}

export function rejectJoinRequest(
  accessToken: string,
  projectId: string,
  requestId: string,
): Promise<JoinRequestResponse> {
  return requestJson<JoinRequestResponse>(
    `/api/projects/${encodeURIComponent(projectId)}/join-requests/${encodeURIComponent(requestId)}/reject`,
    {
      method: 'POST',
      headers: { Authorization: `Bearer ${accessToken}` },
    },
  );
}

export function listAuditLogs(
  accessToken: string,
  projectId: string,
  page = 0,
  size = 10,
  signal?: AbortSignal,
): Promise<PageResponse<AuditLogResponse>> {
  return requestJson<PageResponse<AuditLogResponse>>(
    `/api/projects/${encodeURIComponent(projectId)}/audit-logs?page=${page}&size=${size}`,
    {
      method: 'GET',
      headers: { Authorization: `Bearer ${accessToken}` },
      signal,
    },
  );
}

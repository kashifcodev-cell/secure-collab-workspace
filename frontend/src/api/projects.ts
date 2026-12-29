import { requestJson } from './auth.ts';

export type ProjectRole =
  | 'OWNER'
  | 'ADMIN'
  | 'DEVELOPER'
  | 'FREELANCER'
  | 'VIEWER';

export interface ProjectResponse {
  id: string;
  name: string;
  description: string | null;
  role: ProjectRole;
  createdBy: string;
  createdAt: string;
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

export function listProjects(
  accessToken: string,
  signal?: AbortSignal,
): Promise<ProjectResponse[]> {
  return requestJson<ProjectResponse[]>('/api/projects', {
    method: 'GET',
    headers: {
      Authorization: `Bearer ${accessToken}`,
    },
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
      headers: {
        Authorization: `Bearer ${accessToken}`,
      },
      signal,
    },
  );
}

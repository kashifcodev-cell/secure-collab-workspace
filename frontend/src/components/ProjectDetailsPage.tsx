import { useEffect, useState } from 'react';
import { ApiError } from '../api/auth.ts';
import {
  formatProjectRole,
  getProject,
  type ProjectResponse,
} from '../api/projects.ts';

interface ProjectDetailsPageProps {
  accessToken: string;
  projectId: string;
  onBack: () => void;
  onUnauthorized: () => void;
  onLogout: () => void;
}

function formatCreatedDate(isoString: string): string {
  const date = new Date(isoString);
  if (Number.isNaN(date.getTime())) {
    return isoString;
  }
  return new Intl.DateTimeFormat(undefined, {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
  }).format(date);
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

  useEffect(() => {
    const controller = new AbortController();
    setIsLoading(true);
    setError(null);
    setErrorStatus(null);

    getProject(accessToken, projectId, controller.signal)
      .then((data) => {
        setProject(data);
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
  }, [accessToken, projectId, reloadKey, onUnauthorized]);

  return (
    <section
      className="card dashboard-card details-card"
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
              <p className="eyebrow">Project details</p>
              <h1 id="project-details-heading">{project.name}</h1>
            </div>
            <span className={`role-badge role-${project.role.toLowerCase()}`}>
              {formatProjectRole(project.role)}
            </span>
          </header>

          <div className="profile-summary">
            <div className="detail-block">
              <span className="profile-label">Description</span>
              <p className={project.description ? 'detail-text' : 'detail-text muted'}>
                {project.description || 'No description provided.'}
              </p>
            </div>
            <div className="profile-row">
              <span className="profile-label">Your role</span>
              <span className="profile-value">
                {formatProjectRole(project.role)}
              </span>
            </div>
            <div className="profile-row">
              <span className="profile-label">Created</span>
              <span className="profile-value">
                {formatCreatedDate(project.createdAt)}
              </span>
            </div>
            <div className="profile-row">
              <span className="profile-label">Project ID</span>
              <span className="profile-value mono">{project.id}</span>
            </div>
          </div>
        </>
      ) : null}
    </section>
  );
}

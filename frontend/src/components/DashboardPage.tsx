import { FormEvent, useEffect, useState } from 'react';
import { ApiError, type FieldErrors, type UserResponse } from '../api/auth.ts';
import {
  createProject,
  formatProjectRole,
  listProjects,
  type ProjectResponse,
} from '../api/projects.ts';
import { TwoFactorPanel } from './TwoFactorPanel.tsx';

interface DashboardPageProps {
  accessToken: string;
  user: UserResponse | null;
  isLoadingUser: boolean;
  userError: string | null;
  onRetryUser: () => void;
  onSelectProject: (projectId: string) => void;
  onUnauthorized: () => void;
  onLogout: () => void;
}

const MAX_PROJECT_NAME_LENGTH = 120;
const MAX_DESCRIPTION_LENGTH = 1000;

export function DashboardPage({
  accessToken,
  user,
  isLoadingUser,
  userError,
  onRetryUser,
  onSelectProject,
  onUnauthorized,
  onLogout,
}: DashboardPageProps) {
  const [projects, setProjects] = useState<ProjectResponse[]>([]);
  const [isLoadingProjects, setIsLoadingProjects] = useState(true);
  const [projectsError, setProjectsError] = useState<string | null>(null);
  const [projectsReloadKey, setProjectsReloadKey] = useState(0);

  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [formSuccess, setFormSuccess] = useState<string | null>(null);
  const [isCreating, setIsCreating] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    setIsLoadingProjects(true);
    setProjectsError(null);

    listProjects(accessToken, controller.signal)
      .then((data) => {
        setProjects(data);
      })
      .catch((err) => {
        if (err instanceof DOMException && err.name === 'AbortError') {
          return;
        }
        if (err instanceof ApiError && err.status === 401) {
          onUnauthorized();
          return;
        }
        setProjectsError(
          err instanceof ApiError
            ? err.message
            : 'Could not load your projects. Please try again.',
        );
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setIsLoadingProjects(false);
        }
      });

    return () => {
      controller.abort();
    };
  }, [accessToken, projectsReloadKey, onUnauthorized]);

  function validateProjectForm(): FieldErrors {
    const errors: FieldErrors = {};
    const trimmedName = name.trim();
    const trimmedDescription = description.trim();

    if (!trimmedName) {
      errors.name = 'Project name is required.';
    } else if (trimmedName.length > MAX_PROJECT_NAME_LENGTH) {
      errors.name = `Project name must be at most ${MAX_PROJECT_NAME_LENGTH} characters.`;
    }

    if (trimmedDescription.length > MAX_DESCRIPTION_LENGTH) {
      errors.description = `Description must be at most ${MAX_DESCRIPTION_LENGTH} characters.`;
    }

    return errors;
  }

  function clearFieldError(field: string) {
    if (fieldErrors[field]) {
      setFieldErrors((prev) => {
        const next = { ...prev };
        delete next[field];
        return next;
      });
    }
  }

  async function handleCreateProject(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFormError(null);
    setFormSuccess(null);

    const validationErrors = validateProjectForm();
    if (Object.keys(validationErrors).length > 0) {
      setFieldErrors(validationErrors);
      return;
    }

    setFieldErrors({});
    setIsCreating(true);

    try {
      const created = await createProject(accessToken, name, description);
      setProjects((prev) => [created, ...prev]);
      setName('');
      setDescription('');
      setFormSuccess(`Created "${created.name}".`);
      setProjectsError(null);
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.status === 401) {
          onUnauthorized();
          return;
        }
        if (err.status === 400 && Object.keys(err.fieldErrors).length > 0) {
          setFieldErrors(err.fieldErrors);
          setFormError('Please check the highlighted fields and try again.');
        } else {
          setFormError(err.message);
        }
      } else {
        setFormError('Could not create the project. Please try again.');
      }
    } finally {
      setIsCreating(false);
    }
  }

  return (
    <section
      className="card dashboard-card"
      aria-labelledby="dashboard-heading"
    >
      <header className="dashboard-header">
        <div>
          <p className="eyebrow">TrioEngineer</p>
          <h1 id="dashboard-heading">
            {isLoadingUser
              ? 'Loading dashboard…'
              : user
                ? `Welcome, ${user.name}`
                : 'Dashboard'}
          </h1>
          <p className="subtitle">
            {user
              ? `${user.email} · Manage your projects and roles.`
              : isLoadingUser
                ? 'Fetching your profile from the server.'
                : 'View your projects or create a new one.'}
          </p>
        </div>

        <button className="btn btn-secondary" type="button" onClick={onLogout}>
          Log out
        </button>
      </header>

      {!isLoadingUser && userError && (
        <div className="alert alert-error alert-with-action" role="alert">
          <span>{userError}</span>
          <button
            className="link-button"
            type="button"
            onClick={onRetryUser}
          >
            Try again
          </button>
        </div>
      )}

      <div className="dashboard-grid">
        <div className="panel" aria-labelledby="projects-heading">
          <div className="panel-header">
            <h2 id="projects-heading">My projects</h2>
            {!isLoadingProjects && !projectsError && (
              <span className="count-pill">{projects.length}</span>
            )}
          </div>

          {isLoadingProjects ? (
            <p className="status-text" role="status">
              Loading your projects…
            </p>
          ) : projectsError ? (
            <div className="alert alert-error" role="alert">
              <p className="alert-message">{projectsError}</p>
              <button
                className="btn btn-secondary btn-sm"
                type="button"
                onClick={() => setProjectsReloadKey((prev) => prev + 1)}
              >
                Retry
              </button>
            </div>
          ) : projects.length === 0 ? (
            <div className="empty-state">
              <p className="empty-title">No projects yet</p>
              <p className="empty-text">
                Create your first project using the form to get started.
              </p>
            </div>
          ) : (
            <ul className="project-list">
              {projects.map((project) => (
                <li key={project.id}>
                  <button
                    className="project-item"
                    type="button"
                    onClick={() => onSelectProject(project.id)}
                  >
                    <div className="project-item-main">
                      <span className="project-name">{project.name}</span>
                      {project.description && (
                        <span className="project-desc">
                          {project.description}
                        </span>
                      )}
                    </div>
                    <span
                      className={`role-badge role-${project.role.toLowerCase()}`}
                    >
                      {formatProjectRole(project.role)}
                    </span>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>

        <div className="panel" aria-labelledby="create-project-heading">
          <div className="panel-header">
            <h2 id="create-project-heading">Create project</h2>
          </div>

          {formSuccess && !formError && (
            <div className="alert alert-success" role="status">
              {formSuccess}
            </div>
          )}

          {formError && (
            <div className="alert alert-error" role="alert">
              {formError}
            </div>
          )}

          <form className="auth-form" onSubmit={handleCreateProject} noValidate>
            <div className="field">
              <label htmlFor="project-name">Name</label>
              <input
                id="project-name"
                name="name"
                type="text"
                placeholder="e.g. Capstone IDE"
                value={name}
                onChange={(event) => {
                  setName(event.target.value);
                  clearFieldError('name');
                  if (formSuccess) {
                    setFormSuccess(null);
                  }
                }}
                aria-invalid={Boolean(fieldErrors.name)}
                aria-describedby={
                  fieldErrors.name ? 'project-name-error' : undefined
                }
                disabled={isCreating}
              />
              {fieldErrors.name && (
                <p className="field-error" id="project-name-error">
                  {fieldErrors.name}
                </p>
              )}
            </div>

            <div className="field">
              <label htmlFor="project-description">
                Description <span className="optional-label">(optional)</span>
              </label>
              <textarea
                id="project-description"
                name="description"
                rows={4}
                placeholder="Short summary of what this project is about"
                value={description}
                onChange={(event) => {
                  setDescription(event.target.value);
                  clearFieldError('description');
                }}
                aria-invalid={Boolean(fieldErrors.description)}
                aria-describedby={
                  fieldErrors.description
                    ? 'project-description-error'
                    : 'project-description-hint'
                }
                disabled={isCreating}
              />
              {fieldErrors.description ? (
                <p className="field-error" id="project-description-error">
                  {fieldErrors.description}
                </p>
              ) : (
                <p className="field-hint" id="project-description-hint">
                  Up to 1,000 characters. You will become the project Owner.
                </p>
              )}
            </div>

            <button
              className="btn btn-primary"
              type="submit"
              disabled={isCreating}
            >
              {isCreating ? 'Creating project…' : 'Create project'}
            </button>
          </form>
        </div>
      </div>

      {user && (
        <TwoFactorPanel
          accessToken={accessToken}
          twoFactorEnabled={user.twoFactorEnabled}
          onStatusChanged={onRetryUser}
          onUnauthorized={onUnauthorized}
        />
      )}
    </section>
  );
}

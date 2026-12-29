import type { UserResponse } from '../api/auth.ts';

interface DashboardPageProps {
  user: UserResponse | null;
  isLoading: boolean;
  error: string | null;
  onRetry: () => void;
  onLogout: () => void;
}

export function DashboardPage({
  user,
  isLoading,
  error,
  onRetry,
  onLogout,
}: DashboardPageProps) {
  return (
    <section className="card dashboard-card" aria-labelledby="dashboard-heading">
      <div className="auth-header">
        <p className="eyebrow">Secure Collab Workspace</p>
        {isLoading ? (
          <>
            <h1 id="dashboard-heading">Loading dashboard…</h1>
            <p className="subtitle">Fetching your profile from the server.</p>
          </>
        ) : error ? (
          <>
            <h1 id="dashboard-heading">Dashboard</h1>
            <div className="alert alert-error" role="alert">
              {error}
            </div>
          </>
        ) : (
          <>
            <h1 id="dashboard-heading">Welcome, {user?.name ?? 'User'}</h1>
            <p className="subtitle">You are signed in to your workspace.</p>
          </>
        )}
      </div>

      {!isLoading && user && (
        <div className="profile-summary">
          <div className="profile-row">
            <span className="profile-label">Name</span>
            <span className="profile-value">{user.name}</span>
          </div>
          <div className="profile-row">
            <span className="profile-label">Email</span>
            <span className="profile-value">{user.email}</span>
          </div>
        </div>
      )}

      <div className="dashboard-actions">
        {!isLoading && error && (
          <button className="btn btn-primary" type="button" onClick={onRetry}>
            Try again
          </button>
        )}
        <button className="btn btn-secondary" type="button" onClick={onLogout}>
          Log out
        </button>
      </div>
    </section>
  );
}

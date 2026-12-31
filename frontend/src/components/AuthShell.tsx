import type { ReactNode } from 'react';

interface AuthShellProps {
  activeView: 'login' | 'register';
  heading: string;
  headingId: string;
  subtitle: string;
  banner?: ReactNode;
  footer?: ReactNode;
  onSelectLogin: () => void;
  onSelectRegister: () => void;
  children: ReactNode;
}

export function AuthShell({
  activeView,
  heading,
  headingId,
  subtitle,
  banner,
  footer,
  onSelectLogin,
  onSelectRegister,
  children,
}: AuthShellProps) {
  return (
    <div className="auth-shell">
      <div className="auth-backdrop" aria-hidden="true">
        <div className="auth-grid-overlay" />
        <div className="auth-glow auth-glow-primary" />
        <div className="auth-glow auth-glow-secondary" />
      </div>

      <header className="auth-topbar">
        <button
          className="brand"
          type="button"
          onClick={onSelectLogin}
          aria-label="TrioEngineer home"
        >
          <span className="brand-mark" aria-hidden="true">
            <svg
              width="20"
              height="20"
              viewBox="0 0 20 20"
              fill="none"
              xmlns="http://www.w3.org/2000/svg"
            >
              <rect x="2.5" y="3.5" width="15" height="2.6" rx="1.3" fill="currentColor" />
              <rect x="2.5" y="8.7" width="10.5" height="2.6" rx="1.3" fill="currentColor" opacity="0.82" />
              <rect x="2.5" y="13.9" width="6.5" height="2.6" rx="1.3" fill="#60a5fa" />
              <circle cx="15.2" cy="15.2" r="2" fill="#38bdf8" />
            </svg>
          </span>
          <span className="brand-name">TrioEngineer</span>
        </button>

        <nav className="topbar-nav" aria-label="Authentication navigation">
          <button
            className={`nav-btn nav-btn-ghost ${activeView === 'login' ? 'is-active' : ''}`}
            type="button"
            onClick={onSelectLogin}
            aria-current={activeView === 'login' ? 'page' : undefined}
          >
            Login
          </button>
          <button
            className={`nav-btn nav-btn-accent ${activeView === 'register' ? 'is-active' : ''}`}
            type="button"
            onClick={onSelectRegister}
            aria-current={activeView === 'register' ? 'page' : undefined}
          >
            Get started
          </button>
        </nav>
      </header>

      <main className="auth-stage">
        <section className="trio-card" aria-labelledby={headingId}>
          <div className="trio-card-header">
            <h1 id={headingId}>{heading}</h1>
            <p className="trio-subtitle">{subtitle}</p>
          </div>

          {banner}

          <div className="trio-columns">
            <div className="trio-col-form">{children}</div>

            <div className="trio-divider" role="separator" aria-label="or">
              <span>or</span>
            </div>

            <div className="trio-col-sso" aria-label="Single sign-on options">
              <p className="sso-heading">Single sign-on</p>

              <button
                className="sso-btn"
                type="button"
                disabled
                aria-disabled="true"
              >
                <span className="sso-btn-label">Continue with Google</span>
                <span className="coming-soon-badge">Coming soon</span>
              </button>

              <button
                className="sso-btn"
                type="button"
                disabled
                aria-disabled="true"
              >
                <span className="sso-btn-label">Continue with GitHub</span>
                <span className="coming-soon-badge">Coming soon</span>
              </button>

              <p className="sso-note">
                Social sign-in providers are planned for a future update.
              </p>
            </div>
          </div>

          {footer && <div className="trio-card-footer">{footer}</div>}
        </section>
      </main>
    </div>
  );
}

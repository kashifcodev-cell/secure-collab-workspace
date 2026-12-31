import { useCallback, useEffect, useRef, useState } from 'react';
import {
  ApiError,
  getCurrentUser,
  logoutSession,
  refreshSession,
  type UserResponse,
} from './api/auth.ts';
import { DashboardPage } from './components/DashboardPage.tsx';
import { LoginPage } from './components/LoginPage.tsx';
import { ProjectDetailsPage } from './components/ProjectDetailsPage.tsx';
import { RegisterPage } from './components/RegisterPage.tsx';

type View = 'login' | 'register' | 'dashboard';

function App() {
  // Access token is intentionally kept in React memory only (never localStorage).
  const [accessToken, setAccessToken] = useState<string | null>(null);
  const [isCheckingSession, setIsCheckingSession] = useState(true);
  const [view, setView] = useState<View>('login');
  const [user, setUser] = useState<UserResponse | null>(null);
  const [isLoadingUser, setIsLoadingUser] = useState(false);
  const [dashboardError, setDashboardError] = useState<string | null>(null);
  const [profileRequestKey, setProfileRequestKey] = useState(0);
  const [selectedProjectId, setSelectedProjectId] = useState<string | null>(null);
  const [loginNotice, setLoginNotice] = useState<string | null>(null);
  const [prefilledEmail, setPrefilledEmail] = useState('');
  const silentRefreshAttemptedRef = useRef(false);

  const clearClientSession = useCallback((notice: string | null) => {
    setAccessToken(null);
    setUser(null);
    setSelectedProjectId(null);
    setDashboardError(null);
    setLoginNotice(notice);
    setView('login');
  }, []);

  const handleUnauthorized = useCallback(() => {
    if (silentRefreshAttemptedRef.current) {
      silentRefreshAttemptedRef.current = false;
      clearClientSession('Your session expired. Please log in again.');
      return;
    }

    silentRefreshAttemptedRef.current = true;
    refreshSession()
      .then((session) => {
        silentRefreshAttemptedRef.current = false;
        setAccessToken(session.accessToken);
      })
      .catch(() => {
        silentRefreshAttemptedRef.current = false;
        clearClientSession('Your session expired. Please log in again.');
      });
  }, [clearClientSession]);

  // Restore session on page refresh using the HttpOnly refresh cookie.
  useEffect(() => {
    let active = true;

    refreshSession()
      .then((session) => {
        if (!active) {
          return;
        }
        setAccessToken(session.accessToken);
        setView('dashboard');
      })
      .catch(() => {
        if (!active) {
          return;
        }
        setView('login');
      })
      .finally(() => {
        if (active) {
          setIsCheckingSession(false);
        }
      });

    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    if (!accessToken) {
      return;
    }

    const controller = new AbortController();
    setIsLoadingUser(true);
    setDashboardError(null);

    getCurrentUser(accessToken, controller.signal)
      .then((currentUser) => {
        silentRefreshAttemptedRef.current = false;
        setUser(currentUser);
      })
      .catch((err) => {
        if (err instanceof DOMException && err.name === 'AbortError') {
          return;
        }
        if (err instanceof ApiError && err.status === 401) {
          handleUnauthorized();
          return;
        }
        setDashboardError(
          err instanceof ApiError
            ? err.message
            : 'Could not load your profile. Please try again.',
        );
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setIsLoadingUser(false);
        }
      });

    return () => {
      controller.abort();
    };
  }, [accessToken, profileRequestKey, handleUnauthorized]);

  function handleRegistered(email: string) {
    setPrefilledEmail(email);
    setLoginNotice('Account created successfully. Please log in.');
    setView('login');
  }

  function handleLoginSuccess(token: string) {
    silentRefreshAttemptedRef.current = false;
    setLoginNotice(null);
    setUser(null);
    setSelectedProjectId(null);
    setDashboardError(null);
    setAccessToken(token);
    setView('dashboard');
  }

  async function handleLogout() {
    silentRefreshAttemptedRef.current = false;
    try {
      await logoutSession();
    } catch {
      // Clear local session state even if the network request fails.
    } finally {
      clearClientSession(null);
    }
  }

  function handleSwitchToRegister() {
    setLoginNotice(null);
    setView('register');
  }

  function handleSwitchToLogin() {
    setLoginNotice(null);
    setView('login');
  }

  function handleRetryProfile() {
    setProfileRequestKey((prev) => prev + 1);
  }

  if (isCheckingSession) {
    return (
      <div className="auth-shell">
        <div className="auth-backdrop" aria-hidden="true">
          <div className="auth-grid-overlay" />
          <div className="auth-glow auth-glow-primary" />
          <div className="auth-glow auth-glow-secondary" />
        </div>
        <main className="auth-stage">
          <section className="trio-card session-loading-card" role="status">
            <h1 className="session-loading-title">TrioEngineer</h1>
            <p className="trio-subtitle">Restoring your session…</p>
          </section>
        </main>
      </div>
    );
  }

  if (view === 'register') {
    return (
      <RegisterPage
        onRegistered={handleRegistered}
        onSwitchToLogin={handleSwitchToLogin}
      />
    );
  }

  if (view === 'login') {
    return (
      <LoginPage
        key={`${prefilledEmail}-${loginNotice ?? ''}`}
        initialEmail={prefilledEmail}
        notice={loginNotice}
        onLoginSuccess={handleLoginSuccess}
        onSwitchToRegister={handleSwitchToRegister}
      />
    );
  }

  return (
    <main className="page">
      {accessToken && selectedProjectId && (
        <ProjectDetailsPage
          accessToken={accessToken}
          projectId={selectedProjectId}
          onBack={() => setSelectedProjectId(null)}
          onUnauthorized={handleUnauthorized}
          onLogout={() => {
            void handleLogout();
          }}
        />
      )}

      {accessToken && !selectedProjectId && (
        <DashboardPage
          accessToken={accessToken}
          user={user}
          isLoadingUser={isLoadingUser}
          userError={dashboardError}
          onRetryUser={handleRetryProfile}
          onSelectProject={(projectId) => setSelectedProjectId(projectId)}
          onUnauthorized={handleUnauthorized}
          onLogout={() => {
            void handleLogout();
          }}
        />
      )}
    </main>
  );
}

export default App;

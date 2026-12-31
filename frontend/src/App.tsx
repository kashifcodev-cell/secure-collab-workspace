import { useCallback, useEffect, useRef, useState } from 'react';
import {
  ApiError,
  getCurrentUser,
  logoutSession,
  refreshSession,
  type UserResponse,
  verifyEmail,
} from './api/auth.ts';
import { DashboardPage } from './components/DashboardPage.tsx';
import { LoginPage } from './components/LoginPage.tsx';
import { ProjectDetailsPage } from './components/ProjectDetailsPage.tsx';
import { RegisterPage } from './components/RegisterPage.tsx';
import { ResetPasswordPage } from './components/ResetPasswordPage.tsx';

type View = 'login' | 'register' | 'reset-password' | 'dashboard';

function App() {
  // Access token, inviteToken, and resetToken are kept in React memory only (never localStorage or URL).
  const [accessToken, setAccessToken] = useState<string | null>(null);
  const [pendingInviteToken, setPendingInviteToken] = useState<string | null>(null);
  const [pendingResetToken, setPendingResetToken] = useState<string | null>(null);
  const [registerNotice, setRegisterNotice] = useState<string | null>(null);
  const [isCheckingSession, setIsCheckingSession] = useState(true);
  const [view, setView] = useState<View>('login');
  const [user, setUser] = useState<UserResponse | null>(null);
  const [isLoadingUser, setIsLoadingUser] = useState(false);
  const [dashboardError, setDashboardError] = useState<string | null>(null);
  const [profileRequestKey, setProfileRequestKey] = useState(0);
  const [selectedProjectId, setSelectedProjectId] = useState<string | null>(null);
  const [loginNotice, setLoginNotice] = useState<string | null>(null);
  const [loginError, setLoginError] = useState<string | null>(null);
  const [allowResendOnLogin, setAllowResendOnLogin] = useState(false);
  const [prefilledEmail, setPrefilledEmail] = useState('');
  const silentRefreshAttemptedRef = useRef(false);

  const clearClientSession = useCallback((notice: string | null) => {
    setAccessToken(null);
    setUser(null);
    setSelectedProjectId(null);
    setDashboardError(null);
    setLoginError(null);
    setAllowResendOnLogin(false);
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
        if (session.accessToken) {
          setAccessToken(session.accessToken);
        }
      })
      .catch(() => {
        silentRefreshAttemptedRef.current = false;
        clearClientSession('Your session expired. Please log in again.');
      });
  }, [clearClientSession]);

  // Handle ?verifyToken=..., ?inviteToken=... (kept in memory only), or restore session.
  useEffect(() => {
    let active = true;
    const params = new URLSearchParams(window.location.search);
    const verifyToken = params.get('verifyToken');
    const inviteToken = params.get('inviteToken');
    const resetToken = params.get('resetToken');

    if (verifyToken || inviteToken || resetToken) {
      window.history.replaceState({}, '', window.location.pathname);
    }

    if (inviteToken) {
      setPendingInviteToken(inviteToken);
    }

    if (resetToken) {
      setPendingResetToken(resetToken);
      setView('reset-password');
      setIsCheckingSession(false);
      return () => {
        active = false;
      };
    }

    if (verifyToken) {
      verifyEmail(verifyToken)
        .then((res) => {
          if (!active) {
            return;
          }
          setLoginError(null);
          setAllowResendOnLogin(false);
          setLoginNotice(res.message);
          setView('login');
        })
        .catch((err) => {
          if (!active) {
            return;
          }
          setLoginNotice(null);
          setAllowResendOnLogin(true);
          setLoginError(
            err instanceof ApiError
              ? err.message
              : 'Could not verify your email. Please request a new verification link.',
          );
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
    }

    refreshSession()
      .then((session) => {
        if (!active) {
          return;
        }
        if (session.accessToken) {
          setAccessToken(session.accessToken);
          setView('dashboard');
        } else {
          if (inviteToken) {
            setLoginNotice(
              'Log in with your invited email to accept or decline the invite. New here? Register, verify your email, and open the invite link again.',
            );
          }
          setView('login');
        }
      })
      .catch(() => {
        if (!active) {
          return;
        }
        if (inviteToken) {
          setLoginNotice(
            'Log in with your invited email to accept or decline the invite. New here? Register, verify your email, and open the invite link again.',
          );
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
    setLoginError(null);
    setAllowResendOnLogin(true);
    setRegisterNotice(null);
    setLoginNotice(
      'Account created! Check your email for a verification link before logging in.',
    );
    setView('login');
  }

  function handleLoginSuccess(token: string) {
    silentRefreshAttemptedRef.current = false;
    setLoginNotice(null);
    setLoginError(null);
    setAllowResendOnLogin(false);
    setRegisterNotice(null);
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
      setPendingInviteToken(null);
      clearClientSession(null);
    }
  }

  function handleSwitchToRegister() {
    setLoginNotice(null);
    setLoginError(null);
    setAllowResendOnLogin(false);
    if (pendingInviteToken) {
      setPendingInviteToken(null);
      setRegisterNotice(
        'After registering and verifying your email, please open your project invite link again.',
      );
    } else {
      setRegisterNotice(null);
    }
    setView('register');
  }

  function handleSwitchToLogin() {
    setLoginNotice(null);
    setLoginError(null);
    setAllowResendOnLogin(false);
    setRegisterNotice(null);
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

  if (view === 'reset-password' && pendingResetToken) {
    return (
      <ResetPasswordPage
        resetToken={pendingResetToken}
        onResetSuccess={(message) => {
          setPendingResetToken(null);
          setLoginError(null);
          setAllowResendOnLogin(false);
          setLoginNotice(message);
          setView('login');
        }}
        onBackToLogin={() => {
          setPendingResetToken(null);
          handleSwitchToLogin();
        }}
        onSwitchToRegister={() => {
          setPendingResetToken(null);
          handleSwitchToRegister();
        }}
      />
    );
  }

  if (view === 'register') {
    return (
      <RegisterPage
        notice={registerNotice}
        onRegistered={handleRegistered}
        onSwitchToLogin={handleSwitchToLogin}
      />
    );
  }

  if (view === 'login') {
    return (
      <LoginPage
        key={`${prefilledEmail}-${loginNotice ?? ''}-${loginError ?? ''}`}
        initialEmail={prefilledEmail}
        notice={loginNotice}
        initialError={loginError}
        allowResendOnMount={allowResendOnLogin}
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
          pendingInviteToken={pendingInviteToken}
          onClearPendingInvite={() => setPendingInviteToken(null)}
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

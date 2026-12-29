import { useEffect, useState } from 'react';
import { ApiError, getCurrentUser, type UserResponse } from './api/auth.ts';
import { DashboardPage } from './components/DashboardPage.tsx';
import { LoginPage } from './components/LoginPage.tsx';
import { RegisterPage } from './components/RegisterPage.tsx';

type View = 'login' | 'register' | 'dashboard';

function App() {
  // Access token is intentionally kept in React memory only (never localStorage).
  const [accessToken, setAccessToken] = useState<string | null>(null);
  const [view, setView] = useState<View>('login');
  const [user, setUser] = useState<UserResponse | null>(null);
  const [isLoadingUser, setIsLoadingUser] = useState(false);
  const [dashboardError, setDashboardError] = useState<string | null>(null);
  const [profileRequestKey, setProfileRequestKey] = useState(0);
  const [loginNotice, setLoginNotice] = useState<string | null>(null);
  const [prefilledEmail, setPrefilledEmail] = useState('');

  useEffect(() => {
    if (!accessToken) {
      return;
    }

    const controller = new AbortController();
    setIsLoadingUser(true);
    setDashboardError(null);

    getCurrentUser(accessToken, controller.signal)
      .then((currentUser) => {
        setUser(currentUser);
      })
      .catch((err) => {
        if (err instanceof DOMException && err.name === 'AbortError') {
          return;
        }
        if (err instanceof ApiError && err.status === 401) {
          setAccessToken(null);
          setUser(null);
          setDashboardError(null);
          setLoginNotice('Your session expired. Please log in again.');
          setView('login');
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
  }, [accessToken, profileRequestKey]);

  function handleRegistered(email: string) {
    setPrefilledEmail(email);
    setLoginNotice('Account created successfully. Please log in.');
    setView('login');
  }

  function handleLoginSuccess(token: string) {
    setLoginNotice(null);
    setUser(null);
    setDashboardError(null);
    setAccessToken(token);
    setView('dashboard');
  }

  function handleLogout() {
    setAccessToken(null);
    setUser(null);
    setDashboardError(null);
    setLoginNotice(null);
    setView('login');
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

  return (
    <main className="page">
      {view === 'register' && (
        <RegisterPage
          onRegistered={handleRegistered}
          onSwitchToLogin={handleSwitchToLogin}
        />
      )}

      {view === 'login' && (
        <LoginPage
          key={`${prefilledEmail}-${loginNotice ?? ''}`}
          initialEmail={prefilledEmail}
          notice={loginNotice}
          onLoginSuccess={handleLoginSuccess}
          onSwitchToRegister={handleSwitchToRegister}
        />
      )}

      {view === 'dashboard' && accessToken && (
        <DashboardPage
          user={user}
          isLoading={isLoadingUser}
          error={dashboardError}
          onRetry={handleRetryProfile}
          onLogout={handleLogout}
        />
      )}
    </main>
  );
}

export default App;

import { FormEvent, useEffect, useState } from 'react';
import {
  ApiError,
  completeTwoFactorLogin,
  type FieldErrors,
  isValidEmail,
  loginUser,
  requestPasswordReset,
  resendVerificationEmail,
} from '../api/auth.ts';
import { AuthShell } from './AuthShell.tsx';

interface LoginPageProps {
  initialEmail?: string;
  notice?: string | null;
  initialError?: string | null;
  allowResendOnMount?: boolean;
  onLoginSuccess: (accessToken: string) => void;
  onSwitchToRegister: () => void;
}

const RESEND_COOLDOWN_SECONDS = 60;

export function LoginPage({
  initialEmail = '',
  notice = null,
  initialError = null,
  allowResendOnMount = false,
  onLoginSuccess,
  onSwitchToRegister,
}: LoginPageProps) {
  const [email, setEmail] = useState(initialEmail);
  const [password, setPassword] = useState('');
  const [isForgotMode, setIsForgotMode] = useState(false);
  const [challengeToken, setChallengeToken] = useState<string | null>(null);
  const [twoFactorCode, setTwoFactorCode] = useState('');
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(initialError);
  const [statusNotice, setStatusNotice] = useState<string | null>(notice);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [showResend, setShowResend] = useState(allowResendOnMount);
  const [isResending, setIsResending] = useState(false);
  const [resendCooldown, setResendCooldown] = useState(0);

  useEffect(() => {
    if (resendCooldown <= 0) {
      return;
    }

    const timer = window.setInterval(() => {
      setResendCooldown((prev) => (prev <= 1 ? 0 : prev - 1));
    }, 1000);

    return () => {
      window.clearInterval(timer);
    };
  }, [resendCooldown]);

  function validatePasswordStep(): FieldErrors {
    const errors: FieldErrors = {};
    const trimmedEmail = email.trim();

    if (!trimmedEmail) {
      errors.email = 'Email is required.';
    } else if (!isValidEmail(trimmedEmail)) {
      errors.email = 'Please enter a valid email address.';
    }

    if (!password.trim()) {
      errors.password = 'Password is required.';
    }

    return errors;
  }

  async function handlePasswordSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFormError(null);
    setStatusNotice(null);

    const validationErrors = validatePasswordStep();
    if (Object.keys(validationErrors).length > 0) {
      setFieldErrors(validationErrors);
      return;
    }

    setFieldErrors({});
    setIsSubmitting(true);

    try {
      const response = await loginUser(email.trim(), password);
      if (response.requiresTwoFactor && response.challengeToken) {
        setChallengeToken(response.challengeToken);
        setPassword('');
        setTwoFactorCode('');
        setStatusNotice(
          'Enter the 6-digit code from your authenticator app or a recovery code.',
        );
        return;
      }
      if (response.accessToken) {
        onLoginSuccess(response.accessToken);
      }
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.status === 400 && Object.keys(err.fieldErrors).length > 0) {
          setFieldErrors(err.fieldErrors);
          setFormError('Please check the highlighted fields and try again.');
        } else {
          if (err.status === 403 && err.code === 'EMAIL_NOT_VERIFIED') {
            setShowResend(true);
          }
          setFormError(err.message);
        }
      } else {
        setFormError('Unable to sign in. Please try again.');
      }
    } finally {
      setIsSubmitting(false);
    }
  }

  async function handleTwoFactorSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFormError(null);
    setStatusNotice(null);

    const trimmedCode = twoFactorCode.trim();
    if (!trimmedCode) {
      setFieldErrors({ code: 'Verification or recovery code is required.' });
      return;
    }

    if (!challengeToken) {
      setFormError('Your login challenge expired. Please log in again.');
      return;
    }

    setFieldErrors({});
    setIsSubmitting(true);

    try {
      const response = await completeTwoFactorLogin(challengeToken, trimmedCode);
      if (response.accessToken) {
        onLoginSuccess(response.accessToken);
      }
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.status === 400 && Object.keys(err.fieldErrors).length > 0) {
          setFieldErrors(err.fieldErrors);
          setFormError('Please enter a valid verification or recovery code.');
        } else {
          setFormError(err.message);
        }
      } else {
        setFormError('Unable to verify code. Please try again.');
      }
    } finally {
      setIsSubmitting(false);
    }
  }

  function handleBackToPassword() {
    setChallengeToken(null);
    setIsForgotMode(false);
    setTwoFactorCode('');
    setFieldErrors({});
    setFormError(null);
    setStatusNotice(null);
  }

  function handleOpenForgotPassword() {
    setIsForgotMode(true);
    setChallengeToken(null);
    setPassword('');
    setFieldErrors({});
    setFormError(null);
    setStatusNotice(null);
  }

  async function handleForgotSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFormError(null);
    setStatusNotice(null);

    const trimmedEmail = email.trim();
    if (!trimmedEmail || !isValidEmail(trimmedEmail)) {
      setFieldErrors({ email: 'Please enter a valid email address.' });
      return;
    }

    setFieldErrors({});
    setIsSubmitting(true);

    try {
      const response = await requestPasswordReset(trimmedEmail);
      setStatusNotice(response.message);
    } catch (err) {
      setFormError(
        err instanceof ApiError
          ? err.message
          : 'Could not request a password reset. Please try again.',
      );
    } finally {
      setIsSubmitting(false);
    }
  }

  async function handleResend() {
    const trimmedEmail = email.trim();
    if (!trimmedEmail || !isValidEmail(trimmedEmail)) {
      setFieldErrors((prev) => ({
        ...prev,
        email: 'Enter your email address above to resend the verification link.',
      }));
      return;
    }

    setFormError(null);
    setIsResending(true);

    try {
      const response = await resendVerificationEmail(trimmedEmail);
      setStatusNotice(response.message);
      setResendCooldown(RESEND_COOLDOWN_SECONDS);
    } catch (err) {
      if (err instanceof ApiError) {
        setFormError(err.message);
      } else {
        setFormError('Could not resend verification email. Please try again.');
      }
    } finally {
      setIsResending(false);
    }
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

  const resendAction = showResend && !challengeToken ? (
    <div className="resend-row">
      <button
        className="trio-link-btn resend-btn"
        type="button"
        onClick={() => {
          void handleResend();
        }}
        disabled={isResending || resendCooldown > 0}
      >
        {isResending
          ? 'Sending verification email…'
          : resendCooldown > 0
            ? `Resend available in ${resendCooldown}s`
            : 'Resend verification email'}
      </button>
    </div>
  ) : null;

  const banner = formError ? (
    <div className="alert alert-error trio-alert" role="alert">
      <p className="trio-alert-text">{formError}</p>
      {resendAction}
    </div>
  ) : statusNotice ? (
    <div className="alert alert-success trio-alert" role="status">
      <p className="trio-alert-text">{statusNotice}</p>
      {resendAction}
    </div>
  ) : null;

  return (
    <AuthShell
      activeView="login"
      heading={
        challengeToken
          ? 'Two-factor verification'
          : isForgotMode
            ? 'Reset your password'
            : 'Welcome back to TrioEngineer'
      }
      headingId="login-heading"
      subtitle="Build code together, securely."
      banner={banner}
      onSelectLogin={handleBackToPassword}
      onSelectRegister={onSwitchToRegister}
      footer={
        <p className="trio-switch">
          Don&apos;t have an account?{' '}
          <button
            className="trio-link-btn"
            type="button"
            onClick={onSwitchToRegister}
            disabled={isSubmitting}
          >
            Get started
          </button>
        </p>
      }
    >
      {challengeToken ? (
        <form
          className="auth-form trio-form"
          onSubmit={handleTwoFactorSubmit}
          noValidate
        >
          <div className="field">
            <label htmlFor="login-2fa-code">Authentication code</label>
            <input
              id="login-2fa-code"
              name="code"
              type="text"
              inputMode="text"
              autoComplete="one-time-code"
              placeholder="6-digit code or XXXX-XXXX-XXXX-XXXX"
              value={twoFactorCode}
              onChange={(event) => {
                setTwoFactorCode(event.target.value);
                clearFieldError('code');
              }}
              aria-invalid={Boolean(fieldErrors.code)}
              aria-describedby={
                fieldErrors.code ? 'login-2fa-error' : 'login-2fa-hint'
              }
              disabled={isSubmitting}
            />
            {fieldErrors.code ? (
              <p className="field-error" id="login-2fa-error">
                {fieldErrors.code}
              </p>
            ) : (
              <p className="field-hint" id="login-2fa-hint">
                Challenge expires in 5 minutes.
              </p>
            )}
          </div>

          <button
            className="btn trio-submit-btn"
            type="submit"
            disabled={isSubmitting}
          >
            {isSubmitting ? 'Verifying…' : 'Verify & log in'}
          </button>

          <button
            className="trio-link-btn twofa-back-btn"
            type="button"
            onClick={handleBackToPassword}
            disabled={isSubmitting}
          >
            ← Back to password
          </button>
        </form>
      ) : isForgotMode ? (
        <form
          className="auth-form trio-form"
          onSubmit={handleForgotSubmit}
          noValidate
        >
          <div className="field">
            <label htmlFor="forgot-email">Email</label>
            <input
              id="forgot-email"
              name="email"
              type="email"
              autoComplete="email"
              placeholder="you@example.com"
              value={email}
              onChange={(event) => {
                setEmail(event.target.value);
                clearFieldError('email');
              }}
              aria-invalid={Boolean(fieldErrors.email)}
              aria-describedby={fieldErrors.email ? 'forgot-email-error' : 'forgot-email-hint'}
              disabled={isSubmitting}
            />
            {fieldErrors.email ? (
              <p className="field-error" id="forgot-email-error">
                {fieldErrors.email}
              </p>
            ) : (
              <p className="field-hint" id="forgot-email-hint">
                We&apos;ll email a single-use reset link valid for 30 minutes.
              </p>
            )}
          </div>

          <button
            className="btn trio-submit-btn"
            type="submit"
            disabled={isSubmitting}
          >
            {isSubmitting ? 'Sending link…' : 'Send reset link'}
          </button>

          <button
            className="trio-link-btn twofa-back-btn"
            type="button"
            onClick={handleBackToPassword}
            disabled={isSubmitting}
          >
            ← Back to login
          </button>
        </form>
      ) : (
        <form
          className="auth-form trio-form"
          onSubmit={handlePasswordSubmit}
          noValidate
        >
          <div className="field">
            <label htmlFor="login-email">Email</label>
            <input
              id="login-email"
              name="email"
              type="email"
              autoComplete="email"
              placeholder="you@example.com"
              value={email}
              onChange={(event) => {
                setEmail(event.target.value);
                clearFieldError('email');
              }}
              aria-invalid={Boolean(fieldErrors.email)}
              aria-describedby={fieldErrors.email ? 'login-email-error' : undefined}
              disabled={isSubmitting}
            />
            {fieldErrors.email && (
              <p className="field-error" id="login-email-error">
                {fieldErrors.email}
              </p>
            )}
          </div>

          <div className="field">
            <div className="label-row">
              <label htmlFor="login-password">Password</label>
              <button
                className="trio-link-btn forgot-link-btn"
                type="button"
                onClick={handleOpenForgotPassword}
                disabled={isSubmitting}
              >
                Forgot password?
              </button>
            </div>
            <input
              id="login-password"
              name="password"
              type="password"
              autoComplete="current-password"
              placeholder="Enter your password"
              value={password}
              onChange={(event) => {
                setPassword(event.target.value);
                clearFieldError('password');
              }}
              aria-invalid={Boolean(fieldErrors.password)}
              aria-describedby={
                fieldErrors.password ? 'login-password-error' : undefined
              }
              disabled={isSubmitting}
            />
            {fieldErrors.password && (
              <p className="field-error" id="login-password-error">
                {fieldErrors.password}
              </p>
            )}
          </div>

          <button className="btn trio-submit-btn" type="submit" disabled={isSubmitting}>
            {isSubmitting ? 'Signing in…' : 'Log in'}
          </button>
        </form>
      )}
    </AuthShell>
  );
}

import { FormEvent, useEffect, useState } from 'react';
import {
  ApiError,
  type FieldErrors,
  isValidEmail,
  loginUser,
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

  function validate(): FieldErrors {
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

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFormError(null);
    setStatusNotice(null);

    const validationErrors = validate();
    if (Object.keys(validationErrors).length > 0) {
      setFieldErrors(validationErrors);
      return;
    }

    setFieldErrors({});
    setIsSubmitting(true);

    try {
      const response = await loginUser(email.trim(), password);
      onLoginSuccess(response.accessToken);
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

  const resendAction = showResend ? (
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
      heading="Welcome back to TrioEngineer"
      headingId="login-heading"
      subtitle="Build code together, securely."
      banner={banner}
      onSelectLogin={() => {}}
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
      <form className="auth-form trio-form" onSubmit={handleSubmit} noValidate>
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
              className="forgot-btn"
              type="button"
              disabled
              aria-disabled="true"
            >
              <span>Forgot password?</span>
              <span className="coming-soon-badge">Coming soon</span>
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
    </AuthShell>
  );
}

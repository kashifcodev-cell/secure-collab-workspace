import { FormEvent, useState } from 'react';
import {
  ApiError,
  FieldErrors,
  isValidEmail,
  loginUser,
} from '../api/auth.ts';

interface LoginPageProps {
  initialEmail?: string;
  notice?: string | null;
  onLoginSuccess: (accessToken: string) => void;
  onSwitchToRegister: () => void;
}

export function LoginPage({
  initialEmail = '',
  notice = null,
  onLoginSuccess,
  onSwitchToRegister,
}: LoginPageProps) {
  const [email, setEmail] = useState(initialEmail);
  const [password, setPassword] = useState('');
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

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
          setFormError(err.message);
        }
      } else {
        setFormError('Unable to sign in. Please try again.');
      }
    } finally {
      setIsSubmitting(false);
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

  return (
    <section className="card auth-card" aria-labelledby="login-heading">
      <div className="auth-header">
        <p className="eyebrow">Secure Collab Workspace</p>
        <h1 id="login-heading">Log in</h1>
        <p className="subtitle">Sign in to continue to your dashboard.</p>
      </div>

      {notice && !formError && (
        <div className="alert alert-success" role="status">
          {notice}
        </div>
      )}

      {formError && (
        <div className="alert alert-error" role="alert">
          {formError}
        </div>
      )}

      <form className="auth-form" onSubmit={handleSubmit} noValidate>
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
          <label htmlFor="login-password">Password</label>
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

        <button className="btn btn-primary" type="submit" disabled={isSubmitting}>
          {isSubmitting ? 'Signing in…' : 'Log in'}
        </button>
      </form>

      <p className="switch-auth">
        Don&apos;t have an account?{' '}
        <button
          className="link-button"
          type="button"
          onClick={onSwitchToRegister}
          disabled={isSubmitting}
        >
          Register
        </button>
      </p>
    </section>
  );
}

import { FormEvent, useState } from 'react';
import {
  ApiError,
  type FieldErrors,
  getUtf8ByteLength,
  resetPassword,
} from '../api/auth.ts';
import { AuthShell } from './AuthShell.tsx';

interface ResetPasswordPageProps {
  resetToken: string;
  onResetSuccess: (message: string) => void;
  onBackToLogin: () => void;
  onSwitchToRegister: () => void;
}

const MIN_PASSWORD_LENGTH = 8;
const MAX_PASSWORD_UTF8_BYTES = 72;

export function ResetPasswordPage({
  resetToken,
  onResetSuccess,
  onBackToLogin,
  onSwitchToRegister,
}: ResetPasswordPageProps) {
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  function validate(): FieldErrors {
    const errors: FieldErrors = {};

    if (!password.trim()) {
      errors.password = 'New password is required.';
    } else if (password.length < MIN_PASSWORD_LENGTH) {
      errors.password = `Password must be at least ${MIN_PASSWORD_LENGTH} characters.`;
    } else if (getUtf8ByteLength(password) > MAX_PASSWORD_UTF8_BYTES) {
      errors.password = `Password must be at most ${MAX_PASSWORD_UTF8_BYTES} bytes (UTF-8).`;
    }

    if (!confirmPassword) {
      errors.confirmPassword = 'Please confirm your new password.';
    } else if (password !== confirmPassword) {
      errors.confirmPassword = 'Passwords do not match.';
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
      const response = await resetPassword(resetToken, password);
      onResetSuccess(response.message);
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.status === 400 && Object.keys(err.fieldErrors).length > 0) {
          setFieldErrors(err.fieldErrors);
          setFormError('Please check the highlighted fields and try again.');
        } else {
          setFormError(err.message);
        }
      } else {
        setFormError('Unable to reset your password. Please try again.');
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

  const banner = formError ? (
    <div className="alert alert-error trio-alert" role="alert">
      <p className="trio-alert-text">{formError}</p>
    </div>
  ) : null;

  return (
    <AuthShell
      activeView="login"
      heading="Set a new password"
      headingId="reset-password-heading"
      subtitle="Build code together, securely."
      banner={banner}
      onSelectLogin={onBackToLogin}
      onSelectRegister={onSwitchToRegister}
      footer={
        <p className="trio-switch">
          Remembered your password?{' '}
          <button
            className="trio-link-btn"
            type="button"
            onClick={onBackToLogin}
            disabled={isSubmitting}
          >
            Back to login
          </button>
        </p>
      }
    >
      <form className="auth-form trio-form" onSubmit={handleSubmit} noValidate>
        <div className="field">
          <label htmlFor="reset-new-password">New password</label>
          <input
            id="reset-new-password"
            name="password"
            type="password"
            autoComplete="new-password"
            placeholder="At least 8 characters"
            value={password}
            onChange={(event) => {
              setPassword(event.target.value);
              clearFieldError('password');
            }}
            aria-invalid={Boolean(fieldErrors.password)}
            aria-describedby={
              fieldErrors.password ? 'reset-password-error' : 'reset-password-hint'
            }
            disabled={isSubmitting}
          />
          {fieldErrors.password ? (
            <p className="field-error" id="reset-password-error">
              {fieldErrors.password}
            </p>
          ) : (
            <p className="field-hint" id="reset-password-hint">
              Minimum 8 characters (up to 72 bytes UTF-8).
            </p>
          )}
        </div>

        <div className="field">
          <label htmlFor="reset-confirm-password">Confirm new password</label>
          <input
            id="reset-confirm-password"
            name="confirmPassword"
            type="password"
            autoComplete="new-password"
            placeholder="Re-enter your new password"
            value={confirmPassword}
            onChange={(event) => {
              setConfirmPassword(event.target.value);
              clearFieldError('confirmPassword');
            }}
            aria-invalid={Boolean(fieldErrors.confirmPassword)}
            aria-describedby={
              fieldErrors.confirmPassword ? 'reset-confirm-error' : undefined
            }
            disabled={isSubmitting}
          />
          {fieldErrors.confirmPassword && (
            <p className="field-error" id="reset-confirm-error">
              {fieldErrors.confirmPassword}
            </p>
          )}
        </div>

        <button className="btn trio-submit-btn" type="submit" disabled={isSubmitting}>
          {isSubmitting ? 'Updating password…' : 'Reset password'}
        </button>
      </form>
    </AuthShell>
  );
}

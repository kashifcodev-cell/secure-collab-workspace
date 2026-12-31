import { FormEvent, useState } from 'react';
import {
  ApiError,
  type FieldErrors,
  getUtf8ByteLength,
  isValidEmail,
  registerUser,
} from '../api/auth.ts';
import { AuthShell } from './AuthShell.tsx';

interface RegisterPageProps {
  notice?: string | null;
  onRegistered: (email: string) => void;
  onSwitchToLogin: () => void;
}

const MAX_NAME_LENGTH = 100;
const MAX_EMAIL_LENGTH = 255;
const MIN_PASSWORD_LENGTH = 8;
const MAX_PASSWORD_UTF8_BYTES = 72;

export function RegisterPage({
  notice = null,
  onRegistered,
  onSwitchToLogin,
}: RegisterPageProps) {
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  function validate(): FieldErrors {
    const errors: FieldErrors = {};
    const trimmedName = name.trim();
    const trimmedEmail = email.trim();

    if (!trimmedName) {
      errors.name = 'Name is required.';
    } else if (trimmedName.length > MAX_NAME_LENGTH) {
      errors.name = `Name must be at most ${MAX_NAME_LENGTH} characters.`;
    }

    if (!trimmedEmail) {
      errors.email = 'Email is required.';
    } else if (!isValidEmail(trimmedEmail)) {
      errors.email = 'Please enter a valid email address.';
    } else if (trimmedEmail.length > MAX_EMAIL_LENGTH) {
      errors.email = `Email must be at most ${MAX_EMAIL_LENGTH} characters.`;
    }

    if (!password.trim()) {
      errors.password = 'Password is required.';
    } else if (password.length < MIN_PASSWORD_LENGTH) {
      errors.password = `Password must be at least ${MIN_PASSWORD_LENGTH} characters.`;
    } else if (getUtf8ByteLength(password) > MAX_PASSWORD_UTF8_BYTES) {
      errors.password = `Password must be at most ${MAX_PASSWORD_UTF8_BYTES} bytes (UTF-8).`;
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
      const registered = await registerUser(name.trim(), email.trim(), password);
      onRegistered(registered.email);
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.status === 400 && Object.keys(err.fieldErrors).length > 0) {
          setFieldErrors(err.fieldErrors);
          setFormError('Please check the highlighted fields and try again.');
        } else {
          setFormError(err.message);
        }
      } else {
        setFormError('Unable to create your account. Please try again.');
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
      {formError}
    </div>
  ) : notice ? (
    <div className="alert alert-success trio-alert" role="status">
      {notice}
    </div>
  ) : null;

  return (
    <AuthShell
      activeView="register"
      heading="Join TrioEngineer"
      headingId="register-heading"
      subtitle="Build code together, securely."
      banner={banner}
      onSelectLogin={onSwitchToLogin}
      onSelectRegister={() => {}}
      footer={
        <p className="trio-switch">
          Already have an account?{' '}
          <button
            className="trio-link-btn"
            type="button"
            onClick={onSwitchToLogin}
            disabled={isSubmitting}
          >
            Log in
          </button>
        </p>
      }
    >
      <form className="auth-form trio-form" onSubmit={handleSubmit} noValidate>
        <div className="field">
          <label htmlFor="register-name">Name</label>
          <input
            id="register-name"
            name="name"
            type="text"
            autoComplete="name"
            placeholder="Your full name"
            value={name}
            onChange={(event) => {
              setName(event.target.value);
              clearFieldError('name');
            }}
            aria-invalid={Boolean(fieldErrors.name)}
            aria-describedby={fieldErrors.name ? 'register-name-error' : undefined}
            disabled={isSubmitting}
          />
          {fieldErrors.name && (
            <p className="field-error" id="register-name-error">
              {fieldErrors.name}
            </p>
          )}
        </div>

        <div className="field">
          <label htmlFor="register-email">Email</label>
          <input
            id="register-email"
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
            aria-describedby={fieldErrors.email ? 'register-email-error' : undefined}
            disabled={isSubmitting}
          />
          {fieldErrors.email && (
            <p className="field-error" id="register-email-error">
              {fieldErrors.email}
            </p>
          )}
        </div>

        <div className="field">
          <label htmlFor="register-password">Password</label>
          <input
            id="register-password"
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
              fieldErrors.password ? 'register-password-error' : 'register-password-hint'
            }
            disabled={isSubmitting}
          />
          {fieldErrors.password ? (
            <p className="field-error" id="register-password-error">
              {fieldErrors.password}
            </p>
          ) : (
            <p className="field-hint" id="register-password-hint">
              Minimum 8 characters (up to 72 bytes UTF-8).
            </p>
          )}
        </div>

        <button className="btn trio-submit-btn" type="submit" disabled={isSubmitting}>
          {isSubmitting ? 'Creating account…' : 'Create account'}
        </button>
      </form>
    </AuthShell>
  );
}

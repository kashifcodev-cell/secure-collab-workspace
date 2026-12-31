import { FormEvent, useState } from 'react';
import {
  ApiError,
  disableTwoFactor,
  enableTwoFactor,
  setupTwoFactor,
  type TotpSetupResponse,
} from '../api/auth.ts';

interface TwoFactorPanelProps {
  accessToken: string;
  twoFactorEnabled: boolean;
  onStatusChanged: () => void;
  onUnauthorized: () => void;
}

type PanelMode = 'idle' | 'setup-password' | 'setup-verify' | 'recovery-codes' | 'disable';

export function TwoFactorPanel({
  accessToken,
  twoFactorEnabled,
  onStatusChanged,
  onUnauthorized,
}: TwoFactorPanelProps) {
  const [mode, setMode] = useState<PanelMode>('idle');
  const [password, setPassword] = useState('');
  const [code, setCode] = useState('');
  const [setupData, setSetupData] = useState<TotpSetupResponse | null>(null);
  const [recoveryCodes, setRecoveryCodes] = useState<string[]>([]);
  const [copied, setCopied] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  function resetForms() {
    setPassword('');
    setCode('');
    setError(null);
    setCopied(false);
  }

  async function handleStartSetup(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(null);
    setNotice(null);

    if (!password.trim()) {
      setError('Current password is required.');
      return;
    }

    setIsSubmitting(true);
    try {
      const data = await setupTwoFactor(accessToken, password);
      setSetupData(data);
      setPassword('');
      setCode('');
      setMode('setup-verify');
    } catch (err) {
      if (err instanceof ApiError && err.status === 401 && !err.message.toLowerCase().includes('password')) {
        onUnauthorized();
        return;
      }
      setError(err instanceof ApiError ? err.message : 'Could not start 2FA setup.');
    } finally {
      setIsSubmitting(false);
    }
  }

  async function handleEnable(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(null);

    const trimmed = code.trim();
    if (!/^\d{6}$/.test(trimmed)) {
      setError('Enter the 6-digit code from your authenticator app.');
      return;
    }

    setIsSubmitting(true);
    try {
      const response = await enableTwoFactor(accessToken, trimmed);
      setRecoveryCodes(response.recoveryCodes);
      setSetupData(null);
      setCode('');
      setMode('recovery-codes');
      onStatusChanged();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not enable 2FA.');
    } finally {
      setIsSubmitting(false);
    }
  }

  async function handleDisable(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(null);
    setNotice(null);

    if (!password.trim()) {
      setError('Current password is required.');
      return;
    }
    if (!code.trim()) {
      setError('Enter a 6-digit code or a recovery code.');
      return;
    }

    setIsSubmitting(true);
    try {
      await disableTwoFactor(accessToken, password, code.trim());
      resetForms();
      setMode('idle');
      setNotice('Two-factor authentication has been disabled.');
      onStatusChanged();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not disable 2FA.');
    } finally {
      setIsSubmitting(false);
    }
  }

  async function handleCopyCodes() {
    try {
      await navigator.clipboard.writeText(recoveryCodes.join('\n'));
      setCopied(true);
    } catch {
      setCopied(false);
    }
  }

  function handleDoneRecoveryCodes() {
    setRecoveryCodes([]);
    setMode('idle');
    setNotice('Two-factor authentication is now enabled.');
  }

  return (
    <div className="panel twofa-panel" aria-labelledby="twofa-heading">
      <div className="panel-header">
        <div>
          <h2 id="twofa-heading">Two-factor authentication (2FA)</h2>
          <p className="field-hint">
            Protect your account with an authenticator app and one-time recovery codes.
          </p>
        </div>
        <span className={`role-badge ${twoFactorEnabled ? 'role-developer' : 'role-viewer'}`}>
          {twoFactorEnabled ? 'Enabled' : 'Not enabled'}
        </span>
      </div>

      {notice && !error && (
        <div className="alert alert-success" role="status">
          {notice}
        </div>
      )}

      {error && (
        <div className="alert alert-error" role="alert">
          {error}
        </div>
      )}

      {mode === 'idle' && !twoFactorEnabled && (
        <button
          className="btn btn-primary btn-sm twofa-action-btn"
          type="button"
          onClick={() => {
            resetForms();
            setNotice(null);
            setMode('setup-password');
          }}
        >
          Enable 2FA
        </button>
      )}

      {mode === 'idle' && twoFactorEnabled && (
        <button
          className="btn btn-secondary btn-sm"
          type="button"
          onClick={() => {
            resetForms();
            setNotice(null);
            setMode('disable');
          }}
        >
          Disable 2FA
        </button>
      )}

      {mode === 'setup-password' && (
        <form className="auth-form" onSubmit={handleStartSetup} noValidate>
          <div className="field">
            <label htmlFor="twofa-setup-password">Confirm current password</label>
            <input
              id="twofa-setup-password"
              type="password"
              autoComplete="current-password"
              placeholder="Enter your current password"
              value={password}
              onChange={(event) => setPassword(event.target.value)}
              disabled={isSubmitting}
            />
          </div>
          <div className="twofa-btn-row">
            <button className="btn btn-primary btn-sm" type="submit" disabled={isSubmitting}>
              {isSubmitting ? 'Generating key…' : 'Continue'}
            </button>
            <button
              className="btn btn-secondary btn-sm"
              type="button"
              onClick={() => {
                resetForms();
                setMode('idle');
              }}
              disabled={isSubmitting}
            >
              Cancel
            </button>
          </div>
        </form>
      )}

      {mode === 'setup-verify' && setupData && (
        <div className="twofa-setup-box">
          <div className="twofa-qr-wrap">
            <img
              className="twofa-qr"
              src={setupData.qrCodeDataUrl}
              alt="Scan this QR code with your authenticator app"
              width={180}
              height={180}
            />
          </div>

          <div className="twofa-manual-box">
            <span className="profile-label">Manual setup key</span>
            <code className="twofa-manual-key">{setupData.manualKey}</code>
          </div>

          <form className="auth-form" onSubmit={handleEnable} noValidate>
            <div className="field">
              <label htmlFor="twofa-enable-code">6-digit verification code</label>
              <input
                id="twofa-enable-code"
                type="text"
                inputMode="numeric"
                autoComplete="one-time-code"
                placeholder="123456"
                value={code}
                onChange={(event) => setCode(event.target.value)}
                disabled={isSubmitting}
              />
            </div>
            <div className="twofa-btn-row">
              <button className="btn btn-primary btn-sm" type="submit" disabled={isSubmitting}>
                {isSubmitting ? 'Enabling…' : 'Verify & enable 2FA'}
              </button>
              <button
                className="btn btn-secondary btn-sm"
                type="button"
                onClick={() => {
                  setSetupData(null);
                  resetForms();
                  setMode('idle');
                }}
                disabled={isSubmitting}
              >
                Cancel
              </button>
            </div>
          </form>
        </div>
      )}

      {mode === 'recovery-codes' && (
        <div className="twofa-recovery-box">
          <div className="alert alert-error" role="status">
            Save these 10 one-time recovery codes now. They will not be shown again.
          </div>
          <ul className="recovery-grid">
            {recoveryCodes.map((rc) => (
              <li key={rc} className="recovery-code-item">
                <code>{rc}</code>
              </li>
            ))}
          </ul>
          <div className="twofa-btn-row">
            <button
              className="btn btn-secondary btn-sm"
              type="button"
              onClick={() => {
                void handleCopyCodes();
              }}
            >
              {copied ? 'Copied!' : 'Copy all codes'}
            </button>
            <button
              className="btn btn-primary btn-sm"
              type="button"
              onClick={handleDoneRecoveryCodes}
            >
              I have saved these codes
            </button>
          </div>
        </div>
      )}

      {mode === 'disable' && (
        <form className="auth-form" onSubmit={handleDisable} noValidate>
          <div className="field">
            <label htmlFor="twofa-disable-password">Current password</label>
            <input
              id="twofa-disable-password"
              type="password"
              autoComplete="current-password"
              placeholder="Enter your current password"
              value={password}
              onChange={(event) => setPassword(event.target.value)}
              disabled={isSubmitting}
            />
          </div>
          <div className="field">
            <label htmlFor="twofa-disable-code">6-digit code or recovery code</label>
            <input
              id="twofa-disable-code"
              type="text"
              autoComplete="one-time-code"
              placeholder="123456 or XXXX-XXXX-XXXX-XXXX"
              value={code}
              onChange={(event) => setCode(event.target.value)}
              disabled={isSubmitting}
            />
          </div>
          <div className="twofa-btn-row">
            <button className="btn btn-primary btn-sm" type="submit" disabled={isSubmitting}>
              {isSubmitting ? 'Disabling…' : 'Confirm disable 2FA'}
            </button>
            <button
              className="btn btn-secondary btn-sm"
              type="button"
              onClick={() => {
                resetForms();
                setMode('idle');
              }}
              disabled={isSubmitting}
            >
              Cancel
            </button>
          </div>
        </form>
      )}
    </div>
  );
}

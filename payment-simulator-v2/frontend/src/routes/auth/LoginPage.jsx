import React, { useRef, useState } from 'react';
import { Navigate } from 'react-router';
import { useSession } from '../../shared/auth/SessionContext.jsx';
import { useI18n } from '../../shared/preferences/UiPreferences.jsx';
import { PreferenceButtons } from '../../shared/components/PreferenceButtons.jsx';
import { Icon } from '../../shared/components/Icon.jsx';
import {
  Field,
  PasswordField,
  ErrorNotice,
  validatePassword,
  focusInvalid
} from '../../shared/components/Form.jsx';
export function LoginPage() {
  const { user, login, startupError } = useSession();
  const { t } = useI18n();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [errors, setErrors] = useState({});
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);
  const pending = useRef(false);
  if (user) return <Navigate to="/pos" replace />;
  async function submit(event) {
    event.preventDefault();
    if (pending.current) return;
    const validation = {};
    if (!/^[A-Za-z0-9._-]{3,50}$/.test(username.trim())) validation.username = 'invalidUsername';
    const invalidPassword = validatePassword(password);
    if (invalidPassword) validation.password = invalidPassword;
    setErrors(validation);
    setError(null);
    if (Object.keys(validation).length) {
      focusInvalid(event.currentTarget);
      return;
    }
    pending.current = true;
    setBusy(true);
    try {
      await login(username, password);
      setPassword('');
    } catch (failure) {
      setError(failure);
    } finally {
      pending.current = false;
      setBusy(false);
    }
  }
  return (
    <main className="login-page">
      <div className="login-preferences">
        <PreferenceButtons />
      </div>
      <section className="login-card">
        <div className="brand">
          <span className="brand-mark">
            <Icon name="brand" size={24} />
          </span>
          <span>Web POS</span>
        </div>
        <h1>{t('login')}</h1>
        <form onSubmit={submit} noValidate>
          <Field
            name="username"
            label={t('username')}
            value={username}
            onChange={(e) => setUsername(e.target.value)}
            autoComplete="username"
            autoCapitalize="none"
            spellCheck={false}
            error={errors.username}
          />
          <PasswordField
            name="password"
            label={t('password')}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            autoComplete="current-password"
            error={errors.password}
          />
          <ErrorNotice error={error || startupError} />
          <button type="submit" className="button primary login-submit" disabled={busy}>
            {busy ? t('loggingIn') : t('login')}
          </button>
        </form>
        <p className="login-help">{t('loginHint')}</p>
      </section>
    </main>
  );
}

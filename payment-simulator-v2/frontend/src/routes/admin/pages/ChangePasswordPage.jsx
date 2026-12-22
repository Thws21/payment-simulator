import React, { useRef, useState } from 'react';
import { useSession } from '../../../shared/auth/SessionContext.jsx';
import { useI18n } from '../../../shared/preferences/UiPreferences.jsx';
import {
  PasswordField,
  ErrorNotice,
  validatePassword,
  focusInvalid
} from '../../../shared/components/Form.jsx';

export function ChangePasswordPage() {
  const { changePassword } = useSession();
  const { t } = useI18n();
  const [currentPassword, setCurrent] = useState('');
  const [newPassword, setNew] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [errors, setErrors] = useState({});
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);
  const pending = useRef(false);
  async function submit(event) {
    event.preventDefault();
    if (pending.current) return;
    const validation = {
      currentPassword: validatePassword(currentPassword),
      newPassword: validatePassword(newPassword),
      confirmation: confirmation === newPassword ? null : 'passwordMismatch'
    };
    setErrors(validation);
    setError(null);
    if (Object.values(validation).some(Boolean)) {
      focusInvalid(event.currentTarget);
      return;
    }
    pending.current = true;
    setBusy(true);
    try {
      await changePassword(currentPassword, newPassword);
    } catch (failure) {
      setError(failure);
    } finally {
      pending.current = false;
      setBusy(false);
      setCurrent('');
      setNew('');
      setConfirmation('');
    }
  }
  return (
    <section>
      <div className="page-heading">
        <h1>{t('changePassword')}</h1>
        <p>{t('changePasswordHint')}</p>
      </div>
      <form className="data-panel" style={{ maxWidth: 560, padding: 28 }} onSubmit={submit} noValidate>
        <ErrorNotice error={error} />
        <PasswordField
          label={t('currentPassword')}
          value={currentPassword}
          onChange={(e) => setCurrent(e.target.value)}
          autoComplete="current-password"
          maxLength={128}
          error={errors.currentPassword}
          disabled={busy}
        />
        <PasswordField
          label={t('newPassword')}
          value={newPassword}
          onChange={(e) => setNew(e.target.value)}
          autoComplete="new-password"
          maxLength={128}
          error={errors.newPassword}
          disabled={busy}
        />
        <PasswordField
          label={t('confirmPassword')}
          value={confirmation}
          onChange={(e) => setConfirmation(e.target.value)}
          autoComplete="new-password"
          maxLength={128}
          error={errors.confirmation}
          disabled={busy}
        />
        <p className="field-hint">{t('passwordHint')}</p>
        <button className="button primary" type="submit" disabled={busy}>
          {t(busy ? 'saving' : 'changePassword')}
        </button>
      </form>
    </section>
  );
}

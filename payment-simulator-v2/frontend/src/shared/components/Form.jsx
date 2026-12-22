import React, { useId, useState } from 'react';
import { useI18n } from '../preferences/UiPreferences.jsx';
import { Icon } from './Icon.jsx';
export function Field({ label, error, hint, children, ...input }) {
  const id = useId(); const { t } = useI18n(); const message = error ? t(error) : null;
  return <div className="field"><label htmlFor={id}>{label}</label>{children ? React.cloneElement(children, { id, 'aria-invalid': !!error, 'aria-describedby': error || hint ? id + '-help' : undefined }) : <input {...input} id={id} aria-invalid={!!error} aria-describedby={error || hint ? id + '-help' : undefined} />}{message ? <p id={id + '-help'} className="field-error">{message}</p> : hint ? <p id={id + '-help'} className="field-hint">{hint}</p> : null}</div>;
}
export function PasswordField({ label, error, ...props }) {
  const [visible, setVisible] = useState(false); const id = useId(); const { t } = useI18n();
  return <div className="field"><label htmlFor={id}>{label}</label><div className="password-field"><input {...props} id={id} type={visible ? 'text' : 'password'} aria-invalid={!!error} aria-describedby={error ? id + '-error' : undefined} /><button type="button" className="icon-button" aria-label={t(visible ? 'hidePassword' : 'showPassword')} onClick={() => setVisible(v => !v)}><Icon name="eye" /></button></div>{error && <p className="field-error" id={id + '-error'}>{t(error)}</p>}</div>;
}
export function ErrorNotice({ error }) {
  const { errorText } = useI18n();
  if (!error) return null;
  if (error.code === 'ACQ_NOT_READY') return <p role="alert" className="error-text">{errorText(error)}</p>;
  return <div role="alert" className="notice error-notice">{errorText(error)}</div>;
}
export function validatePassword(value) { return /^[!-~]{8,128}$/.test(value) ? null : 'invalidPassword'; }
export function focusInvalid(form) { queueMicrotask(() => form?.querySelector('[aria-invalid="true"]')?.focus()); }

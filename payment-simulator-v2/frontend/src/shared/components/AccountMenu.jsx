import React, { useEffect, useId, useRef, useState } from 'react';
import { Link, useLocation } from 'react-router';
import { useI18n } from '../preferences/UiPreferences.jsx';
import { Icon } from './Icon.jsx';

export function AccountMenu({ name, busy, onLogout, canChangePassword = false }) {
  const { t } = useI18n();
  const [open, setOpen] = useState(false);
  const container = useRef(null);
  const trigger = useRef(null);
  const id = useId();
  const location = useLocation();
  useEffect(() => {
    setOpen(false);
  }, [location.pathname]);
  useEffect(() => {
    if (!open) return;
    function outside(event) {
      if (!container.current?.contains(event.target)) setOpen(false);
    }
    function escape(event) {
      if (event.key === 'Escape') {
        event.preventDefault();
        setOpen(false);
        trigger.current?.focus();
      }
    }
    document.addEventListener('pointerdown', outside);
    document.addEventListener('keydown', escape);
    return () => {
      document.removeEventListener('pointerdown', outside);
      document.removeEventListener('keydown', escape);
    };
  }, [open]);
  return (
    <div
      className="account-menu"
      ref={container}
      onBlur={(event) => {
        if (!event.currentTarget.contains(event.relatedTarget)) setOpen(false);
      }}
    >
      <button
        type="button"
        className="account-trigger"
        ref={trigger}
        aria-expanded={open}
        aria-controls={id}
        onClick={() => setOpen((value) => !value)}
      >
        <strong>{name}</strong>
        <Icon name="chevron" size={16} />
      </button>
      {open && (
        <nav id={id} className="account-popover" aria-label={t('accountActions')}>
          {canChangePassword && <Link to="/admin/password" onClick={() => setOpen(false)}>
            <Icon name="shield" size={18} />
            {t('changePassword')}
          </Link>}
          <button type="button" className="text-danger" disabled={busy} onClick={onLogout}>
            <Icon name="logout" size={18} />
            {t(busy ? 'loggingOut' : 'logout')}
          </button>
        </nav>
      )}
    </div>
  );
}

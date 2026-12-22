import React from 'react';
import { Link, Navigate, Outlet } from 'react-router';
import { useSession } from '../auth/SessionContext.jsx';
import { useI18n } from '../preferences/UiPreferences.jsx';
import { PreferenceButtons } from './PreferenceButtons.jsx';
export function AuthGate({ admin = false }) {
  const { user, ready } = useSession(); const { t } = useI18n();
  if (!ready) return <div className="session-loading"><PreferenceButtons /><p role="status">{t('checkingSession')}</p></div>;
  if (!user) return <Navigate to="/login" replace />;
  if (admin && user.role !== 'ADMIN') return <section className="empty-state"><h1>{t('accessDenied')}</h1><Link className="button secondary" to="/pos">{t('backPos')}</Link></section>;
  return <Outlet />;
}

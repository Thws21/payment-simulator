import { ATM_ENABLED } from '../features.js';
import React, { useState } from 'react';
import { NavLink, Outlet } from 'react-router';
import { useSession } from '../auth/SessionContext.jsx';
import { useI18n } from '../preferences/UiPreferences.jsx';
import { PreferenceButtons } from './PreferenceButtons.jsx';
import { ErrorNotice } from './Form.jsx';
import { Icon } from './Icon.jsx';
import { AccountMenu } from './AccountMenu.jsx';
const transactionLinks = [['/pos', 'pos', 'terminal'], ...(ATM_ENABLED ? [['/atm', 'atm', 'atm']] : []), ['/transactions', 'history', 'history']];
const adminLinks = [['/admin/users', 'users', 'users'], ['/admin/merchants', 'merchants', 'merchant'], ['/admin/terminals', 'terminals', 'terminal'], ['/admin/cards', 'cards', 'card'], ['/admin/napas', 'napas', 'connection']];
export function AppShell() {
  const { user, logout, socketStatus } = useSession(); const { t } = useI18n(); const [open, setOpen] = useState(false); const [busy, setBusy] = useState(false); const [error, setError] = useState(null);
  async function signOut() { if (busy) return; setBusy(true); try { await logout(); } catch (failure) { setError(failure); } finally { setBusy(false); } }
  function links(items) { return items.map(([to, name, icon]) => <NavLink key={to} to={to} onClick={() => setOpen(false)} className={({ isActive }) => 'nav-link' + (isActive ? ' active' : '')}><Icon name={icon} /><span>{t(name)}</span></NavLink>); }
  return <div className="application"><a href="#main" className="skip-link">{t('skip')}</a><header className="app-header"><div className="header-brand"><button type="button" className="icon-button mobile-menu" aria-label={t(open ? 'closeNavigation' : 'openNavigation')} aria-expanded={open} onClick={() => setOpen(v => !v)}><Icon name="menu" /></button><div className="brand"><span className="brand-mark"><Icon name="brand" size={24} /></span><span>Web POS</span></div></div><div className="header-tools">{socketStatus !== 'connected' && <span className={'socket-status ' + socketStatus} title={t('ws' + socketStatus.charAt(0).toUpperCase() + socketStatus.slice(1))}><span className="status-dot" /> <span>{t('ws' + socketStatus.charAt(0).toUpperCase() + socketStatus.slice(1))}</span></span>}<PreferenceButtons /><span className="header-divider"/><AccountMenu name={user.displayName} busy={busy} onLogout={signOut} canChangePassword={user.role === 'ADMIN'} /></div></header>{open && <button type="button" className="nav-scrim" aria-label={t('closeNavigation')} onClick={() => setOpen(false)} /> }<aside className="sidebar" data-open={open}><nav aria-label={t('navigation')}><p className="nav-group-label">{t('transactions')}</p>{links(transactionLinks)}{user.role === 'ADMIN' && <><p className="nav-group-label admin-group">{t('administration')}</p>{links(adminLinks)}</>}</nav></aside><main id="main" className="app-main"><ErrorNotice error={error} /><Outlet /></main></div>;
}

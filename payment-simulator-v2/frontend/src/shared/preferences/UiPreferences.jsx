import React, { createContext, useCallback, useContext, useEffect, useLayoutEffect, useState } from 'react';
import { setApiLanguage } from '../api/client.js';
import { translate, errorMessage } from './translations.js';
const Context = createContext(null);
function load() { try { const saved = JSON.parse(localStorage.getItem('acq-ui-preferences') || '{}'); return { theme: ['light', 'dark'].includes(saved.theme) ? saved.theme : null, language: (saved.language || saved.locale) === 'en' ? 'en' : 'vi' }; } catch { return { theme: null, language: 'vi' }; } }
function systemTheme() { return typeof matchMedia === 'function' && matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'; }
export function UiPreferences({ children }) {
  const [preference, setPreference] = useState(load); const [system, setSystem] = useState(systemTheme);
  const theme = preference.theme || system;
  useEffect(() => { const query = window.matchMedia?.('(prefers-color-scheme: dark)'); const changed = e => setSystem(e.matches ? 'dark' : 'light'); query?.addEventListener('change', changed); return () => query?.removeEventListener('change', changed); }, []);
  useLayoutEffect(() => { setApiLanguage(preference.language); document.documentElement.lang = preference.language; document.documentElement.dataset.theme = theme; }, [preference.language, theme]);
  function change(value) { setPreference(current => { const next = { ...current, ...value }; try { localStorage.setItem('acq-ui-preferences', JSON.stringify({ theme: next.theme || 'system', language: next.language })); } catch { /* optional storage */ } return next; }); }
  const t = useCallback((key, values) => translate(key, preference.language, values), [preference.language]);
  return <Context.Provider value={{ language: preference.language, theme, t, errorText: error => errorMessage(error, preference.language), toggleTheme: () => change({ theme: theme === 'dark' ? 'light' : 'dark' }), toggleLanguage: () => change({ language: preference.language === 'vi' ? 'en' : 'vi' }) }}>{children}</Context.Provider>;
}
export function useI18n() { return useContext(Context); }

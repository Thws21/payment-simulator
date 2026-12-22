import React from 'react';
import { useI18n } from '../preferences/UiPreferences.jsx';
import { Icon } from './Icon.jsx';
export function PreferenceButtons() {
  const { language, theme, t, toggleLanguage, toggleTheme } = useI18n();
  return <div className="preference-buttons"><button type="button" className="icon-button" aria-label={t(theme === 'dark' ? 'darkMode' : 'lightMode')} title={t(theme === 'dark' ? 'darkMode' : 'lightMode')} onClick={toggleTheme}><Icon name={theme === 'dark' ? 'moon' : 'sun'} /></button><button type="button" className="icon-button locale-button" aria-label={t(language === 'vi' ? 'viMode' : 'enMode')} title={t(language === 'vi' ? 'viMode' : 'enMode')} onClick={toggleLanguage}>{language.toUpperCase()}</button></div>;
}

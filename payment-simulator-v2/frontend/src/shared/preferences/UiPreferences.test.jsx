import React from 'react';
import { describe, it, expect, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { UiPreferences, useI18n } from './UiPreferences.jsx';
import { PreferenceButtons } from '../components/PreferenceButtons.jsx';

function Probe() { const { language, theme } = useI18n(); return <><output>{language}/{theme}</output><PreferenceButtons /></>; }
describe('display preferences', () => {
  it('defaults to Vietnamese and system theme, persists only explicit UI choices', async () => {
    vi.spyOn(window, 'matchMedia').mockReturnValue({ matches: true, addEventListener() {}, removeEventListener() {} });
    render(<UiPreferences><Probe /></UiPreferences>); expect(screen.getByText('vi/dark')).toBeTruthy();
    await userEvent.click(screen.getByRole('button', { name: /Chế độ tối/ }));
    await userEvent.click(screen.getByRole('button', { name: /Tiếng Việt/ }));
    expect(screen.getByText('en/light')).toBeTruthy();
    expect(JSON.parse(localStorage.getItem('acq-ui-preferences'))).toEqual({ theme: 'light', language: 'en' });
    expect(document.documentElement.lang).toBe('en');expect(document.documentElement.dataset.theme).toBe('light');
  });
  it('manual preference wins over the OS and storage failures do not crash', async () => {
    localStorage.setItem('acq-ui-preferences', JSON.stringify({ theme: 'dark', language: 'en' }));
    render(<UiPreferences><Probe /></UiPreferences>); expect(screen.getByText('en/dark')).toBeTruthy();
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw new Error('unavailable'); });
    await userEvent.click(screen.getByRole('button', { name: /Dark mode/ }));expect(screen.getByText('en/light')).toBeTruthy();
  });
});

import React from 'react';
import { render } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { vi } from 'vitest';
import { AppRoutes } from '../App.jsx';
import { UiPreferences } from '../shared/preferences/UiPreferences.jsx';
import { SessionProvider } from '../shared/auth/SessionContext.jsx';
import { resetApiSession } from '../shared/api/client.js';

export const admin = { id: '00000000-0000-4000-8000-000000000001', username: 'Admin', displayName: 'Quản trị', role: 'ADMIN' };
export const tester = { ...admin, username: 'Tester', displayName: 'Kiểm thử', role: 'TESTER' };
export const card = { id: '00000000-0000-4000-8000-000000000010', name: 'Thẻ dùng chung', maskedPan: '************1234', active: true, createdAt: '2026-12-10T00:00:00Z' };
export const page = items => ({ items, page: 0, size: 20, totalElements: items.length, totalPages: items.length ? 1 : 0 });
export const ok = (data, code = 'OK', status = 200) => ({ ok: status < 400, status, json: async () => ({ code, data, message: 'API message', requestId: 'test' }) });
export function renderApp({ path = '/login', user = null, handler = () => undefined } = {}) {
  resetApiSession();
  vi.stubGlobal('fetch', vi.fn(async (url, options = {}) => {
    const path = new URL(url, 'http://localhost').pathname;
    const custom = await handler(path, options, url); if (custom !== undefined) return custom;
    if (path.endsWith('/auth/me')) return user ? ok(user) : ok(null, 'AUTHENTICATION_REQUIRED', 401);
    if (path.endsWith('/auth/csrf')) return ok({ token: 'memory-only-csrf', headerName: 'X-CSRF-TOKEN' });
    return ok(page([]));
  }));
  return render(<UiPreferences><SessionProvider><MemoryRouter initialEntries={[path]}><AppRoutes /></MemoryRouter></SessionProvider></UiPreferences>);
}

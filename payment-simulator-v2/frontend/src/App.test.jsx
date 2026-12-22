import React from 'react';
import { it, expect } from 'vitest';
import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderApp, admin, tester, ok } from './test/render.jsx';
it.each(['/atm', '/atm/cash', '/atm/balance', '/atm/mini-statement'])(
  'redirects hidden ATM route %s to POS without ATM navigation', async path => {
    renderApp({ path, user: admin });
    await screen.findByRole('heading', { name: 'Web POS' });
    expect(screen.queryByRole('link', { name: 'Web ATM' })).toBeNull();
    expect(screen.queryByText('Web POS / ATM')).toBeNull();
  }
);
it('shows only POS device management', async () => {
  renderApp({ path: '/admin/terminals', user: admin });
  await screen.findByRole('heading', { name: 'Quản lý thiết bị' });
  expect(screen.queryByRole('tab', { name: 'ATM' })).toBeNull();
  expect(screen.getByRole('tab', { name: 'POS' })).toBeTruthy();
});
it('opens admin account actions, closes on Escape/outside click and navigates to password', async () => {
  renderApp({ path: '/pos', user: admin });
  const trigger = await screen.findByRole('button', { name: admin.displayName });
  expect(trigger.getAttribute('aria-expanded')).toBe('false');
  expect(screen.queryByRole('link', { name: 'Đổi mật khẩu' })).toBeNull();
  await userEvent.click(trigger);
  expect(trigger.getAttribute('aria-expanded')).toBe('true');
  const actions = screen.getByRole('navigation', { name: 'Tài khoản' });
  expect(within(actions).getByRole('button', { name: 'Đăng xuất' }).className).toContain('text-danger');
  await userEvent.keyboard('{Escape}');
  expect(document.activeElement).toBe(trigger);
  expect(screen.queryByRole('navigation', { name: 'Tài khoản' })).toBeNull();
  await userEvent.click(trigger);
  await userEvent.click(screen.getByRole('heading', { name: 'Web POS' }));
  expect(trigger.getAttribute('aria-expanded')).toBe('false');
  await userEvent.click(trigger);
  await userEvent.click(screen.getByRole('link', { name: 'Đổi mật khẩu' }));
  await screen.findByRole('heading', { name: 'Đổi mật khẩu' });
  expect(trigger.getAttribute('aria-expanded')).toBe('false');
});
it('logs out through the admin account menu', async () => {
  renderApp({
    path: '/pos',
    user: admin,
    handler: (path) => (path.endsWith('/auth/logout') ? ok(null, 'LOGOUT_SUCCESS') : undefined)
  });
  await userEvent.click(await screen.findByRole('button', { name: admin.displayName }));
  await userEvent.click(screen.getByRole('button', { name: 'Đăng xuất' }));
  await screen.findByRole('heading', { name: 'Đăng nhập' });
  expect(
    fetch.mock.calls.some(([url, options]) => url.endsWith('/auth/logout') && options.method === 'POST')
  ).toBe(true);
});
it.each([
  '/pos',
  '/atm',
  '/transactions',
  '/admin/users',
  '/admin/merchants',
  '/admin/terminals',
  '/admin/cards',
  '/admin/napas'
])('wires the v2 screen %s without legacy placeholders', async (path) => {
  renderApp({
    path,
    user: admin,
    handler: (p) =>
      p.endsWith('/napas-connection')
        ? ok({
            status: 'DISCONNECTED',
            runtimeId: 'app-smoke',
            connectionSequence: '1',
            host: 'localhost',
            port: 19000,
            signedOn: false,
            ready: false
          })
        : undefined
  });
  await screen.findByRole('navigation');
  expect(screen.queryByText('Chưa khả dụng')).toBeNull();
  expect(fetch.mock.calls.every(([url]) => url.startsWith('/api/v1/'))).toBe(true);
});
it('keeps tester navigation free from administrative functions', async () => {
  renderApp({ path: '/pos', user: tester });
  await screen.findByRole('navigation');
  expect(screen.queryByRole('link', { name: 'Quản lý tài khoản' })).toBeNull();
  expect(screen.queryByRole('link', { name: 'Trạng thái NAPAS' })).toBeNull();
});
it('shows only red logout in the tester account menu', async () => {
  renderApp({ path: '/pos', user: tester, handler: path => path.endsWith('/auth/logout') ? ok(null, 'LOGOUT_SUCCESS') : undefined });
  const trigger = await screen.findByRole('button', { name: tester.displayName });
  await userEvent.click(trigger);
  const actions = screen.getByRole('navigation', { name: 'Tài khoản' });
  expect(within(actions).queryByRole('link')).toBeNull();
  expect(within(actions).getAllByRole('button')).toHaveLength(1);
  const logout = within(actions).getByRole('button', { name: 'Đăng xuất' });
  expect(logout.className).toContain('text-danger');
  await userEvent.click(logout);
  await screen.findByRole('heading', { name: 'Đăng nhập' });
});

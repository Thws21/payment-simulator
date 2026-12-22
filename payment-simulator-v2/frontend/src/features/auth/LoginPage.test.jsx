import React from 'react';
import { it, expect } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderApp, ok, admin, tester } from '../../test/render.jsx';

it('logs in with exact password, trims username, cookie/CSRF and no credential storage', async () => {
  renderApp({
    handler: (path) => (path.endsWith('/auth/login') ? ok({ user: admin }, 'LOGIN_SUCCESS') : undefined)
  });
  await screen.findByRole('heading', { name: 'Đăng nhập' });
  expect(screen.queryByText('Đăng nhập để sử dụng POS, ATM và quản lý dữ liệu.')).toBeNull();
  expect(screen.queryByText('Có phân biệt chữ hoa và chữ thường.')).toBeNull();
  expect(screen.getByRole('button', { name: 'Đăng nhập' }).querySelector('svg')).toBeNull();
  await userEvent.type(screen.getByLabelText('Tên đăng nhập'), '  Admin  ');
  await userEvent.type(screen.getByLabelText('Mật khẩu'), 'Password!1');
  await userEvent.click(screen.getByRole('button', { name: 'Đăng nhập' }));
  await screen.findByRole('heading', { name: 'Web POS' });
  const call = fetch.mock.calls.find(([url]) => url.endsWith('/auth/login'));
  expect(JSON.parse(call[1].body)).toEqual({ username: 'Admin', password: 'Password!1' });
  expect(call[1].credentials).toBe('include');
  expect(call[1].headers['X-CSRF-TOKEN']).toBe('memory-only-csrf');
  expect(JSON.stringify(localStorage)).not.toContain('Password');
  expect(sessionStorage.length).toBe(0);
});
it('shows reason-specific error in both languages and keeps inputs when language changes', async () => {
  renderApp({
    handler: (path) =>
      path.endsWith('/auth/login')
        ? {
            ...ok(null, 'LOGIN_FAILED', 401),
            json: async () => ({ code: 'LOGIN_FAILED', reasonCode: 'ACCOUNT_LOCKED' })
          }
        : undefined
  });
  await screen.findByRole('heading', { name: 'Đăng nhập' });
  await userEvent.type(screen.getByLabelText('Tên đăng nhập'), 'Tester');
  await userEvent.type(screen.getByLabelText('Mật khẩu'), 'password123');
  await userEvent.click(screen.getByRole('button', { name: 'Đăng nhập' }));
  await screen.findByText(/Tài khoản đã bị khóa/);
  await userEvent.click(screen.getByRole('button', { name: /Tiếng Việt/ }));
  expect(screen.getByText(/Account is locked/)).toBeTruthy();
  expect(screen.getByLabelText('Username').value).toBe('Tester');
  expect(screen.getByLabelText('Password').value).toBe('password123');
});
it('guards admin routes and hides admin navigation for testers', async () => {
  renderApp({ path: '/admin/users', user: tester });
  await screen.findByText('Bạn không có quyền truy cập màn hình này.');
  expect(fetch.mock.calls.some(([url]) => url.includes('/api/v1/users'))).toBe(false);
  expect(screen.queryByRole('link', { name: 'Quản lý thẻ thử' })).toBeNull();
});

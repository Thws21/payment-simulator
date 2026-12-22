import React from 'react';
import { it, expect } from 'vitest';
import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderApp, ok, admin, tester } from '../../test/render.jsx';

it('changes admin password without storing credentials and returns to login', async () => {
  renderApp({
    user: admin,
    path: '/admin/password',
    handler: (path) => (path.endsWith('/auth/password') ? ok(null, 'ADMIN_PASSWORD_CHANGED') : undefined)
  });
  await screen.findByRole('heading', { name: 'Đổi mật khẩu' });
  await userEvent.type(screen.getByLabelText('Mật khẩu hiện tại'), 'Original!1');
  await userEvent.type(screen.getByLabelText('Mật khẩu mới'), 'Changed!2');
  await userEvent.type(screen.getByLabelText('Xác nhận mật khẩu'), 'Mismatch!2');
  await userEvent.click(screen.getByRole('button', { name: 'Đổi mật khẩu' }));
  expect(fetch.mock.calls.some(([url]) => url.endsWith('/auth/password'))).toBe(false);
  await userEvent.clear(screen.getByLabelText('Xác nhận mật khẩu'));
  await userEvent.type(screen.getByLabelText('Xác nhận mật khẩu'), 'Changed!2');
  await userEvent.click(screen.getByRole('button', { name: 'Đổi mật khẩu' }));
  await screen.findByRole('heading', { name: 'Đăng nhập' });
  const call = fetch.mock.calls.find(([url]) => url.endsWith('/auth/password'));
  expect(JSON.parse(call[1].body)).toEqual({ currentPassword: 'Original!1', newPassword: 'Changed!2' });
  expect(JSON.stringify(localStorage)).not.toContain('Changed!2');
  expect(sessionStorage.length).toBe(0);
});
it('tester cannot open admin password form', async () => {
  renderApp({ user: tester, path: '/admin/password' });
  await screen.findByText('Bạn không có quyền truy cập màn hình này.');
  expect(screen.queryByLabelText('Mật khẩu hiện tại')).toBeNull();
});

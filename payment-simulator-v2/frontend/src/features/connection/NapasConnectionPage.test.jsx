import React from 'react';
import { it, expect, vi } from 'vitest';
import { screen, waitFor, act, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderApp, ok, admin, tester } from '../../test/render.jsx';
const initial = {
  status: 'DISCONNECTED',
  host: 'localhost',
  port: 5000,
  profile: 'NAPAS_SIMULATOR_V1',
  responseTimeoutMs: 30000,
  signedOn: false,
  ready: false,
  runtimeId: 'runtime-a',
  connectionSequence: '1',
  blockedReason: 'NAPAS_DISCONNECTED'
};
it('loads readonly config and connects with CSRF without assuming ready from command acceptance', async () => {
  let reads = 0;
  renderApp({
    path: '/admin/napas',
    user: admin,
    handler: (path, opts) =>
      path.endsWith('/connect')
        ? ok({ ...initial, status: 'CONNECTING', connectionSequence: '2' }, 'NAPAS_CONNECT_REQUEST_ACCEPTED')
        : path.endsWith('/napas-connection')
          ? ok(++reads === 1 ? initial : { ...initial, status: 'CONNECTED', connectionSequence: '3' })
          : undefined
  });
  await screen.findByText('localhost');
  expect(screen.queryByRole('textbox')).toBeNull();
  await userEvent.click(screen.getByRole('button', { name: 'Kết nối' }));
  await screen.findByText('Đang kết nối');
  expect(screen.queryByText('Sẵn sàng giao dịch')).toBeNull();
  const call = fetch.mock.calls.find(([url]) => url.endsWith('/connect'));
  expect(call[1].headers['X-CSRF-TOKEN']).toBeTruthy();
  expect(call[1].body).toBeUndefined();
  expect(screen.getByText(/đang chờ kết quả/i)).toBeTruthy();
  await userEvent.click(screen.getByRole('button', { name: 'Tải lại trạng thái' }));
  await screen.findByText('Đã kết nối TCP');
  expect(screen.queryByText(/đang chờ kết quả/i)).toBeNull();
});
it('keeps newer WS state over stale GET and treats WS loss separately from TCP', async () => {
  let socket, finish;
  vi.stubGlobal(
    'WebSocket',
    class {
      constructor() {
        socket = this;
      }
      close() {}
    }
  );
  let gets = 0;
  const pending = new Promise((resolve) => {
    finish = resolve;
  });
  renderApp({
    path: '/admin/napas',
    user: admin,
    handler: (path) =>
      path.endsWith('/napas-connection') ? (++gets === 1 ? ok(initial) : pending) : undefined
  });
  await screen.findByText('localhost');
  await userEvent.click(screen.getByRole('button', { name: 'Tải lại trạng thái' }));
  await act(async () =>
    socket.onmessage({
      data: JSON.stringify({
        type: 'NAPAS_CONNECTION_UPDATED',
        data: { ...initial, status: 'CONNECTED', signedOn: true, ready: true, connectionSequence: '10' }
      })
    })
  );
  await screen.findByText('Sẵn sàng giao dịch');
  await act(async () => finish(ok({ ...initial, connectionSequence: '2' })));
  expect(screen.getByText('Sẵn sàng giao dịch')).toBeTruthy();
  await act(async () => socket.onclose({ code: 1006 }));
  expect(screen.getByText('Sẵn sàng giao dịch')).toBeTruthy();
});
it('requires confirmation before disconnecting and never equates CONNECTED with ready', async () => {
  renderApp({
    path: '/admin/napas',
    user: admin,
    handler: (path) =>
      path.endsWith('/disconnect')
        ? ok({ ...initial, connectionSequence: '3' })
        : path.endsWith('/napas-connection')
          ? ok({ ...initial, status: 'CONNECTED', connectionSequence: '2' })
          : undefined
  });
  await screen.findByText('Đã kết nối TCP');
  expect(screen.queryByText('Sẵn sàng giao dịch')).toBeNull();
  await userEvent.click(screen.getByRole('button', { name: 'Ngắt kết nối' }));
  expect(fetch.mock.calls.some(([url]) => url.endsWith('/disconnect'))).toBe(false);
  await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Ngắt kết nối' }));
  await waitFor(() => expect(fetch.mock.calls.some(([url]) => url.endsWith('/disconnect'))).toBe(true));
});
it('blocks TESTER from direct access without loading the admin API', async () => {
  renderApp({ path: '/admin/napas', user: tester });
  await screen.findByText('Bạn không có quyền truy cập màn hình này.');
  expect(fetch.mock.calls.some(([url]) => url.includes('/system/napas-connection'))).toBe(false);
});
it('refetches a new runtime and never rolls back to a retired runtime from HTTP or WS', async () => {
  let socket, finish;
  let gets = 0;
  const pending = new Promise((resolve) => {
    finish = resolve;
  });
  vi.stubGlobal(
    'WebSocket',
    class {
      constructor() {
        socket = this;
      }
      close() {}
    }
  );
  renderApp({
    path: '/admin/napas',
    user: admin,
    handler: (path) =>
      path.endsWith('/napas-connection') ? (++gets === 1 ? ok(initial) : pending) : undefined
  });
  await screen.findByText('localhost');
  await act(async () =>
    socket.onmessage({
      data: JSON.stringify({
        type: 'NAPAS_CONNECTION_UPDATED',
        data: {
          ...initial,
          runtimeId: 'runtime-b',
          connectionSequence: '0',
          host: 'new-host',
          status: 'CONNECTED',
          ready: true,
          signedOn: true
        }
      })
    })
  );
  await waitFor(() => expect(gets).toBe(2));
  await act(async () => finish(ok(initial)));
  expect(screen.getByText('new-host')).toBeTruthy();
  await act(async () =>
    socket.onmessage({
      data: JSON.stringify({
        type: 'NAPAS_CONNECTION_UPDATED',
        data: { ...initial, connectionSequence: '999' }
      })
    })
  );
  expect(screen.getByText('new-host')).toBeTruthy();
});
it('reloads on reconnect, preserves state on GET failure and refresh never sends a command', async () => {
  let socket;
  let gets = 0;
  vi.stubGlobal(
    'WebSocket',
    class {
      constructor() {
        socket = this;
      }
      close() {}
    }
  );
  renderApp({
    path: '/admin/napas',
    user: admin,
    handler: (path) => {
      if (path.endsWith('/napas-connection')) {
        if (++gets === 3) throw new TypeError('offline');
        return ok({
          ...initial,
          status: 'CONNECTED',
          ready: true,
          signedOn: true,
          connectionSequence: String(gets)
        });
      }
    }
  });
  await screen.findByText('Sẵn sàng giao dịch');
  await act(async () => socket.onopen());
  await waitFor(() => expect(gets).toBe(2));
  await waitFor(() =>
    expect(screen.getByRole('button', { name: 'Tải lại trạng thái' }).disabled).toBe(false)
  );
  await userEvent.click(screen.getByRole('button', { name: 'Tải lại trạng thái' }));
  await screen.findByRole('alert');
  expect(screen.getByText('Sẵn sàng giao dịch')).toBeTruthy();
  expect(fetch.mock.calls.some(([, opts]) => opts.method === 'POST')).toBe(false);
});
it('disables controls for configuration errors and uses the English labels after locale switching', async () => {
  renderApp({
    path: '/admin/napas',
    user: admin,
    handler: (path) =>
      path.endsWith('/napas-connection')
        ? ok({ ...initial, status: 'CONFIGURATION_ERROR', lastError: 'NAPAS_CONFIGURATION_INVALID' })
        : undefined
  });
  await screen.findByText('Lỗi cấu hình kết nối');
  expect(screen.getByRole('button', { name: 'Kết nối' }).disabled).toBe(true);
  expect(screen.getByRole('button', { name: 'Ngắt kết nối' }).disabled).toBe(true);
  await userEvent.click(screen.getByRole('button', { name: /Tiếng Việt/ }));
  expect(screen.getByRole('heading', { name: 'NAPAS connection status' })).toBeTruthy();
  expect(screen.getByRole('button', { name: 'Connect' }).disabled).toBe(true);
});
it('prevents duplicate connect submissions and displays a no-change response', async () => {
  let finish;
  const pending = new Promise((resolve) => {
    finish = resolve;
  });
  renderApp({
    path: '/admin/napas',
    user: admin,
    handler: (path) =>
      path.endsWith('/connect') ? pending : path.endsWith('/napas-connection') ? ok(initial) : undefined
  });
  await screen.findByText('localhost');
  await userEvent.dblClick(screen.getByRole('button', { name: 'Kết nối' }));
  expect(screen.getByRole('button', { name: 'Kết nối' }).disabled).toBe(true);
  expect(fetch.mock.calls.filter(([url]) => url.endsWith('/connect'))).toHaveLength(1);
  await act(async () => finish(ok(initial, 'NAPAS_CONTROL_NO_CHANGE')));
  await screen.findByText('Trạng thái không thay đổi.');
});

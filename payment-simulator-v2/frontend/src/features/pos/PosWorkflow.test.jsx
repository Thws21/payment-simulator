import React from 'react';
import { it, expect, vi } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderApp, ok, tester, card, page } from '../../test/render.jsx';
import { PendingSubmissionStore } from '../transaction/PendingSubmissionStore.js';
export const terminal = {
  id: 'terminal-id',
  name: 'POS A',
  terminalType: 'POS',
  tid: 'POS00001',
  mcc: '5411',
  merchant: { name: 'Shop', mid: 'MERCHANT0000001', mcc: '5411' },
  availableForNewTransactions: true,
  active: true
};
async function confirmRetail(handler) {
  renderApp({
    path: '/pos/retail',
    user: tester,
    handler: (path, opts) =>
      path.endsWith('/terminals')
        ? ok(page([terminal]))
        : path.endsWith('/test-cards')
          ? ok(page([card]))
          : handler?.(path, opts)
  });
  await waitFor(() => expect(screen.getByLabelText('Thiết bị').options.length).toBe(2));
  await userEvent.selectOptions(screen.getByLabelText('Thiết bị'), terminal.id);
  await userEvent.selectOptions(screen.getByLabelText('Thẻ thử'), card.id);
  await userEvent.type(screen.getByLabelText('Số tiền (VND)'), '100000');
  await userEvent.click(screen.getByRole('button', { name: 'Tiếp tục' }));
}
it('cancels POS confirmation after Edit details without submitting a transaction', async () => {
  await confirmRetail();
  const actions = screen.getByRole('button', { name: 'Sửa thông tin' }).parentElement;
  expect(
    within(actions)
      .getAllByRole('button')
      .map((b) => b.textContent)
  ).toEqual(['Sửa thông tin', 'Hủy giao dịch', 'Xác nhận giao dịch']);
  await userEvent.click(screen.getByRole('button', { name: 'Hủy giao dịch' }));
  await screen.findByRole('heading', { name: 'Thanh toán', level: 1 });
  expect(screen.getByLabelText('Thiết bị').value).toBe('');
  expect(screen.getByLabelText('Thẻ thử').value).toBe('');
  expect(screen.getByLabelText('Số tiền (VND)').value).toBe('');
  expect(screen.queryByRole('alert')).toBeNull();
  expect(
    fetch.mock.calls.some(([url, opts]) => url.endsWith('/transactions') && opts.method === 'POST')
  ).toBe(false);
});
it('renders ACQ not-ready as red text without an error box and allows cancellation', async () => {
  await confirmRetail((path, opts) =>
    path.endsWith('/transactions') && opts.method === 'POST' ? ok(null, 'ACQ_NOT_READY', 503) : undefined
  );
  await userEvent.click(screen.getByRole('button', { name: 'Xác nhận giao dịch' }));
  const alert = await screen.findByRole('alert');
  expect(alert.textContent).toContain('ACQ chưa sẵn sàng');
  expect(alert.tagName).toBe('P');
  expect(alert.className).toContain('error-text');
  expect(alert.classList.contains('notice')).toBe(false);
  expect(screen.getByRole('button', { name: 'Hủy giao dịch' }).disabled).toBe(false);
  expect(PendingSubmissionStore.list(tester.id)).toEqual([]);
  await userEvent.click(screen.getByRole('button', { name: 'Hủy giao dịch' }));
  await screen.findByRole('heading', { name: 'Thanh toán', level: 1 });
  expect(screen.getByLabelText('Thiết bị').value).toBe('');
  expect(screen.getByLabelText('Thẻ thử').value).toBe('');
  expect(screen.getByLabelText('Số tiền (VND)').value).toBe('');
  expect(screen.queryByRole('alert')).toBeNull();
  expect(
    fetch.mock.calls.filter(([url, opts]) => url.endsWith('/transactions') && opts.method === 'POST')
  ).toHaveLength(1);
});
it('chooses a POS operation before entering data and posts only at final confirmation', async () => {
  renderApp({
    path: '/pos',
    user: tester,
    handler: (path, opts) =>
      path.endsWith('/terminals')
        ? ok(page([terminal]))
        : path.endsWith('/test-cards')
          ? ok(page([card]))
          : path.endsWith('/transactions') && opts.method === 'POST'
            ? ok({ transactionId: 'tx-id', deliveryStatus: 'ACCEPTED', transactionType: 'RETAIL' })
            : path.endsWith('/tx-id')
              ? ok({
                  transactionId: 'tx-id',
                  transactionType: 'RETAIL',
                  lastEventId: '1',
                  deliveryStatus: 'ACCEPTED'
                })
              : undefined
  });
  await userEvent.click(await screen.findByRole('link', { name: /Thanh toán/ }));
  await waitFor(() => expect(screen.getByLabelText('Thiết bị').options.length).toBe(2));
  await userEvent.selectOptions(screen.getByLabelText('Thiết bị'), terminal.id);
  await userEvent.selectOptions(screen.getByLabelText('Thẻ thử'), card.id);
  await userEvent.type(screen.getByLabelText('Số tiền (VND)'), '100000');
  await userEvent.click(screen.getByRole('button', { name: 'Tiếp tục' }));
  expect(
    fetch.mock.calls.filter(([url, opts]) => url.endsWith('/transactions') && opts.method === 'POST')
  ).toHaveLength(0);
  await userEvent.click(screen.getByRole('button', { name: 'Xác nhận giao dịch' }));
  await waitFor(() =>
    expect(
      fetch.mock.calls.some(([url, opts]) => url.endsWith('/transactions') && opts.method === 'POST')
    ).toBe(true)
  );
  const call = fetch.mock.calls.find(
    ([url, opts]) => url.endsWith('/transactions') && opts.method === 'POST'
  );
  expect(JSON.parse(call[1].body)).toEqual({
    transactionType: 'RETAIL',
    terminalId: terminal.id,
    testCardId: card.id,
    amountMinor: '100000'
  });
  expect(call[1].headers['Idempotency-Key']).toMatch(/^[a-f0-9-]{36}$/);
});
it('retains the same key after a lost response and 404, with no automatic resubmission', async () => {
  let posts = 0;
  renderApp({
    path: '/pos/retail',
    user: tester,
    handler: (path, opts) => {
      if (path.endsWith('/terminals')) return ok(page([terminal]));
      if (path.endsWith('/test-cards')) return ok(page([card]));
      if (path.includes('/submissions/')) return ok(null, 'SUBMISSION_NOT_FOUND_YET', 404);
      if (path.endsWith('/transactions') && opts.method === 'POST') {
        posts++;
        if (posts === 1) throw new TypeError('network lost');
        return ok({ transactionId: 'recovered', transactionType: 'RETAIL', deliveryStatus: 'ACCEPTED' });
      }
      if (path.endsWith('/recovered'))
        return ok({
          transactionId: 'recovered',
          transactionType: 'RETAIL',
          deliveryStatus: 'ACCEPTED',
          lastEventId: '1'
        });
    }
  });
  await waitFor(() => expect(screen.getByLabelText('Thiết bị').options.length).toBe(2));
  await userEvent.selectOptions(screen.getByLabelText('Thiết bị'), terminal.id);
  await userEvent.selectOptions(screen.getByLabelText('Thẻ thử'), card.id);
  await userEvent.type(screen.getByLabelText('Số tiền (VND)'), '200000');
  await userEvent.click(screen.getByRole('button', { name: 'Tiếp tục' }));
  await userEvent.click(screen.getByRole('button', { name: 'Xác nhận giao dịch' }));
  await screen.findByText('Không thể kết nối tới máy chủ. Vui lòng thử lại.');
  expect(screen.getByRole('button', { name: 'Xác nhận giao dịch' }).disabled).toBe(true);
  expect(screen.getByRole('button', { name: 'Hủy giao dịch' }).disabled).toBe(true);
  await userEvent.click(screen.getByRole('button', { name: 'Tra cứu yêu cầu' }));
  await screen.findByText(/Chưa tìm thấy yêu cầu. Giữ nguyên key/);
  expect(posts).toBe(1);
  await userEvent.click(screen.getByRole('button', { name: 'Thử lại cùng yêu cầu' }));
  await screen.findByRole('link', { name: 'Mở chi tiết' });
  const calls = fetch.mock.calls.filter(
    ([url, opts]) => url.endsWith('/transactions') && opts.method === 'POST'
  );
  expect(calls).toHaveLength(2);
  expect(calls[1][1].headers['Idempotency-Key']).toBe(calls[0][1].headers['Idempotency-Key']);
  expect(calls[1][1].body).toBe(calls[0][1].body);
  expect(PendingSubmissionStore.list(tester.id)).toEqual([]);
});
it('buffers an approved WebSocket result received before the POST response', async () => {
  let socket;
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
    path: '/pos/retail',
    user: tester,
    handler: (path, opts) => {
      if (path.endsWith('/terminals')) return ok(page([terminal]));
      if (path.endsWith('/test-cards')) return ok(page([card]));
      if (path.endsWith('/transactions') && opts.method === 'POST') {
        socket.onmessage({
          data: JSON.stringify({
            type: 'TRANSACTION_UPDATED',
            eventId: '11',
            data: {
              transactionId: 'early',
              transactionType: 'RETAIL',
              businessOutcome: 'APPROVED',
              deliveryStatus: 'RESPONSE_RECEIVED'
            }
          })
        });
        return ok({
          transactionId: 'early',
          transactionType: 'RETAIL',
          businessOutcome: 'NOT_EVALUATED',
          deliveryStatus: 'ACCEPTED'
        });
      }
      if (path.endsWith('/early'))
        return ok({
          transactionId: 'early',
          transactionType: 'RETAIL',
          lastEventId: '2',
          businessOutcome: 'NOT_EVALUATED',
          deliveryStatus: 'ACCEPTED'
        });
    }
  });
  await waitFor(() => expect(screen.getByLabelText('Thiết bị').options.length).toBe(2));
  await userEvent.selectOptions(screen.getByLabelText('Thiết bị'), terminal.id);
  await userEvent.selectOptions(screen.getByLabelText('Thẻ thử'), card.id);
  await userEvent.type(screen.getByLabelText('Số tiền (VND)'), '100000');
  await userEvent.click(screen.getByRole('button', { name: 'Tiếp tục' }));
  await userEvent.click(screen.getByRole('button', { name: 'Xác nhận giao dịch' }));
  expect(await screen.findByText('APPROVED')).toBeTruthy();
  expect(screen.queryByText('NOT_EVALUATED')).toBeNull();
});
it('shows no amount or PIN field for POS balance inquiry', async () => {
  renderApp({ path: '/pos/balance', user: tester });
  await screen.findByRole('heading', { name: 'Vấn tin số dư', level: 1 });
  expect(screen.queryByLabelText('Số tiền (VND)')).toBeNull();
  expect(screen.queryByLabelText('PIN')).toBeNull();
});

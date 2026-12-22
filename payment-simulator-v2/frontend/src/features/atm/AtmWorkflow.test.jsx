import { ATM_ENABLED } from '../../shared/features.js';
import React from 'react';
import { it, expect } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderApp, tester, ok, page, card } from '../../test/render.jsx';
it.skipIf(!ATM_ENABLED)('offers exactly the three ATM operations without a reversal tile', async () => {
  renderApp({ path: '/atm', user: tester });
  expect(await screen.findByRole('link', { name: /Rút tiền/ })).toBeTruthy();
  expect(screen.getByRole('link', { name: /Sao kê gần đây/ })).toBeTruthy();
  expect(screen.getByRole('link', { name: /Vấn tin số dư/ })).toBeTruthy();
  expect(screen.queryByRole('link', { name: /^Reversal$/ })).toBeNull();
});
it.skipIf(!ATM_ENABLED)('confirms Cash once for its creator without automatically sending a reversal', async () => {
  let recorded = false;
  renderApp({
    path: '/transactions/cash',
    user: tester,
    handler: (path, opts) =>
      path.endsWith('/cash-result')
        ? ((recorded = true), ok({ transactionId: 'cash', cashOutcome: 'NOT_DISPENSED' }))
        : path.endsWith('/cash')
          ? ok({
              transactionId: 'cash',
              transactionType: 'CASH',
              requestedBy: { id: tester.id },
              amountMinor: '100000',
              deliveryStatus: 'RESPONSE_RECEIVED',
              businessOutcome: 'APPROVED',
              cashOutcome: recorded ? 'NOT_DISPENSED' : 'NOT_ATTEMPTED',
              lastEventId: recorded ? '5' : '4',
              allowedActions: { confirmCashResult: !recorded },
              timeline: [],
              messages: []
            })
          : undefined
  });
  await userEvent.click(await screen.findByRole('button', { name: 'Không trả được tiền' }));
  await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Xác nhận' }));
  await waitFor(() => expect(screen.queryByRole('button', { name: 'Đã trả đủ tiền' })).toBeNull());
  const call = fetch.mock.calls.find(
    ([url, opts]) => url.endsWith('/cash/cash-result') && opts.method === 'POST'
  );
  expect(JSON.parse(call[1].body)).toEqual({ cashOutcome: 'NOT_DISPENSED' });
  expect(call[1].headers['Idempotency-Key']).toBeTruthy();
  expect(fetch.mock.calls.some(([url]) => url.endsWith('/reversals'))).toBe(false);
});
it.skipIf(!ATM_ENABLED)('does not open cash delivery for a late approval', async () => {
  renderApp({
    path: '/transactions/late',
    user: tester,
    handler: (path) =>
      path.endsWith('/late')
        ? ok({
            transactionId: 'late',
            transactionType: 'CASH',
            requestedBy: { id: tester.id },
            businessOutcome: 'APPROVED',
            timedOutAt: '2026-12-10T00:00:00Z',
            lastEventId: '7',
            allowedActions: { confirmCashResult: true }
          })
        : undefined
  });
  await screen.findByText('APPROVED');
  expect(screen.queryByRole('button', { name: 'Đã trả đủ tiền' })).toBeNull();
});
it.skipIf(!ATM_ENABLED)('renders overflow and unverified empty mini statement without inventing a zero balance', async () => {
  renderApp({
    path: '/transactions/mini',
    user: tester,
    handler: (path) =>
      path.endsWith('/mini')
        ? ok({
            transactionId: 'mini',
            transactionType: 'MINI_STATEMENT',
            lastEventId: '2',
            businessOutcome: 'APPROVED',
            resultData: {
              status: 'OVERFLOW',
              availableBalanceMinor: '900000',
              rows: [
                {
                  date: '2026-12-10',
                  description: 'Issuer entry',
                  direction: 'D',
                  amountMinor: '100000',
                  balanceMinor: null,
                  balanceStatus: 'OVERFLOW'
                }
              ]
            }
          })
        : undefined
  });
  await screen.findByText('Issuer entry');
  expect(screen.getAllByText('Vượt giới hạn')).toHaveLength(2);
  expect(screen.getByText('Chi')).toBeTruthy();
  expect(screen.queryByText(/^0 VND$/)).toBeNull();
});
it.skipIf(!ATM_ENABLED)('submits mini statement without an amount and renders an unverified empty payload separately from approval', async () => {
  const atm = {
    id: 'atm-device',
    name: 'ATM A',
    tid: 'ATM00001',
    terminalType: 'ATM',
    active: true,
    availableForNewTransactions: true
  };
  renderApp({
    path: '/atm/mini-statement',
    user: tester,
    handler: (path, opts) =>
      path.endsWith('/terminals')
        ? ok(page([atm]))
        : path.endsWith('/test-cards')
          ? ok(page([card]))
          : path.endsWith('/transactions') && opts.method === 'POST'
            ? ok({ transactionId: 'mini-result', transactionType: 'MINI_STATEMENT' })
            : path.endsWith('/mini-result')
              ? ok({
                  transactionId: 'mini-result',
                  transactionType: 'MINI_STATEMENT',
                  lastEventId: '4',
                  businessOutcome: 'APPROVED',
                  resultData: { status: 'BLOCKED_EMPTY', rows: [], availableBalanceMinor: null }
                })
              : undefined
  });
  await waitFor(() => expect(screen.getByLabelText('Thiết bị').options.length).toBe(2));
  await userEvent.selectOptions(screen.getByLabelText('Thiết bị'), atm.id);
  await userEvent.selectOptions(screen.getByLabelText('Thẻ thử'), card.id);
  expect(screen.queryByLabelText('Số tiền (VND)')).toBeNull();
  await userEvent.click(screen.getByRole('button', { name: 'Tiếp tục' }));
  await userEvent.click(screen.getByRole('button', { name: 'Xác nhận giao dịch' }));
  await screen.findByText('Chưa xác minh được sao kê rỗng');
  expect(screen.getByText('APPROVED')).toBeTruthy();
  expect(screen.queryByText('Không có giao dịch')).toBeNull();
  expect(
    JSON.parse(
      fetch.mock.calls.find(([url, opts]) => url.endsWith('/transactions') && opts.method === 'POST')[1].body
    )
  ).toEqual({ transactionType: 'MINI_STATEMENT', terminalId: atm.id, testCardId: card.id });
});

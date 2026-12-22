import { ATM_ENABLED } from '../../shared/features.js';
import React from 'react';
import { it, expect } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderApp, tester, ok, page, card } from '../../test/render.jsx';

it.each([
  ['/pos/retail', 'Thanh toán', true, 'POS'],
  ['/pos/balance', 'Vấn tin số dư', false, 'POS'],
  ['/atm/cash', 'Rút tiền', true, 'ATM'],
  ['/atm/balance', 'Vấn tin số dư', false, 'ATM'],
  ['/atm/mini-statement', 'Sao kê gần đây', false, 'ATM']
].filter(([path]) => ATM_ENABLED || !path.startsWith('/atm')))(
  'cancels %s by resetting the same operation without sending a transaction',
  async (path, heading, financial, type) => {
    const terminal = {
      id: 'device-id',
      terminalType: type,
      name: 'Device',
      tid: 'TERM0001',
      active: true,
      availableForNewTransactions: true
    };
    renderApp({
      path,
      user: tester,
      handler: (url) =>
        url.endsWith('/terminals')
          ? ok(page([terminal]))
          : url.endsWith('/test-cards')
            ? ok(page([card]))
            : undefined
    });
    await waitFor(() => expect(screen.getByLabelText('Thiết bị').options.length).toBe(2));
    await userEvent.selectOptions(screen.getByLabelText('Thiết bị'), terminal.id);
    await userEvent.selectOptions(screen.getByLabelText('Thẻ thử'), card.id);
    if (financial) await userEvent.type(screen.getByLabelText('Số tiền (VND)'), '100000');
    await userEvent.click(screen.getByRole('button', { name: 'Tiếp tục' }));
    await userEvent.click(screen.getByRole('button', { name: 'Hủy giao dịch' }));
    await screen.findByRole('heading', { name: heading, level: 1 });
    expect(screen.getByLabelText('Thiết bị').value).toBe('');
    expect(screen.getByLabelText('Thẻ thử').value).toBe('');
    if (financial) expect(screen.getByLabelText('Số tiền (VND)').value).toBe('');
    expect(screen.getByRole('button', { name: 'Tiếp tục' }).disabled).toBe(false);
    expect(screen.queryByRole('button', { name: 'Xác nhận giao dịch' })).toBeNull();
    expect(
      fetch.mock.calls.some(([url, opts]) => url.endsWith('/transactions') && opts.method === 'POST')
    ).toBe(false);
  }
);

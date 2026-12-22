import React from 'react';
import { it, expect } from 'vitest';
import { screen, waitFor, within, fireEvent } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderApp, ok, tester, admin, page } from '../../test/render.jsx';
it('formats numeric date entry and paste, supports deletion and retains calendar selection', async () => {
  renderApp({ path: '/transactions', user: tester });
  const from = await screen.findByLabelText('Từ ngày');
  const to = screen.getByLabelText('Đến ngày');
  await userEvent.type(from, '14122026');
  expect(from.value).toBe('14/12/2026');
  await userEvent.click(to);
  await userEvent.paste('15122026');
  expect(to.value).toBe('15/12/2026');
  await userEvent.clear(from);
  await userEvent.type(from, '141');
  await userEvent.keyboard('{Backspace}{Backspace}');
  expect(from.value).toBe('1');
  fireEvent.change(from.closest('.field').querySelector('.native-date'), { target: { value: '2026-12-14' } });
  expect(from.value).toBe('14/12/2026');
  await userEvent.click(screen.getByRole('button', { name: 'Tra cứu' }));
  await waitFor(() => {
    const query = new URL(fetch.mock.calls.filter(([url]) => url.includes('/transactions?')).at(-1)[0], 'http://localhost').searchParams;
    expect(query.get('from')).toBe('2026-12-13T17:00:00.000Z');
    expect(query.get('to')).toBe('2026-12-15T17:00:00.000Z');
  });
});
it('shows the eight requested history columns in order with business and review results', async () => {
  renderApp({ path: '/transactions', user: tester, handler: path => path.endsWith('/transactions') ? ok(page([{
    transactionId: 'history-row', transactionType: 'RETAIL', acceptedAt: '2026-12-14T03:00:00Z',
    terminal: { name: 'POS05', tid: '06450645' }, amountMinor: '10000',
    businessOutcome: 'APPROVED', reviewStatus: 'REQUIRED'
  }])) : undefined });
  const table = await screen.findByRole('table');
  await within(table).findByText('Thành công');
  expect(within(table).getAllByRole('columnheader').map(cell => cell.textContent)).toEqual([
    'Thời gian thực hiện', 'Mã giao dịch', 'Nghiệp vụ', 'Thiết bị', 'Số tiền', 'Kết quả', 'Kiểm tra', 'Chi tiết'
  ]);
  expect(within(table).getAllByRole('row')[1].children).toHaveLength(8);
  expect(within(table).getByText('Cần kiểm tra')).toBeTruthy();
});
it('filters inclusive calendar days across a year boundary and rejects reversed dates', async () => {
  renderApp({ path: '/transactions', user: tester });
  const from = await screen.findByLabelText('Từ ngày');
  const to = screen.getByLabelText('Đến ngày');
  fireEvent.change(from, { target: { value: '31/12/2026' } });
  fireEvent.change(to, { target: { value: '30/12/2026' } });
  const before = fetch.mock.calls.filter(([url]) => url.includes('/transactions?')).length;
  await userEvent.click(screen.getByRole('button', { name: 'Tra cứu' }));
  expect(fetch.mock.calls.filter(([url]) => url.includes('/transactions?'))).toHaveLength(before);
  fireEvent.change(to, { target: { value: '01/01/2027' } });
  await userEvent.click(screen.getByRole('button', { name: 'Tra cứu' }));
  await waitFor(() => {
    const query = new URL(
      fetch.mock.calls.filter(([url]) => url.includes('/transactions?')).at(-1)[0],
      'http://localhost'
    ).searchParams;
    expect(query.get('from')).toBe('2026-12-30T17:00:00.000Z');
    expect(query.get('to')).toBe('2027-01-01T17:00:00.000Z');
  });
});
it('shows separate outbound/inbound ISO columns without a processing timeline', async () => {
  renderApp({
    path: '/transactions/tx-id',
    user: tester,
    handler: (path) =>
      path.endsWith('/tx-id')
        ? ok({
            transactionId: 'tx-id',
            testCard: { id: '00000000-0000-4000-8000-000000000010', name: 'Thẻ thử' },
            transactionType: 'BALANCE_INQUIRY',
            maskedPan: '************1234',
            deliveryStatus: 'RESPONSE_RECEIVED',
            businessOutcome: 'APPROVED',
            lastEventId: '4',
            allowedActions: {},
            resultData: { status: 'VALID', availableBalanceMinor: '1000000' },
            messages: [
              {
                messageId: 'm',
                direction: 'OUTBOUND',
                mti: '0200',
                fields: { 2: '9999990000001234', 35: 'sensitive-track', 52: 'pin-block', 11: '000001' }
              },
              { messageId: 'response', direction: 'INBOUND', mti: '0210', fields: { 39: '00' } }
            ],
            timeline: [{ eventId: '4', eventType: 'RESPONSE_RECEIVED' }],
            reviews: []
          })
        : undefined
  });
  await screen.findByRole('heading', { name: 'Chi tiết giao dịch' });
  await userEvent.click(await screen.findByText('Bản tin ISO gửi / nhận'));
  expect(document.body.textContent).not.toContain('9999990000001234');
  expect(document.body.textContent).not.toContain('sensitive-track');
  expect(document.body.textContent).not.toContain('pin-block');
  expect(screen.getByText('[REDACTED]')).toBeTruthy();
  expect(screen.queryByText('Timeline xử lý')).toBeNull();
  expect(within(screen.getByRole('region', { name: 'Gửi đi' })).getByText('DE11')).toBeTruthy();
  expect(within(screen.getByRole('region', { name: 'Nhận về' })).getByText('DE39')).toBeTruthy();
  expect(screen.getByText('00000000-0000-4000-8000-000000000010')).toBeTruthy();
  expect(screen.getByText('Số dư khả dụng')).toBeTruthy();
  expect(fetch.mock.calls.some(([url]) => /\/timeline|\/messages/.test(url))).toBe(false);
});
it('sends only approved history filters, converts Vietnam time and restores filters from detail', async () => {
  const id = '00000000-0000-4000-8000-000000000099';
  const row = {
    transactionId: id,
    transactionType: 'RETAIL',
    terminal: { name: 'Old POS', tid: 'POS00001' },
    deliveryStatus: 'ACCEPTED',
    acceptedAt: '2026-12-10T03:00:00Z'
  };
  renderApp({
    path: '/transactions',
    user: admin,
    handler: (path) =>
      path.endsWith('/transactions')
        ? ok(page([row]))
        : path.endsWith('/terminals')
          ? ok(page([{ id: 'inactive-pos', name: 'Old POS', tid: 'POS00001', active: false }]))
          : path.endsWith(id)
            ? ok({ ...row, lastEventId: '1', timeline: [], messages: [] })
            : undefined
  });
  await screen.findByRole('link', { name: id.slice(0, 8) + '…' });
  await userEvent.selectOptions(screen.getByLabelText('Thiết bị'), 'inactive-pos');
  await userEvent.selectOptions(screen.getByLabelText('Nghiệp vụ'), 'RETAIL');
  fireEvent.change(screen.getByLabelText('Từ ngày'), { target: { value: '10/12/2026' } });
  fireEvent.change(screen.getByLabelText('Đến ngày'), { target: { value: '10/12/2026' } });
  expect(screen.getByLabelText('Từ ngày').type).toBe('text');
  expect(screen.queryByLabelText('Tiến độ truyền')).toBeNull();
  expect(screen.getByLabelText('Từ khóa').placeholder).toBe('UUID / STAN / RRN');
  await userEvent.click(screen.getByRole('button', { name: 'Tra cứu' }));
  await waitFor(() =>
    expect(fetch.mock.calls.some(([url]) => url.includes('from=2026-12-09T17%3A00%3A00.000Z'))).toBe(true)
  );
  const query = new URL(
    fetch.mock.calls.filter(([url]) => url.includes('/transactions?')).at(-1)[0],
    'http://localhost'
  ).searchParams;
  expect([...query.keys()].sort()).toEqual(['from', 'page', 'size', 'terminalId', 'terminalType', 'to', 'transactionType']);
  expect(query.get('terminalType')).toBe('POS');
  expect(query.get('to')).toBe('2026-12-10T17:00:00.000Z');
  expect(fetch.mock.calls.some(([url]) => url.includes('purpose=HISTORY'))).toBe(true);
  await userEvent.click(screen.getByRole('link', { name: id.slice(0, 8) + '…' }));
  await userEvent.click(await screen.findByRole('link', { name: 'Về lịch sử' }));
  await waitFor(() => expect(screen.getByLabelText('Thiết bị').value).toBe('inactive-pos'));
  expect(screen.getByLabelText('Nghiệp vụ').value).toBe('RETAIL');
  expect(screen.getByLabelText('Từ ngày').value).toBe('10/12/2026');
  expect(screen.getByLabelText('Đến ngày').value).toBe('10/12/2026');
});
it('keeps cash confirmation creator-only even when ADMIN can view the transaction', async () => {
  renderApp({
    path: '/transactions/cash',
    user: admin,
    handler: (path) =>
      path.endsWith('/cash')
        ? ok({
            transactionId: 'cash',
            transactionType: 'CASH',
            requestedBy: { id: 'another-user' },
            deliveryStatus: 'RESPONSE_RECEIVED',
            businessOutcome: 'APPROVED',
            cashOutcome: 'NOT_ATTEMPTED',
            lastEventId: '1',
            allowedActions: { confirmCashResult: true },
            timeline: [],
            messages: []
          })
        : undefined
  });
  await screen.findByText('APPROVED');
  expect(screen.queryByRole('button', { name: 'Đã trả đủ tiền' })).toBeNull();
  expect(screen.queryByRole('button', { name: 'Không trả được tiền' })).toBeNull();
});
it('creates reversal with only a reason and the original path, keeping amount readonly', async () => {
  renderApp({
    path: '/transactions/original',
    user: tester,
    handler: (path, opts) =>
      path.endsWith('/reversals')
        ? ok({ transactionId: 'child', transactionType: 'REVERSAL' })
        : path.endsWith('/original')
          ? ok({
              transactionId: 'original',
              transactionType: 'RETAIL',
              amountMinor: '100000',
              lastEventId: '1',
              allowedActions: { requestReversal: true }
            })
          : path.endsWith('/child')
            ? ok({ transactionId: 'child', transactionType: 'REVERSAL', lastEventId: '2' })
            : undefined
  });
  await userEvent.click(await screen.findByRole('button', { name: 'Yêu cầu Reversal' }));
  const dialog = within(screen.getByRole('dialog'));
  expect(dialog.getByLabelText('Số tiền (VND)').readOnly).toBe(true);
  await userEvent.type(dialog.getByLabelText('Lý do Reversal'), 'Cancel payment');
  await userEvent.click(dialog.getByRole('button', { name: 'Xác nhận' }));
  await waitFor(() =>
    expect(fetch.mock.calls.some(([url]) => url.endsWith('/transactions/child'))).toBe(true)
  );
  const call = fetch.mock.calls.find(
    ([url, opts]) => url.endsWith('/original/reversals') && opts.method === 'POST'
  );
  expect(JSON.parse(call[1].body)).toEqual({ reason: 'Cancel payment' });
  expect(call[1].headers['Idempotency-Key']).toBeTruthy();
});
it('adds an ADMIN review without changing the financial outcome', async () => {
  let notes = [];
  renderApp({
    path: '/transactions/review',
    user: admin,
    handler: (path, opts) => {
      if (path.endsWith('/reviews')) {
        const body = JSON.parse(opts.body);
        notes = [{ reviewId: 'note', action: body.action, note: body.note, reviewedBy: admin }];
        return ok(notes[0]);
      }
      if (path.endsWith('/review'))
        return ok({
          transactionId: 'review',
          transactionType: 'RETAIL',
          businessOutcome: 'APPROVED',
          lastEventId: notes.length ? '5' : '4',
          allowedActions: { addReviewNote: true, markReviewed: true },
          reviews: notes
        });
    }
  });
  await userEvent.click(await screen.findByRole('button', { name: 'Thêm ghi chú' }));
  const dialog = within(screen.getByRole('dialog'));
  await userEvent.type(dialog.getByLabelText('Nội dung ghi chú'), 'Checked against Issuer');
  await userEvent.click(dialog.getByRole('button', { name: 'Xác nhận' }));
  await userEvent.click(await screen.findByText('Ghi chú kiểm tra'));
  await screen.findByText('Checked against Issuer');
  expect(screen.getByText('APPROVED')).toBeTruthy();
  expect(
    JSON.parse(
      fetch.mock.calls.find(([url, opts]) => url.endsWith('/reviews') && opts.method === 'POST')[1].body
    )
  ).toEqual({ action: 'NOTE_ADDED', note: 'Checked against Issuer' });
});
it('refreshes latest history from page zero without discarding its applied filters', async () => {
  renderApp({ path: '/transactions?page=2&size=10&transactionType=RETAIL', user: tester });
  await waitFor(() =>
    expect(screen.getByRole('button', { name: 'Tải giao dịch mới nhất' }).disabled).toBe(false)
  );
  await userEvent.click(screen.getByRole('button', { name: 'Tải giao dịch mới nhất' }));
  await waitFor(() => {
    const url = fetch.mock.calls.filter(([url]) => url.includes('/transactions?')).at(-1)[0];
    expect(new URL(url, 'http://localhost').searchParams.get('page')).toBe('0');
    expect(url).toContain('transactionType=RETAIL');
    expect(url).toContain('size=10');
  });
});
it('requires a detail reload before retrying a review after a lost response', async () => {
  let posts = 0;
  let gets = 0;
  renderApp({
    path: '/transactions/uncertain-note',
    user: admin,
    handler: (path, opts) => {
      if (path.endsWith('/reviews')) {
        posts++;
        throw new TypeError('lost response');
      }
      if (path.endsWith('/uncertain-note')) {
        gets++;
        return ok({
          transactionId: 'uncertain-note',
          transactionType: 'RETAIL',
          lastEventId: '1',
          allowedActions: { addReviewNote: true },
          reviews: []
        });
      }
    }
  });
  await userEvent.click(await screen.findByRole('button', { name: 'Thêm ghi chú' }));
  const dialog = within(screen.getByRole('dialog'));
  await userEvent.type(dialog.getByLabelText('Nội dung ghi chú'), 'Check once');
  await userEvent.click(dialog.getByRole('button', { name: 'Xác nhận' }));
  await screen.findByText(/Chưa rõ ghi chú đã được lưu/);
  expect(dialog.queryByRole('button', { name: 'Xác nhận' })).toBeNull();
  expect(posts).toBe(1);
  const before = gets;
  await userEvent.click(dialog.getByRole('button', { name: 'Tải lại danh sách' }));
  await waitFor(() => expect(gets).toBeGreaterThan(before));
  expect(posts).toBe(1);
});
it('shows response times at millisecond precision in Vietnam time', async () => {
  renderApp({
    path: '/transactions/precise',
    user: tester,
    handler: (path) =>
      path.endsWith('/precise')
        ? ok({
            transactionId: 'precise',
            transactionType: 'RETAIL',
            lastEventId: '1',
            responseReceivedAt: '2026-12-10T03:00:00.050Z'
          })
        : undefined
  });
  expect(await screen.findByText(/10:00:00[.,]050/)).toBeTruthy();
});

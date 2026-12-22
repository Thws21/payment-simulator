import { ATM_ENABLED } from '../../shared/features.js';
import React from 'react';
import { it, expect } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderApp, ok, admin, card, page } from '../../test/render.jsx';

it.each([
  ['CARD', true], ['CARD', false], ['POS', true], ['POS', false], ...(ATM_ENABLED ? [['ATM', true], ['ATM', false]] : [])
])('edits %s without a status checkbox or active field in the save request (%s)', async (type, active) => {
  const resource = type === 'CARD' ? '/test-cards' : '/terminals';
  const merchant = { id: 'merchant-id', name: 'Merchant', mid: 'MERCHANT0000001', mcc: '5411', active: true };
  const row = { id: 'status-fixture', name: 'Fixture', active, terminalType: type, tid: 'TERM0001', location: 'Hanoi', merchant, operatorName: 'Bank', acceptorId: 'ACCEPTOR0000001', mcc: '6011', maskedPan: '************1234' };
  renderApp({ path: type === 'CARD' ? '/admin/cards' : '/admin/terminals', user: admin, handler: (url, opts) => url.endsWith('/merchants') ? ok(page([merchant])) : url.endsWith(resource) ? ok(page([row])) : url.endsWith('/status-fixture') ? ok(row) : undefined });
  if (type !== 'CARD') await userEvent.click(await screen.findByRole('tab', { name: type }));
  await userEvent.click(await screen.findByRole('button', { name: 'Thao tác: Fixture' }));
  await userEvent.click(screen.getByRole('menuitem', { name: 'Sửa' }));
  await waitFor(() => expect(within(screen.getByRole('dialog')).getByLabelText('Tên').value).toBe('Fixture'));
  const dialog = within(screen.getByRole('dialog'));
  expect(dialog.queryByRole('checkbox')).toBeNull();
  await userEvent.type(dialog.getByLabelText('Tên'), ' edited');
  await userEvent.click(dialog.getByRole('button', { name: 'Lưu thay đổi' }));
  await waitFor(() => expect(fetch.mock.calls.some(([url, opts]) => url.endsWith('/status-fixture') && opts.method === 'PATCH')).toBe(true));
  const body = JSON.parse(fetch.mock.calls.find(([url, opts]) => url.endsWith('/status-fixture') && opts.method === 'PATCH')[1].body);
  expect(body.name).toBe('Fixture edited');
  expect(body).not.toHaveProperty('active');
});

it.each([
  ['/admin/users', '/users', null],
  ['/admin/terminals', '/terminals', 'POS'],
  ...(ATM_ENABLED ? [['/admin/terminals', '/terminals', 'ATM']] : []),
  ['/admin/cards', '/test-cards', null]
])('opens centered read-only details for %s %s', async (path, resource, terminalType) => {
  const row = { id: 'detail-fixture', name: 'Detail fixture', username: 'Detail fixture', status: 'ACTIVE', active: true, terminalType, maskedPan: '************1234' };
  renderApp({ path, user: admin, handler: url => url.endsWith(resource) ? ok(page([row])) : url.endsWith('/detail-fixture') ? ok(row) : undefined });
  if (terminalType) await userEvent.click(await screen.findByRole('tab', { name: terminalType }));
  await userEvent.click(await screen.findByRole('button', { name: 'Thao tác: Detail fixture' }));
  await userEvent.click(screen.getByRole('menuitem', { name: 'Xem chi tiết' }));
  const dialog = await screen.findByRole('dialog');
  expect(dialog.classList.contains('editor-dialog')).toBe(true);
  await within(dialog).findByText('detail-fixture');
  expect(within(dialog).queryByRole('textbox')).toBeNull();
  expect(within(dialog).queryByRole('button', { name: 'Lưu thay đổi' })).toBeNull();
  expect(within(dialog).queryByRole('button', { name: /Tiếng Việt|chuyển sang tối|chuyển sang sáng/ })).toBeNull();
  await userEvent.click(within(dialog).getByRole('button', { name: 'Đóng' }));
  expect(screen.queryByRole('dialog')).toBeNull();
});

it.each([
  ['/admin/users', null, 'Quản lý tài khoản'],
  ['/admin/terminals', 'POS', 'Quản lý thiết bị'],
  ...(ATM_ENABLED ? [['/admin/terminals', 'ATM', 'Quản lý thiết bị']] : []),
  ['/admin/cards', null, 'Quản lý thẻ thử']
])('opens a centered create popup without preferences for %s %s', async (path, tab, heading) => {
  renderApp({ path, user: admin });
  await screen.findByRole('heading', { name: heading });
  if (tab) await userEvent.click(screen.getByRole('tab', { name: tab }));
  expect(document.querySelector('.page-heading p')).toBeNull();
  await userEvent.click(screen.getByRole('button', { name: 'Thêm', exact: true }));
  const dialog = screen.getByRole('dialog');
  expect(dialog.classList.contains('editor-panel')).toBe(false);
  expect(dialog.classList.contains('editor-dialog')).toBe(true);
  expect(
    within(dialog).queryByRole('button', { name: /Tiếng Việt|chuyển sang tối|chuyển sang sáng/ })
  ).toBeNull();
  expect(within(dialog).getByRole('button', { name: 'Đóng' })).toBeTruthy();
});

it('creates tester with frontend-only password confirmation and immutable username when editing', async () => {
  const row = { ...admin, id: 'tester-id', role: 'TESTER', status: 'ACTIVE' };
  renderApp({
    path: '/admin/users',
    user: admin,
    handler: (path, options) =>
      path.endsWith('/users') && options.method === 'POST'
        ? ok(row, 'TESTER_CREATED', 201)
        : path.endsWith('/users')
          ? ok(page([row]))
          : undefined
  });
  await screen.findByRole('heading', { name: 'Quản lý tài khoản' });
  await userEvent.click(screen.getByRole('button', { name: 'Thêm' }));
  const dialog = screen.getByRole('dialog');
  await userEvent.type(within(dialog).getByLabelText('Tên đăng nhập'), 'newTester');
  await userEvent.type(within(dialog).getByLabelText('Tên hiển thị'), 'New');
  await userEvent.type(within(dialog).getByLabelText('Mật khẩu'), 'Password!1');
  await userEvent.type(within(dialog).getByLabelText('Xác nhận mật khẩu'), 'wrong');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Lưu thay đổi' }));
  expect(screen.getByText('Mật khẩu xác nhận không khớp.')).toBeTruthy();
  await userEvent.clear(within(dialog).getByLabelText('Xác nhận mật khẩu'));
  await userEvent.type(within(dialog).getByLabelText('Xác nhận mật khẩu'), 'Password!1');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Lưu thay đổi' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  const body = JSON.parse(
    fetch.mock.calls.find(([url, opts]) => url.endsWith('/users') && opts.method === 'POST')[1].body
  );
  expect(body).toEqual({ username: 'newTester', displayName: 'New', password: 'Password!1' });
});
it('reveals card only on demand, clears plaintext when collapsed and never persists it', async () => {
  const pan = '9999990000000012';
  renderApp({
    path: '/admin/cards',
    user: admin,
    handler: (path) =>
      path.endsWith('/reveal')
        ? ok({ id: card.id, pan, expiryYymm: '2912', track2: pan + '=2912101000000' })
        : path.endsWith('/test-cards')
          ? ok(page([card]))
          : path.endsWith(card.id)
            ? ok(card)
            : undefined
  });
  await screen.findByText(card.name);
  expect(fetch.mock.calls.some(([url]) => url.includes('/reveal'))).toBe(false);
  await userEvent.click(screen.getByRole('button', { name: 'Thao tác: ' + card.name }));
  await userEvent.click(screen.getByRole('menuitem', { name: 'Sửa' }));
  expect(screen.getByRole('dialog').classList.contains('editor-dialog')).toBe(true);
  await screen.findByRole('dialog');
  expect(screen.queryByLabelText('PAN')).toBeNull();
  await userEvent.click(screen.getByRole('button', { name: 'Thay dữ liệu thẻ' }));
  await waitFor(() => expect(screen.getByLabelText('PAN').value).toBe(pan));
  await userEvent.click(screen.getByRole('button', { name: 'Thay dữ liệu thẻ' }));
  expect(screen.queryByLabelText('PAN')).toBeNull();
  expect(JSON.stringify(localStorage)).not.toContain(pan);
  expect(JSON.stringify(sessionStorage)).not.toContain(pan);
});
it.skipIf(!ATM_ENABLED)('uses separate POS/ATM forms and backend deletion outcome', async () => {
  const atm = {
    id: 'atm-id',
    name: 'ATM Hà Nội',
    terminalType: 'ATM',
    tid: 'ATM00001',
    operatorName: 'Bank',
    acceptorId: 'ACCEPTOR0000001',
    mcc: '6011',
    location: 'Hanoi',
    active: true
  };
  renderApp({
    path: '/admin/terminals',
    user: admin,
    handler: (path, opts, url) =>
      opts.method === 'DELETE'
        ? ok({ id: atm.id, deletionMode: 'DEACTIVATED' })
        : path.endsWith('/terminals')
          ? ok(page(url.includes('terminalType=ATM') ? [atm] : []))
          : undefined
  });
  await screen.findByRole('heading', { name: 'Quản lý thiết bị' });
  await userEvent.click(screen.getByRole('tab', { name: 'ATM' }));
  await screen.findByRole('button', { name: 'Thao tác: ' + atm.name });
  await userEvent.click(screen.getByRole('button', { name: 'Thao tác: ' + atm.name }));
  await userEvent.click(screen.getByRole('menuitem', { name: 'Xóa' }));
  await userEvent.click(screen.getByRole('button', { name: 'Xác nhận' }));
  await screen.findByText('Đã ngừng hoạt động. Lịch sử liên quan được giữ nguyên.');
});
it('keeps username readonly and confirms discarding unsaved form edits', async () => {
  const row = { id: 'tester-id', username: 'CaseSensitive', displayName: 'Tester', status: 'ACTIVE' };
  renderApp({
    path: '/admin/users',
    user: admin,
    handler: (path) =>
      path.endsWith('/users') ? ok(page([row])) : path.endsWith(row.id) ? ok(row) : undefined
  });
  await screen.findByText(row.username);
  await userEvent.click(screen.getByRole('button', { name: 'Thao tác: ' + row.username }));
  expect(screen.getByRole('menu').closest('.table-scroll')).toBeNull();
  expect(screen.queryByRole('menuitem', { name: 'Xóa' })).toBeNull();
  await userEvent.click(screen.getByRole('menuitem', { name: 'Sửa' }));
  expect(screen.getByRole('dialog').classList.contains('editor-dialog')).toBe(true);
  await waitFor(() =>
    expect(within(screen.getByRole('dialog')).getByLabelText('Tên đăng nhập').readOnly).toBe(true)
  );
  await userEvent.type(within(screen.getByRole('dialog')).getByLabelText('Tên hiển thị'), ' changed');
  await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Đóng' }));
  const confirm = screen.getByRole('dialog', { name: 'Bỏ thay đổi chưa lưu?' });
  await userEvent.click(within(confirm).getByRole('button', { name: 'Bỏ thay đổi' }));
  expect(screen.queryByRole('dialog')).toBeNull();
});
it.skipIf(!ATM_ENABLED)('keeps immutable ATM type and draft values without preference controls in its panel', async () => {
  const atm = {
    id: 'atm-id',
    name: 'ATM',
    terminalType: 'ATM',
    tid: 'ATM00001',
    operatorName: 'Bank',
    acceptorId: 'ACCEPTOR0000001',
    mcc: '6011',
    location: 'Hanoi',
    active: true
  };
  renderApp({
    path: '/admin/terminals',
    user: admin,
    handler: (path, opts, url) =>
      path.endsWith('/terminals')
        ? ok(page(url.includes('terminalType=ATM') ? [atm] : []))
        : path.endsWith(atm.id)
          ? ok(atm)
          : undefined
  });
  await screen.findByRole('tab', { name: 'ATM' });
  await userEvent.click(screen.getByRole('tab', { name: 'ATM' }));
  await screen.findByRole('button', { name: 'Thao tác: ' + atm.name });
  await userEvent.click(screen.getByRole('button', { name: 'Thao tác: ATM' }));
  await userEvent.click(screen.getByRole('menuitem', { name: 'Sửa' }));
  expect(screen.getByRole('dialog').classList.contains('editor-dialog')).toBe(true);
  await waitFor(() =>
    expect(within(screen.getByRole('dialog')).getByLabelText('Loại thiết bị').readOnly).toBe(true)
  );
  await userEvent.type(within(screen.getByRole('dialog')).getByLabelText('Tên'), ' edited');
  expect(within(screen.getByRole('dialog')).queryByRole('button', { name: /Tiếng Việt/ })).toBeNull();
  expect(within(screen.getByRole('dialog')).getByLabelText('Tên').value).toBe('ATM edited');
  expect(within(screen.getByRole('dialog')).getByLabelText('Loại thiết bị').value).toBe('ATM');
});
it('does not send a full PAN in a card search URL and preserves applied filters on refresh', async () => {
  renderApp({ path: '/admin/cards', user: admin });
  await screen.findByRole('heading', { name: 'Quản lý thẻ thử' });
  const search = screen.getByLabelText('Từ khóa');
  await userEvent.type(search, '9999990000000012');
  await userEvent.click(screen.getByRole('button', { name: 'Tra cứu' }));
  expect(fetch.mock.calls.some(([url]) => url.includes('9999990000000012'))).toBe(false);
  expect(screen.getByText('Chỉ tìm theo tên hoặc tối đa 4 số cuối.')).toBeTruthy();
  await userEvent.clear(search);
  await userEvent.type(search, '1234');
  await userEvent.selectOptions(screen.getByLabelText('Trạng thái'), 'false');
  await userEvent.click(screen.getByRole('button', { name: 'Tra cứu' }));
  await waitFor(() =>
    expect(
      fetch.mock.calls.some(([url]) => url.includes('keyword=1234') && url.includes('active=false'))
    ).toBe(true)
  );
  await waitFor(() => expect(screen.getByRole('button', { name: 'Tải lại danh sách' }).disabled).toBe(false));
  await userEvent.click(screen.getByRole('button', { name: 'Tải lại danh sách' }));
  const last = fetch.mock.calls.filter(([url]) => url.includes('/test-cards?')).at(-1)[0];
  expect(last).toContain('keyword=1234');
  expect(last).toContain('active=false');
});
it('discards a reveal response arriving after the card panel closes', async () => {
  let resolve;
  const pending = new Promise((done) => {
    resolve = done;
  });
  renderApp({
    path: '/admin/cards',
    user: admin,
    handler: (path) =>
      path.endsWith('/reveal')
        ? pending
        : path.endsWith('/test-cards')
          ? ok(page([card]))
          : path.endsWith(card.id)
            ? ok(card)
            : undefined
  });
  await screen.findByText(card.name);
  await userEvent.click(screen.getByRole('button', { name: 'Thao tác: ' + card.name }));
  await userEvent.click(screen.getByRole('menuitem', { name: 'Sửa' }));
  expect(screen.getByRole('dialog').classList.contains('editor-dialog')).toBe(true);
  await screen.findByRole('button', { name: 'Thay dữ liệu thẻ' });
  await userEvent.click(screen.getByRole('button', { name: 'Thay dữ liệu thẻ' }));
  await waitFor(() => expect(fetch.mock.calls.some(([url]) => url.endsWith('/reveal'))).toBe(true));
  await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Đóng' }));
  resolve(ok({ pan: '9999990000000012', expiryYymm: '2912', track2: '9999990000000012=2912101000000' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(document.body.textContent).not.toContain('9999990000000012');
  expect(JSON.stringify(localStorage)).not.toContain('9999990000000012');
});
it('filters POS by merchant and retains that selection when reloading', async () => {
  const merchant = { id: 'merchant-id', name: 'Merchant A', mid: 'MERCHANT0000001', active: true };
  renderApp({
    path: '/admin/terminals',
    user: admin,
    handler: (path) => (path.endsWith('/merchants') ? ok(page([merchant])) : undefined)
  });
  await waitFor(() => expect(screen.getByLabelText('Merchant').disabled).toBe(false));
  await userEvent.selectOptions(screen.getByLabelText('Merchant'), merchant.id);
  await userEvent.click(screen.getByRole('button', { name: 'Tra cứu' }));
  await waitFor(() =>
    expect(
      fetch.mock.calls.some(
        ([url]) => url.includes('merchantId=merchant-id') && url.includes('terminalType=POS')
      )
    ).toBe(true)
  );
  await waitFor(() => expect(screen.getByRole('button', { name: 'Tải lại danh sách' }).disabled).toBe(false));
  await userEvent.click(screen.getByRole('button', { name: 'Tải lại danh sách' }));
  expect(fetch.mock.calls.filter(([url]) => url.includes('/terminals?')).at(-1)[0]).toContain(
    'merchantId=merchant-id'
  );
});
it.skipIf(!ATM_ENABLED)('submits ATM fields without POS merchant data', async () => {
  renderApp({
    path: '/admin/terminals',
    user: admin,
    handler: (path, opts) =>
      path.endsWith('/terminals') && opts.method === 'POST'
        ? ok({ id: 'new-atm' }, 'TERMINAL_CREATED', 201)
        : undefined
  });
  await screen.findByRole('tab', { name: 'ATM' });
  await userEvent.click(screen.getByRole('tab', { name: 'ATM' }));
  await userEvent.click(screen.getByRole('button', { name: 'Thêm' }));
  const dialog = within(screen.getByRole('dialog'));
  for (const [label, value] of [
    ['Tên', 'ATM new'],
    ['TID', 'ATM00002'],
    ['Đơn vị vận hành', 'Bank'],
    ['Acceptor ID', 'ACCEPTOR0000001'],
    ['MCC', '6011'],
    ['Địa điểm', 'Hanoi']
  ])
    await userEvent.type(dialog.getByLabelText(label), value);
  expect(dialog.queryByLabelText('Merchant')).toBeNull();
  await userEvent.click(dialog.getByRole('button', { name: 'Lưu thay đổi' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(
    JSON.parse(
      fetch.mock.calls.find(([url, opts]) => url.endsWith('/terminals') && opts.method === 'POST')[1].body
    )
  ).toEqual({
    terminalType: 'ATM',
    name: 'ATM new',
    tid: 'ATM00002',
    operatorName: 'Bank',
    acceptorId: 'ACCEPTOR0000001',
    mcc: '6011',
    location: 'Hanoi'
  });
});

import React from 'react';
import { it, expect } from 'vitest';
import { screen, within, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderApp, admin, tester, ok, page } from '../../test/render.jsx';

const merchant = {
  id: 'merchant-id',
  mid: '48434',
  name: 'Merchant A',
  mcc: '5411',
  location: 'Hanoi',
  active: true
};
function renderMerchants(handler = () => undefined, row = merchant) {
  return renderApp({
    path: '/admin/merchants',
    user: admin,
    handler: (url, opts) =>
      handler(url, opts) ??
      (url.endsWith('/merchants') ? ok(page([row])) : url.endsWith('/merchant-id') ? ok(row) : undefined)
  });
}
async function action(name) {
  await userEvent.click(await screen.findByRole('button', { name: 'Thao tác: Merchant A' }));
  await userEvent.click(screen.getByRole('menuitem', { name }));
}
async function fillMerchant(dialog) {
  for (const [label, value] of [
    ['MID', merchant.mid],
    ['Tên', merchant.name],
    ['MCC', merchant.mcc],
    ['Địa điểm', merchant.location]
  ])
    await userEvent.type(dialog.getByLabelText(label), value);
}
it('lists merchant fields, filters and exposes admin navigation without ATM requests', async () => {
  renderMerchants();
  await screen.findByRole('heading', { name: 'Quản lý merchant' });
  expect(screen.getByRole('link', { name: 'Quản lý merchant' }).getAttribute('href')).toBe(
    '/admin/merchants'
  );
  await screen.findByText(merchant.mid);
  expect(screen.getByText(merchant.mcc)).toBeTruthy();
  await userEvent.type(screen.getByLabelText('Từ khóa'), 'Merchant');
  await userEvent.selectOptions(screen.getByLabelText('Trạng thái'), 'false');
  await userEvent.click(screen.getByRole('button', { name: 'Tra cứu' }));
  await waitFor(() =>
    expect(
      fetch.mock.calls.some(
        ([url]) =>
          url.includes('/merchants?') && url.includes('keyword=Merchant') && url.includes('active=false')
      )
    ).toBe(true)
  );
  expect(fetch.mock.calls.some(([url]) => url.includes('/terminals'))).toBe(false);
});
it('creates merchant in centered popup without status or preferences', async () => {
  renderMerchants((url, opts) =>
    url.endsWith('/merchants') && opts.method === 'POST' ? ok(merchant, 'MERCHANT_CREATED', 201) : undefined
  );
  await userEvent.click(await screen.findByRole('button', { name: 'Thêm', exact: true }));
  const element = screen.getByRole('dialog');
  const dialog = within(element);
  expect(element.classList.contains('editor-dialog')).toBe(true);
  expect(dialog.queryByRole('checkbox')).toBeNull();
  expect(dialog.queryByRole('button', { name: /Tiếng Việt|chuyển sang tối/ })).toBeNull();
  await fillMerchant(dialog);
  await userEvent.click(dialog.getByRole('button', { name: 'Lưu thay đổi' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(
    JSON.parse(
      fetch.mock.calls.find(([url, opts]) => url.endsWith('/merchants') && opts.method === 'POST')[1].body
    )
  ).toEqual({ mid: merchant.mid, name: merchant.name, mcc: merchant.mcc, location: merchant.location });
});
it('validates merchant data and keeps the form open on duplicate MID', async () => {
  renderMerchants((url, opts) =>
    url.endsWith('/merchants') && opts.method === 'POST' ? ok(null, 'MID_ALREADY_EXISTS', 409) : undefined
  );
  await userEvent.click(await screen.findByRole('button', { name: 'Thêm', exact: true }));
  const dialog = within(screen.getByRole('dialog'));
  await fillMerchant(dialog);
  await userEvent.clear(dialog.getByLabelText('MCC'));
  await userEvent.type(dialog.getByLabelText('MCC'), 'xx');
  await userEvent.click(dialog.getByRole('button', { name: 'Lưu thay đổi' }));
  expect(fetch.mock.calls.some(([url, opts]) => url.endsWith('/merchants') && opts.method === 'POST')).toBe(
    false
  );
  await userEvent.clear(dialog.getByLabelText('MCC'));
  await userEvent.type(dialog.getByLabelText('MCC'), '5411');
  await userEvent.click(dialog.getByRole('button', { name: 'Lưu thay đổi' }));
  await dialog.findByText('MID đã tồn tại.');
  expect(dialog.getByLabelText('MID').value).toBe(merchant.mid);
});
it('shows merchant detail including its own MID in centered read-only popup', async () => {
  renderMerchants();
  await action('Xem chi tiết');
  const element = screen.getByRole('dialog');
  await within(element).findByText(merchant.mid);
  expect(element.classList.contains('editor-dialog')).toBe(true);
  expect(within(element).queryByRole('textbox')).toBeNull();
});
it('edits merchant information without overwriting active status', async () => {
  renderMerchants();
  await action('Sửa');
  await waitFor(() =>
    expect(within(screen.getByRole('dialog')).getByLabelText('Tên').value).toBe(merchant.name)
  );
  const dialog = within(screen.getByRole('dialog'));
  expect(dialog.queryByRole('checkbox')).toBeNull();
  await userEvent.type(dialog.getByLabelText('Tên'), ' edited');
  await userEvent.click(dialog.getByRole('button', { name: 'Lưu thay đổi' }));
  await waitFor(() =>
    expect(
      fetch.mock.calls.some(([url, opts]) => url.endsWith('/merchant-id') && opts.method === 'PATCH')
    ).toBe(true)
  );
  const body = JSON.parse(
    fetch.mock.calls.find(([url, opts]) => url.endsWith('/merchant-id') && opts.method === 'PATCH')[1].body
  );
  expect(body.name).toBe('Merchant A edited');
  expect(body).not.toHaveProperty('active');
});
it.each([
  [true, 'Ngừng hoạt động', false],
  [false, 'Kích hoạt', true]
])('changes merchant status through confirmed action (%s)', async (active, label, expected) => {
  renderMerchants(() => undefined, { ...merchant, active });
  await action(label);
  await userEvent.click(
    within(screen.getByRole('dialog')).getByRole('button', { name: 'Xác nhận', exact: true })
  );
  await waitFor(() =>
    expect(
      fetch.mock.calls.some(([url, opts]) => url.endsWith('/merchant-id') && opts.method === 'PATCH')
    ).toBe(true)
  );
  expect(
    JSON.parse(
      fetch.mock.calls.find(([url, opts]) => url.endsWith('/merchant-id') && opts.method === 'PATCH')[1].body
    )
  ).toEqual({ active: expected });
});
it('explains retained references on delete and handles deactivation receipt', async () => {
  renderMerchants((url, opts) =>
    opts.method === 'DELETE' ? ok({ deletionMode: 'DEACTIVATED' }) : undefined
  );
  await action('Xóa');
  expect(within(screen.getByRole('dialog')).getByText(/merchant còn tham chiếu/i)).toBeTruthy();
  await userEvent.click(
    within(screen.getByRole('dialog')).getByRole('button', { name: 'Xác nhận', exact: true })
  );
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(
    fetch.mock.calls.some(([url, opts]) => url.endsWith('/merchant-id') && opts.method === 'DELETE')
  ).toBe(true);
});
it('denies tester access and hides merchant navigation', async () => {
  renderApp({ path: '/admin/merchants', user: tester });
  await screen.findByText('Bạn không có quyền truy cập màn hình này.');
  expect(screen.queryByRole('link', { name: 'Quản lý merchant' })).toBeNull();
  expect(fetch.mock.calls.some(([url]) => url.includes('/merchants'))).toBe(false);
});
it('keeps quick merchant creation in POS and selects the created merchant', async () => {
  renderApp({
    path: '/admin/terminals',
    user: admin,
    handler: (url, opts) =>
      url.endsWith('/merchants')
        ? opts.method === 'POST'
          ? ok(merchant, 'MERCHANT_CREATED', 201)
          : ok(page([]))
        : undefined
  });
  await userEvent.click(await screen.findByRole('button', { name: 'Thêm', exact: true }));
  await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Thêm merchant' }));
  const dialog = within(screen.getByRole('dialog', { name: 'Thêm merchant' }));
  await fillMerchant(dialog);
  await userEvent.click(dialog.getByRole('button', { name: 'Lưu thay đổi' }));
  await waitFor(() => expect(screen.getAllByRole('dialog')).toHaveLength(1));
  expect(within(screen.getByRole('dialog')).getByLabelText('Merchant').value).toBe(merchant.id);
});

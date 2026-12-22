import React from 'react';
import { it, expect } from 'vitest';
import { screen, within, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderApp, admin, ok, page, card } from '../../test/render.jsx';

it('filters cards by all, Admin or tester and resets the owner filter', async () => {
  renderApp({ path: '/admin/cards', user: admin, handler: (path, options, url) => {
    if (path.endsWith('/users')) return ok(page([{ id: 'tester-id', username: 'TesterOne' }]));
    if (path.endsWith('/test-cards')) return ok(page([card]));
  } });
  const select = await screen.findByLabelText('Người phụ trách');
  await screen.findByRole('option', { name: 'TesterOne' });
  expect(within(select).getAllByRole('option').map(option => option.textContent)).toEqual(['Tất cả', 'Admin', 'TesterOne']);
  for (const owner of ['ADMIN', 'tester-id', '']) {
    await userEvent.selectOptions(select, owner);
    await userEvent.click(screen.getByRole('button', { name: 'Tra cứu' }));
    await waitFor(() => {
      const url = fetch.mock.calls.filter(([url]) => new URL(url, 'http://localhost').pathname.endsWith('/test-cards')).at(-1)[0];
      const query = new URL(url, 'http://localhost').searchParams;
      expect(query.get('responsible')).toBe(owner || null);
      expect(query.get('page')).toBe('0');
    });
  }
  await userEvent.selectOptions(select, 'ADMIN');
  await userEvent.click(screen.getByRole('button', { name: 'Tra cứu' }));
  await userEvent.click(screen.getByRole('button', { name: 'Đặt lại' }));
  await waitFor(() => expect(select.value).toBe(''));
});

it('assigns a card and revokes it through the admin popup without changing card data', async () => {
  let current = { ...card, assignedTesterId: null, assignedTesterUsername: null };
  renderApp({
    path: '/admin/cards',
    user: admin,
    handler: (path, options, url) => {
      if (path.endsWith('/users')) {
        expect(new URL(url, 'http://localhost').searchParams.get('status')).toBe('ACTIVE');
        return ok(page([{ id: 'tester-id', username: 'TesterOne' }]));
      }
      if (path.endsWith('/assignment')) {
        const body = JSON.parse(options.body);
        expect(options.method).toBe('PUT');
        expect(Object.keys(body)).toEqual(['testerId']);
        current = {
          ...current,
          assignedTesterId: body.testerId,
          assignedTesterUsername: body.testerId ? 'TesterOne' : null
        };
        return ok(current);
      }
      if (path.endsWith('/test-cards')) return ok(page([current]));
    }
  });
  await screen.findByText(card.name);
  for (const assigned of [true, false]) {
    await userEvent.click(screen.getByRole('button', { name: 'Thao tác: ' + card.name }));
    await userEvent.click(screen.getByRole('menuitem', { name: 'Phân công thẻ' }));
    const dialog = within(screen.getByRole('dialog'));
    await dialog.findByRole('option', { name: 'TesterOne' });
    await userEvent.selectOptions(dialog.getByLabelText('Người phụ trách'), assigned ? 'tester-id' : '');
    await userEvent.click(dialog.getByRole('button', { name: 'Lưu thay đổi' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    await within(screen.getByRole('table')).findByText(assigned ? 'TesterOne' : 'Admin');
  }
  expect(fetch.mock.calls.filter(([url, options]) => options.method === 'PUT')).toHaveLength(2);
});

it('keeps assignment draft visible when the selected tester becomes unavailable', async () => {
  renderApp({
    path: '/admin/cards',
    user: admin,
    handler: (path) => {
      if (path.endsWith('/test-cards')) return ok(page([card]));
      if (path.endsWith('/users')) return ok(page([{ id: 'tester-id', username: 'TesterOne' }]));
      if (path.endsWith('/assignment')) return ok(null, 'ASSIGNED_TESTER_UNAVAILABLE', 422);
    }
  });
  await userEvent.click(await screen.findByRole('button', { name: 'Thao tác: ' + card.name }));
  await userEvent.click(screen.getByRole('menuitem', { name: 'Phân công thẻ' }));
  const dialog = within(screen.getByRole('dialog'));
  await dialog.findByRole('option', { name: 'TesterOne' });
  await userEvent.selectOptions(dialog.getByLabelText('Người phụ trách'), 'tester-id');
  await userEvent.click(dialog.getByRole('button', { name: 'Lưu thay đổi' }));
  await dialog.findByRole('alert');
  expect(dialog.getByLabelText('Người phụ trách').value).toBe('tester-id');
});

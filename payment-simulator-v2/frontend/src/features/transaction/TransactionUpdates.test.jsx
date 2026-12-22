import React from 'react';
import { it, expect, vi } from 'vitest';
import { screen, act, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderApp, ok, tester, admin, page } from '../../test/render.jsx';
import { createTransactionEvents, mergeTransaction } from './TransactionEvents.js';
it('orders string event IDs numerically and ignores duplicate or older events', () => {
  const bus = createTransactionEvents();
  const changes = [];
  bus.subscribe((value) => changes.push(value));
  for (const [eventId, outcome] of [
    ['9', 'UNKNOWN'],
    ['10', 'APPROVED'],
    ['10', 'DECLINED'],
    ['8', 'UNKNOWN']
  ])
    bus.receive({
      type: 'TRANSACTION_UPDATED',
      eventId,
      data: { transactionId: 'tx', businessOutcome: outcome }
    });
  expect(changes).toHaveLength(2);
  expect(bus.get('tx').businessOutcome).toBe('APPROVED');
  expect(
    mergeTransaction(bus.get('tx'), {
      transactionId: 'tx',
      lastEventId: '9',
      businessOutcome: 'UNKNOWN',
      messages: []
    }).businessOutcome
  ).toBe('APPROVED');
});
it('updates visible history rows without inserting new transactions or applying a removed status filter', async () => {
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
  const row = {
    transactionId: 'visible',
    transactionType: 'RETAIL',
    deliveryStatus: 'WAITING_RESPONSE',
    businessOutcome: 'NOT_EVALUATED'
  };
  renderApp({
    path: '/transactions?deliveryStatus=WAITING_RESPONSE',
    user: tester,
    handler: (path) =>
      path.endsWith('/transactions')
        ? ok(page([row]))
        : path.endsWith('/visible')
          ? ok({ ...row, lastEventId: '1' })
          : undefined
  });
  await screen.findByRole('link', { name: 'visible…' });
  await act(async () =>
    socket.onmessage({
      data: JSON.stringify({
        type: 'TRANSACTION_UPDATED',
        eventId: '5',
        data: { transactionId: 'new-row', transactionType: 'RETAIL', deliveryStatus: 'WAITING_RESPONSE' }
      })
    })
  );
  expect(screen.queryByRole('link', { name: 'new-row…' })).toBeNull();
  await act(async () =>
    socket.onmessage({
      data: JSON.stringify({
        type: 'TRANSACTION_UPDATED',
        eventId: '6',
        data: {
          transactionId: 'visible',
          transactionType: 'RETAIL',
          businessOutcome: 'APPROVED',
          deliveryStatus: 'RESPONSE_RECEIVED'
        }
      })
    })
  );
  expect(screen.getByRole('link', { name: 'visible…' })).toBeTruthy();
  expect(
    fetch.mock.calls
      .filter(([url]) => url.includes('/transactions?'))
      .every(([url]) => !new URL(url, 'http://localhost').searchParams.has('deliveryStatus'))
  ).toBe(true);
});
it('refreshes detail on socket reconnect without posting a new transaction and preserves expanded sections', async () => {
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
    path: '/transactions/reconnect',
    user: tester,
    handler: (path) =>
      path.endsWith('/reconnect')
        ? ok({
            transactionId: 'reconnect',
            transactionType: 'RETAIL',
            lastEventId: String(++gets),
            businessOutcome: gets > 1 ? 'APPROVED' : 'NOT_EVALUATED',
            messages: [],
            timeline: []
          })
        : undefined
  });
  await screen.findByText('NOT_EVALUATED');
  await userEvent.click(screen.getByText('Bản tin ISO gửi / nhận'));
  expect(screen.getByText('Bản tin ISO gửi / nhận').closest('details').open).toBe(true);
  await act(async () => socket.onopen());
  await screen.findByText('APPROVED');
  expect(screen.getByText('Bản tin ISO gửi / nhận').closest('details').open).toBe(true);
  expect(fetch.mock.calls.some(([, opts]) => opts.method === 'POST')).toBe(false);
});
it('preserves an unsaved review note while a WebSocket update refreshes detail', async () => {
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
  let gets = 0;
  let finish;
  const pending = new Promise((resolve) => {
    finish = resolve;
  });
  const view = {
    transactionId: 'draft',
    transactionType: 'RETAIL',
    lastEventId: '1',
    allowedActions: { addReviewNote: true },
    reviews: []
  };
  renderApp({
    path: '/transactions/draft',
    user: admin,
    handler: (path) => (path.endsWith('/draft') ? (++gets === 1 ? ok(view) : pending) : undefined)
  });
  await userEvent.click(await screen.findByRole('button', { name: 'Thêm ghi chú' }));
  await userEvent.type(
    within(screen.getByRole('dialog')).getByLabelText('Nội dung ghi chú'),
    'Unfinished review'
  );
  await act(async () =>
    socket.onmessage({
      data: JSON.stringify({
        type: 'TRANSACTION_UPDATED',
        eventId: '2',
        data: { transactionId: 'draft', transactionType: 'RETAIL', allowedActions: { addReviewNote: true } }
      })
    })
  );
  expect(within(screen.getByRole('dialog')).getByLabelText('Nội dung ghi chú').value).toBe(
    'Unfinished review'
  );
  await act(async () => finish(ok({ ...view, lastEventId: '2' })));
  expect(within(screen.getByRole('dialog')).getByLabelText('Nội dung ghi chú').value).toBe(
    'Unfinished review'
  );
});
it('keeps a newer WebSocket result when a slower detail response arrives', async () => {
  let socket, resolve;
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
  const stale = new Promise((done) => {
    resolve = done;
  });
  renderApp({
    path: '/transactions/tx',
    user: tester,
    handler: (path) =>
      path.endsWith('/tx')
        ? ++gets === 1
          ? ok({
              transactionId: 'tx',
              transactionType: 'RETAIL',
              lastEventId: '1',
              businessOutcome: 'NOT_EVALUATED',
              timeline: [],
              messages: []
            })
          : stale
        : undefined
  });
  await screen.findByText('NOT_EVALUATED');
  await act(async () =>
    socket.onmessage({
      data: JSON.stringify({
        type: 'TRANSACTION_UPDATED',
        eventId: '12',
        data: {
          transactionId: 'tx',
          transactionType: 'RETAIL',
          businessOutcome: 'APPROVED',
          deliveryStatus: 'RESPONSE_RECEIVED'
        }
      })
    })
  );
  expect(screen.getByText('APPROVED')).toBeTruthy();
  await act(async () =>
    resolve(
      ok({
        transactionId: 'tx',
        transactionType: 'RETAIL',
        lastEventId: '2',
        businessOutcome: 'NOT_EVALUATED',
        timeline: [],
        messages: []
      })
    )
  );
  await waitFor(() => expect(screen.getByText('APPROVED')).toBeTruthy());
  expect(screen.queryByText('NOT_EVALUATED')).toBeNull();
});

import { it, expect, beforeEach } from 'vitest';
import { PendingSubmissionStore } from './PendingSubmissionStore.js';
beforeEach(() => sessionStorage.clear());
const body = { transactionType: 'RETAIL', terminalId: 'terminal', testCardId: 'card', amountMinor: '100000' };
it('recovers an unchanged command only for its originating user', () => {
  PendingSubmissionStore.save('owner', 'key', body);
  expect(PendingSubmissionStore.find('owner', 'key').body).toEqual(body);
  expect(PendingSubmissionStore.list('other')).toEqual([]);
  expect(() => PendingSubmissionStore.save('owner', 'key', { ...body, amountMinor: '200000' })).toThrow();
  PendingSubmissionStore.clear('owner', 'key');
  expect(PendingSubmissionStore.find('owner', 'key')).toBeNull();
});
it('rejects sensitive fields instead of writing them to browser storage', () => {
  expect(() => PendingSubmissionStore.save('owner', 'key', { ...body, pan: '9999990000000012' })).toThrow();
  expect(JSON.stringify(sessionStorage)).not.toContain('9999990000000012');
});
it('recovers after component remount without exposing another account request', () => {
  PendingSubmissionStore.save('first-user', 'first-key', body);
  const record = PendingSubmissionStore.list('first-user')[0];
  expect(record.key).toBe('first-key');
  expect(PendingSubmissionStore.persistent('first-user', 'first-key')).toBe(true);
  expect(PendingSubmissionStore.list('second-user')).toEqual([]);
  PendingSubmissionStore.clear('first-user', 'first-key');
});

import { useEffect, useRef, useState } from 'react';
import { ApiError, apiRequest } from '../../shared/api/client.js';
import { useSession } from '../../shared/auth/SessionContext.jsx';
import { PendingSubmissionStore } from './PendingSubmissionStore.js';
import { createIdempotencyKey } from './createIdempotencyKey.js';
const inFlight = new Set();
export function pendingChanged() {
  window.dispatchEvent(new Event('acq-pending-changed'));
}
export function useFinancialCommand(onAccepted) {
  const { user } = useSession();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const lock = useRef(false);
  const [pendingKey, setPendingKey] = useState(null);
  useEffect(() => {
    const check = () => {
      if (pendingKey && !PendingSubmissionStore.find(user.id, pendingKey)) setPendingKey(null);
    };
    window.addEventListener('acq-pending-changed', check);
    return () => window.removeEventListener('acq-pending-changed', check);
  }, [user.id, pendingKey]);
  async function send(record) {
    const scope = user.id + ':' + record.key;
    if (lock.current || inFlight.has(scope)) return;
    lock.current = true;
    inFlight.add(scope);
    setBusy(true);
    setError(null);
    setPendingKey(record.key);
    try {
      const result = await apiRequest(record.path, {
        method: 'POST',
        body: record.body,
        idempotencyKey: record.key
      });
      PendingSubmissionStore.clear(user.id, record.key);
      setPendingKey(null);
      pendingChanged();
      onAccepted(result.data);
    } catch (failure) {
      const definite =
        (failure.status >= 400 && failure.status < 500 && failure.code !== 'IDEMPOTENCY_CONFLICT') ||
        ['ACQ_NOT_READY', 'REVERSAL_POLICY_UNAVAILABLE'].includes(failure.code);
      if (definite) {
        PendingSubmissionStore.clear(user.id, record.key);
        setPendingKey(null);
        pendingChanged();
      }
      setError(failure);
    } finally {
      inFlight.delete(scope);
      lock.current = false;
      setBusy(false);
    }
  }
  function submit(body, options) {
    if (lock.current) return;
    const existing = PendingSubmissionStore.list(user.id).find((record) => {
      if (record.path !== (options?.path || '/transactions')) return false;
      // An explicit, different create intent may coexist with an unresolved one.
      // Cash/reversal commands for the same original must first be resolved.
      return (
        (options?.commandType && options.commandType !== 'CREATE_TRANSACTION') ||
        JSON.stringify(record.body) === JSON.stringify(body)
      );
    });
    if (existing) {
      setPendingKey(existing.key);
      setError(new ApiError('REQUEST_UNRESOLVED'));
      return;
    }
    const record = PendingSubmissionStore.save(user.id, createIdempotencyKey(), body, options);
    pendingChanged();
    return send(record);
  }
  function clearError() {
    if (lock.current || pendingKey) return false;
    setError(null);
    return true;
  }
  return { submit, retry: send, clearError, error, busy, pending: !!pendingKey };
}

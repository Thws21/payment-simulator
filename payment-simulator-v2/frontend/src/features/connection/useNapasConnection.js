import { useCallback, useEffect, useRef, useState } from 'react';
import { useSession } from '../../shared/auth/SessionContext.jsx';
import { apiRequest } from '../../shared/api/client.js';
const path = '/system/napas-connection';
export function useNapasConnection() {
  const { connectionEvents, socketStatus } = useSession();
  const [state, setState] = useState(connectionEvents.get);
  const [loading, setLoading] = useState(false),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(null),
    [receipt, setReceipt] = useState(null);
  const current = useRef(state),
    generation = useRef(0),
    controller = useRef(null),
    mounted = useRef(false),
    lock = useRef(false);
  const previousSocket = useRef(socketStatus);
  const retired = useRef(new Set());
  function apply(next) {
    if (!next?.runtimeId || !/^\d+$/.test(next.connectionSequence)) return;
    if (retired.current.has(next.runtimeId)) return;
    const old = current.current;
    if (old?.runtimeId === next.runtimeId && BigInt(old.connectionSequence) > BigInt(next.connectionSequence))
      return;
    if (old && old.runtimeId !== next.runtimeId) retired.current.add(old.runtimeId);
    current.current = next;
    setState(next);
    if (next.status !== 'CONNECTING') {
      setReceipt(code => code === 'NAPAS_CONNECT_REQUEST_ACCEPTED' ? null : code);
    }
  }
  const refresh = useCallback(async () => {
    controller.current?.abort();
    const abort = new AbortController();
    controller.current = abort;
    const at = ++generation.current,
      revision = connectionEvents.revision();
    setLoading(true);
    setError(null);
    try {
      const result = await apiRequest(path, { signal: abort.signal });
      if (!mounted.current || at !== generation.current) return;
      const recent = connectionEvents.get();
      if (connectionEvents.revision() !== revision && recent?.runtimeId !== result.data.runtimeId) return;
      apply(result.data);
    } catch (failure) {
      if (mounted.current && at === generation.current && failure.name !== 'AbortError') setError(failure);
    } finally {
      if (mounted.current && at === generation.current) setLoading(false);
    }
  }, [connectionEvents]);
  useEffect(() => {
    mounted.current = true;
    refresh();
    return () => {
      mounted.current = false;
      generation.current++;
      controller.current?.abort();
    };
  }, [refresh]);
  useEffect(
    () =>
      connectionEvents.subscribe((next) => {
        const changedRuntime = current.current && current.current.runtimeId !== next.runtimeId;
        apply(next);
        if (changedRuntime) refresh();
      }),
    [connectionEvents, refresh]
  );
  useEffect(() => {
    if (previousSocket.current !== socketStatus && socketStatus === 'connected') refresh();
    previousSocket.current = socketStatus;
  }, [socketStatus, refresh]);
  async function command(action) {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setError(null);
    setReceipt(null);
    const revision = connectionEvents.revision();
    try {
      const result = await apiRequest(path + '/' + action, { method: 'POST' });
      if (!mounted.current) return;
      if (
        revision === connectionEvents.revision() ||
        connectionEvents.get()?.runtimeId === result.data.runtimeId
      )
        apply(result.data);
      if (result.code !== 'NAPAS_CONNECT_REQUEST_ACCEPTED' || current.current?.status === 'CONNECTING') {
        setReceipt(result.code);
      }
    } catch (failure) {
      if (mounted.current) {
        setError(failure);
        refreshAfterFailure();
      }
    } finally {
      lock.current = false;
      if (mounted.current) setBusy(false);
    }
  }
  function refreshAfterFailure() {
    // Keep command error visible; read snapshot without retrying the command.
    const revision = connectionEvents.revision();
    apiRequest(path)
      .then((result) => {
        if (mounted.current && revision === connectionEvents.revision()) apply(result.data);
      })
      .catch(() => {});
  }
  return {
    state,
    loading,
    busy,
    error,
    receipt,
    refresh,
    connect: () => command('connect'),
    disconnect: () => command('disconnect')
  };
}

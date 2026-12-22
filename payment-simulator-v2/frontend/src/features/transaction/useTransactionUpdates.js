import { useCallback, useEffect, useRef, useState } from 'react';
import { apiRequest } from '../../shared/api/client.js';
import { useSession } from '../../shared/auth/SessionContext.jsx';
import { useI18n } from '../../shared/preferences/UiPreferences.jsx';
import { mergeTransaction } from './TransactionEvents.js';
export function useTransactionUpdates(transactionId, initialView = null) {
  const { transactionEvents, socketStatus } = useSession();
  const { language } = useI18n();
  const [view, setView] = useState(null);
  const [error, setError] = useState(null);
  const [loading, setLoading] = useState(false);
  const epoch = useRef(0);
  const active = useRef(null);
  const controller = useRef(null);
  const previousSocket = useRef(socketStatus);
  const previousLanguage = useRef(language);
  const refresh = useCallback(async () => {
    if (!transactionId) return;
    controller.current?.abort();
    const abort = new AbortController();
    controller.current = abort;
    const at = ++epoch.current;
    setLoading(true);
    setError(null);
    try {
      const response = await apiRequest('/transactions/' + encodeURIComponent(transactionId), {
        signal: abort.signal
      });
      if (at === epoch.current && active.current === transactionId)
        setView((current) =>
          mergeTransaction(mergeTransaction(current, response.data), transactionEvents.get(transactionId))
        );
    } catch (failure) {
      if (at === epoch.current && failure.name !== 'AbortError') setError(failure);
    } finally {
      if (at === epoch.current) setLoading(false);
    }
  }, [transactionId, transactionEvents]);
  useEffect(() => {
    active.current = transactionId;
    setView(mergeTransaction(initialView, transactionEvents.get(transactionId)));
    setError(null);
    refresh();
    return () => {
      active.current = null;
      epoch.current++;
      controller.current?.abort();
    };
  }, [transactionId, refresh]);
  useEffect(
    () =>
      transactionEvents.subscribe((next) => {
        if (next.transactionId !== transactionId) return;
        setView((current) => mergeTransaction(current, next));
        refresh();
      }),
    [transactionEvents, transactionId, refresh]
  );
  useEffect(() => {
    if (previousSocket.current !== socketStatus && ['connected', 'disconnected'].includes(socketStatus))
      refresh();
    previousSocket.current = socketStatus;
  }, [socketStatus, refresh]);
  useEffect(() => {
    if (previousLanguage.current !== language) refresh();
    previousLanguage.current = language;
  }, [language, refresh]);
  return {
    view:
      view?.transactionId === transactionId
        ? view
        : mergeTransaction(initialView, transactionEvents.get(transactionId)),
    error,
    loading,
    refresh
  };
}

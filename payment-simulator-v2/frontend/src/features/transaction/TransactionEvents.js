export function eventNumber(value) {
  try {
    return BigInt(value || '0');
  } catch {
    return 0n;
  }
}
export function mergeTransaction(current, next) {
  if (!next) return current;
  if (!current || current.transactionId !== next.transactionId) return next;
  if (eventNumber(current.lastEventId) > eventNumber(next.lastEventId)) return { ...next, ...current };
  return { ...current, ...next };
}
export function createTransactionEvents() {
  const latest = new Map();
  const listeners = new Set();
  return {
    get: (id) => latest.get(id),
    subscribe(listener) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    receive(message) {
      if (
        message?.type !== 'TRANSACTION_UPDATED' ||
        !message.data?.transactionId ||
        !/^\d+$/.test(message.eventId)
      )
        return;
      const id = message.data.transactionId;
      if (eventNumber(latest.get(id)?.lastEventId) >= eventNumber(message.eventId)) return;
      const value = { ...message.data, lastEventId: message.eventId };
      latest.delete(id);
      latest.set(id, value);
      if (latest.size > 256) latest.delete(latest.keys().next().value);
      listeners.forEach((listener) => listener(value));
    }
  };
}

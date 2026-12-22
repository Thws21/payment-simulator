export function createConnectionEvents() {
  let latest = null,
    revision = 0;
  const listeners = new Set();
  const retired = new Set();
  return {
    get: () => latest,
    revision: () => revision,
    subscribe(listener) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    receive(message) {
      if (
        message?.type !== 'NAPAS_CONNECTION_UPDATED' ||
        !message.data?.runtimeId ||
        !/^\d+$/.test(message.data.connectionSequence)
      )
        return;
      const next = message.data;
      if (retired.has(next.runtimeId)) return;
      if (
        latest?.runtimeId === next.runtimeId &&
        BigInt(latest.connectionSequence) >= BigInt(next.connectionSequence)
      )
        return;
      if (latest && latest.runtimeId !== next.runtimeId) retired.add(latest.runtimeId);
      latest = next;
      revision++;
      listeners.forEach((listener) => listener(next));
    }
  };
}

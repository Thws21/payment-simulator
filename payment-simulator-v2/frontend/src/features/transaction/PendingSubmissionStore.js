// Only command references are retained. No card payload, credentials or API response.
const prefix = 'acq-pending:';
const fallback = new Map();
const fields = {
  CREATE_TRANSACTION: ['transactionType', 'terminalId', 'testCardId', 'amountMinor'],
  CASH_RESULT: ['cashOutcome'],
  REVERSAL: ['reason']
};
function storage() {
  try {
    return window.sessionStorage;
  } catch {
    return null;
  }
}
function name(user, key) {
  return prefix + encodeURIComponent(user) + ':' + encodeURIComponent(key);
}
function validate(body, commandType) {
  const allowed = fields[commandType];
  if (
    !allowed ||
    !body ||
    Object.keys(body).some((key) => !allowed.includes(key)) ||
    Object.values(body).some((value) => typeof value !== 'string')
  )
    throw new Error('INVALID_PENDING_COMMAND');
  if (
    commandType === 'CREATE_TRANSACTION' &&
    (!['RETAIL', 'CASH', 'BALANCE_INQUIRY', 'MINI_STATEMENT'].includes(body.transactionType) ||
      !body.terminalId ||
      !body.testCardId)
  )
    throw new Error('INVALID_PENDING_COMMAND');
  if (
    commandType === 'CREATE_TRANSACTION' &&
    (['RETAIL', 'CASH'].includes(body.transactionType)
      ? !/^\d{1,10}$/.test(body.amountMinor || '')
      : body.amountMinor !== undefined)
  )
    throw new Error('INVALID_PENDING_COMMAND');
  if (commandType === 'CASH_RESULT' && !['FULL_DISPENSED', 'NOT_DISPENSED'].includes(body.cashOutcome))
    throw new Error('INVALID_PENDING_COMMAND');
  if (commandType === 'REVERSAL' && (!body.reason?.trim() || body.reason.length > 500))
    throw new Error('INVALID_PENDING_COMMAND');
}
function read(user, key) {
  const id = name(user, key);
  let raw;
  try {
    raw = storage()?.getItem(id);
  } catch {
    /* memory fallback for restricted storage */
  }
  const value = raw || fallback.get(id);
  if (!value) return null;
  try {
    const record = JSON.parse(value);
    validate(record.body, record.commandType);
    if (!/^\/transactions(?:\/[a-zA-Z0-9-]+\/(?:cash-result|reversals))?$/.test(record.path)) return null;
    return record;
  } catch {
    return null;
  }
}
export const PendingSubmissionStore = {
  save(user, key, body, { path = '/transactions', commandType = 'CREATE_TRANSACTION' } = {}) {
    validate(body, commandType);
    if (!/^\/transactions(?:\/[a-zA-Z0-9-]+\/(?:cash-result|reversals))?$/.test(path))
      throw new Error('INVALID_PENDING_PATH');
    const old = read(user, key);
    if (old && (JSON.stringify(old.body) !== JSON.stringify(body) || old.path !== path))
      throw new Error('PENDING_COMMAND_IMMUTABLE');
    const record = old || { key, body: { ...body }, path, commandType, createdAt: new Date().toISOString() };
    const raw = JSON.stringify(record);
    fallback.set(name(user, key), raw);
    try {
      storage()?.setItem(name(user, key), raw);
    } catch {
      /* displayed by persistent() */
    }
    return record;
  },
  find: read,
  list(user) {
    const keys = new Set([...fallback.keys()]);
    try {
      const target = storage();
      for (let i = 0; i < (target?.length || 0); i++) keys.add(target.key(i));
    } catch {
      /* memory is still usable */
    }
    const start = prefix + encodeURIComponent(user) + ':';
    return [...keys]
      .filter((key) => key?.startsWith(start))
      .map((key) => read(user, decodeURIComponent(key.slice(start.length))))
      .filter(Boolean);
  },
  clear(user, key) {
    fallback.delete(name(user, key));
    try {
      storage()?.removeItem(name(user, key));
    } catch {
      /* best effort */
    }
  },
  persistent(user, key) {
    try {
      return !!storage()?.getItem(name(user, key));
    } catch {
      return false;
    }
  }
};

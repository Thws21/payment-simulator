import React, { useEffect, useRef, useState } from 'react';
import { ATM_ENABLED } from '../../shared/features.js';
import { useNavigate } from 'react-router';
import { apiRequest } from '../../shared/api/client.js';
import { useSession } from '../../shared/auth/SessionContext.jsx';
import { useI18n } from '../../shared/preferences/UiPreferences.jsx';
import { ErrorNotice } from '../../shared/components/Form.jsx';
import { PendingSubmissionStore } from './PendingSubmissionStore.js';
import { pendingChanged, useFinancialCommand } from './useFinancialCommand.js';
export function PendingCommands({ onResolved }) {
  const { user } = useSession();
  const { t } = useI18n();
  const navigate = useNavigate();
  const [records, setRecords] = useState(() => PendingSubmissionStore.list(user.id));
  const [looking, setLooking] = useState(false);
  const [error, setError] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const lock = useRef(false);
  const accepted = (view) =>
    onResolved ? onResolved(view) : navigate('/transactions/' + view.transactionId);
  const command = useFinancialCommand(accepted);
  useEffect(() => {
    const update = () => setRecords(PendingSubmissionStore.list(user.id));
    update();
    window.addEventListener('acq-pending-changed', update);
    return () => window.removeEventListener('acq-pending-changed', update);
  }, [user.id]);
  async function resolve(record) {
    if (lock.current || command.busy) return;
    lock.current = true;
    setLooking(true);
    setError(null);
    setNotFound(false);
    try {
      const result = await apiRequest('/submissions/' + encodeURIComponent(record.key));
      PendingSubmissionStore.clear(user.id, record.key);
      pendingChanged();
      accepted(result.data);
    } catch (failure) {
      if (failure.code === 'SUBMISSION_NOT_FOUND_YET') setNotFound(true);
      else setError(failure);
    } finally {
      lock.current = false;
      setLooking(false);
    }
  }
  const visibleRecords = records.filter(record => ATM_ENABLED || (
    record.commandType !== 'CASH_RESULT' && !['CASH', 'MINI_STATEMENT'].includes(record.body.transactionType)
  ));
  if (!visibleRecords.length) return <ErrorNotice error={command.error} />;
  return (
    <section className="pending-commands notice">
      <h2>{t('pendingCommands')}</h2>
      <p>{t('unresolvedHint')}</p>
      {visibleRecords.map((record) => (
        <article key={record.key}>
          <p>
            <strong>
              {t(
                record.body.transactionType ||
                  (record.commandType === 'REVERSAL' ? 'REVERSAL' : 'confirmCash')
              )}
            </strong>{' '}
            ·{' '}
            <span className="mono">
              {t('pendingKey')}: {record.key}
            </span>
          </p>
          {!PendingSubmissionStore.persistent(user.id, record.key) && (
            <p role="alert">{t('storageUnavailable')}</p>
          )}
          <div className="inline-actions">
            <button
              type="button"
              className="button secondary"
              disabled={looking || command.busy}
              onClick={() => resolve(record)}
            >
              {t('resolveSubmission')}
            </button>
            <button
              type="button"
              className="button secondary"
              disabled={looking || command.busy}
              onClick={() => {
                setNotFound(false);
                command.retry(record);
              }}
            >
              {t('retrySubmission')}
            </button>
          </div>
        </article>
      ))}
      {notFound && <p role="status">{t('notFoundYet')}</p>}
      <ErrorNotice error={error || command.error} />
    </section>
  );
}

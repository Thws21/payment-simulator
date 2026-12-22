import React, { useRef, useState } from 'react';
import { useNavigate } from 'react-router';
import { useSession } from '../../shared/auth/SessionContext.jsx';
import { useI18n } from '../../shared/preferences/UiPreferences.jsx';
import { apiRequest } from '../../shared/api/client.js';
import { ErrorNotice, Field, focusInvalid } from '../../shared/components/Form.jsx';
import { Modal } from '../../shared/components/Modal.jsx';
import { useFinancialCommand } from './useFinancialCommand.js';
import { money } from './TransactionResult.jsx';
export function TransactionActions({ view, onChanged, compact = false, disabled = false }) {
  const { user } = useSession();
  const { t, language } = useI18n();
  const [action, setAction] = useState(null);
  const [note, setNote] = useState('');
  const [validation, setValidation] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [uncertain, setUncertain] = useState(false);
  const lock = useRef(false);
  const navigate = useNavigate();
  const command = useFinancialCommand((receipt) => {
    setAction(null);
    onChanged();
    if (receipt.transactionType === 'REVERSAL') navigate('/transactions/' + receipt.transactionId);
  });
  const allowed = view.allowedActions || {};
  const canCash =
    allowed.confirmCashResult &&
    view.transactionType === 'CASH' &&
    view.requestedBy?.id === user.id &&
    !view.timedOutAt;
  function open(kind) {
    setAction(kind);
    setNote('');
    setError(null);
    setValidation(null);
    setUncertain(false);
  }
  async function submit(event) {
    event.preventDefault();
    if (lock.current || command.busy || uncertain || disabled) return;
    if (action === 'reversal' || ['NOTE_ADDED', 'MARKED_REVIEWED'].includes(action)) {
      if (!note.trim() || note.trim().length > (action === 'reversal' ? 500 : 2000)) {
        setValidation('required');
        focusInvalid(event.currentTarget);
        return;
      }
    }
    if (action === 'reversal') {
      await command.submit(
        { reason: note.trim() },
        { path: '/transactions/' + view.transactionId + '/reversals', commandType: 'REVERSAL' }
      );
      return;
    }
    if (['FULL_DISPENSED', 'NOT_DISPENSED'].includes(action)) {
      await command.submit(
        { cashOutcome: action },
        { path: '/transactions/' + view.transactionId + '/cash-result', commandType: 'CASH_RESULT' }
      );
      return;
    }
    lock.current = true;
    setBusy(true);
    setError(null);
    try {
      await apiRequest('/transactions/' + view.transactionId + '/reviews', {
        method: 'POST',
        body: { action, note: note.trim() }
      });
      setAction(null);
      onChanged();
    } catch (failure) {
      setError(failure);
      if (!failure.status || failure.status >= 500) setUncertain(true);
      else onChanged();
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return (
    <>
      <fieldset className="transaction-actions" disabled={disabled}>
        {canCash && (
          <div>
            <h3>{t('confirmCash')}</h3>
            <div className="inline-actions">
              <button type="button" className="button primary" onClick={() => open('FULL_DISPENSED')}>
                {t('FULL_DISPENSED')}
              </button>
              <button type="button" className="button secondary" onClick={() => open('NOT_DISPENSED')}>
                {t('NOT_DISPENSED')}
              </button>
            </div>
          </div>
        )}
        {!compact && (
          <>
            <div className="inline-actions">
              {allowed.requestReversal && (
                <button type="button" className="button secondary" onClick={() => open('reversal')}>
                  {t('requestReversal')}
                </button>
              )}
              {user.role === 'ADMIN' && allowed.addReviewNote && (
                <button type="button" className="button secondary" onClick={() => open('NOTE_ADDED')}>
                  {t('addReviewNote')}
                </button>
              )}
              {user.role === 'ADMIN' && allowed.markReviewed && (
                <button type="button" className="button secondary" onClick={() => open('MARKED_REVIEWED')}>
                  {t('markReviewed')}
                </button>
              )}
            </div>
            {!allowed.requestReversal && view.reversalEligibility && (
              <p className="section-hint">
                {view.reversalEligibility.reasonCode || 'REVERSAL_NOT_ALLOWED'}
                {view.reversalEligibility.message ? ' · ' + view.reversalEligibility.message : ''}
              </p>
            )}
          </>
        )}
      </fieldset>
      {action && (
        <Modal
          title={t(
            action === 'reversal'
              ? 'requestReversal'
              : ['NOTE_ADDED', 'MARKED_REVIEWED'].includes(action)
                ? action === 'NOTE_ADDED'
                  ? 'addReviewNote'
                  : 'markReviewed'
                : 'confirmCash'
          )}
          busy={busy || command.busy}
          onDismiss={() => setAction(null)}
        >
          <form noValidate onSubmit={submit}>
            {action === 'reversal' ? (
              <>
                <Field label={t('amountVnd')} readOnly value={money(view.amountMinor, language)} />
                <Field label={t('reversalReason')} error={validation}>
                  <textarea value={note} maxLength={500} onChange={(e) => setNote(e.target.value)} rows={4} />
                </Field>
              </>
            ) : ['FULL_DISPENSED', 'NOT_DISPENSED'].includes(action) ? (
              <>
                <p>{t('cashConfirmHint')}</p>
                <strong>{t(action)}</strong>
                <p className="mono">{money(view.amountMinor, language)}</p>
              </>
            ) : (
              <>
                <p className="section-hint">{t('reviewHint')}</p>
                <Field label={t('reviewNote')} error={validation}>
                  <textarea
                    value={note}
                    maxLength={2000}
                    rows={5}
                    onChange={(e) => setNote(e.target.value)}
                  />
                </Field>
              </>
            )}
            <ErrorNotice error={error || command.error} />
            {uncertain && <p role="alert">{t('reviewUncertain')}</p>}
            <div className="form-buttons">
              <button
                type="button"
                className="button secondary"
                disabled={busy || command.busy}
                onClick={() => {
                  setAction(null);
                  if (uncertain) onChanged();
                }}
              >
                {t('cancel')}
              </button>
              {uncertain ? (
                <button
                  type="button"
                  className="button primary"
                  onClick={() => {
                    setAction(null);
                    onChanged();
                  }}
                >
                  {t('refresh')}
                </button>
              ) : (
                <button
                  type="submit"
                  className="button primary"
                  disabled={busy || command.busy || command.pending || disabled}
                >
                  {t(busy || command.busy ? 'confirming' : 'confirm')}
                </button>
              )}
            </div>
          </form>
        </Modal>
      )}
    </>
  );
}

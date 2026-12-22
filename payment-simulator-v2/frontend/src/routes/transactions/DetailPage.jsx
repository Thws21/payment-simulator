import { ATM_ENABLED } from '../../shared/features.js';
import React from 'react';
import { Navigate, Link, useLocation, useParams } from 'react-router';
import { useI18n } from '../../shared/preferences/UiPreferences.jsx';
import { Icon } from '../../shared/components/Icon.jsx';
import { ErrorNotice } from '../../shared/components/Form.jsx';
import { formatTransactionTime as formatDate } from '../../features/transaction/formatTransactionTime.js';
import { useTransactionUpdates } from '../../features/transaction/useTransactionUpdates.js';
import { TransactionResult, money, maskPan } from '../../features/transaction/TransactionResult.jsx';
import { IsoMessagePanel } from '../../features/transaction/IsoMessagePanel.jsx';
import { TransactionActions } from '../../features/transaction/TransactionActions.jsx';
import { PendingCommands } from '../../features/transaction/PendingCommands.jsx';
const isoDataElements = {
  acquirerId: 32, stan: 11, rrn: 37, processingCode: 3,
  transmissionDateTime: 7, localTime: 12, localDate: 13,
  TID: 41, MID: 42, MCC: 18, acceptorId: 42, location: 43
};
export function InfoList({ entries, annotateIso = false }) {
  const { t } = useI18n();
  return (
    <dl className="detail-list">
      {entries.map(([key, value]) => (
        <div key={key}>
          <dt>{t(key)}{annotateIso && isoDataElements[key] ? ` (DE${isoDataElements[key]})` : ''}</dt>
          <dd>
            <span>{value ?? '—'}</span>
          </dd>
        </div>
      ))}
    </dl>
  );
}
export function CopyId({ value, short = false, hideText = false }) {
  const { t } = useI18n();
  const [copied, setCopied] = React.useState(false);
  return (
    <span className="copy-id">
      {!hideText && (
        <span className="mono" title={value}>
          {short ? value?.slice(0, 8) + '…' : value}
        </span>
      )}
      <button
        type="button"
        className="icon-button"
        aria-label={t('copy') + ': ' + value}
        onClick={async () => {
          try {
            await navigator.clipboard.writeText(value);
            setCopied(true);
          } catch {
            setCopied(false);
          }
        }}
      >
        <Icon name="copy" size={15} />
      </button>
      {copied && (
        <span role="status" className="sr-only">
          {t('copied')}
        </span>
      )}
    </span>
  );
}
export function DetailPage() {
  const { id: routeId } = useParams();
  const id = routeId.toLowerCase();
  const { t, language } = useI18n();
  const location = useLocation();
  const state = useTransactionUpdates(id);
  const view = state.view;
  const snapshot = view?.transactionSnapshot;
  const terminal = snapshot?.terminal || view?.terminal || {};
  if (!ATM_ENABLED && terminal.terminalType === 'ATM') return <Navigate to='/transactions' replace />;
  return (
    <>
      <div className="page-heading">
        <div>
          <Link
            className="button plain back-link"
            to={'/transactions' + (location.state?.historySearch || '')}
          >
            <Icon name="chevron" className="flipped" size={16} />
            {t('backHistory')}
          </Link>
          <h1>{t('transactionDetail')}</h1>
        </div>
        <button
          type="button"
          className="icon-button bordered"
          aria-label={t('refresh')}
          disabled={state.loading}
          onClick={state.refresh}
        >
          <Icon name="refresh" className={state.loading ? 'spinning' : ''} />
        </button>
      </div>
      <PendingCommands />
      <ErrorNotice error={state.error} />
      {state.error && <p className="notice">{t('staleDetails')}</p>}
      {!view && state.loading && <p role="status">{t('loading')}</p>}
      {view && (
        <>
          <section className="data-panel detail-section transaction-overview">
            <div className="detail-title">
              <h2>{t(view.transactionType)}</h2>
              <CopyId value={view.transactionId} />
            </div>
            <InfoList
              entries={[
                ['device', terminal.name],
                ['testCard', view.testCard?.name],
                ['PAN', maskPan(view.maskedPan)],
                ['amount', money(view.amountMinor, language)],
                ['terminalId', terminal.terminalId || terminal.id],
                ['requestedById', view.requestedBy?.id],
                ['resultMessageId', view.resultMessageId],
                ['testCardId', view.testCard?.id]
              ]}
            />
            {view.originalTransactionId && (
              <p>
                {t('originalTransaction')}:{' '}
                <Link className="mono" to={'/transactions/' + view.originalTransactionId}>
                  {view.originalTransactionId}
                </Link>
              </p>
            )}
            {view.reversalTransactionId && (
              <p>
                {t('reversalTransaction')}:{' '}
                <Link className="mono" to={'/transactions/' + view.reversalTransactionId}>
                  {view.reversalTransactionId}
                </Link>
              </p>
            )}
          </section>
          <section className="data-panel detail-section">
            <TransactionResult view={view} />
            <TransactionActions
              key={id}
              view={view}
              onChanged={state.refresh}
              disabled={!!state.error || state.loading}
            />
          </section>
          <div className="detail-columns">
            <section className="data-panel detail-section">
              <h2>{t('isoContext')}</h2>
              <InfoList
                annotateIso
                entries={[
                  'profile',
                  'acquirerId',
                  'mti',
                  'processingCode',
                  'stan',
                  'rrn',
                  'responseTimeoutMs'
                ].map((key) => [key, view.isoContext?.[key]])}
              />
            </section>
            <section className="data-panel detail-section">
              <h2>{t('snapshot')}</h2>
              <InfoList
                annotateIso
                entries={[
                  ['requestedBy', snapshot?.requestedBy?.username],
                  ['terminalType', terminal.terminalType],
                  ['TID', terminal.tid],
                  ['merchant', terminal.merchant?.name],
                  ['MID', terminal.merchant?.mid],
                  ['MCC', terminal.mcc || terminal.merchant?.mcc],
                  ...(ATM_ENABLED ? [['operatorName', terminal.operatorName], ['acceptorId', terminal.acceptorId]] : []),
                  ['location', terminal.location]
                ]}
              />
            </section>
          </div>
          <section className="data-panel detail-section processing-times">
            <h2>{t('processingTimes')}</h2>
            <div className="processing-time-columns">
              {[
                ['acceptedAt', 'sendStartedAt'],
                ['responseDeadlineAt', 'responseReceivedAt'],
                ['timedOutAt']
              ].map((keys) => (
                <InfoList key={keys[0]} entries={keys.map((key) => [key, formatDate(view[key], language)])} />
              ))}
            </div>
          </section>
          <details className="data-panel trace-section">
            <summary>{t('isoMessages')}</summary>
            <div className="trace-body">
              <IsoMessagePanel messages={view.messages} />
            </div>
          </details>
          <details className="data-panel trace-section">
            <summary>{t('reviewNotes')}</summary>
            <div className="trace-body">
              {view.reviews?.length ? (
                view.reviews.map((review) => (
                  <article className="review-entry" key={review.reviewId}>
                    <strong>{t(review.action)}</strong>
                    <p className="review-note">{review.note}</p>
                    <p className="section-hint">
                      {review.reviewedBy?.displayName || review.reviewedBy?.username} ·{' '}
                      {formatDate(review.createdAt, language)}
                    </p>
                  </article>
                ))
              ) : (
                <p>{t('noEntries')}</p>
              )}
            </div>
          </details>
        </>
      )}
    </>
  );
}

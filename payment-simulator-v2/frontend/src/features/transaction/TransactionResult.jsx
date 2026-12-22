import React from 'react';
import { ATM_ENABLED } from '../../shared/features.js';
import { responseCodeDescriptions } from './responseCodeDescriptions.js';
import { useI18n } from '../../shared/preferences/UiPreferences.jsx';
export function money(value, language) {
  if (value == null || !/^-?\d+$/.test(String(value))) return '—';
  return new Intl.NumberFormat(language === 'en' ? 'en-GB' : 'vi-VN').format(BigInt(value)) + ' VND';
}
export function maskPan(value) {
  if (!value) return '—';
  const digits = String(value).replace(/\D/g, '');
  return '•••• •••• •••• ' + digits.slice(-4);
}
export function TransactionResult({ view }) {
  const { t, language } = useI18n();
  if (!view) return null;
  const data = view.resultData;
  return (
    <section className="transaction-result" aria-live="polite">
      <h2>{t('resultTitle')}</h2>
      <dl className="result-grid">
        {[
          'deliveryStatus',
          'businessOutcome',
          ...(ATM_ENABLED ? ['cashOutcome'] : []),
          'reversalOutcome',
          'reviewStatus',
          'responseCode'
        ]
          .filter((key) => view[key] != null)
          .map((key) => (
            <div key={key}>
              <dt>{t(key)}</dt>
              <dd className={key === 'businessOutcome' && view[key] === 'APPROVED' ? 'outcome-approved' : ''}>
                {key === 'responseCode'
                  ? `${view[key]} (${responseCodeDescriptions[view[key]]?.[language === 'en' ? 1 : 0] || (language === 'en' ? 'Unknown response code' : 'Mã phản hồi chưa xác định')})`
                  : ['deliveryStatus', 'businessOutcome'].includes(key) ? view[key] : t(view[key])}
              </dd>
            </div>
          ))}
      </dl>
      {view.transactionType === 'REVERSAL' && <p className="section-hint">{t('reversalAckHint')}</p>}
      {data && (
        <div className="inquiry-result">
          <p>
            <strong>{t('resultQuality')}: </strong>
            {t(data.status)}
          </p>
          {view.transactionType === 'MINI_STATEMENT' &&
            Array.isArray(data.rows) &&
            data.rows.length > 0 &&
            ['VALID', 'OVERFLOW'].includes(data.status) && (
              <div className="table-scroll">
                <table>
                  <thead>
                    <tr>
                      {['statementDate', 'description', 'direction', 'amount', 'balanceAfter'].map((key) => (
                        <th key={key}>{t(key)}</th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {data.rows.slice(0, 10).map((row, index) => (
                      <tr key={index}>
                        <td>{row.date}</td>
                        <td>{row.description}</td>
                        <td>{t(row.direction)}</td>
                        <td className="mono">{money(row.amountMinor, language)}</td>
                        <td className="mono">
                          {row.balanceStatus === 'OVERFLOW'
                            ? t('OVERFLOW')
                            : row.balanceStatus === 'VALID'
                              ? money(row.balanceMinor, language)
                              : '—'}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          {['VALID', 'OVERFLOW', 'EMPTY'].includes(data.status) && (
            <div className="balance-result">
              <span>{t('availableBalance')}</span>
              <strong className="mono">
                {data.availableBalanceMinor != null
                  ? money(data.availableBalanceMinor, language)
                  : data.status === 'OVERFLOW'
                    ? t('OVERFLOW')
                    : '—'}
              </strong>
            </div>
          )}
        </div>
      )}
    </section>
  );
}

import React from 'react';
import { useI18n } from '../../shared/preferences/UiPreferences.jsx';
import { maskPan } from './TransactionResult.jsx';
import { formatTransactionTime as formatDate } from './formatTransactionTime.js';
// Defence in depth: never trust an accidental sensitive ISO field in a response.
export function safeIsoFields(fields = {}) {
  return Object.entries(fields).flatMap(([key, value]) => {
    const de = Number(String(key).replace(/^DE\s*/i, ''));
    if ([52, 53, 64, 128].includes(de)) return [];
    if ([35, 36, 45, 55].includes(de)) return [[key, '[REDACTED]']];
    return [[key, de === 2 ? maskPan(value) : String(value ?? '')]];
  });
}
export function IsoMessagePanel({ messages = [] }) {
  const { t } = useI18n();
  return (
    <div className="iso-columns">
      {['OUTBOUND', 'INBOUND'].map((direction) => (
        <section className="iso-direction" key={direction} aria-label={t(direction)}>
          <h3>{t(direction)}</h3>
          <IsoDirection messages={messages.filter((message) => message.direction === direction)} />
        </section>
      ))}
    </div>
  );
}
function IsoDirection({ messages }) {
  const { t, language } = useI18n();
  return messages.length ? (
    <div className="iso-list">
      {messages.map((message) => (
        <article className="iso-message" key={message.messageId}>
          <h3>
            {t(message.direction)} · MTI {message.mti || '—'}
          </h3>
          <p className="section-hint">
            {t('observedAt')}: {formatDate(message.observedAt, language)}
            <br />
            {t('recordedAt')}:{' '}
            {formatDate(message.recordedAt, language)}
          </p>
          {message.parseStatus && (
            <p>
              {message.parseStatus}
              {message.parseError ? ' · ' + message.parseError : ''}
            </p>
          )}
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>DE</th>
                  <th>{t('detail')}</th>
                </tr>
              </thead>
              <tbody>
                {safeIsoFields(message.fields).map(([key, value]) => (
                  <tr key={key}>
                    <td className="mono">{String(key).startsWith('DE') ? key : 'DE' + key}</td>
                    <td className="mono iso-value">{value}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </article>
      ))}
    </div>
  ) : (
    <p>{t('noEntries')}</p>
  );
}

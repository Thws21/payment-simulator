import { ATM_ENABLED } from '../../shared/features.js';
import React, { useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { useI18n } from '../../shared/preferences/UiPreferences.jsx';
import { useSession } from '../../shared/auth/SessionContext.jsx';
import { apiRequest } from '../../shared/api/client.js';
import { Field, ErrorNotice } from '../../shared/components/Form.jsx';
import { Icon } from '../../shared/components/Icon.jsx';
import { formatDate } from '../admin/components/CatalogPage.jsx';
import { useCatalogOptions } from '../../features/transaction/useCatalogOptions.js';
import { money } from '../../features/transaction/TransactionResult.jsx';
import { CopyId } from './DetailPage.jsx';
import { mergeTransaction } from '../../features/transaction/TransactionEvents.js';
import {
  HistoryDateField,
  parseCalendarDate,
  formatCalendarDate
} from '../../features/transaction/HistoryDateField.jsx';
const types = ATM_ENABLED ? ['RETAIL', 'CASH', 'BALANCE_INQUIRY', 'MINI_STATEMENT', 'REVERSAL'] : ['RETAIL', 'BALANCE_INQUIRY', 'REVERSAL'];
const pageSizes = [5, 10, 20];
function historyOutcome(row) {
  const outcome = row.transactionType === 'REVERSAL' ? row.reversalOutcome : row.businessOutcome;
  if (['APPROVED', 'ACKNOWLEDGED'].includes(outcome)) return 'historySuccess';
  if (['DECLINED', 'REJECTED'].includes(outcome)) return 'historyDeclined';
  return outcome;
}
const filters = ['transactionType', 'terminalId', 'from', 'to', 'keyword'];
function localDate(value, end = false) {
  if (!value) return '';
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? ''
    : formatCalendarDate(new Date(date.getTime() + 7 * 3600000 - (end ? 1 : 0)).toISOString().slice(0, 10));
}
function draftFrom(params) {
  return Object.fromEntries(
    filters.map((key) => [
      key,
      ['from', 'to'].includes(key) ? localDate(params.get(key), key === 'to') : params.get(key) || ''
    ])
  );
}
export function HistoryPage() {
  const { t, language } = useI18n();
  const { user, transactionEvents, socketStatus } = useSession();
  const [params, setParams] = useSearchParams();
  const [draft, setDraft] = useState(() => draftFrom(params));
  const [validation, setValidation] = useState({});
  const [data, setData] = useState(null);
  const [error, setError] = useState(null);
  const [loading, setLoading] = useState(true);
  const [version, setVersion] = useState(0);
  const terminals = useCatalogOptions('/terminals?purpose=HISTORY' + (ATM_ENABLED ? '' : '&terminalType=POS'));
  const epoch = useRef(0);
  const eventRevision = useRef(0);
  const duringFetch = useRef(new Map());
  const query = new URLSearchParams(
    [...params].filter(([key]) => [...filters, 'page', 'size'].includes(key))
  );
  if (!ATM_ENABLED) query.set('terminalType', 'POS');
  if (!query.has('page')) query.set('page', '0');
  if (!pageSizes.includes(Number(query.get('size')))) query.set('size', '20');
  const queryString = query.toString();
  const currentQuery = useRef(queryString);
  currentQuery.current = queryString;
  const page = Math.max(0, Number(query.get('page')) || 0),
    size = Number(query.get('size'));
  function applyRows(rows, next) {
    return rows.map((row) => (row.transactionId === next.transactionId ? mergeTransaction(row, next) : row));
  }
  function updatePage(old, next) {
    if (!old) return old;
    const items = applyRows(old.items, next);
    const totalElements = Math.max(0, old.totalElements - (old.items.length - items.length));
    return { ...old, items, totalElements, totalPages: Math.ceil(totalElements / size) };
  }
  useEffect(() => {
    setDraft(draftFrom(new URLSearchParams(queryString)));
  }, [queryString]);
  useEffect(() => {
    const abort = new AbortController();
    const at = ++epoch.current;
    const revision = eventRevision.current;
    setLoading(true);
    setError(null);
    duringFetch.current.clear();
    apiRequest('/transactions?' + queryString, { signal: abort.signal })
      .then((result) => {
        if (at !== epoch.current || abort.signal.aborted) return;
        let items = result.data.items;
        for (const row of result.data.items) {
          const cached = transactionEvents.get(row.transactionId);
          if (cached) items = applyRows(items, cached);
        }
        for (const [next, seq] of duringFetch.current.values())
          if (seq > revision) items = applyRows(items, next);
        const totalElements = Math.max(
          0,
          result.data.totalElements - (result.data.items.length - items.length)
        );
        setData({ ...result.data, items, totalElements, totalPages: Math.ceil(totalElements / size) });
      })
      .catch((failure) => {
        if (!abort.signal.aborted && at === epoch.current) setError(failure);
      })
      .finally(() => {
        if (!abort.signal.aborted && at === epoch.current) setLoading(false);
      });
    return () => abort.abort();
  }, [queryString, version, language]);
  useEffect(
    () =>
      transactionEvents.subscribe((next) => {
        const sequence = ++eventRevision.current;
        duringFetch.current.set(next.transactionId, [next, sequence]);
        setData((old) => updatePage(old, next));
      }),
    [transactionEvents, size]
  );
  useEffect(() => {
    if (!['connected', 'disconnected'].includes(socketStatus)) return;
    let stopped = false;
    const scope = currentQuery.current;
    // Reconcile visible rows only; new transactions wait for explicit list refresh.
    const ids = data?.items.map((row) => row.transactionId) || [];
    for (const id of ids)
      apiRequest('/transactions/' + id)
        .then((response) => {
          if (!stopped && scope === currentQuery.current)
            setData((old) => updatePage(old, mergeTransaction(response.data, transactionEvents.get(id))));
        })
        .catch((failure) => {
          if (!stopped) setError(failure);
        });
    return () => {
      stopped = true;
    };
  }, [socketStatus, transactionEvents]);
  function search(event) {
    event.preventDefault();
    const invalid = {};
    if (
      draft.keyword &&
      !/^(?:[0-9]{6}|[0-9]{12}|[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12})$/.test(
        draft.keyword.trim()
      )
    )
      invalid.keyword = 'invalidHistoryKeyword';
    const from = parseCalendarDate(draft.from),
      to = parseCalendarDate(draft.to);
    if (draft.from && !from) invalid.from = 'invalidCalendarDate';
    if (draft.to && !to) invalid.to = 'invalidCalendarDate';
    if (from && to && from > to) invalid.to = 'invalidDateRange';
    setValidation(invalid);
    if (Object.keys(invalid).length) return;
    const next = new URLSearchParams({ page: '0', size: String(size) });
    for (const key of filters)
      if (draft[key])
        next.set(
          key,
          ['from', 'to'].includes(key)
            ? new Date(
                new Date(parseCalendarDate(draft[key]) + 'T00:00:00+07:00').getTime() +
                  (key === 'to' ? 86400000 : 0)
              ).toISOString()
            : draft[key].trim()
        );
    setParams(next);
  }
  function pagination(nextPage, nextSize = size) {
    const next = new URLSearchParams(queryString);
    next.set('page', String(nextPage));
    next.set('size', String(nextSize));
    setParams(next);
  }
  function refreshLatest() {
    if (page) pagination(0);
    else setVersion((v) => v + 1);
  }
  const change = (key) => ({
    value: draft[key],
    onChange: (event) => setDraft((old) => ({ ...old, [key]: event.target.value }))
  });
  return (
    <>
      <div className="page-heading">
        <div>
          <h1>{t('history')}</h1>
          <p>{t('historyIntro')}</p>
        </div>
        <button
          type="button"
          className="icon-button bordered"
          aria-label={t('refreshHistory')}
          disabled={loading}
          onClick={refreshLatest}
        >
          <Icon name="refresh" className={loading ? 'spinning' : ''} />
        </button>
      </div>
      <section className="data-panel">
        <form className="filter-bar history-filters" onSubmit={search}>
          <Field label={t('transactionType')}>
            <select {...change('transactionType')}>
              <option value="">{t('all')}</option>
              {types.map((type) => (
                <option key={type} value={type}>
                  {t(type)}
                </option>
              ))}
            </select>
          </Field>
          <Field label={t('device')}>
            <select {...change('terminalId')} disabled={terminals.loading}>
              <option value="">{t('all')}</option>
              {terminals.items.map((terminal) => (
                <option key={terminal.id} value={terminal.id}>
                  {terminal.name} · {terminal.tid}
                  {!terminal.active ? ' · ' + t('inactive') : ''}
                </option>
              ))}
            </select>
          </Field>
          <HistoryDateField label={t('fromDate')} {...change('from')} error={validation.from} />
          <HistoryDateField label={t('toDate')} {...change('to')} error={validation.to} />
          <Field
            label={t('keyword')}
            {...change('keyword')}
            placeholder={t('historyKeyword')}
            error={validation.keyword}
          />
          <div className="filter-actions">
            <button type="submit" className="button secondary">
              {t('search')}
            </button>
            <button
              type="button"
              className="button plain"
              onClick={() => {
                setParams({ page: '0', size: String(size) });
                setDraft(draftFrom(new URLSearchParams()));
                setValidation({});
              }}
            >
              {t('reset')}
            </button>
          </div>
        </form>
        <ErrorNotice error={terminals.error} />
        {terminals.error && (
          <button type="button" className="button plain" onClick={terminals.refresh}>
            {t('retry')}
          </button>
        )}
        <ErrorNotice error={error} />
        {error && (
          <button type="button" className="button plain" onClick={() => setVersion((v) => v + 1)}>
            {t('retry')}
          </button>
        )}
        <div className="table-scroll" aria-busy={loading}>
          <table className="history-table">
            <thead>
              <tr>
                {[
                  'performedAt',
                  'transactionId',
                  ...(user.role === 'ADMIN' ? ['requestedBy'] : []),
                  'transactionType',
                  'device',
                  'amount',
                  'historyResult',
                  'reviewStatus',
                  'historyDetail'
                ].map((key) => (
                  <th key={key}>{t(key)}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {data?.items.map((row) => (
                <tr key={row.transactionId}>
                  <td>{formatDate(row.acceptedAt, language)}</td>
                  <td>
                    <Link
                      to={'/transactions/' + row.transactionId}
                      state={{ historySearch: '?' + queryString }}
                      className="mono"
                    >
                      {row.transactionId.slice(0, 8)}…
                    </Link>
                    <CopyId value={row.transactionId} hideText />
                  </td>
                  {user.role === 'ADMIN' && <td>{row.requestedBy?.username || row.requestedBy?.displayName || '—'}</td>}
                  <td>{t(row.transactionType)}</td>
                  <td>
                    {row.terminal?.name}
                    <small className="mono row-secondary">{row.terminal?.tid}</small>
                  </td>
                  <td className="mono">{money(row.amountMinor, language)}</td>
                  <td>{historyOutcome(row) ? t(historyOutcome(row)) : '—'}</td>
                  <td>{row.reviewStatus ? t(row.reviewStatus) : '—'}</td>
                  <td>
                    <Link
                      to={'/transactions/' + row.transactionId}
                      state={{ historySearch: '?' + queryString }}
                    >
                      {t('historyDetail')}
                    </Link>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          {loading && !data && (
            <p role="status" className="table-empty">
              {t('loading')}
            </p>
          )}
          {!loading && !error && !data?.items.length && <p className="table-empty">{t('emptyHistory')}</p>}
        </div>
        <footer className="pagination">
          <span>
            {t('rowsRange', {
              from: data?.totalElements ? page * size + 1 : 0,
              to: Math.min((page + 1) * size, data?.totalElements || 0),
              total: data?.totalElements || 0
            })}
          </span>
          <div>
            <label>
              {t('perPage')}{' '}
              <select className="history-page-size" value={size} onChange={(event) => pagination(0, Number(event.target.value))}>
                {pageSizes.map((value) => (
                  <option key={value}>{value}</option>
                ))}
              </select>
            </label>
            <button
              type="button"
              className="icon-button bordered"
              aria-label={t('previous')}
              disabled={loading || !page}
              onClick={() => pagination(page - 1)}
            >
              <Icon name="chevron" className="flipped" />
            </button>
            <button
              type="button"
              className="icon-button bordered"
              aria-label={t('next')}
              disabled={loading || page + 1 >= (data?.totalPages || 0)}
              onClick={() => pagination(page + 1)}
            >
              <Icon name="chevron" />
            </button>
          </div>
        </footer>
      </section>
      <p className="section-hint">{t('historyRefreshHint')}</p>
    </>
  );
}

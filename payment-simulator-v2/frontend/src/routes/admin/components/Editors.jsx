import React, { useEffect, useRef, useState } from 'react';
import { apiRequest } from '../../../shared/api/client.js';
import { useI18n } from '../../../shared/preferences/UiPreferences.jsx';
import { Field, PasswordField, ErrorNotice, validatePassword, focusInvalid } from '../../../shared/components/Form.jsx';
import { EditorPanel, Modal, ConfirmDialog } from '../../../shared/components/Modal.jsx';
import { Icon } from '../../../shared/components/Icon.jsx';
import { formatDate, Status } from './CatalogPage.jsx';

function useRecord(path, row) {
  const [data, setData] = useState(row); const [loading, setLoading] = useState(!!row); const [error, setError] = useState(null); const [version, setVersion] = useState(0);
  useEffect(() => {
    if (!row) return; const controller = new AbortController();setLoading(true);setError(null);
    apiRequest(path + '/' + encodeURIComponent(row.id), { signal: controller.signal }).then(result => { if (!controller.signal.aborted) setData(result.data); }).catch(failure => { if (failure.name !== 'AbortError') setError(failure); }).finally(() => { if (!controller.signal.aborted) setLoading(false); });return () => controller.abort();
  }, [path, row?.id, version]);
  return { data, loading, error, retry: () => setVersion(v => v + 1) };
}
function LoadState({ loading, error, retry }) { const { t } = useI18n();return <><ErrorNotice error={error} />{loading ? <p role="status" className="loading-row"><span className="spinner" />{t('loading')}</p> : error ? <button className="button secondary" type="button" onClick={retry}>{t('retry')}</button> : null}</>; }
function useSave(onSaved) {
  const [busy, setBusy] = useState(false);const [error, setError] = useState(null);const [errors, setErrors] = useState({});const pending = useRef(false);
  async function save(event, validation, request) {
    event.preventDefault();if (pending.current) return;setErrors(validation);setError(null);
    if (Object.keys(validation).length) {focusInvalid(event.currentTarget);return;}
    pending.current = true;setBusy(true);
    try {await request();onSaved();} catch (failure) {setError(failure);if (failure.fieldErrors?.length) setErrors(Object.fromEntries(failure.fieldErrors.map(field => [field.field, 'invalid'])));} finally {pending.current = false;setBusy(false);}
  }
  return { busy, error, errors, save };
}
function Buttons({ busy, dismiss }) {const { t } = useI18n();return <div className="form-buttons"><button type="button" className="button secondary" onClick={dismiss} disabled={busy}>{t('cancel')}</button><button className="button primary" type="submit" disabled={busy}>{t(busy ? 'saving' : 'save')}</button></div>;}
function checks(values, required, ascii = {}) {
  const errors = {};
  required.forEach(key => {if (!String(values[key] || '').trim()) errors[key] = 'required';else if (String(values[key]).trim().length > (key === 'displayName' ? 100 : 200)) errors[key] = 'invalid';});
  Object.entries(ascii).forEach(([key, pattern]) => {if (!pattern.test(values[key] || '')) errors[key] = 'invalid';});return errors;
}
export function Detail({ data, kind }) {
  const { t, language } = useI18n();const [copied, setCopied] = useState('');
  const labels = kind === 'users' ? ['username', 'displayName', 'status', 'createdBy', 'createdAt', 'updatedAt', 'deletedAt'] : kind === 'cards' ? ['name', 'maskedPan', 'assignedTesterUsername', 'track2', 'active', 'createdBy', 'createdAt', 'updatedAt'] : kind === 'merchants' ? ['mid', 'name', 'mcc', 'location', 'active', 'createdAt', 'updatedAt'] : ['terminalType', 'name', 'tid', 'merchant', 'mid', 'mcc', 'operatorName', 'acceptorId', 'location', 'active', 'createdAt', 'updatedAt'];
  const labelText = key => ({ maskedPan: 'PAN', active: t('status'), tid: 'TID', mid: 'MID', mcc: 'MCC' }[key] || t(key));
  const entries = [['UUID', data.id], ...labels.map(key => [labelText(key), key === 'assignedTesterUsername' ? data[key] || t('unassignedCard') : key === 'track2' ? '[REDACTED]' : ['createdAt', 'updatedAt', 'deletedAt'].includes(key) ? formatDate(data[key], language) : key === 'active' ? t(data.active ? 'ACTIVE' : 'inactive') : key === 'status' ? t(data.status) : key === 'merchant' ? data.merchant?.name : key === 'mid' ? kind === 'merchants' ? data.mid : data.merchant?.mid : data[key]])];
  return <dl className="detail-list">{entries.map(([label, value]) => value != null && <div key={label}><dt>{label}</dt><dd><span className={['UUID', 'PAN', 'MID', 'TID', 'Acceptor ID'].includes(label) ? 'mono' : ''}>{String(value)}</span>{['UUID', 'TID', 'MID', 'Acceptor ID'].includes(label) && <button type="button" className="icon-button" aria-label={t('copy') + ' ' + label} title={copied === label ? t('copied') : t('copy')} onClick={async () => {try {await navigator.clipboard.writeText(String(value));setCopied(label);}catch {/* Clipboard unavailable; text remains selectable. */}}}><Icon name="copy" size={16} /></button>}</dd></div>)}</dl>;
}
export function TesterEditor({ mode, row, onClose, onSaved }) {
  const { t } = useI18n();const record = useRecord('/users', row);
  if (mode === 'reset') return <ResetPassword row={row} onClose={onClose} onSaved={onSaved} />;
  if (record.loading || record.error) return <EditorPanel centered title={t(mode === 'view' ? 'detail' : 'editTester')} onClose={onClose}><LoadState {...record} /></EditorPanel>;
  if (mode === 'view') return <EditorPanel centered title={t('detail')} onClose={onClose}><Detail data={record.data} kind="users" /></EditorPanel>;
  return <TesterForm mode={mode} row={record.data} onClose={onClose} onSaved={onSaved} />;
}
function TesterForm({ mode, row, onClose, onSaved }) {
  const { t } = useI18n();const [values, setValues] = useState({ username: row?.username || '', displayName: row?.displayName || '', password: '', confirmPassword: '' });const state = useSave(onSaved);
  const dirty = values.displayName !== (row?.displayName || '') || mode === 'create' && !!(values.username || values.password || values.confirmPassword);
  const field = key => ({ value: values[key], onChange: e => setValues(v => ({ ...v, [key]: e.target.value })), error: state.errors[key] });
  function submit(event) {
    const errors = checks(values, ['displayName']);
    if (mode === 'create') {if (!/^[A-Za-z0-9._-]{3,50}$/.test(values.username)) errors.username = 'invalidUsername';if (validatePassword(values.password)) errors.password = 'invalidPassword';if (values.password !== values.confirmPassword) errors.confirmPassword = 'passwordMismatch';}
    return state.save(event, errors, () => apiRequest('/users' + (row ? '/' + row.id : ''), { method: row ? 'PATCH' : 'POST', body: row ? { displayName: values.displayName.trim() } : { username: values.username, displayName: values.displayName.trim(), password: values.password } }));
  }
  return <EditorPanel centered title={t(row ? 'editTester' : 'addTester')} onClose={onClose} dirty={dirty} busy={state.busy}>{dismiss => <form noValidate onSubmit={submit}><Field label={t('username')} {...field('username')} readOnly={!!row} autoComplete="off" spellCheck={false} /><Field label={t('displayName')} {...field('displayName')} autoFocus={!!row} />{!row && <><PasswordField label={t('password')} {...field('password')} autoComplete="new-password" /><PasswordField label={t('confirmPassword')} {...field('confirmPassword')} autoComplete="new-password" /><p className="field-hint">{t('passwordHint')}</p></>}<ErrorNotice error={state.error} /><Buttons busy={state.busy} dismiss={dismiss} /></form>}</EditorPanel>;
}
function ResetPassword({ row, onClose, onSaved }) {
  const { t } = useI18n();const [password, setPassword] = useState('');const [confirm, setConfirm] = useState('');const state = useSave(onSaved);const [discard, setDiscard] = useState(false);
  function dismiss() {if (state.busy) return;if (password || confirm) setDiscard(true);else onClose();}
  return <><Modal title={t('resetPassword')} onDismiss={dismiss} busy={state.busy}><p><strong>{row.username}</strong></p><p className="section-hint">{t('resetPasswordHint')}</p><form noValidate onSubmit={e => state.save(e, { ...(validatePassword(password) ? { password: 'invalidPassword' } : {}), ...(password !== confirm ? { confirmPassword: 'passwordMismatch' } : {}) }, () => apiRequest('/users/' + row.id + '/reset-password', { method: 'POST', body: { newPassword: password } }))}><PasswordField label={t('password')} value={password} onChange={e => setPassword(e.target.value)} error={state.errors.password} autoComplete="new-password" /><PasswordField label={t('confirmPassword')} value={confirm} onChange={e => setConfirm(e.target.value)} error={state.errors.confirmPassword} autoComplete="new-password" /><p className="field-hint">{t('passwordHint')}</p><ErrorNotice error={state.error} /><Buttons busy={state.busy} dismiss={dismiss} /></form></Modal>{discard && <ConfirmDialog title={t('unsavedTitle')} onCancel={() => setDiscard(false)} onConfirm={onClose} confirmLabel={t('discard')} danger>{t('unsavedBody')}</ConfirmDialog>}</>;
}
export function CardEditor({ mode, row, onClose, onSaved }) {
  const { t } = useI18n();const record = useRecord('/test-cards', row);
  if (record.loading || record.error) return <EditorPanel centered title={t('editCard')} onClose={onClose}><LoadState {...record} /></EditorPanel>;
  if (mode === 'view') return <EditorPanel centered title={t('detail')} onClose={onClose}><Detail data={record.data} kind="cards" /></EditorPanel>;
  return <CardForm row={record.data} onClose={onClose} onSaved={onSaved} />;
}
function CardForm({ row, onClose, onSaved }) {
  const { t } = useI18n();const [name, setName] = useState(row?.name || '');const [replace, setReplace] = useState(false);const [wire, setWire] = useState({ pan: '', expiryYymm: '', track2: '' });const [wireDirty, setWireDirty] = useState(false);const [revealing, setRevealing] = useState(false);const [revealError, setRevealError] = useState(null);const reveal = useRef(null);const state = useSave(onSaved);const [discardWire, setDiscardWire] = useState(false);
  useEffect(() => () => reveal.current?.abort(), []);
  function clearWire() {reveal.current?.abort();setWire({ pan: '', expiryYymm: '', track2: '' });setWireDirty(false);setRevealError(null);setRevealing(false);setReplace(false);}
  async function openWire() {
    if (replace) {if (wireDirty) setDiscardWire(true);else clearWire();return;}
    setReplace(true);setRevealing(true);setRevealError(null);const controller = new AbortController();reveal.current = controller;
    try {const result = await apiRequest('/test-cards/' + row.id + '/reveal', { method: 'POST', signal: controller.signal });if (!controller.signal.aborted) setWire({ pan: result.data.pan, expiryYymm: result.data.expiryYymm, track2: result.data.track2 });}
    catch (failure) {if (failure.name !== 'AbortError' && !controller.signal.aborted) setRevealError(failure);}finally {if (!controller.signal.aborted) setRevealing(false);}
  }
  function submit(event) {
    const errors = checks({ name }, ['name']);let payload = row ? { name: name.trim() } : { name: name.trim(), ...wire };
    if (!row || replace) {
      if (!/^(?:[0-9]{16}|[0-9]{19})$/.test(wire.pan)) errors.pan = 'invalid';
      if (!/^[0-9]{2}(?:0[1-9]|1[0-2])$/.test(wire.expiryYymm)) errors.expiryYymm = 'invalid';
      if (!/^[0-9]{16,19}=[0-9]{7,}$/.test(wire.track2) || wire.track2.length > 37 || !wire.track2.startsWith(wire.pan + '=' + wire.expiryYymm)) errors.track2 = 'invalid';
      if (row) payload = { ...payload, ...wire };
    }
    return state.save(event, errors, () => apiRequest('/test-cards' + (row ? '/' + row.id : ''), { method: row ? 'PATCH' : 'POST', body: payload }));
  }
  const dirty = name !== (row?.name || '') || wireDirty;
  const wireInputs = <div className="sensitive-fields">{['pan', 'expiryYymm', 'track2'].map(key => <Field key={key} label={key === 'pan' ? 'PAN' : t(key)} name={key} value={wire[key]} autoComplete="off" spellCheck={false} inputMode={key === 'track2' ? 'text' : 'numeric'} error={state.errors[key]} onChange={e => {setWireDirty(true);setWire(v => ({ ...v, [key]: e.target.value }));}} />)}</div>;
  return <><EditorPanel centered title={t(row ? 'editCard' : 'addCard')} onClose={onClose} dirty={dirty} busy={state.busy}>{dismiss => <form noValidate onSubmit={submit}><Field label={t('name')} value={name} onChange={e => setName(e.target.value)} error={state.errors.name} />{row && <><div className="card-reference mono">{row.maskedPan}</div><p className="section-hint">{t('catalogChangeHint')}</p><button type="button" className="disclosure" aria-expanded={replace} onClick={openWire}>{t('replaceCardData')}<Icon name="chevron" className={replace ? 'rotated' : ''} size={17} /></button>{replace && <><p className="field-hint">{t('cardDataHint')}</p><p className="field-hint">{t('cardBlockedHint')}</p><ErrorNotice error={revealError} />{revealing ? <p role="status">{t('loading')}</p> : !revealError && wireInputs}</>}</>}{!row && wireInputs}<ErrorNotice error={state.error} /><Buttons busy={state.busy || revealing || !!revealError && replace} dismiss={dismiss} /></form>}</EditorPanel>{discardWire && <ConfirmDialog title={t('unsavedTitle')} onCancel={() => setDiscardWire(false)} onConfirm={() => {clearWire();setDiscardWire(false);}} confirmLabel={t('discard')} danger>{t('unsavedBody')}</ConfirmDialog>}</>;
}
export function useMerchants() {
  const [items, setItems] = useState([]);const [loading, setLoading] = useState(true);const [error, setError] = useState(null);const [version, setVersion] = useState(0);
  useEffect(() => {const controller = new AbortController();setLoading(true);setError(null);(async () => {try {let rows = [], page = 0, count;do {const result = await apiRequest('/merchants?size=100&page=' + page, { signal: controller.signal });rows = rows.concat(result.data.items);count = result.data.totalPages;page++;} while (page < count);if (!controller.signal.aborted) setItems(rows);}catch (failure) {if (failure.name !== 'AbortError') setError(failure);}finally {if (!controller.signal.aborted) setLoading(false);}})();return () => controller.abort();}, [version]);
  return { items, loading, error, update: item => setItems(rows => [item, ...rows.filter(row => row.id !== item.id)]), retry: () => setVersion(v => v + 1) };
}
export function TerminalEditor({ mode, row, type = 'POS', onClose, onSaved }) {
  const { t } = useI18n();const record = useRecord('/terminals', row);
  if (record.loading || record.error) return <EditorPanel centered title={t('editTerminal')} onClose={onClose}><LoadState {...record} /></EditorPanel>;
  if (mode === 'view') return <EditorPanel centered title={t('detail')} onClose={onClose}><Detail data={record.data} kind="terminals" /></EditorPanel>;
  return <TerminalForm row={record.data} type={row?.terminalType || type} onClose={onClose} onSaved={onSaved} />;
}
function TerminalForm({ row, type, onClose, onSaved }) {
  const { t } = useI18n();const initial = { name: row?.name || '', tid: row?.tid || '', merchantId: row?.merchant?.id || '', operatorName: row?.operatorName || '', acceptorId: row?.acceptorId || '', mcc: row?.mcc || '', location: row?.location || '' };
  const [values, setValues] = useState(initial);const merchants = useMerchants();const [merchantDialog, setMerchantDialog] = useState(null);const state = useSave(onSaved);const dirty = Object.keys(initial).some(key => values[key] !== initial[key]);
  const selected = merchants.items.find(item => item.id === values.merchantId) || (row?.merchant?.id === values.merchantId ? row.merchant : null);
  const field = key => ({ value: values[key], onChange: e => setValues(v => ({ ...v, [key]: e.target.value })), error: state.errors[key] });
  function choose(id) {const merchant = merchants.items.find(item => item.id === id);setValues(v => ({ ...v, merchantId: id, location: v.location || merchant?.location || '' }));}
  function submit(event) {
    const errors = checks(values, type === 'POS' ? ['name', 'merchantId'] : ['name', 'operatorName'], { tid: /^[ -~]{8}$/, location: /^[ -~]{1,40}$/, ...(type === 'ATM' ? { acceptorId: /^[ -~]{15}$/, mcc: /^[0-9]{4}$/ } : {}) });
    const body = { name: values.name.trim(), tid: values.tid, location: values.location, ...(!row ? { terminalType: type } : {}) };
    if (type === 'POS') {if (!row || values.merchantId !== row.merchant?.id) body.merchantId = values.merchantId;}
    else Object.assign(body, { operatorName: values.operatorName.trim(), acceptorId: values.acceptorId, mcc: values.mcc });
    return state.save(event, errors, () => apiRequest('/terminals' + (row ? '/' + row.id : ''), { method: row ? 'PATCH' : 'POST', body }));
  }
  return <><EditorPanel centered title={t(row ? 'editTerminal' : type === 'POS' ? 'addPos' : 'addAtm')} onClose={onClose} dirty={dirty} busy={state.busy}>{dismiss => <form noValidate onSubmit={submit}><p className="section-hint">{t('catalogChangeHint')}</p><Field label={t('terminalType')} readOnly value={type} /><Field label={t('name')} {...field('name')} /><Field label="TID" {...field('tid')} autoComplete="off" spellCheck={false} />{type === 'POS' ? <><Field label={t('merchant')} error={state.errors.merchantId}><select value={values.merchantId} onChange={e => choose(e.target.value)}><option value="">{t('chooseMerchant')}</option>{selected && !merchants.items.some(m => m.id === selected.id) && <option value={selected.id}>{selected.name}</option>}{merchants.items.map(m => <option value={m.id} key={m.id} disabled={!m.active && m.id !== values.merchantId}>{m.name} · {m.mid}{!m.active ? ' · ' + t('inactive') : ''}</option>)}</select></Field><LoadState loading={merchants.loading} error={merchants.error} retry={merchants.retry} />{selected && <div className="merchant-reference"><span>MID <strong className="mono">{selected.mid}</strong></span><span>MCC <strong className="mono">{selected.mcc}</strong></span>{!selected.active && <p className="text-danger">{t('merchantInactive')}</p>}</div>}<div className="inline-actions"><button type="button" className="button secondary compact" onClick={() => setMerchantDialog({ mode: 'create' })}>{t('addMerchant')}</button><button type="button" className="button plain compact" disabled={!selected} onClick={() => setMerchantDialog({ mode: 'edit', id: selected.id })}>{t('editMerchant')}</button></div></> : <><Field label={t('operatorName')} {...field('operatorName')} /><Field label={t('acceptorId')} {...field('acceptorId')} autoComplete="off" spellCheck={false} /><Field label="MCC" {...field('mcc')} inputMode="numeric" /></>}<Field label={t('location')} {...field('location')} /><ErrorNotice error={state.error} /><Buttons busy={state.busy} dismiss={dismiss} /></form>}</EditorPanel>{merchantDialog && <MerchantDialog {...merchantDialog} onClose={() => setMerchantDialog(null)} onSaved={merchant => {merchants.update(merchant);chooseNewMerchant(merchant);setMerchantDialog(null);}} />}</>;
  function chooseNewMerchant(merchant) {setValues(v => ({ ...v, merchantId: merchant.id, location: v.location || merchant.location || '' }));}
}
export function MerchantEditor({ mode, row, onClose, onSaved }) {
  return <MerchantDialog mode={mode} id={row?.id} onClose={onClose} onSaved={onSaved} />;
}
function MerchantDialog({ mode, id, onClose, onSaved }) {
  const { t } = useI18n();const record = useRecord('/merchants', id ? { id } : null);
  if (record.loading || record.error) return <Modal centered title={t(mode === 'view' ? 'detail' : 'editMerchant')} onDismiss={onClose}><LoadState {...record} /></Modal>;
  if (mode === 'view') return <Modal centered title={t('detail')} onDismiss={onClose}><Detail data={record.data} kind="merchants" /></Modal>;
  return <MerchantForm row={mode === 'edit' ? record.data : null} onClose={onClose} onSaved={onSaved} />;
}
function MerchantForm({ row, onClose, onSaved }) {
  const { t } = useI18n();const initial = { mid: row?.mid || '', name: row?.name || '', mcc: row?.mcc || '', location: row?.location || '' };const [values, setValues] = useState(initial);const [discard, setDiscard] = useState(false);const dirty = Object.keys(initial).some(key => values[key] !== initial[key]);
  const state = useSave(() => {});const [busy, setBusy] = useState(false);
  function dismiss() {if (busy) return;if (dirty) setDiscard(true);else onClose();}
  function submit(event) {
    const validation = checks(values, ['name'], { mid: /^[ -~]{1,15}$/, mcc: /^[0-9]{4}$/, location: /^[ -~]{1,40}$/ });
    return state.save(event, validation, async () => {setBusy(true);try {const result = await apiRequest('/merchants' + (row ? '/' + row.id : ''), { method: row ? 'PATCH' : 'POST', body: { mid: values.mid, name: values.name.trim(), mcc: values.mcc, location: values.location } });onSaved(result.data);}finally {setBusy(false);}});
  }
  return <><Modal centered title={t(row ? 'editMerchant' : 'addMerchant')} onDismiss={dismiss} busy={busy}><form noValidate onSubmit={submit}>{row && <p className="section-hint">{t('merchantChangeHint')}</p>}{['mid', 'name', 'mcc', 'location'].map(key => <Field key={key} label={['mid', 'mcc'].includes(key) ? key.toUpperCase() : t(key)} hint={key === 'mid' ? t('midHint') : undefined} maxLength={key === 'mid' ? 15 : undefined} value={values[key]} onChange={e => setValues(v => ({ ...v, [key]: e.target.value }))} error={state.errors[key]} />)}<ErrorNotice error={state.error} /><Buttons busy={state.busy} dismiss={dismiss} /></form></Modal>{discard && <ConfirmDialog title={t('unsavedTitle')} onCancel={() => setDiscard(false)} onConfirm={onClose} confirmLabel={t('discard')} danger>{t('unsavedBody')}</ConfirmDialog>}</>;
}

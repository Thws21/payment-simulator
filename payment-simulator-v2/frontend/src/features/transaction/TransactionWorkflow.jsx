import React, { useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { useI18n } from '../../shared/preferences/UiPreferences.jsx';
import { useSession } from '../../shared/auth/SessionContext.jsx';
import { Field, ErrorNotice, focusInvalid } from '../../shared/components/Form.jsx';
import { ConfirmDialog } from '../../shared/components/Modal.jsx';
import { Icon } from '../../shared/components/Icon.jsx';
import { useCatalogOptions } from './useCatalogOptions.js';
import { useFinancialCommand } from './useFinancialCommand.js';
import { useTransactionUpdates } from './useTransactionUpdates.js';
import { TransactionResult, money, maskPan } from './TransactionResult.jsx';
import { PendingCommands } from './PendingCommands.jsx';
import { TransactionActions } from './TransactionActions.jsx';
export function TransactionWorkflow({ deviceType, transactionType }) {
  const { t, language } = useI18n();
  const { socketStatus } = useSession();
  const navigate = useNavigate();
  const terminals = useCatalogOptions(
    '/terminals?terminalType=' + deviceType + '&active=true&transactionType=' + transactionType
  );
  const cards = useCatalogOptions('/test-cards?active=true&purpose=TRANSACTION');
  const [terminalId, setTerminalId] = useState('');
  const [testCardId, setTestCardId] = useState('');
  const [amount, setAmount] = useState('');
  const [step, setStep] = useState('input');
  const [errors, setErrors] = useState({});
  const [receipt, setReceipt] = useState(null);
  const [leave, setLeave] = useState(false);
  const form = useRef(null);
  const command = useFinancialCommand((view) => {
    setReceipt(view);
    setStep('result');
  });
  const transaction = useTransactionUpdates(receipt?.transactionId, receipt);
  const financial = ['RETAIL', 'CASH'].includes(transactionType);
  const home = '/' + deviceType.toLowerCase();
  const terminal = terminals.items.find((item) => item.id === terminalId);
  const card = cards.items.find((item) => item.id === testCardId);
  const dirty = terminalId || testCardId || amount;
  const blocked = command.busy || command.pending || step === 'result';
  function validate(event) {
    event.preventDefault();
    const invalid = {};
    if (!terminal || terminal.availableForNewTransactions === false) invalid.terminalId = 'required';
    if (!card || card.active === false) invalid.testCardId = 'required';
    if (financial && (!/^\d{1,10}$/.test(amount) || BigInt(amount) < 1n || BigInt(amount) > 9999999999n))
      invalid.amount = 'invalidAmount';
    setErrors(invalid);
    if (Object.keys(invalid).length) {
      focusInvalid(form.current);
      return;
    }
    setStep('confirm');
  }
  function submit() {
    const body = {
      transactionType,
      terminalId,
      testCardId,
      ...(financial ? { amountMinor: BigInt(amount).toString() } : {})
    };
    command.submit(body);
  }
  function goHome() {
    if (command.busy) return;
    if (dirty && step !== 'result') setLeave(true);
    else navigate(home);
  }
  function cancelTransaction() {
    if (command.busy || command.pending || !command.clearError()) return;
    setTerminalId('');
    setTestCardId('');
    setAmount('');
    setErrors({});
    setLeave(false);
    setStep('input');
  }
  return (
    <>
      <div className="page-heading">
        <div>
          <button type="button" className="button plain back-link" disabled={command.busy} onClick={goHome}>
            <Icon name="chevron" className="flipped" size={16} />
            {t(deviceType === 'POS' ? 'posHome' : 'atmHome')}
          </button>
          <h1>{t(transactionType)}</h1>
          <p>{t('inputHint')}</p>
        </div>
      </div>
      <PendingCommands
        onResolved={(view) => {
          if (view.transactionType === transactionType) {
            setReceipt(view);
            setStep('result');
          } else navigate('/transactions/' + view.transactionId);
        }}
      />
      <div className={'workflow-grid ' + (deviceType === 'ATM' ? 'atm-workflow' : '')}>
        <section className="workflow-form data-panel">
          <h2>{t('inputStep')}</h2>
          <form ref={form} noValidate onSubmit={validate}>
            <Field label={t('device')} error={errors.terminalId}>
              <select
                disabled={blocked || step === 'confirm' || terminals.loading}
                value={terminalId}
                onChange={(e) => setTerminalId(e.target.value)}
              >
                <option value="">{t('chooseDevice')}</option>
                {terminals.items
                  .filter((item) => item.availableForNewTransactions !== false)
                  .map((item) => (
                    <option key={item.id} value={item.id}>
                      {item.name} · {item.tid}
                    </option>
                  ))}
              </select>
            </Field>
            {!terminals.loading && !terminals.error && !terminals.items.length && (
              <p className="section-hint">{t('noDevices')}</p>
            )}
            <ErrorNotice error={terminals.error} />
            {terminals.error && (
              <button type="button" className="button plain" onClick={terminals.refresh}>
                {t('retry')}
              </button>
            )}
            {terminal && (
              <dl className="device-reference">
                <div>
                  <dt>TID</dt>
                  <dd>{terminal.tid}</dd>
                </div>
                {deviceType === 'POS' ? (
                  <>
                    <div>
                      <dt>{t('merchant')}</dt>
                      <dd>{terminal.merchant?.name}</dd>
                    </div>
                    <div>
                      <dt>MID</dt>
                      <dd>{terminal.merchant?.mid}</dd>
                    </div>
                  </>
                ) : (
                  <>
                    <div>
                      <dt>{t('operatorName')}</dt>
                      <dd>{terminal.operatorName}</dd>
                    </div>
                    <div>
                      <dt>{t('acceptorId')}</dt>
                      <dd>{terminal.acceptorId}</dd>
                    </div>
                  </>
                )}
                <div>
                  <dt>MCC</dt>
                  <dd>{terminal.mcc || terminal.merchant?.mcc}</dd>
                </div>
                <div>
                  <dt>{t('location')}</dt>
                  <dd>{terminal.location || '—'}</dd>
                </div>
              </dl>
            )}
            <Field label={t('testCard')} error={errors.testCardId}>
              <select
                disabled={blocked || step === 'confirm' || cards.loading}
                value={testCardId}
                onChange={(e) => setTestCardId(e.target.value)}
              >
                <option value="">{t('chooseCard')}</option>
                {cards.items
                  .filter((item) => item.active !== false)
                  .map((item) => (
                    <option key={item.id} value={item.id}>
                      {item.name} · {maskPan(item.maskedPan)}
                    </option>
                  ))}
              </select>
            </Field>
            {!cards.loading && !cards.error && !cards.items.length && (
              <p className="section-hint">{t('noCards')}</p>
            )}
            <ErrorNotice error={cards.error} />
            {cards.error && (
              <button type="button" className="button plain" onClick={cards.refresh}>
                {t('retry')}
              </button>
            )}
            {financial && (
              <Field
                label={t('amountVnd')}
                inputMode="numeric"
                autoComplete="off"
                value={amount}
                readOnly={blocked || step === 'confirm'}
                onChange={(e) => setAmount(e.target.value)}
                error={errors.amount}
              />
            )}
            {step === 'input' && (
              <button
                type="submit"
                className="button primary"
                disabled={terminals.loading || cards.loading || command.busy}
              >
                {t('continue')}
                <Icon name="chevron" size={17} />
              </button>
            )}
          </form>
        </section>
        <section className={'device-simulator ' + deviceType.toLowerCase()}>
          <div className="device-topline">
            <Icon name={deviceType === 'POS' ? 'terminal' : 'atm'} size={22} />
            <span>Web {deviceType}</span>
          </div>
          <div className="device-screen">
            <span className="step-label">
              {t(step === 'input' ? 'inputStep' : step === 'confirm' ? 'confirmStep' : 'resultStep')}
            </span>
            <h2>{t(transactionType)}</h2>
            <p className="mono">{card ? maskPan(card.maskedPan) : '•••• •••• •••• ••••'}</p>
            {financial && <strong className="device-amount mono">{money(amount, language)}</strong>}
            {step === 'input' && <p>{t('beforeSend')}</p>}
            {step === 'confirm' && (
              <>
                <p>
                  {terminal?.name} · {terminal?.tid}
                </p>
                <p>{card?.name}</p>
                <div className="form-buttons">
                  <button
                    type="button"
                    className="button secondary"
                    disabled={command.busy || command.pending}
                    onClick={() => setStep('input')}
                  >
                    {t('editInput')}
                  </button>
                  <button
                    type="button"
                    className="button secondary"
                    disabled={command.busy || command.pending}
                    onClick={cancelTransaction}
                  >
                    {t('cancelTransaction')}
                  </button>
                  <button
                    type="button"
                    className="button primary"
                    disabled={command.busy || command.pending}
                    onClick={submit}
                  >
                    {t(command.busy ? 'sending' : 'confirmTransaction')}
                  </button>
                </div>
              </>
            )}
            {step === 'result' && (
              <>
                <TransactionResult view={transaction.view || receipt} />
                <ErrorNotice error={transaction.error} />
                {transaction.error && (
                  <button type="button" className="button secondary" onClick={transaction.refresh}>
                    {t('refresh')}
                  </button>
                )}
                {transaction.view && (
                  <TransactionActions
                    view={transaction.view}
                    onChanged={transaction.refresh}
                    disabled={!!transaction.error || transaction.loading}
                    compact
                  />
                )}
                <Link className="button secondary" to={'/transactions/' + receipt.transactionId}>
                  {t('openDetail')}
                </Link>
                <p className="section-hint">{t('leavingReceived')}</p>
                <button
                  type="button"
                  className="button primary"
                  onClick={() => {
                    setReceipt(null);
                    setTerminalId('');
                    setTestCardId('');
                    setAmount('');
                    setStep('input');
                  }}
                >
                  {t('newTransaction')}
                </button>
              </>
            )}
            {step !== 'result' && <ErrorNotice error={command.error} />}
          </div>
          {deviceType === 'ATM' && transactionType === 'CASH' && step === 'input' && (
            <div className="numeric-keypad" aria-label={t('numericKeypad')}>
              {['1', '2', '3', '4', '5', '6', '7', '8', '9', 'clear', '0', 'back'].map((key) => (
                <button
                  type="button"
                  key={key}
                  aria-label={key === 'clear' ? t('clearAmount') : key === 'back' ? t('backspace') : key}
                  onClick={() =>
                    setAmount((value) =>
                      key === 'clear' ? '' : key === 'back' ? value.slice(0, -1) : (value + key).slice(0, 10)
                    )
                  }
                >
                  {key === 'clear' ? 'C' : key === 'back' ? '⌫' : key}
                </button>
              ))}
            </div>
          )}
        </section>
      </div>
      {socketStatus !== 'connected' && receipt && <p className="section-hint">{t('wsDisconnected')}</p>}
      {leave && (
        <ConfirmDialog
          title={t('unsavedTitle')}
          onCancel={() => setLeave(false)}
          onConfirm={() => navigate(home)}
          confirmLabel={t('discard')}
          danger
        >
          {t('unsavedBody')}
        </ConfirmDialog>
      )}
    </>
  );
}

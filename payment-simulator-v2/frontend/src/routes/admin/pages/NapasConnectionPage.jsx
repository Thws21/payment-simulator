import React, { useState } from 'react';
import { useI18n } from '../../../shared/preferences/UiPreferences.jsx';
import { useNapasConnection } from '../../../features/connection/useNapasConnection.js';
import { Icon } from '../../../shared/components/Icon.jsx';
import { ErrorNotice } from '../../../shared/components/Form.jsx';
import { ConfirmDialog } from '../../../shared/components/Modal.jsx';
import { InfoList } from '../../transactions/DetailPage.jsx';
import { formatTransactionTime } from '../../../features/transaction/formatTransactionTime.js';
export function NapasConnectionPage() {
  const { t, language } = useI18n();
  const model = useNapasConnection();
  const [confirm, setConfirm] = useState(false);
  const state = model.state;
  const blocked = model.busy || model.loading || !!model.error || !state;
  const canConnect = !blocked && state.status === 'DISCONNECTED';
  const canDisconnect = !blocked && state.status === 'CONNECTED' && state.blockedReason !== 'DISCONNECTING';
  return (
    <>
      <div className="page-heading">
        <div>
          <h1>{t('napasTitle')}</h1>
          <p>{t('napasIntro')}</p>
        </div>
        <div className="napas-tools">
          <button type="button" className="button primary" disabled={!canConnect} onClick={model.connect}>
            {t('napasConnect')}
          </button>
          <button
            type="button"
            className="button secondary"
            disabled={!canDisconnect}
            onClick={() => setConfirm(true)}
          >
            {t('napasDisconnect')}
          </button>
          <button
            type="button"
            className="icon-button bordered"
            aria-label={t('napasRefresh')}
            disabled={model.loading || model.busy}
            onClick={model.refresh}
          >
            <Icon name="refresh" className={model.loading ? 'spinning' : ''} />
          </button>
        </div>
      </div>
      <ErrorNotice error={model.error} />
      {model.error && <p className="notice">{t('napasStale')}</p>}
      {model.receipt && (
        <p role="status" className="notice">
          {t(model.receipt)}
        </p>
      )}
      {!state && model.loading && <p role="status">{t('loading')}</p>}
      {state && (
        <>
          <section className="data-panel detail-section napas-state" aria-live="polite">
            <div>
              <Icon name="connection" size={30} />
              <h2>{t('NAPAS_' + state.status)}</h2>
              <p>{t(state.ready ? 'napasReady' : 'napasNotReady')}</p>
              {!state.ready && state.blockedReason && (
                <p className="section-hint">{t(state.blockedReason)}</p>
              )}
            </div>
            <InfoList
              entries={[
                ['napasSignon', t(state.signedOn ? 'napasYes' : 'napasNo')],
                ['napasChecked', formatTransactionTime(state.checkedAt, language)]
              ]}
            />
          </section>
          <div className="detail-columns">
            <section className="data-panel detail-section">
              <h2>{t('napasConfiguration')}</h2>
              <InfoList
                entries={[
                  ['napasHost', state.host],
                  ['napasPort', state.port],
                  ['profile', state.profile],
                  ['responseTimeoutMs', state.responseTimeoutMs]
                ]}
              />
              <p className="section-hint">{t('napasConfigHint')}</p>
            </section>
            <section className="data-panel detail-section">
              <h2>{t('napasTimes')}</h2>
              <InfoList
                entries={[
                  ['napasConnectedAt', formatTransactionTime(state.connectedAt, language)],
                  ['napasDisconnectedAt', formatTransactionTime(state.disconnectedAt, language)],
                  ['napasLastError', state.lastError ? t(state.lastError) : t('napasNoError')]
                ]}
              />
            </section>
          </div>
        </>
      )}
      {confirm && (
        <ConfirmDialog
          title={t('napasDisconnect')}
          confirmLabel={t('napasDisconnect')}
          danger
          onCancel={() => setConfirm(false)}
          onConfirm={async () => {
            await model.disconnect();
            setConfirm(false);
          }}
        >
          {t('napasDisconnectHint')}
        </ConfirmDialog>
      )}
    </>
  );
}

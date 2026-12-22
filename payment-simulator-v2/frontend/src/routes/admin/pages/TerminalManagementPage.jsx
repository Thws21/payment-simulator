import { ATM_ENABLED } from '../../../shared/features.js';
import React, { useState, useCallback } from 'react';
import { CatalogPage, Status } from '../components/CatalogPage.jsx';
import { TerminalEditor, useMerchants } from '../components/Editors.jsx';
import { useI18n } from '../../../shared/preferences/UiPreferences.jsx';
const shared = [{ key: 'name', label: 'name' }, { key: 'tid', label: 'TID', mono: true }];
export function TerminalManagementPage() {
  const [type, setType] = useState('POS'); const { t } = useI18n();
  const merchants = useMerchants();
  const Editor = useCallback(props => <TerminalEditor {...props} type={type} />, [type]);
  const columns = [...shared, ...(type === 'POS' ? [{ key: 'merchant', label: 'merchant', render: row => row.merchant?.name || '—' }, { key: 'mid', label: 'MID', mono: true, render: row => row.merchant?.mid || '—' }] : [{ key: 'operatorName', label: 'operatorName' }, { key: 'acceptorId', label: 'acceptorId', mono: true }]), { key: 'mcc', label: 'MCC', mono: true }, { key: 'active', label: 'status', render: row => <><Status value={row.active} />{type === 'POS' && row.active && row.merchant?.active === false && <small className="availability-warning">{t('merchantInactive')}</small>}</> }];
  const tabs = <div role="tablist" className="tabs" aria-label={t('terminalType')}>{(ATM_ENABLED ? ['POS', 'ATM'] : ['POS']).map(value => <button type="button" role="tab" aria-selected={type === value} key={value} onClick={() => setType(value)}>{value}</button>)}</div>;
  // Stable editor per tab; changing a tab resets pagination and closes the previous form.
  return <CatalogPage key={type} kind="terminals" path="/terminals" title="terminals" columns={columns} filterExtra={{ terminalType: type }} tabs={tabs} merchantCatalog={type === 'POS' ? merchants : undefined} editor={Editor} />;
}


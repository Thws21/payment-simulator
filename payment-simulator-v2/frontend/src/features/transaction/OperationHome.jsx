import React from 'react';
import { Link } from 'react-router';
import { useI18n } from '../../shared/preferences/UiPreferences.jsx';
import { Icon } from '../../shared/components/Icon.jsx';
import { PendingCommands } from './PendingCommands.jsx';
const operations = {
  POS: [
    ['retail', 'RETAIL', 'retailHint', 'card'],
    ['balance', 'BALANCE_INQUIRY', 'balanceHint', 'history']
  ],
  ATM: [
    ['cash', 'CASH', 'cashHint', 'atm'],
    ['balance', 'BALANCE_INQUIRY', 'balanceHint', 'history'],
    ['mini-statement', 'MINI_STATEMENT', 'miniHint', 'history']
  ]
};
export function OperationHome({ deviceType }) {
  const { t } = useI18n();
  return (
    <>
      <div className="page-heading">
        <div>
          <h1>{t(deviceType === 'POS' ? 'pos' : 'atm')}</h1>
          <p>{t('chooseOperation')}</p>
        </div>
      </div>
      <PendingCommands />
      <div className="operation-grid">
        {operations[deviceType].map(([route, type, hint, icon]) => (
          <Link className="operation-card" key={route} to={'/' + deviceType.toLowerCase() + '/' + route}>
            <Icon name={icon} size={28} />
            <h2>{t(type)}</h2>
            <p>{t(hint)}</p>
            <Icon name="chevron" size={20} />
          </Link>
        ))}
      </div>
    </>
  );
}

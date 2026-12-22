import React from 'react';
import { TransactionWorkflow } from '../../../features/transaction/TransactionWorkflow.jsx';
export function AtmTransactionPage({ transactionType }) {
  return <TransactionWorkflow deviceType="ATM" transactionType={transactionType} />;
}

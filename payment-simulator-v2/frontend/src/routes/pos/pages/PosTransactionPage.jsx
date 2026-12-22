import React from 'react';
import { TransactionWorkflow } from '../../../features/transaction/TransactionWorkflow.jsx';
export function PosTransactionPage({ transactionType }) {
  return <TransactionWorkflow deviceType="POS" transactionType={transactionType} />;
}

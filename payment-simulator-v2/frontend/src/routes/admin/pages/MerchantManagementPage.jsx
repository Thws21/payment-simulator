import React from 'react';
import { CatalogPage, Status, formatDate } from '../components/CatalogPage.jsx';
import { MerchantEditor } from '../components/Editors.jsx';

const columns = [
  { key: 'name', label: 'name' },
  { key: 'mid', label: 'MID', mono: true },
  { key: 'mcc', label: 'MCC', mono: true },
  { key: 'location', label: 'location' },
  { key: 'active', label: 'status', render: (row) => <Status value={row.active} /> },
  { key: 'createdAt', label: 'createdAt', render: (row, t, language) => formatDate(row.createdAt, language) }
];
export function MerchantManagementPage() {
  return (
    <CatalogPage
      kind="merchants"
      path="/merchants"
      title="merchants"
      columns={columns}
      editor={MerchantEditor}
    />
  );
}

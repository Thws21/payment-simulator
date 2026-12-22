import React from 'react';
import { CatalogPage, Status, formatDate } from '../components/CatalogPage.jsx';
import { TesterEditor } from '../components/Editors.jsx';
const columns = [{ key: 'username', label: 'username', mono: true }, { key: 'displayName', label: 'displayName' }, { key: 'status', label: 'status', render: row => <Status value={row.status} /> }, { key: 'createdAt', label: 'createdAt', render: (row, t, language) => formatDate(row.createdAt, language) }];
export function TesterManagementPage() { return <CatalogPage kind="users" path="/users" title="users" columns={columns} editor={TesterEditor} />; }

import React, { useState } from 'react';
import { CatalogPage, Status, formatDate } from '../components/CatalogPage.jsx';
import { CardEditor } from '../components/Editors.jsx';
import { useCatalogOptions } from '../../../features/transaction/useCatalogOptions.js';
import { useI18n } from '../../../shared/preferences/UiPreferences.jsx';
import { apiRequest } from '../../../shared/api/client.js';
import { EditorPanel } from '../../../shared/components/Modal.jsx';
import { Field, ErrorNotice } from '../../../shared/components/Form.jsx';

function CardManagementEditor(props) {
  return props.mode === 'assignment' ? <CardAssignment {...props} /> : <CardEditor {...props} />;
}
function CardAssignment({ row, onClose, onSaved }) {
  const { t } = useI18n();
  const testers = useCatalogOptions('/users?status=ACTIVE');
  const [testerId, setTesterId] = useState(row.assignedTesterId || '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const dirty = testerId !== (row.assignedTesterId || '');
  async function submit(event) {
    event.preventDefault();
    if (busy || !dirty) return;
    setBusy(true);
    setError(null);
    try {
      await apiRequest('/test-cards/' + row.id + '/assignment', {
        method: 'PUT',
        body: { testerId: testerId || null }
      });
      onSaved();
    } catch (failure) {
      setError(failure);
    } finally {
      setBusy(false);
    }
  }
  return (
    <EditorPanel centered title={t('assignCard')} onClose={onClose} dirty={dirty} busy={busy}>
      {(dismiss) => (
        <form onSubmit={submit}>
          <p>
            <strong>{row.name}</strong> · {row.maskedPan}
          </p>
          <Field label={t('assignedTester')}>
            <select
              value={testerId}
              onChange={(event) => setTesterId(event.target.value)}
              disabled={busy || testers.loading || !!testers.error}
            >
              <option value="">{t('unassignedCard')}</option>
              {row.assignedTesterId && !testers.items.some((user) => user.id === row.assignedTesterId) && (
                <option value={row.assignedTesterId} disabled>
                  {row.assignedTesterUsername || row.assignedTesterId}
                </option>
              )}
              {testers.items.map((user) => (
                <option key={user.id} value={user.id}>
                  {user.username}
                </option>
              ))}
            </select>
          </Field>
          <ErrorNotice error={testers.error || error} />
          {testers.error && (
            <button type="button" className="button plain" onClick={testers.refresh}>
              {t('retry')}
            </button>
          )}
          <div className="form-buttons">
            <button type="button" className="button secondary" onClick={dismiss} disabled={busy}>
              {t('cancel')}
            </button>
            <button
              type="submit"
              className="button primary"
              disabled={busy || !dirty || testers.loading || !!testers.error}
            >
              {t(busy ? 'saving' : 'save')}
            </button>
          </div>
        </form>
      )}
    </EditorPanel>
  );
}
const columns = [
  { key: 'name', label: 'name' },
  { key: 'maskedPan', label: 'PAN', mono: true },
  {
    key: 'assignedTesterUsername',
    label: 'assignedTester',
    render: (row, t) => row.assignedTesterUsername || t('unassignedCard')
  },
  { key: 'active', label: 'status', render: (row) => <Status value={row.active} /> },
  { key: 'createdAt', label: 'createdAt', render: (row, t, language) => formatDate(row.createdAt, language) }
];
export function TestCardManagementPage() {
  const responsibleCatalog = useCatalogOptions('/users');
  return (
    <CatalogPage
      kind="cards"
      path="/test-cards"
      title="cards"
      columns={columns}
      editor={CardManagementEditor}
      responsibleCatalog={responsibleCatalog}
    />
  );
}

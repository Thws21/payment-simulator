import { ATM_ENABLED } from './shared/features.js';
import { NapasConnectionPage } from './routes/admin/pages/NapasConnectionPage.jsx';
import { ChangePasswordPage } from './routes/admin/pages/ChangePasswordPage.jsx';
import { MerchantManagementPage } from './routes/admin/pages/MerchantManagementPage.jsx';
import React from 'react';
import { Navigate, Route, Routes } from 'react-router';
import { useSession } from './shared/auth/SessionContext.jsx';
import { useI18n } from './shared/preferences/UiPreferences.jsx';
import { PreferenceButtons } from './shared/components/PreferenceButtons.jsx';
import { AuthGate } from './shared/components/AuthGate.jsx';
import { AppShell } from './shared/components/AppShell.jsx';
import { LoginPage } from './routes/auth/LoginPage.jsx';
import { TesterManagementPage } from './routes/admin/pages/TesterManagementPage.jsx';
import { TerminalManagementPage } from './routes/admin/pages/TerminalManagementPage.jsx';
import { TestCardManagementPage } from './routes/admin/pages/TestCardManagementPage.jsx';
import { PosHomeScreen } from './routes/pos/pages/PosHomeScreen.jsx';
import { PosTransactionPage } from './routes/pos/pages/PosTransactionPage.jsx';
import { AtmHomePage } from './routes/atm/pages/AtmHomePage.jsx';
import { AtmTransactionPage } from './routes/atm/pages/AtmTransactionPage.jsx';
import { HistoryPage } from './routes/transactions/HistoryPage.jsx';
import { DetailPage } from './routes/transactions/DetailPage.jsx';

export function AppRoutes() {
  const { ready } = useSession();
  const { t } = useI18n();
  if (!ready)
    return (
      <div className="session-loading">
        <div className="login-preferences">
          <PreferenceButtons />
        </div>
        <p role="status">
          <span className="spinner" />
          {t('checkingSession')}
        </p>
      </div>
    );
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route element={<AuthGate />}>
        <Route element={<AppShell />}>
          <Route path="/pos" element={<PosHomeScreen />} />
          <Route
            path="/pos/retail"
            element={<PosTransactionPage key="pos-retail" transactionType="RETAIL" />}
          />
          <Route
            path="/pos/balance"
            element={<PosTransactionPage key="pos-balance" transactionType="BALANCE_INQUIRY" />}
          />
          {ATM_ENABLED && <>
          <Route path="/atm" element={<AtmHomePage />} />
          <Route path="/atm/cash" element={<AtmTransactionPage key="atm-cash" transactionType="CASH" />} />
          <Route
            path="/atm/balance"
            element={<AtmTransactionPage key="atm-balance" transactionType="BALANCE_INQUIRY" />}
          />
          <Route
            path="/atm/mini-statement"
            element={<AtmTransactionPage key="atm-mini" transactionType="MINI_STATEMENT" />}
          />
          </>}
          <Route path="/transactions" element={<HistoryPage />} />
          <Route path="/transactions/:id" element={<DetailPage />} />
          <Route element={<AuthGate admin />}>
            <Route path="/admin/password" element={<ChangePasswordPage />} />
            <Route path="/admin/users" element={<TesterManagementPage />} />
            <Route path="/admin/merchants" element={<MerchantManagementPage />} />
            <Route path="/admin/terminals" element={<TerminalManagementPage />} />
            <Route path="/admin/cards" element={<TestCardManagementPage />} />
            <Route path="/admin/napas" element={<NapasConnectionPage />} />
          </Route>
          <Route path="*" element={<Navigate to="/pos" replace />} />
        </Route>
      </Route>
      <Route path="*" element={<Navigate to="/pos" replace />} />
    </Routes>
  );
}

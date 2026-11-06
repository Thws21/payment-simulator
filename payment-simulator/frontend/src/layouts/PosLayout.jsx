import { Outlet } from "react-router";
import AppShell from "../shared/components/AppShell";
import AuthGate from "../shared/components/AuthGate";
export default function PosLayout() {
  return <AppShell title="POS Simulator" subtitle="Retail và Balance tại POS mô phỏng; Reversal từ giao dịch gốc." variant="pos-layout">
    <AuthGate><Outlet /></AuthGate>
  </AppShell>;
}

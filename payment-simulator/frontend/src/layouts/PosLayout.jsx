import { Outlet } from "react-router";
import AppShell from "../shared/components/AppShell";
import AuthGate from "../shared/components/AuthGate";
export default function PosLayout() {
  return <AppShell title="POS Simulator" subtitle="Retail, Balance và Cash mô phỏng; theo dõi kết quả và Reversal." variant="pos-layout">
    <AuthGate><Outlet /></AuthGate>
  </AppShell>;
}

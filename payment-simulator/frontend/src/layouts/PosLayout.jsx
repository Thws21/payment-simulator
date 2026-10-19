import { Outlet } from "react-router";
import AppShell from "../shared/components/AppShell";
import AuthGate from "../shared/components/AuthGate";
export default function PosLayout() {
  return <AppShell title="POS Simulator" subtitle="Retail nhập tay, kết quả và lịch sử." variant="pos-layout">
    <AuthGate><Outlet /></AuthGate>
  </AppShell>;
}

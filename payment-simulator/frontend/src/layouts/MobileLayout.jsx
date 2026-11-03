import { Outlet } from "react-router";
import AppShell from "../shared/components/AppShell";
import AuthGate from "../shared/components/AuthGate";
export default function MobileLayout() {
  return <AppShell title="Mobile Simulator" subtitle="Giao diện web dùng chung Retail, Balance, Cash và Reversal." variant="mobile-layout">
    <AuthGate><Outlet /></AuthGate>
  </AppShell>;
}

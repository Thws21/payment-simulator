import { Outlet } from "react-router";
import AppShell from "../shared/components/AppShell";
import AuthGate from "../shared/components/AuthGate";
export default function MobileLayout() {
  return <AppShell title="Mobile Simulator" subtitle="Giao diện web cho kênh Mobile; hiện dùng chung nghiệp vụ Retail." variant="mobile-layout">
    <AuthGate><Outlet /></AuthGate>
  </AppShell>;
}

import { Outlet } from "react-router";
import AppShell from "../shared/components/AppShell";
import AuthGate from "../shared/components/AuthGate";
export default function AtmLayout() {
  return <AppShell title="ATM Simulator" subtitle="Rút tiền, vấn tin số dư và sao kê ngắn tại ATM mô phỏng." variant="atm-layout">
    <AuthGate><Outlet /></AuthGate>
  </AppShell>;
}

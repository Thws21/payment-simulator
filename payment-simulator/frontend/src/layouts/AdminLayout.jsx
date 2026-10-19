import { Outlet } from "react-router";
import AppShell from "../shared/components/AppShell";
import AuthGate from "../shared/components/AuthGate";
export default function AdminLayout() {
  return <AppShell title="Admin Dashboard" subtitle="Tra cứu các execution theo quyền backend." variant="admin-layout">
    <AuthGate role="ADMIN"><Outlet /></AuthGate>
  </AppShell>;
}

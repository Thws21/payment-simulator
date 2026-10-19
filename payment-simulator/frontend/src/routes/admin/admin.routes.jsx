import AdminLayout from "../../layouts/AdminLayout";
import AdminDashboard from "./pages/AdminDashboard";
import TransactionDetailPage from "./pages/TransactionDetailPage";
export const adminRoutes = {
  path: "/admin", element: <AdminLayout />,
  children: [{ index: true, element: <AdminDashboard /> }, { path: "executions/:id", element: <TransactionDetailPage /> }],
};

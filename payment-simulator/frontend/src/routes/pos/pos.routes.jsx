import PosLayout from "../../layouts/PosLayout";
import { Navigate } from "react-router";
import PosHomeScreen from "./pages/PosHomeScreen";
import PosTransactionPage from "./pages/PosTransactionPage";
import StorePage from "./pages/StorePage";
export const posRoutes = {
  path: "/pos", element: <PosLayout />,
  children: [{ index: true, element: <PosHomeScreen /> }, { path: "retail", element: <PosTransactionPage /> },
    { path: "cash", element: <Navigate to="/atm/cash" replace /> },
    { path: "balance", element: <StorePage key="balance" initialType="BALANCE_INQUIRY" /> }],
};

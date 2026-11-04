import PosLayout from "../../layouts/PosLayout";
import PosHomeScreen from "./pages/PosHomeScreen";
import PosTransactionPage from "./pages/PosTransactionPage";
import MockBusinessWorkbench from "../../features/transaction/MockBusinessWorkbench";
import StorePage from "./pages/StorePage";
export const posRoutes = {
  path: "/pos", element: <PosLayout />,
  children: [{ index: true, element: <PosHomeScreen /> }, { path: "retail", element: <PosTransactionPage /> },
    { path: "cash", element: <MockBusinessWorkbench key="cash" transactionType="CASH" /> },
    { path: "balance", element: <StorePage key="balance" initialType="BALANCE_INQUIRY" /> }],
};

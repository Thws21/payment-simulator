import MobileLayout from "../../layouts/MobileLayout";
import MobileHomeScreen from "./pages/MobileHomeScreen";
import MobileRetailPage from "./pages/MobileRetailPage";
import MockBusinessWorkbench from "../../features/transaction/MockBusinessWorkbench";
export const mobileRoutes = {
  path: "/mobile", element: <MobileLayout />,
  children: [{ index: true, element: <MobileHomeScreen /> }, { path: "retail", element: <MobileRetailPage /> },
    { path: "cash", element: <MockBusinessWorkbench key="cash" transactionType="CASH" /> },
    { path: "balance", element: <MockBusinessWorkbench key="balance" transactionType="BALANCE_INQUIRY" /> }],
};

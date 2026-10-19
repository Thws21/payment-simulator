import PosLayout from "../../layouts/PosLayout";
import PosHomeScreen from "./pages/PosHomeScreen";
import PosTransactionPage from "./pages/PosTransactionPage";
export const posRoutes = {
  path: "/pos", element: <PosLayout />,
  children: [{ index: true, element: <PosHomeScreen /> }, { path: "retail", element: <PosTransactionPage /> }],
};

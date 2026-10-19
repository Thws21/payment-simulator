import MobileLayout from "../../layouts/MobileLayout";
import MobileHomeScreen from "./pages/MobileHomeScreen";
import MobileRetailPage from "./pages/MobileRetailPage";
export const mobileRoutes = {
  path: "/mobile", element: <MobileLayout />,
  children: [{ index: true, element: <MobileHomeScreen /> }, { path: "retail", element: <MobileRetailPage /> }],
};

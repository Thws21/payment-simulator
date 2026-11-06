import { Link, Navigate, useRoutes } from "react-router";
import { posRoutes } from "./routes/pos/pos.routes";
import { atmRoutes } from "./routes/atm/atm.routes";
import { adminRoutes } from "./routes/admin/admin.routes";

export default function App() {
  // Một app, một session; mỗi nhóm route có layout và màn hình riêng.
  return useRoutes([
    { path: "/", element: <Navigate to="/pos/retail" replace /> },
    posRoutes, atmRoutes, adminRoutes,
    { path: "*", element: <main><h1>Không tìm thấy trang</h1><Link to="/pos">Về POS</Link></main> },
  ]);
}

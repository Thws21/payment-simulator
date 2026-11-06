import { NavLink, useLocation } from "react-router";
import { useSession } from "../auth/SessionContext";

export default function AppShell({ title, subtitle, variant, children }) {
  const { user, logout } = useSession();
  const { pathname } = useLocation();
  const channel = pathname.startsWith("/atm") ? "/atm" : "/pos";
  const cash = pathname.endsWith("/cash");
  const pageTitle = cash ? "ATM · Rút tiền" : pathname.endsWith("/retail") ? "Cửa hàng & POS" : pathname.endsWith("/balance") ? "Vấn tin số dư" : pathname.endsWith("/mini-statement") ? "Mini Statement" : title;
  return <div className="app-frame">
    <a className="skip-link" href="#workspace">Đến nội dung chính</a>
    <header className="app-header"><NavLink className="brand" to="/pos"><svg viewBox="0 0 32 32" aria-hidden="true"><path d="M4 25 16 5l12 20M9 18h14M19 25h9" /></svg><strong>ACQ <span>/ SIMULATOR</span></strong></NavLink><div className="environment"><span className="status-dot" />MOCK · Môi trường thử nghiệm</div></header>
    <aside className="app-sidebar">
      <p className="nav-caption">Không gian kiểm thử</p>
      <nav className="route-nav" aria-label="Điều hướng ứng dụng">
        <NavLink to="/pos"><span>POS</span><span aria-hidden="true">↗</span></NavLink><NavLink to="/atm"><span>ATM</span><span aria-hidden="true">↗</span></NavLink><NavLink to="/admin"><span>Admin</span><span aria-hidden="true">↗</span></NavLink>
      </nav>
      {!pathname.startsWith("/admin") && <nav className="workspace-nav" aria-label="Nghiệp vụ">
        <p className="nav-caption">Thiết bị & nghiệp vụ</p>
        {channel === "/pos" && <NavLink to="/pos/retail">Retail</NavLink>}
        <NavLink to={`${channel}/balance`}>Vấn tin số dư</NavLink>
        {channel === "/atm" && <><NavLink to="/atm/cash">Rút tiền</NavLink><NavLink to="/atm/mini-statement">Mini Statement</NavLink></>}
      </nav>}
      <div className="sidebar-note"><span className="status-dot" /><strong>Dữ liệu thử nghiệm</strong><p>Không chuyển tiền thật.</p><p>Kết quả nghiệp vụ được xác định bởi backend.</p></div>
    </aside>
    <main id="workspace" tabIndex={-1} className={`workspace ${variant || ""}`}>
      <div className="toolbar page-heading"><div><p className="breadcrumb">ACQ Simulator <span>/</span> {pathname.startsWith("/admin") ? "Vận hành" : channel === "/atm" ? "Thiết bị ATM" : "Thiết bị POS"}</p><h1>{pageTitle}</h1><p>{subtitle}</p></div>
        {user && <div className="user-controls"><span>{user.username}<small>{user.role}</small></span><button className="secondary" onClick={logout}>Đăng xuất</button></div>}
      </div>
      {children}
    </main>
    <footer>ACQ Simulator · Dữ liệu thử nghiệm · Không chuyển tiền thật</footer>
  </div>;
}

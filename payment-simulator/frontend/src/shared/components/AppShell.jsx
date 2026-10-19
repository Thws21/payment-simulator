import { NavLink } from "react-router";
import { useSession } from "../auth/SessionContext";

export default function AppShell({ title, subtitle, variant, children }) {
  const { user, logout } = useSession();
  return <>
    <header><div><strong>ACQ / SIMULATOR</strong><p>Môi trường kiểm thử thanh toán</p></div><div className="badge">● MOCK</div></header>
    <nav className="route-nav" aria-label="Điều hướng ứng dụng">
      <NavLink to="/pos">POS</NavLink><NavLink to="/mobile">Mobile</NavLink><NavLink to="/admin">Admin</NavLink>
    </nav>
    <main className={variant}>
      <div className="toolbar"><div><h1>{title}</h1><p>{subtitle}</p></div>
        {user && <div><span>{user.username} · {user.role} </span><button className="secondary" onClick={logout}>Đăng xuất</button></div>}
      </div>
      {children}
    </main>
    <footer>ACQ Simulator · Dữ liệu thử nghiệm · Không chuyển tiền thật</footer>
  </>;
}

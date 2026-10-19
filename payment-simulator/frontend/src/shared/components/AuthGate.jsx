import { useState } from "react";
import { useSession } from "../auth/SessionContext";
import { errorMessage } from "../services/api";

export default function AuthGate({ children, role }) {
  const { user, login } = useSession();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  async function submit(event) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setBusy(true); setError("");
    try { await login(form.get("username"), form.get("password")); }
    catch (failure) { setError(errorMessage(failure)); }
    finally { setBusy(false); }
  }
  if (!user) return <section className="card login">
    <h2>Đăng nhập</h2>
    <p>Dùng tài khoản demo tester hoặc admin đã cấu hình.</p>
    {error && <p role="alert" className="notice error">{error}</p>}
    <form onSubmit={submit}>
      <label>Tài khoản<input name="username" defaultValue="tester" autoComplete="username" required /></label>
      <label>Mật khẩu<input name="password" type="password" autoComplete="current-password" minLength={8} maxLength={20} required /></label>
      <button disabled={busy}>{busy ? "Đang đăng nhập…" : "Đăng nhập"}</button>
    </form>
  </section>;
  if (role && user.role !== role) return <section className="card"><h2>Không đủ quyền</h2><p>Trang này dành cho ADMIN. Backend cũng kiểm tra quyền truy cập dữ liệu.</p></section>;
  return children;
}

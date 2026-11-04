import { createContext, useCallback, useContext, useMemo, useState } from "react";
import { request } from "../services/api";
import { persistPending } from "../services/pendingSubmission";

const SessionContext = createContext(null);
export function SessionProvider({ children }) {
  // Token chỉ nằm trong bộ nhớ. Yêu cầu chưa xác định vẫn lưu riêng theo user.
  const [session, setSession] = useState(null);
  const call = useCallback(async (path, options) => {
    try { return await request(path, { ...options, token: session?.accessToken }); }
    catch (error) {
      if (error.status === 401) setSession(null);
      throw error;
    }
  }, [session?.accessToken]);
  const login = useCallback(async (username, password) => {
    const value = await request("/auth/login", { method: "POST", body: { username, password } });
    setSession(value);
  }, []);
  const logout = useCallback(() => {
    // Đăng xuất chủ động xóa reference; 401 vẫn giữ key để đăng nhập và tra cứu lại.
    try { if (session?.user?.id) persistPending(session.user.id, null); }
    finally { setSession(null); }
  }, [session?.user?.id]);
  const value = useMemo(() => ({ user: session?.user, call, login, logout }), [session, call, login, logout]);
  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>;
}
export const useSession = () => useContext(SessionContext);

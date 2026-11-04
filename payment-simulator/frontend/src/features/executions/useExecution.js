import { useCallback, useEffect, useRef, useState } from "react";
import { useSession } from "../../shared/auth/SessionContext";
import { isResolved } from "../../shared/constants/execution";

export const readBackoff = failures => Math.min(10000, 2000 * 2 ** Math.min(failures, 3));
export function useExecution(id, { onUpdate } = {}) {
  const { user, call } = useSession();
  const scope = `${user.id}:${id || ""}`;
  const visit = useRef({ scope, call, token: {} });
  if (visit.current.scope !== scope || visit.current.call !== call) visit.current = { scope, call, token: {} };
  const token = visit.current.token;
  const currentScope = useRef(scope); currentScope.current = scope;
  const latest = useRef({ scope, token, data: null }), update = useRef(onUpdate); update.current = onUpdate;
  const [state, setState] = useState({ scope, token, data: null, loading: !!id, error: "" });
  const isCurrent = useCallback(() => currentScope.current === scope && visit.current.token === token, [scope, token]);
  const accept = useCallback(result => {
    if (!isCurrent()) return null;
    if (result?.executionId !== id || !Number.isSafeInteger(result.version) || result.version < 0) throw new Error("INVALID_EXECUTION_REVISION");
    const previous = latest.current.scope === scope && latest.current.token === token ? latest.current.data : null;
    if (previous && result.version <= previous.version) {
      if (result.version === previous.version) setState({ scope, token, data: previous, loading: false, error: "" });
      return previous;
    }
    latest.current = { scope, token, data: result };
    setState({ scope, token, data: result, loading: false, error: "" }); update.current?.(result); return result;
  }, [scope, id, token, isCurrent]);
  const read = useCallback(async signal => {
    const result = await call(`/executions/${encodeURIComponent(id)}`, { signal });
    if (signal?.aborted || !isCurrent()) return null;
    return accept(result);
  }, [call, id, accept, isCurrent]);
  useEffect(() => {
    currentScope.current = scope;
    if (!id) { latest.current = { scope, token, data: null }; setState({ scope, token, data: null, loading: false, error: "" }); return; }
    const controller = new AbortController(); let timer, failures = 0;
    const previous = latest.current.scope === scope && latest.current.token === token ? latest.current.data : null;
    setState({ scope, token, data: previous, loading: !previous, error: "" });
    async function poll() {
      try {
        const result = await read(controller.signal);
        if (controller.signal.aborted) return;
        failures = 0;
        if (!isResolved(result)) timer = setTimeout(poll, readBackoff(0));
      } catch {
        if (controller.signal.aborted || !isCurrent()) return;
        setState(old => ({ scope, token, data: old.scope === scope && old.token === token ? old.data : null, loading: false, error: "Không đọc được trạng thái. Hãy tra cứu lại; dữ liệu hiện có có thể đã cũ." }));
        timer = setTimeout(poll, readBackoff(++failures));
      }
    }
    poll(); return () => { controller.abort(); clearTimeout(timer); if (isCurrent()) currentScope.current = null; };
  }, [id, scope, token, read, isCurrent]);
  async function refresh() {
    if (!id) return null;
    try { return await read(); }
    catch (error) {
      if (isCurrent()) setState(old => ({ ...old, error: "Không đọc được trạng thái. Hãy tra cứu lại; dữ liệu hiện có có thể đã cũ." }));
      throw error;
    }
  }
  const visible = state.scope === scope && state.token === token;
  return { data: visible ? state.data : null, loading: visible ? state.loading : !!id,
    error: visible ? state.error : "", refresh, accept };
}

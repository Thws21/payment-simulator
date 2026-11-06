import { useCallback, useEffect, useRef, useState } from "react";
import { useSession } from "../../shared/auth/SessionContext";
import { errorMessage } from "../../shared/services/api";
import { loadPending, persistPending } from "../../shared/services/pendingSubmission";
import { isResolved } from "../../shared/constants/execution";
import { useExecution, readBackoff } from "../executions/useExecution";
import { submit } from "../executions/submission";

function restored(actorId) {
  try { return { actorId, pending: loadPending(actorId), error: "" }; }
  catch (error) { return { actorId, pending: null, error: error.message }; }
}
export function useRetail(transactionType = "RETAIL", { loadCatalog = true } = {}) {
  const { user, call } = useSession(), actorId = user.id;
  const actor = useRef(actorId); actor.current = actorId;
  const [stored, setStored] = useState(() => restored(actorId));
  const pending = stored.actorId === actorId ? stored.pending : null;
  const storageError = stored.actorId === actorId ? stored.error : "";
  const [message, setMessage] = useState(""), [busy, setBusy] = useState(false), [catalog, setCatalog] = useState({ profiles: [], terminals: [] });
  const [selection, setSelection] = useState(() => ({ actorId, id: pending?.executionId || null }));
  const selectedId = selection.actorId === actorId ? selection.id : null;
  const operation = useRef(null);
  useEffect(() => {
    if (stored.actorId !== actorId) { setStored(restored(actorId)); setSelection({ actorId, id: null }); setMessage(""); setBusy(false); operation.current = null; }
  }, [actorId, stored.actorId]);
  const save = useCallback(value => {
    persistPending(actorId, value);
    if (actor.current === actorId) setStored({ actorId, pending: value, error: "" });
  }, [actorId]);
  const select = useCallback(id => setSelection({ actorId, id }), [actorId]);
  const act = useCallback(async action => {
    if (operation.current?.actorId === actorId) return false;
    const token = { actorId }; operation.current = token; setBusy(true); setMessage("");
    try { return await action(); }
    catch (error) { if (actor.current === actorId) setMessage(errorMessage(error)); return false; }
    finally { if (operation.current === token) { operation.current = null; if (actor.current === actorId) setBusy(false); } }
  }, [actorId]);
  const observed = useCallback(result => {
    const current = loadPending(actorId);
    if (actor.current !== actorId || current?.executionId !== result.executionId) return;
    const completed = isResolved(result);
    if (current.completed !== completed) save({ ...current, completed });
  }, [actorId, save]);
  const tracked = useExecution(pending?.executionId, { onUpdate: observed });
  const selected = useExecution(selectedId && selectedId !== pending?.executionId ? selectedId : null);
  const viewing = selectedId && selectedId !== pending?.executionId ? selected : tracked;
  const detail = viewing.data;
  const lookup = useCallback(async signal => {
    const saved = loadPending(actorId); if (!saved) return true;
    try {
      const result = await call(`/submissions/${encodeURIComponent(saved.key)}`, { signal });
      if (signal?.aborted || actor.current !== actorId || loadPending(actorId)?.key !== saved.key) return true;
      if (typeof result?.executionId !== "string" || !result.executionId) throw new Error("Chưa xác minh được tham chiếu tiếp nhận.");
      save({ ...saved, executionId: result.executionId, completed: false, lookupNotFound: false }); select(result.executionId); setMessage("Đã tìm thấy yêu cầu. Đang đọc kết quả từ ACQ."); return true;
    } catch (error) {
      if (signal?.aborted || actor.current !== actorId || loadPending(actorId)?.key !== saved.key) return true;
      if (error.status === 410 && error.code === "SUBMISSION_CLOSED") { save(null); setMessage("Khóa cũ đã được backend khép. Có thể tạo ý định mới."); return true; }
      if (error.status === 404 && error.code === "SUBMISSION_NOT_FOUND_YET") {
        if (saved.executionId) {
          try {
            await call(`/executions/${encodeURIComponent(saved.executionId)}`, { signal });
            return true;
          } catch (readError) {
            if (readError.status !== 404 || readError.code !== "EXECUTION_NOT_FOUND") throw readError;
          }
          if (signal?.aborted || actor.current !== actorId || loadPending(actorId)?.key !== saved.key || loadPending(actorId)?.executionId !== saved.executionId) return true;
          // Chỉ bỏ reference không còn đọc được; giữ khóa đến khi backend xác nhận khép.
          save({ ...saved, executionId: null, completed: false, lookupNotFound: true }); select(null);
        } else if (!saved.lookupNotFound) save({ ...saved, lookupNotFound: true });
        setMessage("Chưa xác định tiếp nhận. Giữ nguyên khóa và tiếp tục tra cứu; không gửi lại giao dịch."); return false;
      }
      throw error;
    }
  }, [actorId, call, save, select]);
  useEffect(() => {
    if (!pending || pending.executionId || pending.rejected || busy || storageError) return;
    const controller = new AbortController(); let timer, failures = 0;
    async function poll() {
      try { if (!await lookup(controller.signal) && !controller.signal.aborted) timer = setTimeout(poll, readBackoff(0)); }
      catch (error) { if (!controller.signal.aborted && actor.current === actorId) { setMessage(errorMessage(error)); timer = setTimeout(poll, readBackoff(++failures)); } }
    }
    poll(); return () => { controller.abort(); clearTimeout(timer); };
  }, [pending?.key, pending?.executionId, pending?.rejected, busy, storageError, lookup, actorId]);
  useEffect(() => {
    if (!loadCatalog) return;
    const controller = new AbortController(); setCatalog({ profiles: [], terminals: [] });
    Promise.all([call("/master-data/profiles?environment=MOCK", { signal: controller.signal }), call(`/master-data/terminals?environment=MOCK&transactionType=${transactionType}`, { signal: controller.signal })])
      .then(([profiles, terminals]) => { if (!controller.signal.aborted) setCatalog({ profiles, terminals }); })
      .catch(error => { if (!controller.signal.aborted) setMessage(errorMessage(error)); });
    return () => controller.abort();
  }, [call, transactionType, loadCatalog]);
  const canCreate = !storageError && !busy && (!pending || pending.rejected || isResolved(tracked.data));
  function send(body, path = "/executions", wireBody = body) {
    return act(async () => {
      const previous = loadPending(actorId);
      if (previous && !previous.rejected && !(previous.executionId === tracked.data?.executionId && isResolved(tracked.data))) throw new Error("Còn yêu cầu chưa xác định. Hãy tra cứu trước.");
      const submission = { key: crypto.randomUUID(), executionId: null, completed: false };
      save(submission); select(null);
      try {
        const result = await submit(wireBody, submission.key, call, path);
        if (loadPending(actorId)?.key === submission.key) {
          save({ ...submission, executionId: result.executionId });
          if (actor.current === actorId) select(result.executionId);
        }
        return result;
      } catch (error) {
        if ([400, 422].includes(error.status) && loadPending(actorId)?.key === submission.key) save({ ...submission, rejected: true });
        throw error;
      }
    });
  }
  function closeSubmission() {
    return act(async () => {
      const saved = loadPending(actorId); if (!saved || saved.executionId || !saved.lookupNotFound) return;
      const result = await call("/executions/close-submission", { method: "POST", key: saved.key });
      if (actor.current !== actorId || loadPending(actorId)?.key !== saved.key) return;
      if (result.status === "CLOSED_WITHOUT_EXECUTION") { save(null); setMessage("Backend đã khép khóa cũ. Có thể tạo ý định mới."); }
      else if (result.status === "EXECUTION_EXISTS") { save({ ...saved, executionId: result.executionId, completed: false, lookupNotFound: false }); select(result.executionId); }
      else throw new Error("Chưa có xác nhận khép khóa.");
    });
  }
  function clear() { if (pending?.rejected || isResolved(tracked.data)) { save(null); select(null); setMessage(""); } }
  return { pending, busy, message: storageError || message || viewing.error, readStale: !!viewing.error, catalog, detail, canCreate, send, clear, closeSubmission, select,
    resolve: () => act(() => lookup()), refreshDetail: () => act(() => viewing.refresh()),
    reverse: (id, reversalReason) => send({ transactionType: "REVERSAL", originalExecutionId: id, reversalReason }, `/executions/${id}/reversals`, { reversalReason }),
    recordCash: (id, cashOutcome) => act(async () => { const result = await call(`/executions/${id}/cash-outcome`, { method: "POST", body: { cashOutcome } });
      if (actor.current !== actorId) return; (id === pending?.executionId ? tracked : selected).accept(result); select(id); }),
    prepareCardInput: body => act(() => call("/card-inputs", { method: "POST", body })),
  };
}

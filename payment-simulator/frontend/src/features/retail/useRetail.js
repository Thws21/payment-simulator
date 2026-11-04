import { useCallback, useEffect, useRef, useState } from "react";
import { useSession } from "../../shared/auth/SessionContext";
import { errorMessage } from "../../shared/services/api";
import { loadPending, persistPending } from "../../shared/services/pendingSubmission";
import { FINISHED } from "../../shared/constants/execution";

export function useRetail(transactionType = "RETAIL", { loadCatalog = true } = {}) {
  const { user, call } = useSession();
  const [initial] = useState(() => {
    try { return { pending: loadPending(user.id) }; }
    catch (error) { return { pending: null, error: error.message }; }
  });
  const [pending, setPending] = useState(initial.pending);
  const [message, setMessage] = useState(initial.error || "");
  const [busy, setBusy] = useState(false);
  const [catalog, setCatalog] = useState({ profiles: [], terminals: [] });
  const [detail, setDetail] = useState(null);
  const [selectedId, setSelectedId] = useState(initial.pending?.executionId || null);
  const operation = useRef(false);
  const selected = useRef(selectedId);
  selected.current = selectedId;

  const save = useCallback((value) => {
    persistPending(user.id, value);
    setPending(value);
  }, [user.id]);
  const act = useCallback(async (action) => {
    // Ref chặn cả hai lần click xảy ra trước khi React kịp render nút disabled.
    if (operation.current) return;
    operation.current = true; setBusy(true); setMessage("");
    try { return await action(); }
    catch (error) { setMessage(errorMessage(error)); }
    finally { operation.current = false; setBusy(false); }
  }, []);

  const lookup = useCallback(async () => {
    const saved = loadPending(user.id);
    if (!saved) return;
    try {
      const result = saved.executionId ? { executionId: saved.executionId }
        : await call("/executions/resolve", { method: "POST", key: saved.key });
      save({ ...saved, executionId: result.executionId, lookupNotFound: false });
      setSelectedId(result.executionId);
    } catch (error) {
      if (error.status === 410 && error.code === "SUBMISSION_CLOSED") {
        save(null); setMessage("Khóa cũ đã được backend khép. Có thể tạo giao dịch mới.");
      } else if (error.status === 404 && error.code === "SUBMISSION_NOT_FOUND_YET") {
        save({ ...saved, lookupNotFound: true });
        setMessage("Chưa tìm thấy execution. Tra cứu tiếp hoặc khép khóa tại backend để mở lại form.");
      } else throw error;
    }
  }, [call, save, user.id]);

  useEffect(() => {
    if (!loadCatalog) return;
    const controller = new AbortController();
    Promise.all([
      call("/master-data/profiles?environment=MOCK", { signal: controller.signal }),
      call(`/master-data/terminals?environment=MOCK&transactionType=${transactionType}`, { signal: controller.signal }),
    ]).then(([profiles, terminals]) => {
      if (!controller.signal.aborted) setCatalog({ profiles, terminals });
    }).catch((error) => { if (!controller.signal.aborted) setMessage(errorMessage(error)); });
    return () => controller.abort();
  }, [call, transactionType, loadCatalog]);
  useEffect(() => { if (initial.pending) act(lookup); }, [initial, act, lookup]);

  // Poll yêu cầu đang xử lý độc lập với giao dịch đang xem trong lịch sử.
  useEffect(() => {
    const id = pending?.executionId;
    if (!id || pending.completed) return;
    const controller = new AbortController();
    let timer;
    async function poll() {
      try {
        const result = await call(`/executions/${id}`, { signal: controller.signal });
        if (controller.signal.aborted) return;
        if (!selected.current || selected.current === id) setDetail(result);
        const current = loadPending(user.id);
        if (current?.key !== pending.key) return;
        if (FINISHED.has(result.deliveryStatus)) save({ ...current, completed: true });
        else timer = setTimeout(poll, 1000);
      } catch (error) { if (!controller.signal.aborted) setMessage(errorMessage(error)); }
    }
    poll();
    return () => { controller.abort(); clearTimeout(timer); };
  }, [pending?.executionId, pending?.completed, pending?.key, call, save, user.id]);
  useEffect(() => {
    if (!selectedId) return;
    const controller = new AbortController();
    let timer;
    async function readSelected() {
      try {
        const result = await call(`/executions/${selectedId}`, { signal: controller.signal });
        if (controller.signal.aborted) return;
        setDetail(result);
        // Timeout không phải kết quả cuối: tiếp tục đọc để nhận phản hồi muộn khi còn xem giao dịch.
        if (["TIMED_OUT", "SENT_UNKNOWN"].includes(result.deliveryStatus)) timer = setTimeout(readSelected, 2000);
      } catch (error) { if (!controller.signal.aborted) setMessage(errorMessage(error)); }
    }
    readSelected();
    return () => { controller.abort(); clearTimeout(timer); };
  }, [selectedId, pending?.completed, call]);

  const canCreate = !initial.error && !busy && (!pending || pending.completed || pending.rejected);
  async function send(body, path = "/executions", wireBody = body) {
    return act(async () => {
      // Luôn kiểm tra lại storage trước khi tạo khóa mới, dùng chung giữa route POS và Mobile.
      const previous = loadPending(user.id);
      if (previous && !previous.completed && !previous.rejected) {
        setPending(previous); throw new Error("Còn yêu cầu chưa xác định. Hãy tra cứu trước.");
      }
      const submission = { key: crypto.randomUUID(), body, executionId: null, completed: false };
      save(submission);
      // Yêu cầu mới chưa có kết quả: không để APPROVED của lần trước dưới nhãn kết quả hiện tại.
      setSelectedId(null);
      setDetail(null);
      try {
        const response = await call(path, { method: "POST", key: submission.key, body: wireBody });
        save({ ...submission, executionId: response.executionId });
        setSelectedId(response.executionId);
      } catch (error) {
        if ([400, 422].includes(error.status)) save({ ...submission, rejected: true });
        throw error;
      }
    });
  }
  function closeSubmission() {
    return act(async () => {
      const saved = loadPending(user.id);
      if (!saved || saved.executionId || !saved.lookupNotFound) return;
      const result = await call("/executions/close-submission", { method: "POST", key: saved.key });
      if (result.status === "CLOSED_WITHOUT_EXECUTION") {
        save(null); setMessage("Backend đã khép khóa cũ. Bạn có thể tạo giao dịch mới.");
      } else if (result.status === "EXECUTION_EXISTS") {
        save({ ...saved, executionId: result.executionId, lookupNotFound: false });
        setSelectedId(result.executionId);
      } else throw new Error("Chưa có xác nhận khép khóa.");
    });
  }
  function clear() {
    if (pending?.completed || pending?.rejected) { save(null); setMessage(""); setSelectedId(null); setDetail(null); }
  }
  async function refreshDetail() {
    return act(async () => {
      if (!selectedId) return;
      const result = await call(`/executions/${selectedId}`);
      setDetail(result);
      if (pending?.executionId === selectedId) save({ ...pending, completed: FINISHED.has(result.deliveryStatus) });
    });
  }
  return { pending, busy, message, catalog, detail, canCreate, send, clear, closeSubmission,
    reverse: (id, reversalReason, mockScenario) => send({ transactionType: "REVERSAL", originalExecutionId: id, reversalReason, mockScenario },
      `/executions/${id}/reversals`, { reversalReason, mockScenario }),
    recordCash: (id, cashOutcome) => act(async () => {
      const result = await call(`/executions/${id}/cash-outcome`, { method: "POST", body: { cashOutcome } });
      setSelectedId(id); setDetail(result);
    }),
    prepareCardInput: (body) => act(() => call("/card-inputs", { method: "POST", body })),
    resolve: () => act(lookup), select: setSelectedId, refreshDetail };
}

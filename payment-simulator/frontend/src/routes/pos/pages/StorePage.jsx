import { useCallback, useEffect, useState } from "react";
import { useSession } from "../../../shared/auth/SessionContext";
import { useRetail } from "../../../features/retail/useRetail";
import { useCardOptions } from "../../../features/card-input/CardInputFields";
import PosFlow from "../../../features/pos/PosFlow";
import ExecutionDetail from "../../../features/transaction/ExecutionDetail";
import ExecutionHistory from "../../../features/transaction/ExecutionHistory";
import { errorMessage } from "../../../shared/services/api";

export default function StorePage({ initialType = "RETAIL" }) {
  const { call } = useSession(); const work = useRetail(initialType, { loadCatalog: false });
  const [catalog, setCatalog] = useState(null), [error, setError] = useState(""), [reload, setReload] = useState(0);
  const [context, setContext] = useState({ transactionType: initialType, terminalId: "" });
  const changeContext = useCallback(next => setContext(old => old.terminalId === next.terminalId && old.transactionType === next.transactionType ? old : next), []);
  const options = useCardOptions(context.terminalId, context.transactionType);
  useEffect(() => {
    const controller = new AbortController(); setCatalog(null); setError("");
    call("/catalog?environment=MOCK", { signal: controller.signal }).then(data => { if (!controller.signal.aborted) setCatalog(data); })
      .catch(e => { if (!controller.signal.aborted) setError(errorMessage(e)); });
    return () => controller.abort();
  }, [call, reload]);
  async function confirm(command) {
    const capability = catalog?.capabilities?.find(c => c.transactionType === command.transactionType && c.terminalType === "POS");
    if (capability?.sourceMode === "TEST_PROFILE") return work.send(command);
    if (capability?.sourceMode !== "MAGSTRIPE_FIXTURE") return false;
    const prepared = await work.prepareCardInput({ environment: command.environment, transactionType: command.transactionType,
      terminalId: command.terminalId, sourceProfileId: command.sourceProfileId, captureMode: "MAGSTRIPE_FIXTURE", pinMode: "NO_PIN" });
    if (!prepared) return false;
    const { sourceProfileId, ...body } = command;
    return work.send({ ...body, cardInputId: prepared.cardInputId, ...(command.transactionType === "RETAIL" ? { note: null } : {}) });
  }
  const currentCapability = catalog?.capabilities?.find(c => c.transactionType === context.transactionType && c.terminalType === "POS");
  const safeCatalog = catalog && { ...catalog, cards: currentCapability?.sourceMode === "TEST_PROFILE" ? catalog.cards : options.data?.profiles || [], capabilities: catalog.capabilities?.map(c =>
    c.transactionType === context.transactionType && context.terminalId && c.sourceMode !== "TEST_PROFILE" && (c.sourceMode !== "MAGSTRIPE_FIXTURE" || !options.data?.captureModes?.some(m => m.code === "MAGSTRIPE_FIXTURE" && m.allowed) || !options.data?.pinModes?.some(m => m.code === "NO_PIN" && m.allowed))
      ? { ...c, available: false, reason: options.error || "Đang xác minh nguồn thẻ / profile PIN…" } : c) };
  return <>
    {error && <div className="notice" role="alert"><p>{error}</p><button className="secondary" onClick={() => setReload(n => n + 1)}>Tải lại danh mục</button></div>}
    {!catalog && !error && <p role="status">Đang tải danh mục POS…</p>}
    {safeCatalog && <PosFlow catalog={safeCatalog} initialType={initialType} onContextChange={changeContext} onConfirm={confirm} disabled={!work.canCreate} />}
    {work.message && <p className="notice" role="status">{work.message}</p>}
    <section className="card transaction-result" aria-label="Kết quả trên POS khách"><h2>Kết quả giao dịch</h2>
      <ExecutionDetail detail={work.detail} refresh={work.refreshDetail} busy={work.busy} canReverse={false} stale={work.readStale} />
      {work.pending && <div className="pending-panel"><h3>Yêu cầu đã lưu trên máy</h3><code>{work.pending.key}</code>
        <p>Giữ nguyên khóa để tra cứu. Không tự gửi lại khi chưa xác định kết quả.</p>
        <button className="secondary" onClick={work.resolve} disabled={work.busy}>Tra cứu yêu cầu đã lưu</button>
        {work.pending.lookupNotFound && !work.pending.executionId && <button onClick={work.closeSubmission} disabled={work.busy}>Khép yêu cầu và mở form</button>}
        {(work.pending.completed || work.pending.rejected) && <button className="secondary" onClick={work.clear}>Bắt đầu giao dịch mới</button>}
      </div>}
    </section>
    <ExecutionHistory onSelect={work.select} refreshKey={`${work.pending?.key}:${work.pending?.completed}`} />
  </>;
}

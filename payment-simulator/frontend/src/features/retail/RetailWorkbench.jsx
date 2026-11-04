import { useState } from "react";
import { useRetail } from "./useRetail";
import ExecutionDetail from "../transaction/ExecutionDetail";
import ExecutionHistory from "../transaction/ExecutionHistory";
import { formatMoney } from "../../shared/utils/format";
import CardInputFields, { useCardOptions } from "../card-input/CardInputFields";

export default function RetailWorkbench() {
  const work = useRetail();
  const [draft, setDraft] = useState(null);
  const [validation, setValidation] = useState("");
  const [terminal, setTerminal] = useState("");
  const [captureMode, setCaptureMode] = useState("MAGSTRIPE_FIXTURE");
  const terminalId = terminal || work.catalog.terminals[0]?.id || "";
  const cardOptions = useCardOptions(terminalId);
  const effectiveMode = cardOptions.data?.captureModes.find((mode) => mode.code === captureMode && mode.allowed)?.code
    || cardOptions.data?.captureModes.find((mode) => mode.allowed)?.code || "MANUAL_PAN";
  async function prepare(event) {
    event.preventDefault();
    if (!work.canCreate) return;
    const data = new FormData(event.currentTarget);
    const amount = data.get("amount");
    if (!/^[1-9][0-9]{0,9}$/.test(amount) || BigInt(amount) > 9999999999n) {
      setValidation("Số tiền phải là số nguyên từ 1 đến 9.999.999.999 VND."); return;
    }
    setValidation("");
    const source = { environment: "MOCK", transactionType: "RETAIL", terminalId,
      captureMode: effectiveMode, pinMode: data.get("pinMode") };
    if (effectiveMode === "MANUAL_PAN") {
      source.pan = data.get("pan"); source.expiryYymm = data.get("expiryYymm");
      // Xóa ngay ô nhập; PAN chỉ đi tới API chuẩn bị nguồn, không vào draft hoặc pending.
      event.currentTarget.elements.pan.value = "";
      event.currentTarget.elements.expiryYymm.value = "";
    } else source.sourceProfileId = data.get("profile");
    const prepared = await work.prepareCardInput(source);
    if (!prepared) return;
    setDraft({ body: { environment: "MOCK", transactionType: "RETAIL", cardInputId: prepared.cardInputId,
      terminalId, amountMinor: amount, currency: "VND", note: data.get("note").trim() || null },
      maskedPan: prepared.maskedPan, captureMode: effectiveMode, expiresAt: prepared.expiresAt,
      terminalName: work.catalog.terminals.find((item) => item.id === terminalId)?.name });
  }
  return <>
    {(validation || work.message) && <p className="notice" role="status">{validation || work.message}</p>}
    <form onSubmit={prepare} className="retail-form">
    <div className="grid device-grid">
      <section className="card cashier-panel"><div className="panel-heading"><div><span className="section-label">Retail Purchase</span><h2>Thu ngân</h2></div><span className="panel-meta">POS / VND</span></div>
        <p className="panel-description">Chuẩn bị số tiền và quầy thanh toán trước khi khách xác nhận.</p>
          <label>Terminal POS<select name="terminal" required value={terminalId} disabled={work.busy || !work.canCreate}
            onChange={(event) => setTerminal(event.target.value)}>{work.catalog.terminals.map((terminal) =>
            <option key={terminal.id} value={terminal.id}>{terminal.name} · {terminal.merchantName}</option>)}</select></label>
          <label>Số tiền (VND)<input name="amount" inputMode="numeric" defaultValue="500000" pattern="[1-9][0-9]{0,9}" maxLength={10} required />
            <small>Từ 1 đến 9.999.999.999 VND, không nhập phần thập phân.</small></label>
          <label>Ghi chú<textarea name="note" maxLength={500} rows={2} /></label>
          <a className="device-jump" href="#pos-device">Chuyển đến thiết bị POS ↓</a>
          <div className="workflow-note"><strong>Xác nhận trước khi gửi</strong><p>Chỉ tạo giao dịch sau khi xem lại thông tin và bấm Xác nhận gửi.</p></div>
      </section>
      <section className="card pos-device" id="pos-device" aria-labelledby="pos-device-title">
        <div className="panel-heading"><div><span className="section-label">Góc nhìn khách</span><h2 id="pos-device-title">Thiết bị POS</h2></div><span className="panel-meta">ACQ</span></div>
        <div className="device-screen"><span>Thanh toán thẻ · MOCK</span><strong>Chuẩn bị thẻ thử</strong><p>Chọn nguồn thẻ, sau đó xem lại thông tin để xác nhận thanh toán.</p></div>
        {cardOptions.error && <p className="error" role="alert">{cardOptions.error}</p>}
        {cardOptions.data ? <CardInputFields options={cardOptions.data} captureMode={effectiveMode}
          onModeChange={setCaptureMode} disabled={!work.canCreate} /> : <p>Đang tải cách đọc thẻ phù hợp POS…</p>}
        <button disabled={!work.canCreate || !cardOptions.data || !work.catalog.terminals.length}>
            {work.pending?.completed || work.pending?.rejected ? "Tạo giao dịch mới →" : "Xem lại và xác nhận →"}
          </button>
      </section>
    </div>
    </form>
      <section className="card transaction-result"><div className="panel-heading"><div><span className="section-label">Theo dõi & tra cứu</span><h2>Kết quả giao dịch</h2></div><span className="panel-meta">Chỉ đọc trạng thái</span></div>
        <ExecutionDetail detail={work.detail} refresh={work.refreshDetail} onCashOutcome={work.recordCash} onReversal={work.reverse} onSelect={work.select} busy={work.busy} canReverse={work.canCreate} stale={work.readStale} />
        {work.pending && <div className="pending-panel">
          <h3>Yêu cầu đã lưu trên máy</h3><code>{work.pending.key}</code>
          <p>{work.pending.completed
            ? "Đã nhận trạng thái cuối. Có thể tạo giao dịch mới. Nếu kết quả UNKNOWN, kiểm tra giao dịch cũ trước khi thử lại."
            : work.pending.rejected ? "Backend đã từ chối dữ liệu. Có thể sửa và tạo yêu cầu mới."
              : "Giữ nguyên khóa để tra cứu, không tự gửi lại giao dịch."}</p>
          <button className="secondary" disabled={work.busy} onClick={work.resolve}>Tra cứu yêu cầu đã lưu</button>
          {work.pending.lookupNotFound && !work.pending.executionId &&
            <button disabled={work.busy} onClick={work.closeSubmission}>Khép yêu cầu và mở form</button>}
          {(work.pending.completed || work.pending.rejected) &&
            <button className="secondary" disabled={work.busy} onClick={work.clear}>Bắt đầu giao dịch mới</button>}
        </div>}
      </section>
    <ExecutionHistory onSelect={work.select} refreshKey={`${work.pending?.key}:${work.pending?.completed}`} />
    {draft && <div className="modal-backdrop"><section role="dialog" aria-modal="true" aria-labelledby="confirm-title" className="card modal">
      <h2 id="confirm-title">Xác nhận gửi Retail MOCK?</h2><p>{formatMoney(draft.body.amountMinor)}</p><p>{draft.body.note}</p>
      <p>Terminal: {draft.terminalName} · Môi trường: MOCK</p>
      <p>Thẻ: {draft.maskedPan} · {draft.captureMode} · Không nhập PIN (mock)</p>
      <small>Nguồn thẻ dùng một lần, hết hạn lúc {new Date(draft.expiresAt).toLocaleTimeString("vi-VN")}.</small>
      <p>Chỉ gửi một yêu cầu. Backend quyết định kết quả và quản lý khóa chống trùng.</p>
      <div className="toolbar"><button className="secondary" disabled={work.busy} onClick={() => setDraft(null)}>Quay lại</button>
        <button disabled={work.busy} onClick={async () => { const body = draft.body; setDraft(null); await work.send(body); }}>Xác nhận gửi</button></div>
    </section></div>}
  </>;
}

import { useCardOptions } from "../card-input/CardInputFields";
import { useState } from "react";
import { useRetail } from "../retail/useRetail";
import ExecutionDetail from "./ExecutionDetail";
import ExecutionHistory from "./ExecutionHistory";
import { formatMoney } from "../../shared/utils/format";

export default function MockBusinessWorkbench({ transactionType }) {
  const work = useRetail(transactionType);
  const [terminalId, setTerminalId] = useState("");
  const selectedTerminal = terminalId || work.catalog.terminals[0]?.id || "";
  const options = useCardOptions(selectedTerminal, transactionType);
  const tcp = options.data?.scenarioControl === "SIMULATOR_GO";
  const [draftSource, setDraftSource] = useState("");
  const [draft, setDraft] = useState(null);
  const balance = transactionType === "BALANCE_INQUIRY";
  const title = balance ? "Vấn tin số dư" : "Rút tiền ATM";
  async function prepare(event) {
    event.preventDefault();
    if (!work.canCreate) return;
    const data = new FormData(event.currentTarget);
    let card = null;
    if(tcp){ card = await work.prepareCardInput({ environment:"MOCK",transactionType,terminalId:data.get("terminal"),sourceProfileId:data.get("source"),captureMode:"MAGSTRIPE_FIXTURE",pinMode:"NO_PIN" });if(!card)return; }
    setDraftSource(tcp ? card.maskedPan : work.catalog.profiles.find((p)=>p.id===data.get("source"))?.maskedIdentifier);
    setDraft({ environment: "MOCK", transactionType, ...(tcp ? {cardInputId:card.cardInputId} : {sourceProfileId:data.get("source")}), terminalId: data.get("terminal"),
      currency: "VND", ...(balance ? {} : { amountMinor: data.get("amount") }), ...(tcp ? {} : {mockScenario:data.get("scenario")}) });
  }
  return <>
    <h2>{title} · {tcp ? "ISO 8583/TCP" : "JSON mock"}</h2><p>Dữ liệu thử, không chuyển tiền thật. Profile này không thực hiện PIN/MAC NAPAS.</p>
    {work.message && <p role="status" className="notice">{work.message}</p>}
    <div className={`grid business-grid ${balance ? "balance-workspace" : "atm-workspace"}`}><section className="card"><div className="panel-heading"><h3>Tạo yêu cầu {title}</h3><span className="panel-meta">{balance ? "POS / ATM" : "ATM"}</span></div>
      {!balance && <div className="device-screen"><span>ATM · Mô phỏng</span><strong>Rút tiền bằng thẻ thử</strong><p>Chấp thuận giao dịch và kết quả trả tiền được theo dõi riêng.</p></div>}
      <form onSubmit={prepare}>
        <label>Terminal {balance ? "POS/ATM" : "ATM"}<select name="terminal" value={selectedTerminal} onChange={(e)=>setTerminalId(e.target.value)} required disabled={!work.canCreate}>
          {work.catalog.terminals.map((terminal) => <option key={terminal.id} value={terminal.id}>{terminal.name} · {terminal.terminalType}</option>)}
        </select></label>
        <label>Hồ sơ thử<select name="source" required disabled={!work.canCreate}>
          {(tcp ? options.data.profiles : work.catalog.profiles).map((profile) => <option key={profile.id} value={profile.id}>{profile.displayName} · {profile.maskedIdentifier}</option>)}
        </select></label>
        {!balance && <label>Số tiền (VND)<input name="amount" defaultValue="100000" inputMode="numeric" required pattern="[1-9][0-9]{0,9}" maxLength={10} disabled={!work.canCreate} /></label>}
        {!tcp && <label>Kịch bản mock<select name="scenario" disabled={!work.canCreate}>
          <option value="APPROVED">Chấp nhận</option><option value="DECLINED">Từ chối</option><option value="UNKNOWN">Chưa xác định</option>
          <option value="TIMEOUT">Hết thời gian chờ</option><option value="LATE">Phản hồi muộn</option>
          {balance && <><option value="ZERO_BALANCE">Số dư bằng 0 hợp lệ</option><option value="MALFORMED_BALANCE">Dữ liệu số dư hỏng</option><option value="OVERFLOW_BALANCE">Số dư vượt giới hạn</option></>}
        </select></label>}
        {tcp && <p>Thẻ từ fixture · NO_PIN · không MAC. Kịch bản cấu hình tại Simulator Go.</p>}
        <button disabled={!work.canCreate || !work.catalog.terminals.length || !work.catalog.profiles.length || !options.data}>Xem lại yêu cầu</button>
      </form>
    </section><section className="card"><h3>Kết quả giao dịch</h3>
      <ExecutionDetail detail={work.detail} refresh={work.refreshDetail} onCashOutcome={work.recordCash} onReversal={work.reverse} onSelect={work.select} busy={work.busy} canReverse={work.canCreate} stale={work.readStale} />
      {work.pending && <div className="pending-panel"><h3>Yêu cầu đã lưu trên máy</h3><code>{work.pending.key}</code>
        <p>Giữ khóa để tra cứu; không tự gửi lại hoặc tự Reversal khi chưa rõ kết quả.</p>
        <button disabled={work.busy} onClick={work.resolve}>Tra cứu yêu cầu đã lưu</button>
        {work.pending.lookupNotFound && !work.pending.executionId && <button disabled={work.busy} onClick={work.closeSubmission}>Khép yêu cầu và mở form</button>}
        {(work.pending.completed || work.pending.rejected) && <button disabled={work.busy} onClick={work.clear}>Bắt đầu giao dịch mới</button>}
      </div>}
    </section></div>
    <ExecutionHistory transactionType={transactionType} onSelect={work.select} refreshKey={`${work.pending?.key}:${work.pending?.completed}:${work.detail?.cashOutcome}`} />
    {draft && <div className="modal-backdrop"><section role="dialog" aria-modal="true" aria-labelledby="mock-confirm-title" className="card modal">
      <h2 id="mock-confirm-title">Xác nhận {title} mô phỏng?</h2>
      <p>Terminal: {work.catalog.terminals.find((t) => t.id === draft.terminalId)?.name}</p>
      <p>Nguồn: {draftSource}</p>
      {!balance && <p>{formatMoney(draft.amountMinor)}</p>}<p>{tcp ? "ISO/TCP · Simulator Go" : `Kịch bản: ${draft.mockScenario} · MOCK`}</p>
      <button className="secondary" onClick={() => setDraft(null)}>Quay lại</button>
      <button disabled={work.busy} onClick={async () => { const body = draft; setDraft(null); await work.send(body); }}>Xác nhận gửi</button>
    </section></div>}
  </>;
}

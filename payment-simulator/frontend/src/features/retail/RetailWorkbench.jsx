import { useState } from "react";
import { useRetail } from "./useRetail";
import ExecutionDetail from "../transaction/ExecutionDetail";
import ExecutionHistory from "../transaction/ExecutionHistory";
import { formatMoney } from "../../shared/utils/format";

export default function RetailWorkbench() {
  const work = useRetail();
  const [draft, setDraft] = useState(null);
  const [validation, setValidation] = useState("");
  function prepare(event) {
    event.preventDefault();
    if (!work.canCreate) return;
    const data = new FormData(event.currentTarget);
    const amount = data.get("amount");
    if (!/^[1-9][0-9]{0,18}$/.test(amount) || BigInt(amount) > 9223372036854775807n) {
      setValidation("Số tiền phải là số nguyên dương trong giới hạn bigint."); return;
    }
    setValidation("");
    setDraft({ environment: "MOCK", transactionType: "RETAIL", sourceInputMethod: "MANUAL",
      sourceProfileId: data.get("profile"), terminalId: data.get("terminal"),
      amountMinor: amount, currency: "VND", note: data.get("note").trim() || null });
  }
  return <>
    {(validation || work.message) && <p className="notice" role="status">{validation || work.message}</p>}
    <div className="grid">
      <section className="card"><div className="eyebrow">NHẬP DỮ LIỆU / RETAIL</div><h2>Tạo giao dịch</h2>
        <form onSubmit={prepare}>
          <label>Hồ sơ thử<select name="profile" required>{work.catalog.profiles.map((profile) =>
            <option key={profile.id} value={profile.id}>{profile.displayName} · {profile.maskedIdentifier}</option>)}</select></label>
          <label>Terminal POS<select name="terminal" required>{work.catalog.terminals.map((terminal) =>
            <option key={terminal.id} value={terminal.id}>{terminal.name} · {terminal.merchantName}</option>)}</select></label>
          <label>Số tiền (VND)<input name="amount" inputMode="numeric" defaultValue="500000" pattern="[1-9][0-9]{0,18}" required /></label>
          <label>Ghi chú<textarea name="note" maxLength={500} rows={2} /></label>
          <button disabled={!work.canCreate || !work.catalog.profiles.length || !work.catalog.terminals.length}>
            {work.pending?.completed || work.pending?.rejected ? "Tạo giao dịch mới →" : "Xem lại và xác nhận →"}
          </button>
        </form>
      </section>
      <section className="card"><div className="eyebrow">THEO DÕI</div><h2>Kết quả giao dịch</h2>
        <ExecutionDetail detail={work.detail} refresh={work.refreshDetail} />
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
    </div>
    <ExecutionHistory onSelect={work.select} refreshKey={`${work.pending?.key}:${work.pending?.completed}`} />
    {draft && <div className="modal-backdrop"><section role="dialog" aria-modal="true" aria-labelledby="confirm-title" className="card modal">
      <h2 id="confirm-title">Xác nhận gửi Retail MOCK?</h2><p>{formatMoney(draft.amountMinor)}</p><p>{draft.note}</p>
      <p>Chỉ gửi một yêu cầu. Backend quyết định kết quả và quản lý khóa chống trùng.</p>
      <div className="toolbar"><button className="secondary" disabled={work.busy} onClick={() => setDraft(null)}>Quay lại</button>
        <button disabled={work.busy} onClick={async () => { const body = draft; setDraft(null); await work.send(body); }}>Xác nhận gửi</button></div>
    </section></div>}
  </>;
}

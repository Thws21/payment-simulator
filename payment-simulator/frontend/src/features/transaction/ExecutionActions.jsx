import { useState } from "react";
import { formatMoney } from "../../shared/utils/format";

export default function ExecutionActions({ detail, onCashOutcome, onReversal, busy, canReverse }) {
  const [confirm, setConfirm] = useState(null);
  const [scenario, setScenario] = useState("APPROVED");
  const tcp = detail.requestSnapshot?.configuration?.connector === "ACQ_ISO8583_LAB_V1";
  const actions = detail.actions || {};
  const cash = detail.transactionType === "CASH";
  const reversal = detail.transactionType === "REVERSAL";
  async function submit() {
    const action = confirm;
    setConfirm(null);
    if (action === "REVERSAL") await onReversal(detail.executionId, cash ? "CASH_NOT_DISPENSED" : "USER_REQUEST", tcp ? undefined : scenario);
    else await onCashOutcome(detail.executionId, action);
  }
  return <>
    {cash && <div className="pending-panel"><h3>Trả tiền ATM mô phỏng</h3><p>Kết quả thiết bị: {detail.cashOutcome}</p>
      <p>APPROVED chưa có nghĩa ATM đã trả tiền.</p>
      {onCashOutcome && <><button disabled={busy || !actions.recordCashOutcome?.allowed} onClick={() => setConfirm("FULL_DISPENSED")}>Đã trả đủ tiền</button>
        <button disabled={busy || !actions.recordCashOutcome?.allowed} onClick={() => setConfirm("NOT_DISPENSED")}>Không trả tiền</button></>}
      {!actions.recordCashOutcome?.allowed && <small>{actions.recordCashOutcome?.reason}</small>}</div>}
    {!reversal && <div className="pending-panel"><h3>Reversal thủ công</h3><p>{actions.requestReversal?.reason}</p>
      {onReversal && <button disabled={busy || !canReverse || !actions.requestReversal?.allowed} onClick={() => { setScenario("APPROVED"); setConfirm("REVERSAL"); }}>Yêu cầu Reversal</button>}
    </div>}
    {confirm && <div className="modal-backdrop"><section role="dialog" aria-modal="true" aria-labelledby="action-confirm-title" className="card modal">
      <h2 id="action-confirm-title">{confirm === "REVERSAL" ? "Xác nhận Reversal toàn phần?" : "Xác nhận kết quả trả tiền mô phỏng?"}</h2>
      <p>Execution: {detail.executionId}</p><p>{formatMoney(detail.requestSnapshot?.amount?.minor)}</p>
      {confirm === "REVERSAL" ? <><p>Giữ nguồn, số tiền và kết nối của giao dịch gốc. ACK không xác nhận hoàn tiền.</p>
        {!tcp && <label>Kịch bản Reversal<select value={scenario} onChange={(e) => setScenario(e.target.value)}>
          <option value="APPROVED">ACK chấp nhận bản tin</option><option value="DECLINED">Từ chối</option>
          <option value="TIMEOUT">Hết thời gian chờ</option><option value="LATE">ACK đến muộn</option><option value="UNKNOWN">Chưa xác định</option>
        </select></label>}{tcp && <p>Kịch bản tại Simulator Go.</p>}</> : <p>Kết quả: {confirm}. Sau khi ghi không được đổi sang kết quả khác.</p>}
      <button className="secondary" onClick={() => setConfirm(null)}>Quay lại</button>
      <button disabled={busy} onClick={submit}>Xác nhận thao tác</button>
    </section></div>}
  </>;
}

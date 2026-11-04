import { formatDate, formatMoney } from "../../shared/utils/format";
import ExecutionActions from "./ExecutionActions";
import Receipt from "../pos/Receipt";

export default function ExecutionDetail({ detail, refresh, onCashOutcome, onReversal, onSelect, busy, canReverse = true, stale = false }) {
  if (!detail) return <div className="empty-state"><svg viewBox="0 0 40 48" aria-hidden="true"><path d="M8 3h24v41l-4-3-4 3-4-3-4 3-4-3-4 3V3Zm6 10h12m-12 7h12m-12 7h7" /></svg><div><h3>Chưa có giao dịch được chọn</h3><p>Chọn một giao dịch trong lịch sử hoặc tạo yêu cầu để xem kết quả.</p></div></div>;
  return <>
    {stale && <p className="notice">Chưa cập nhật được trạng thái. Thông tin dưới đây thuộc lần đọc thành công gần nhất.</p>}
    <div className={`outcome ${detail.businessOutcome === "APPROVED" || detail.reversalOutcome === "ACKNOWLEDGED" ? "approved" : ""}`}>{detail.reversalOutcome || detail.businessOutcome}</div>
    {detail.transactionType === "REVERSAL" && <p>Đây là kết quả nhận/xử lý bản tin Reversal; không xác nhận đã hoàn tiền. Giao dịch gốc giữ kết quả riêng.</p>}
    <p>{detail.reversalOutcome === "ACKNOWLEDGED" ? "Bản tin Reversal được xác nhận."
      : detail.reversalOutcome === "REJECTED" ? "Bản tin Reversal bị từ chối."
      : detail.businessOutcome === "APPROVED" ? "Giao dịch được chấp nhận."
      : detail.businessOutcome === "DECLINED" ? "Giao dịch bị từ chối."
      : detail.deliveryStatus === "FAILED_NOT_SENT" ? "Không gửi được — chưa gửi tới hệ thống đích."
      : detail.deliveryStatus === "TIMED_OUT" ? "Hết thời gian chờ — chưa xác định kết quả."
      : detail.deliveryStatus === "SENT_UNKNOWN" ? "Chưa xác định tình trạng gửi. Không tự gửi lại."
      : detail.deliveryStatus === "RESPONSE_RECEIVED" ? "Đã nhận phản hồi — kết quả cần xác minh."
      : "ACQ đã tiếp nhận và đang xử lý; chưa có kết quả nghiệp vụ."}</p>
    <dl>
      <dt>Execution ID</dt><dd>{detail.executionId}</dd>
      <dt>Nghiệp vụ</dt><dd>{{ RETAIL: "Retail", CASH: "Cash / ATM", BALANCE_INQUIRY: "Balance", REVERSAL: "Reversal" }[detail.transactionType] || detail.transactionType}</dd>
      <dt>Trạng thái gửi</dt><dd>{detail.deliveryStatus}</dd>
      <dt>Số tiền</dt><dd>{formatMoney(detail.requestSnapshot?.amount?.minor)}</dd>
      <dt>Mã phản hồi</dt><dd>{detail.responseCode || "—"}</dd>
      <dt>Review</dt><dd>{detail.reviewStatus}</dd>
      <dt>Tiếp nhận</dt><dd>{formatDate(detail.acceptedAt)}</dd>
      <dt>Hạn chờ phản hồi</dt><dd>{formatDate(detail.responseDeadlineAt)}</dd>
      <dt>Nhận phản hồi</dt><dd>{formatDate(detail.responseReceivedAt)}</dd>
      {detail.timedOutAt && <><dt>Hết thời gian chờ</dt><dd>{formatDate(detail.timedOutAt)} — chưa xác định kết quả tại thời điểm này</dd></>}
      {detail.lateResponseReceivedAt && <><dt>Phản hồi muộn</dt><dd>{formatDate(detail.lateResponseReceivedAt)}</dd></>}
      <dt>Connector</dt><dd>{detail.requestSnapshot?.configuration?.connector || "—"}</dd>
      <dt>Thẻ</dt><dd>{detail.requestSnapshot?.source?.maskedIdentifier || "—"}</dd>
      {detail.requestSnapshot?.source?.captureMode && <>
        <dt>Cách đọc thẻ</dt><dd>{detail.requestSnapshot.source.captureMode}</dd>
        <dt>Xử lý PIN</dt><dd>{detail.requestSnapshot.source.pinMode}</dd>
      </>}
    </dl>
    {detail.transactionType === "BALANCE_INQUIRY" && <section><h3>Số dư từ phản hồi mock</h3>
      {(detail.balanceObservations || []).map((balance) => <p key={balance.balanceType}>{balance.balanceType === "AVAILABLE" ? "Khả dụng" : "Sổ cái"}: {formatMoney(balance.amountMinor, balance.currency)} · {formatDate(balance.observedAt)}</p>)}
      {detail.balanceDataStatus !== "VALID" && <p>{["ACCEPTED", "SENDING", "WAITING_RESPONSE"].includes(detail.deliveryStatus) ? "Đang chờ phản hồi số dư."
        : detail.balanceDataStatus === "OVERFLOW" ? "Số dư vượt giới hạn hiển thị." : "Không đọc được số dư."}</p>}
    </section>}
    {[["Giao dịch gốc", detail.originalExecutionId], ["Reversal liên quan", detail.reversalExecutionId]].filter(([, id]) => id).map(([label, id]) =>
      <p key={label}>{label}: {onSelect ? <button className="secondary" onClick={() => onSelect(id)}>{id}</button> : id}</p>)}
    <ExecutionActions key={detail.executionId} detail={detail} onCashOutcome={onCashOutcome} onReversal={onReversal} busy={busy} canReverse={canReverse} />
    <h3>Timeline</h3><ol>{(detail.timeline || []).map((event, index) =>
      <li key={index}>{event.eventType}<small>{formatDate(event.occurredAt)}</small></li>)}</ol>
    {refresh && <button className="secondary" onClick={refresh}>Đọc lại trạng thái</button>}
    <Receipt key={`receipt-${detail.executionId}`} detail={detail} stale={stale} />
    <details><summary>Snapshot đã lọc dữ liệu</summary><pre>{JSON.stringify(detail.requestSnapshot, null, 2)}</pre></details>
  </>;
}

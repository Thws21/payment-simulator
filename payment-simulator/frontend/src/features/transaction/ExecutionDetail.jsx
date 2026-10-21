import { formatDate, formatMoney } from "../../shared/utils/format";

export default function ExecutionDetail({ detail, refresh }) {
  if (!detail) return <p>Chọn một giao dịch trong lịch sử hoặc tạo Retail để xem kết quả.</p>;
  return <>
    <div className={`outcome ${detail.businessOutcome === "APPROVED" ? "approved" : ""}`}>{detail.businessOutcome}</div>
    <dl>
      <dt>Execution ID</dt><dd>{detail.executionId}</dd>
      <dt>Trạng thái gửi</dt><dd>{detail.deliveryStatus}</dd>
      <dt>Số tiền</dt><dd>{formatMoney(detail.requestSnapshot?.amount?.minor)}</dd>
      <dt>Mã phản hồi</dt><dd>{detail.responseCode || "—"}</dd>
      <dt>Review</dt><dd>{detail.reviewStatus}</dd>
      <dt>Connector</dt><dd>{detail.requestSnapshot?.configuration?.connector || "—"}</dd>
      <dt>Thẻ</dt><dd>{detail.requestSnapshot?.source?.maskedIdentifier || "—"}</dd>
      {detail.requestSnapshot?.source?.captureMode && <>
        <dt>Cách đọc thẻ</dt><dd>{detail.requestSnapshot.source.captureMode}</dd>
        <dt>Xử lý PIN</dt><dd>{detail.requestSnapshot.source.pinMode}</dd>
      </>}
    </dl>
    <h3>Timeline</h3><ol>{(detail.timeline || []).map((event, index) =>
      <li key={index}>{event.eventType}<small>{formatDate(event.occurredAt)}</small></li>)}</ol>
    {refresh && <button className="secondary" onClick={refresh}>Đọc lại trạng thái</button>}
    <details><summary>Snapshot đã lọc dữ liệu</summary><pre>{JSON.stringify(detail.requestSnapshot, null, 2)}</pre></details>
  </>;
}

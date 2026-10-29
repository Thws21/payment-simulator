import { formatDate, formatMoney } from "../../shared/utils/format";

export default function ExecutionDetail({ detail, refresh }) {
  if (!detail) return <p>Chọn một giao dịch trong lịch sử hoặc tạo Retail để xem kết quả.</p>;
  return <>
    <div className={`outcome ${detail.businessOutcome === "APPROVED" ? "approved" : ""}`}>{detail.businessOutcome}</div>
    <p>{detail.businessOutcome === "APPROVED" ? "Giao dịch được chấp nhận."
      : detail.businessOutcome === "DECLINED" ? "Giao dịch bị từ chối."
      : detail.deliveryStatus === "FAILED_NOT_SENT" ? "Không gửi được — chưa gửi tới hệ thống đích."
      : detail.deliveryStatus === "TIMED_OUT" ? "Hết thời gian chờ — chưa xác định kết quả."
      : detail.deliveryStatus === "SENT_UNKNOWN" ? "Chưa xác định tình trạng gửi. Không tự gửi lại."
      : detail.deliveryStatus === "RESPONSE_RECEIVED" ? "Đã nhận phản hồi — kết quả cần xác minh."
      : "ACQ đã tiếp nhận và đang xử lý; chưa có kết quả nghiệp vụ."}</p>
    <dl>
      <dt>Execution ID</dt><dd>{detail.executionId}</dd>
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
    <h3>Timeline</h3><ol>{(detail.timeline || []).map((event, index) =>
      <li key={index}>{event.eventType}<small>{formatDate(event.occurredAt)}</small></li>)}</ol>
    {refresh && <button className="secondary" onClick={refresh}>Đọc lại trạng thái</button>}
    <details><summary>Snapshot đã lọc dữ liệu</summary><pre>{JSON.stringify(detail.requestSnapshot, null, 2)}</pre></details>
  </>;
}

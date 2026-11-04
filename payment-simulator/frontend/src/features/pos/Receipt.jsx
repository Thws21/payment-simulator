import { useState } from "react";
import { formatDate, formatMoney } from "../../shared/utils/format";

export default function Receipt({ detail, stale = false }) {
  const [preview, setPreview] = useState(false);
  if (detail?.transactionType !== "RETAIL") return null;
  const snapshot = detail.requestSnapshot, amount = snapshot?.amount;
  if (!amount || !/^[0-9]+$/.test(String(amount.minor)) || amount.currency !== "VND" || amount.minorUnits !== 0)
    return <p>Chưa có dữ liệu snapshot hợp lệ để hiển thị biên lai.</p>;
  const outcome = detail.deliveryStatus === "FAILED_NOT_SENT" ? "Chưa gửi được giao dịch"
    : detail.deliveryStatus !== "RESPONSE_RECEIVED" ? "Chưa xác định kết quả / đang xử lý"
    : detail.businessOutcome === "APPROVED" ? "Thanh toán thành công"
    : detail.businessOutcome === "DECLINED" ? "Giao dịch bị từ chối" : "Chưa xác định kết quả";
  const last4 = String(snapshot.source?.maskedIdentifier || "").match(/[0-9]{4}$/)?.[0];
  return <section className="receipt-controls">
    <button className="secondary" onClick={() => setPreview(open => !open)}>{preview ? "Ẩn biên lai" : "Xem biên lai"}</button>
    {preview && <article className="execution-receipt" aria-label="Biên lai mua hàng">
      <header><h3>Biên lai mua hàng</h3><p>{snapshot.merchant?.name || "Tên cửa hàng chưa có"}</p><p>{detail.environment || "Môi trường chưa xác minh"} · Không chuyển tiền thật</p></header>
      <p className="receipt-outcome">{outcome}</p>{stale && <p>Trạng thái từ lần đọc thành công gần nhất; chưa cập nhật được kết quả hiện tại.</p>}
      {detail.reviewStatus === "REQUIRED" && <p className="notice">Cần kiểm tra giao dịch. Kết quả đã ghi nhận cần được đối chiếu trước khi xử lý tiếp.</p>}
      <dl><dt>Số tiền</dt><dd>{formatMoney(amount.minor, amount.currency)}</dd>
        <dt>Thẻ thử</dt><dd>{last4 ? `****${last4}` : "—"}</dd>
        <dt>TID</dt><dd>{snapshot.terminal?.communicationCode || "—"}</dd>
        <dt>Tham chiếu</dt><dd>{detail.executionId}</dd>
        <dt>Tiếp nhận</dt><dd>{formatDate(detail.acceptedAt)}</dd>
        <dt>Nhận phản hồi</dt><dd>{formatDate(detail.responseReceivedAt)}</dd>
        <dt>Mã phản hồi</dt><dd>{detail.responseCode || "—"}</dd>
        {detail.timedOutAt && <><dt>Hết hạn chờ ACQ</dt><dd>{formatDate(detail.timedOutAt)}</dd></>}
        {detail.lateResponseReceivedAt && <><dt>Phản hồi muộn</dt><dd>{formatDate(detail.lateResponseReceivedAt)}</dd></>}
      </dl>
      <button className="secondary no-print" onClick={() => window.print()}>In biên lai</button>
    </article>}
  </section>;
}

import { Link } from "react-router";
export default function MobileHomeScreen() {
  return <section><h2>Kiểm thử Mobile</h2>
    <div className="operation-list">
    <Link className="operation-row" to="retail" aria-label="Retail nhập tay →"><strong>Retail nhập tay</strong><p>Chuẩn bị thẻ thử và xác nhận thanh toán.</p><span aria-hidden="true">↗</span></Link>
    <Link className="operation-row" to="balance"><strong>Vấn tin số dư</strong><p>Xem dữ liệu phản hồi từ hệ thống mock.</p><span aria-hidden="true">↗</span></Link>
    <Link className="operation-row" to="cash"><strong>Rút tiền ATM</strong><p>Theo dõi kết quả giao dịch và kết quả thiết bị.</p><span aria-hidden="true">↗</span></Link>
    </div>
    <p>VietQR, NFC và IBFT chưa triển khai. Phân loại nghiệp vụ của các luồng này cần được chốt trước khi bổ sung.</p>
  </section>;
}

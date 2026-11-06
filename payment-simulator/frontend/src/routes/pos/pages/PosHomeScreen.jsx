import { Link } from "react-router";
export default function PosHomeScreen() {
  return <section><h2>Chọn loại giao dịch POS</h2><p className="home-intro">Chọn Retail hoặc Balance tại POS bằng dữ liệu thử VND.</p>
    <div className="operation-list">
    <Link className="operation-row" to="retail"><strong>Thanh toán</strong><p>Tạo giao dịch Retail tại quầy và xác nhận trên POS.</p><span aria-hidden="true">↗</span></Link>
    <Link className="operation-row" to="balance"><strong>Vấn tin số dư</strong><p>Tra cứu số dư trả về từ hệ thống mô phỏng.</p><span aria-hidden="true">↗</span></Link>
    </div>
    <p>Reversal thủ công nằm trong chi tiết giao dịch đủ điều kiện.</p>
  </section>;
}

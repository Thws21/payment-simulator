import { Link } from "react-router";
export default function PosHomeScreen() {
  return <section><h2>Chọn loại giao dịch POS</h2><p className="home-intro">Chọn Retail, Balance hoặc Cash mô phỏng bằng dữ liệu thử VND.</p>
    <div className="operation-list">
    <Link className="operation-row" to="retail"><strong>Thanh toán</strong><p>Tạo giao dịch Retail tại quầy và xác nhận trên POS.</p><span aria-hidden="true">↗</span></Link>
    <Link className="operation-row" to="balance"><strong>Vấn tin số dư</strong><p>Tra cứu số dư trả về từ hệ thống mô phỏng.</p><span aria-hidden="true">↗</span></Link>
    <Link className="operation-row" to="cash"><strong>Rút tiền ATM</strong><p>Mô phỏng yêu cầu rút tiền và ghi nhận kết quả trả tiền.</p><span aria-hidden="true">↗</span></Link>
    </div>
    <p>Reversal thủ công nằm trong chi tiết giao dịch đủ điều kiện. Cash dùng ATM mô phỏng.</p>
  </section>;
}

import { Link } from "react-router";
export default function PosHomeScreen() {
  return <section className="card"><h2>Chọn loại giao dịch POS</h2><p>Hiện hỗ trợ Retail / VND, chọn thẻ thử và NO_PIN.</p>
    <Link className="action-link" to="retail">Tạo giao dịch Retail →</Link>
    <p>Cash, Balance và Reversal sẽ được triển khai theo kế hoạch.</p>
  </section>;
}

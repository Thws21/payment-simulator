import { Link } from "react-router";
export default function MobileHomeScreen() {
  return <section className="card"><h2>Kiểm thử Mobile</h2>
    <Link className="action-link" to="retail">Retail nhập tay →</Link>
    <p>VietQR, NFC và IBFT chưa triển khai. Phân loại nghiệp vụ của các luồng này cần được chốt trước khi bổ sung.</p>
  </section>;
}

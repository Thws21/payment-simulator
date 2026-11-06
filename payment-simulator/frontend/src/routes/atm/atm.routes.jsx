import { Link } from "react-router";
import AtmLayout from "../../layouts/AtmLayout";
import MockBusinessWorkbench from "../../features/transaction/MockBusinessWorkbench";

function AtmHome() {
  return <section><h2>Chọn nghiệp vụ ATM</h2><div className="operation-list">
    <Link className="operation-row" to="cash"><strong>Rút tiền</strong><p>Mô phỏng rút tiền và ghi nhận kết quả trả tiền.</p></Link>
    <Link className="operation-row" to="balance"><strong>Vấn tin số dư</strong><p>Vấn tin bằng terminal ATM.</p></Link>
    <Link className="operation-row" to="mini-statement"><strong>Mini Statement</strong><p>Chưa triển khai.</p></Link>
  </div><p>Reversal thủ công nằm trong chi tiết giao dịch gốc đủ điều kiện.</p></section>;
}
function MiniStatement() {
  return <section className="card"><h2>Mini Statement</h2><p role="status">Chưa triển khai</p>
    <p>Nghiệp vụ sao kê ngắn hiện chưa khả dụng. Không tạo giao dịch hoặc dữ liệu sao kê giả.</p><Link to="/atm">Quay về ATM</Link></section>;
}
export const atmRoutes = { path: "/atm", element: <AtmLayout />, children: [
  { index: true, element: <AtmHome /> },
  { path: "cash", element: <MockBusinessWorkbench key="atm-cash" transactionType="CASH" terminalType="ATM" /> },
  { path: "balance", element: <MockBusinessWorkbench key="atm-balance" transactionType="BALANCE_INQUIRY" terminalType="ATM" /> },
  { path: "mini-statement", element: <MiniStatement /> },
] };

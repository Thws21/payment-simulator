import { useNavigate } from "react-router";
import ExecutionHistory from "../../../features/transaction/ExecutionHistory";
export default function AdminDashboard() {
  const navigate = useNavigate();
  return <><p>Đã có tra cứu lịch sử. Cấu hình danh mục, xử lý review và xem bản tin sẽ được bổ sung từng bước.</p>
    <ExecutionHistory transactionType={null} onSelect={(id) => navigate(`/admin/executions/${id}`)} /></>;
}

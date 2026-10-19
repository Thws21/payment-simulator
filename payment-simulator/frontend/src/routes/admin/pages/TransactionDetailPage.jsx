import { useEffect, useState } from "react";
import { Link, useParams } from "react-router";
import { useSession } from "../../../shared/auth/SessionContext";
import { errorMessage } from "../../../shared/services/api";
import ExecutionDetail from "../../../features/transaction/ExecutionDetail";
export default function TransactionDetailPage() {
  const { id } = useParams();
  const { call } = useSession();
  const [detail, setDetail] = useState(null);
  const [error, setError] = useState("");
  useEffect(() => {
    const controller = new AbortController();
    setDetail(null); setError("");
    call(`/executions/${encodeURIComponent(id)}`, { signal: controller.signal })
      .then((value) => { if (!controller.signal.aborted) setDetail(value); })
      .catch((failure) => { if (!controller.signal.aborted) setError(errorMessage(failure)); });
    return () => controller.abort();
  }, [id, call]);
  return <section className="card"><Link to="/admin">← Lịch sử</Link><h2>Chi tiết execution</h2>
    {error && <p role="alert">{error}</p>}<ExecutionDetail detail={detail} /></section>;
}

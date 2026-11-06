import { useCallback, useEffect, useState } from "react";
import { useSession } from "../../shared/auth/SessionContext";
import { errorMessage } from "../../shared/services/api";
import { formatDate, formatMoney } from "../../shared/utils/format";

export default function ExecutionHistory({ onSelect, refreshKey, transactionType = "RETAIL", terminalType }) {
  const { call } = useSession();
  const [page, setPage] = useState(0);
  const [data, setData] = useState({ content: [], totalPages: 0, totalElements: 0 });
  const [error, setError] = useState("");
  const load = useCallback(async (signal) => {
    try {
      const result = await call(`/executions?environment=MOCK${transactionType ? `&transactionType=${transactionType}` : ""}${terminalType ? `&terminalType=${terminalType}` : ""}&page=${page}&size=10`, { signal });
      if (!signal?.aborted) { setData(result); setError(""); }
    } catch (failure) { if (!signal?.aborted) setError(errorMessage(failure)); }
  }, [call, page, transactionType, terminalType]);
  useEffect(() => {
    const controller = new AbortController();
    load(controller.signal);
    return () => controller.abort();
  }, [load, refreshKey]);
  return <section className="card history">
    <div className="toolbar"><h2>Lịch sử {{ RETAIL: "Retail", CASH: "Cash", BALANCE_INQUIRY: "Balance", REVERSAL: "Reversal" }[transactionType] || "giao dịch"} MOCK</h2><button className="secondary" onClick={() => load()}>Làm mới</button></div>
    {error && <p role="alert">{error}</p>}
    <div className="table-wrap"><table><thead><tr><th>Thời gian</th><th>Số tiền</th><th>Kết quả</th><th>Trạng thái</th><th>Chi tiết</th></tr></thead>
      <tbody>{data.content.map((row) => <tr key={row.executionId}>
        <td>{formatDate(row.acceptedAt)}</td><td>{formatMoney(row.amountMinor)}</td><td>{row.reversalOutcome || row.businessOutcome}</td><td>{row.deliveryStatus}</td>
        <td><button className="secondary" onClick={() => onSelect(row.executionId)}>Xem</button></td>
      </tr>)}</tbody></table></div>
    {!data.content.length && <p>Chưa có giao dịch.</p>}
    <div className="toolbar">
      <button className="secondary" disabled={page === 0} onClick={() => setPage(page - 1)}>Trước</button>
      <span>{data.totalElements} giao dịch · Trang {page + 1}/{Math.max(1, data.totalPages)}</span>
      <button className="secondary" disabled={page + 1 >= data.totalPages} onClick={() => setPage(page + 1)}>Sau</button>
    </div>
  </section>;
}

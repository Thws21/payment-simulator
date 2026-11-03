import { useEffect, useState } from "react";
import { useSession } from "../../shared/auth/SessionContext";
import { errorMessage } from "../../shared/services/api";

export function useCardOptions(terminalId, transactionType = "RETAIL") {
  const { call } = useSession();
  const [state, setState] = useState({ terminalId: null, data: null, error: "" });
  useEffect(() => {
    setState({ terminalId, transactionType, data: null, error: "" });
    if (!terminalId) return;
    const controller = new AbortController();
    call(`/master-data/card-options?environment=MOCK&transactionType=${transactionType}&terminalId=${encodeURIComponent(terminalId)}`,
      { signal: controller.signal })
      .then((data) => { if (!controller.signal.aborted) setState({ terminalId, transactionType, data, error: "" }); })
      .catch((error) => { if (!controller.signal.aborted) setState({ terminalId, transactionType, data: null, error: errorMessage(error) }); });
    return () => controller.abort();
  }, [call, terminalId, transactionType]);
  // Không hiển thị capability cũ trong lần render đầu sau khi người dùng đổi POS.
  return state.terminalId === terminalId && state.transactionType === transactionType ? state : { data: null, error: "" };
}

export default function CardInputFields({ options, captureMode, onModeChange, disabled }) {
  const manual = captureMode === "MANUAL_PAN";
  return <fieldset disabled={disabled} className="card-input-fields">
    <legend>Nguồn thẻ thử</legend>
    <label>Cách đọc thẻ<select name="captureMode" value={captureMode} onChange={(event) => onModeChange(event.target.value)}>
      {options.captureModes.map((mode) => <option key={mode.code} value={mode.code} disabled={!mode.allowed}>
        {mode.label}{mode.allowed ? "" : ` — ${mode.reason}`}
      </option>)}
    </select></label>
    {manual ? <>
      <label>Số thẻ thử<input name="pan" aria-label="Số thẻ thử" inputMode="numeric" autoComplete="off" pattern="999999[0-9]{10}" maxLength={16} required />
        <small>Chỉ PAN tổng hợp 16 số bắt đầu bằng 999999, có kiểm tra Luhn.</small></label>
      <label>Ngày hết hạn (YYMM)<input name="expiryYymm" aria-label="Ngày hết hạn (YYMM)" inputMode="numeric" autoComplete="off" pattern="[0-9]{4}" maxLength={4} required />
        <small>Ví dụ 3012 là tháng 12/2030.</small></label>
    </> : <label>Hồ sơ thử<select name="profile" required>
      {options.profiles.filter((profile) => profile.captureModes.includes(captureMode)).map((profile) =>
        <option key={profile.id} value={profile.id}>{profile.displayName} · {profile.maskedIdentifier}</option>)}
    </select></label>}
    <label>Xử lý PIN<select name="pinMode" defaultValue="NO_PIN">
      {options.pinModes.map((mode) => <option key={mode.code} value={mode.code} disabled={!mode.allowed}>
        {mode.label}{mode.allowed ? "" : ` — ${mode.reason}`}
      </option>)}
    </select></label>
    <small>{options.notice}</small>
    {/* Lý do vẫn hiển thị ngoài dropdown để người dùng đọc được các nhánh bị khóa. */}
    <details><summary>Các lựa chọn chưa hỗ trợ</summary><ul>
      {[...options.captureModes, ...options.pinModes].filter((mode) => !mode.allowed).map((mode) =>
        <li key={mode.code}>{mode.label}: {mode.reason}</li>)}
    </ul></details>
  </fieldset>;
}

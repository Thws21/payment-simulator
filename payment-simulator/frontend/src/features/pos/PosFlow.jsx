import { useEffect, useRef, useState } from "react";
import DeviceKeypad from "../../shared/components/DeviceKeypad";
import { formatMoney } from "../../shared/utils/format";

const names = { RETAIL: "Thanh toán mua hàng", BALANCE_INQUIRY: "Vấn tin số dư" };
export default function PosFlow({ catalog, onConfirm, initialType = "RETAIL", onContextChange, disabled = false }) {
  const [type, setType] = useState(initialType), [terminal, setTerminal] = useState("");
  const [amount, setAmount] = useState(""), [card, setCard] = useState(""), [step, setStep] = useState("cashier"), [error, setError] = useState("");
  const sent = useRef(false), returnFocus = useRef(false), handoff = useRef(null), confirm = useRef(null), device = useRef(null);
  const capability = catalog.capabilities?.find(c => c.transactionType === type && c.terminalType === "POS");
  const terminals = catalog.terminals?.filter(t => t.terminalType === "POS" && capability?.terminalIds?.includes(t.id)) || [];
  const selectedTerminal = terminals.find(t => t.id === terminal) || terminals[0];
  const terminalId = selectedTerminal?.id || "";
  const cards = catalog.cards?.filter(c => capability?.cardIds?.includes(c.id)) || [];
  const selectedCard = cards.find(c => c.id === card) || cards[0];
  const currency = catalog.currencies?.find(c => c.code === capability?.currency);
  const supportedSecurity = ["NO_PIN_MOCK_ONLY", "NO_PIN_NO_MAC_LAB"].includes(capability?.securityMode);
  const reason = !capability?.available ? capability?.reason || "Nghiệp vụ chưa khả dụng."
    : !supportedSecurity ? "Profile yêu cầu PIN/provider chưa được hỗ trợ. Không nhập PIN thật trên giao diện mô phỏng."
    : !currency || currency.minorUnits !== 0 ? "Thiếu cấu hình currency/exponent được hỗ trợ."
    : !terminalId ? "Không có POS phù hợp."
    : !selectedCard ? "Chưa có nguồn thẻ từ thử khả dụng." : "";
  const locked = disabled || step === "locked";
  const context = `${type}:${terminalId}:${capability?.available}:${capability?.securityMode}:${capability?.currency}:${currency?.minorUnits}:${cards.map(c => c.id).join(",")}`;
  useEffect(() => { if (!sent.current) { setStep("cashier"); setError(""); } }, [context]);
  useEffect(() => { onContextChange?.({ transactionType: type, terminalId }); }, [type, terminalId, onContextChange]);
  useEffect(() => {
    if (step === "review") confirm.current?.focus();
    else if (step === "cashier" && returnFocus.current) { returnFocus.current = false; handoff.current?.focus(); }
  }, [step]);
  function handToCustomer(event) {
    event.preventDefault(); if (locked || reason) return;
    if (type === "RETAIL" && (!/^[1-9][0-9]*$/.test(amount) || (capability.maxAmountMinor && BigInt(amount) > BigInt(capability.maxAmountMinor)))) {
      setError("Nhập số tiền nguyên dương trong giới hạn cấu hình, không làm tròn hoặc cắt số."); return;
    }
    setError(""); setStep("card"); device.current?.focus(); device.current?.scrollIntoView?.({ block: "nearest" });
  }
  function swipe() { if (!locked && !reason && step === "card") setStep("review"); }
  function cancel() { if (locked) return; returnFocus.current = true; setStep("cashier"); setError(""); }
  async function submit() {
    if (sent.current || locked || reason || step !== "review") return;
    sent.current = true; setStep("locked");
    const command = { environment: catalog.environment, transactionType: type, terminalId, sourceProfileId: selectedCard.id,
      ...(type === "RETAIL" ? { amountMinor: amount, currency: currency.code } : {}) };
    try { if (await onConfirm(command) === false) { sent.current = false; setStep("review"); } }
    catch { sent.current = false; setStep("review"); setError("Chưa thể xác nhận thao tác. Kiểm tra yêu cầu đã lưu trước khi thử tiếp."); }
  }
  return <div className="store-flow">
    <p className="store-notice">TCP lab · {catalog.environment} · {catalog.notice}</p>
    <div className="store-panels">
      <section className="card cashier-panel" aria-labelledby="cashier-title">
        <div className="panel-heading"><h2 id="cashier-title">Thu ngân</h2><span className="panel-meta">Quầy thanh toán</span></div>
        <form onSubmit={handToCustomer} noValidate>
          <label>Nghiệp vụ POS<select value={type} disabled={locked || step !== "cashier"} onChange={e => { setType(e.target.value); setAmount(""); setCard(""); }}>
            {Object.entries(names).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select></label>
          <label>Terminal POS<select value={terminalId} disabled={locked || step !== "cashier"} onChange={e => setTerminal(e.target.value)}>
            {!terminals.length && <option value="">Chưa có POS</option>}
            {terminals.map(t => <option value={t.id} key={t.id}>{t.name} · {t.merchantName}</option>)}
          </select></label>
          {type === "RETAIL" && <><label>Số tiền ({capability?.currency || "—"})<input inputMode="numeric" value={amount}
            disabled={locked || step !== "cashier"} onChange={e => setAmount(e.target.value)} aria-invalid={!!error} aria-describedby={error ? "pos-amount-error" : undefined} /></label>
            <details><summary>Bàn phím số tiền</summary><DeviceKeypad disabled={locked || step !== "cashier"} onDigit={digit => setAmount(a => a + digit)} onClear={() => setAmount("")} /></details></>}
          {error && <p id="pos-amount-error" role="alert" className="error">{error}</p>}
          {reason && <p className="notice" role="status">{reason}</p>}
          <button ref={handoff} type="submit" disabled={locked || !!reason || step !== "cashier"}>Chuyển sang POS</button>
          {step !== "cashier" && step !== "locked" && <button className="secondary" type="button" onClick={cancel}>Sửa / hủy yêu cầu</button>}
        </form>
        <p className="cashier-state" role="status">{step === "cashier" ? "Chưa bàn giao yêu cầu." : step === "locked" ? "Đang theo dõi yêu cầu đã xác nhận." : "Đã bàn giao, chờ khách xác nhận trên POS."}</p>
        {step === "locked" && !disabled && <button className="secondary" onClick={() => { sent.current = false; setStep("cashier"); setAmount(""); }}>Chuẩn bị yêu cầu mới</button>}
      </section>
      <section ref={device} tabIndex={-1} className="card customer-pos" aria-labelledby="customer-pos-title">
        <div className="panel-heading"><h2 id="customer-pos-title">Thiết bị POS</h2><span className="panel-meta">Dành cho khách</span></div>
        <div className="pos-hardware">
          <div className="pos-display"><span>{selectedTerminal?.merchantName || "Chưa chọn cửa hàng"}</span>
            <strong>{step === "cashier" ? "Chờ thu ngân" : names[type]}</strong>
            {step !== "cashier" && type === "RETAIL" && <p className="pos-amount">{formatMoney(amount, currency?.code)}</p>}
            <p>{step === "cashier" ? "Yêu cầu sẽ hiện tại đây sau khi bàn giao." : step === "card" ? "Chọn thẻ thử và quẹt qua khe đọc." : step === "review" ? "Kiểm tra thông tin trước khi xác nhận." : "Đã xác nhận. Kết quả do ACQ trả về."}</p>
          </div>
          {step === "card" && <>
            <label>Thẻ từ thử<select value={selectedCard?.id || ""} disabled={locked} onChange={e => setCard(e.target.value)}>
              {cards.map(c => <option key={c.id} value={c.id}>{c.displayName} · {c.maskedIdentifier}</option>)}
            </select></label>
            <div className="magstripe-card" draggable onDragStart={e => e.dataTransfer.setData("application/x-acq-card", selectedCard.id)}>
              <span>Thẻ từ thử · TCP lab</span><strong>{selectedCard?.displayName}</strong><span>{selectedCard?.maskedIdentifier}</span>
            </div>
            <div className="swipe-slot" onDragOver={e => e.preventDefault()} onDrop={e => { e.preventDefault(); if (e.dataTransfer.getData("application/x-acq-card") === selectedCard?.id) swipe(); }}>
              <span>Khe quẹt thẻ từ</span><button type="button" onClick={swipe} disabled={locked || !!reason}>Quẹt thẻ</button>
            </div>
          </>}
          {(step === "review" || step === "locked") && <div className="pos-review">
            <p>Thẻ: {selectedCard?.displayName} · {selectedCard?.maskedIdentifier}</p>
            <p>Terminal: {selectedTerminal?.communicationCode || selectedTerminal?.name} · Môi trường: {catalog.environment}</p>
            <p>NO_PIN · Profile thử không yêu cầu nhập PIN.</p>
            <button ref={confirm} type="button" onClick={submit} disabled={step === "locked" || disabled || !!reason}>Xác nhận gửi</button>
            {step === "review" && <button type="button" className="secondary" onClick={cancel}>Hủy trước khi gửi</button>}
          </div>}
        </div>
      </section>
    </div>
  </div>;
}

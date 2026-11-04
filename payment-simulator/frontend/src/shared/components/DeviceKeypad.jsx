export default function DeviceKeypad({ onDigit, onClear, disabled }) {
  return <div className="device-keypad" role="group" aria-label="Bàn phím số tiền">
    {["1", "2", "3", "4", "5", "6", "7", "8", "9", "0"].map(digit =>
      <button type="button" className="secondary" key={digit} disabled={disabled} onClick={() => onDigit(digit)}>{digit}</button>)}
    <button type="button" className="secondary keypad-clear" disabled={disabled} onClick={onClear}>Xóa số tiền</button>
  </div>;
}

const storageKey = (userId) => `acq-retail-pending:${userId}`;
// Chỉ lưu dữ liệu đủ để tra cứu; không sao chép toàn bộ request hoặc ghi chú tự do vào trình duyệt.
const safeBodyKeys = ["environment", "transactionType", "sourceProfileId", "terminalId", "cardInputId",
  "amountMinor", "currency", "sourceInputMethod", "originalExecutionId"];
function safePending(value) {
  return { key: value.key,
    body: Object.fromEntries(safeBodyKeys.filter((key) => typeof value.body?.[key] === "string")
      .map((key) => [key, value.body[key]])),
    executionId: typeof value.executionId === "string" ? value.executionId : null,
    completed: value.completed === true, rejected: value.rejected === true, lookupNotFound: value.lookupNotFound === true };
}
export function loadPending(userId) {
  const raw = localStorage.getItem(storageKey(userId));
  if (!raw) return null;
  try {
    const value = JSON.parse(raw);
    if (typeof value?.key !== "string" || !value.body || typeof value.body !== "object" || Array.isArray(value.body)) throw new Error();
    const safe = safePending(value);
    // Giữ nguyên khóa đang chờ khi làm sạch dữ liệu cũ; không tạo lại hoặc tự gửi yêu cầu.
    if (JSON.stringify(safe) !== raw) localStorage.setItem(storageKey(userId), JSON.stringify(safe));
    return safe;
  } catch {
    // Không tự xóa dữ liệu chưa xác minh khi nội dung lưu cục bộ bị lỗi.
    throw new Error("Dữ liệu yêu cầu đã lưu bị lỗi. Cần kiểm tra trước khi tạo giao dịch mới.");
  }
}
export function persistPending(userId, value) {
  if (value) localStorage.setItem(storageKey(userId), JSON.stringify(safePending(value)));
  else localStorage.removeItem(storageKey(userId));
}

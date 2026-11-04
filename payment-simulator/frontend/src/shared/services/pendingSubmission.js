const storageKey = (userId) => `acq-retail-pending:${userId}`;
// Chỉ giữ reference để GET lại; không lưu command, tiền, thẻ hoặc dữ liệu trả về.
function safePending(value) {
  return { key: value.key,
    executionId: typeof value.executionId === "string" ? value.executionId : null,
    completed: value.completed === true, rejected: value.rejected === true, lookupNotFound: value.lookupNotFound === true };
}
export function loadPending(userId) {
  const raw = localStorage.getItem(storageKey(userId));
  if (!raw) return null;
  try {
    const value = JSON.parse(raw);
    if (typeof value?.key !== "string" || !value.key.trim()) throw new Error();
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

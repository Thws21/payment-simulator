const storageKey = (userId) => `acq-retail-pending:${userId}`;
export function loadPending(userId) {
  const raw = localStorage.getItem(storageKey(userId));
  if (!raw) return null;
  try {
    const value = JSON.parse(raw);
    if (typeof value?.key !== "string" || !value.body) throw new Error();
    return value;
  } catch {
    // Không tự xóa dữ liệu chưa xác minh khi nội dung lưu cục bộ bị lỗi.
    throw new Error("Dữ liệu yêu cầu đã lưu bị lỗi. Cần kiểm tra trước khi tạo giao dịch mới.");
  }
}
export function persistPending(userId, value) {
  if (value) localStorage.setItem(storageKey(userId), JSON.stringify(value));
  else localStorage.removeItem(storageKey(userId));
}

// Trạng thái dùng để dừng polling; UNKNOWN vẫn cần người dùng kiểm tra giao dịch cũ.
export const FINISHED = new Set(["RESPONSE_RECEIVED", "FAILED_NOT_SENT", "TIMED_OUT", "SENT_UNKNOWN"]);

// UNKNOWN/timeout/review còn có thể được cập nhật; không tự mở một ý định gửi khác.
export function isResolved(detail) {
  if (detail?.deliveryStatus === "FAILED_NOT_SENT") return true;
  if (detail?.deliveryStatus !== "RESPONSE_RECEIVED" || detail.reviewStatus === "REQUIRED") return false;
  return ["APPROVED", "DECLINED"].includes(detail.businessOutcome) || ["ACKNOWLEDGED", "REJECTED"].includes(detail.reversalOutcome);
}

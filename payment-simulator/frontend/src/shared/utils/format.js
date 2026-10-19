export const formatMoney = (value, currency = "VND") => {
  if (value == null) return "—";
  // Bản MVP nhận số nguyên minor VND (0 chữ số thập phân); không tự giải mã DE4 trên frontend.
  return currency === "VND" ? `${BigInt(value).toLocaleString("vi-VN")} ₫` : `${value} ${currency}`;
};
export const formatDate = (value) => value ? new Date(value).toLocaleString("vi-VN") : "—";

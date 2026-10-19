# Frontend ACQ Simulator

Một React app: POS, Mobile web, Admin dùng chung đăng nhập và API.
Đọc [kiến trúc](../docs/architecture.md) và [kế hoạch](../docs/project-roadmap.md) trước khi thêm màn hình.

## Chạy phát triển

Yêu cầu Node.js >= 22.12; máy hiện tại dùng Node 24. Chạy backend ở cổng 8080 trước:

```powershell
npm ci
npm run dev
```

Mở URL Vite in ra (thường http://127.0.0.1:5173). /api được proxy đến http://127.0.0.1:8080.
Token chỉ giữ trong bộ nhớ; pending body/key được lưu theo user trong localStorage.

## Build và test

```powershell
npm test
npm run build
```

Không commit node_modules hoặc dist. Commit package-lock để máy khác dùng cùng dependency.
Build Docker tại thư mục payment-simulator sẽ tự build React và đóng gói cùng backend.

## Quy tắc thêm code

- routes/<module>/pages: màn hình gắn với URL.
- routes/<module>/components: thành phần chỉ dùng tại module, tạo khi có nhu cầu.
- features/<nghiệp vụ>: phần dùng chung giữa nhiều kênh, ví dụ Retail.
- layouts: khung POS/Mobile/Admin; không chứa rule phê duyệt giao dịch.
- shared: API, session, component chung, format và trạng thái hiển thị.
- Không parse ISO hoặc tự suy ra kết quả từ HTTP 200/202. businessOutcome lấy từ backend.
- Chỉ thêm QR/NFC/IBFT sau khi chốt phạm vi và profile. Không dùng placeholder trả thành công.

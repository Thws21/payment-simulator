# Kiểm tra workspace máy mới — 09/10/2026

> Báo cáo lịch sử. Script demo PowerShell được nhắc bên dưới đã được gỡ ngày 16/10/2026.
> Hướng dẫn hiện tại nằm trong README.md và docs/architecture.md; thử Retail qua giao diện hoặc bộ test.

## Phần đã xác nhận

- Có README, tài liệu Slice 1, OpenAPI, migration V1–V3, code backend và RetailIntegrationTest.
- Có đủ sáu PDF NAPAS Part I–VI trong `D:/Cty/NAPAS SPECIFICATION/Tieng Anh`.
- Backend hiện thực đăng nhập JWT, danh mục, tạo Retail MOCK, resolve chỉ đọc, lịch sử và chi tiết. Worker xử lý mock sau khi lưu execution; phục hồi lần đang gửi thành SENT_UNKNOWN.
- Mobile, Cash/Balance/Reversal, API quản trị/test engine và kết nối WAY4 chưa triển khai. Seed và OpenAPI planned không phải chức năng đã chạy.
- Workspace có thư mục `.git`; `git status --short` không báo thay đổi tại thời điểm kiểm tra ban đầu. Thông tin bàn giao “chưa có Git” không còn khớp workspace.

## Kết quả chạy trên máy này

| Kiểm tra | Kết quả |
|---|---|
| Schema V1 qua bộ kiểm tra PGlite hiện có | PASS: 20 bảng, 22 kiểm tra |
| OpenAPI thực tế qua Swagger Parser | PASS: 25 đường dẫn |
| Docker Compose `config --quiet` với `.env` hiện có | PASS |
| Cú pháp PowerShell `demo-retail.ps1` | PASS |
| Test tích hợp backend/Testcontainers | Chưa chạy: Maven không có trong PATH, Docker Engine chưa chạy |
| Demo HTTP Retail MOCK | Chưa chạy trong lần xác minh này |

Đã cài dependency PGlite theo package-lock cho bộ kiểm tra database. `database-validation.json` là kết quả chạy lại V1; không chứng minh V2/V3 hoặc test tích hợp đạt.

## Công cụ và bước tiếp theo

- Có JDK 21 tại `C:/Program Files/Java/jdk-21.0.12.1`, nhưng `java` mặc định đang dùng JDK 25.
- Có Docker CLI/Desktop; kiểm tra ngoài sandbox vẫn không tìm thấy pipe Docker Engine `dockerDesktopLinuxEngine`.
- Không có Maven Wrapper trong backend. Thư mục `backend/target` có sẵn không chứng minh máy mới đã build thành công.
- Bật Docker Desktop, chuẩn bị Maven và chọn JAVA_HOME trỏ JDK 21; sau đó chạy `mvn test` trong backend.
- Khi test đạt, chạy Compose và script demo theo README, rồi tiếp tục mobile M01–M04 trên backend hiện có.

Không in giá trị bí mật trong `.env`, không đổi cấu hình hay mã nguồn ứng dụng trong lần kiểm tra này.

## Cập nhật sau khi người dùng chạy trên máy — 09/10/2026

- Người dùng đã bật Docker Desktop, cấu hình Maven/JDK và thông báo chạy test xong; chưa cung cấp báo cáo Surefire để xác nhận số ca đạt.
- Demo Retail MOCK đạt theo kết quả người dùng cung cấp: execution `471da09e-5750-4b0e-9f65-05eb72b60863`, `RESPONSE_RECEIVED`, `APPROVED`, `SameExecutionOnReplay=True`, `EventCount=3`.
- Bước tiếp theo: xây mobile M01–M04 nối backend hiện có.

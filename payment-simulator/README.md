# ACQ Simulator — Backend Slice 1
Môi trường mô phỏng — không chuyển tiền thật.

## Đã triển khai
Java 21 + Spring Boot 3.5.16 + PostgreSQL + Flyway. Luồng:
Đăng nhập → danh mục MOCK → Retail nhập tay → lưu execution → worker mock chấp nhận → đọc kết quả/lịch sử.
Chống trùng theo người dùng + khóa, hash do server tính. Resolve chỉ đọc. TESTER chỉ xem execution của mình; ADMIN xem mọi execution.
Snapshot, sự kiện, bản tin MOCK_JSON đã giới hạn dữ liệu và send_attempt được lưu.

Có giao diện web demo Retail/MOCK tại http://localhost:8080/. Chưa có mobile app, ISO 8583, kết nối WAY4, Cash/Balance/Reversal hoặc API quản trị/test engine.
OpenAPI mô tả đích MVP; trường x-implementation-status phân biệt endpoint đã có và dự kiến.
Không gọi bản tin MOCK_JSON là bằng chứng tương thích ISO/WAY4.

## 1. Tệp nên đọc
- docs/api/openapi.yaml: hợp đồng API.
- docs/slice1-implementation.md: phạm vi và cách đọc code.
- backend/src/main/resources/db/migration/: V1 schema, V2 bindings/chống trùng test run, V3 seed MOCK.
- docs/database-design.md và docs/transaction-states.md: thiết kế nền.

## 2. Chạy local bằng Docker Compose
Từ thư mục payment-simulator:
```powershell
Copy-Item .env.example .env
```
Sửa .env bằng giá trị riêng. JWT secret ít nhất 32 byte. Mật khẩu gồm 8–20 ký tự ASCII, có ít nhất một chữ hoa, một chữ số và một ký tự đặc biệt; không có dấu hoặc khoảng trắng. Quy tắc áp dụng cho bootstrap và đăng nhập.
```powershell
docker compose --env-file .env -f infra/compose.yaml up -d --build
docker compose --env-file .env -f infra/compose.yaml logs backend
```
Backend: http://localhost:8080. Database local: localhost:55433, database acq_simulator, user acq.
Flyway tự chạy V1 → V2 → V3. Không chạy lại SQL bằng tay.
Tài khoản demo: admin và tester, cùng mật khẩu bootstrap bạn đã đặt. Chỉ khởi tạo hash lần đầu; restart không reset mật khẩu.
Chạy một instance backend trong Slice 1; chưa hỗ trợ nhiều worker ở các instance khác nhau khi phục hồi restart.

Dừng dịch vụ, giữ database:
```powershell
docker compose --env-file .env -f infra/compose.yaml down
```

## 3. Chạy Java trực tiếp
Cần Java 21, Maven và PostgreSQL đang chạy.
```powershell
$env:DB_URL = "jdbc:postgresql://localhost:55433/acq_simulator"
$env:DB_USER = "acq"
$env:DB_PASSWORD = "<giá trị DB_PASSWORD của bạn>"
$env:ACQ_JWT_SECRET = "<giá trị ACQ_JWT_SECRET của bạn>"
$env:ACQ_BOOTSTRAP_PASSWORD = "<mật khẩu demo của bạn>"
Set-Location backend
mvn spring-boot:run
```
Nếu chạy backend trực tiếp, chỉ khởi động service db trong Compose để không tranh cổng 8080.

## 4. Demo bằng API
### Demo trực quan bằng trình duyệt
Sau khi build và khởi động Compose, mở http://localhost:8080/.
Đăng nhập bằng tester/admin và mật khẩu bootstrap, chọn hồ sơ/POS, nhập số tiền rồi xác nhận gửi.
Trang hiển thị kết quả, timeline và lịch sử có phân trang. ADMIN xem lịch sử của mọi người dùng theo quyền backend.
Giao diện dùng HTML/CSS/JavaScript trong `backend/src/main/resources/static/`, cùng địa chỉ backend nên không cần cài frontend hoặc cấu hình CORS.
Token chỉ giữ trong bộ nhớ; tải lại trang cần đăng nhập lại. Yêu cầu và khóa chống trùng lưu trong localStorage theo ID người dùng trước khi gửi; sau khi đăng nhập lại có thể tra cứu yêu cầu đã lưu.
Timeout/mất kết nối không tự phát lại. Tra cứu chưa tìm thấy không chứng minh yêu cầu chưa được tiếp nhận; tiếp tục tra cứu thay vì tạo lại giao dịch.

### Demo bằng PowerShell
Mở PowerShell khác tại thư mục payment-simulator:
```powershell
$env:ACQ_BOOTSTRAP_PASSWORD = "<mật khẩu demo của bạn>"
.\scripts\demo-retail.ps1
```
Kết quả mong đợi: MOCK, RESPONSE_RECEIVED, APPROVED, SameExecutionOnReplay=True.
Script không in token/mật khẩu. Đây là demo API, chưa phải demo mobile.
Điện thoại giả lập Android thường dùng địa chỉ host riêng thay localhost; sẽ cấu hình khi viết mobile.

## 5. Kiểm thử
Bật Docker Desktop, từ thư mục backend:
```powershell
mvn test
```
Testcontainers tạo PostgreSQL 17 riêng, chạy Flyway thật, rồi dọn container. Không dùng database demo.
Các ca gồm Retail đầy đủ, yêu cầu trùng, cạnh tranh cùng khóa, vượt bigint, giả mạo người sở hữu, vô hiệu hóa profile và quyền đọc.

## 6. Lưu ý học tập
- HTTP 202: backend đã nhận, không đồng nghĩa APPROVED.
- Retry HTTP dùng cùng khóa và body; sau khi có executionId chỉ đọc.
- Regex 19 chữ số chưa đủ bảo vệ bigint: backend dùng Long.parseLong để bắt tràn.
- Không trim mật khẩu; chỉ chuẩn hóa trường nghiệp vụ được quy định (ví dụ note).
- Seed WAY4 chỉ có profile vô hiệu hóa, không host/port hoặc policy tự đoán.
- SQL seed dùng V3 vì V2 đã được đặt trước; không chèn V1.1 vào lịch sử migration.
- Không có Git repository tại workspace hiện tại; chưa tạo commit.

Tham khảo framework: https://docs.spring.io/spring-boot/3.5/system-requirements.html

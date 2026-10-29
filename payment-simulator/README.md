# ACQ Simulator — Backend Slice 1
Môi trường mô phỏng — không chuyển tiền thật.

## Kiến trúc và kế hoạch hiện tại

- [POS Retail và TCP lâu dài: cấu hình, môi trường nghiệm thu riêng và các ca lỗi](docs/retail-persistent.md).
- [Các lệnh chạy frontend, backend, Docker, mock và bảng cổng](docs/run-commands.md).
- [Kế hoạch từng giai đoạn và checklist](docs/project-roadmap.md).
- [Mapping bản tin Retail theo NAPAS Part I/II và khoảng thiếu của TCP lab](docs/retail-message-mapping.md).
- [Codec 49 DE và profile Retail NAPAS lab: cấu trúc, cách bật và bằng chứng kiểm thử](docs/napas-codec.md).
- [Form đọc thẻ, API chuẩn bị nguồn và giới hạn hiện tại](docs/card-input-flow.md).
- [Bộ dữ liệu dùng chung V1: 5 Merchant, 10 POS, 5 hồ sơ và 5 tài khoản nhận MOCK/VND](docs/test-data.md).
- [Kiến trúc, trách nhiệm module và cây thư mục](docs/architecture.md).
- Backend đã chuyển sang package theo feature; root package vẫn là vn.acq.simulator.
- Frontend React là một app: /pos/*, /mobile/*, /admin/*; POS/Mobile dùng chung Retail.
- Docker build cả frontend/backend; mở http://127.0.0.1:8080/pos/retail.
- Dev frontend riêng: vào frontend, chạy npm ci rồi npm run dev. Xem frontend/README.md.
- QR/NFC/IBFT, Cash/Balance/Reversal và phần lớn Admin vẫn là các bước dự kiến trong roadmap.

## Đã triển khai
Java 21 + Spring Boot 3.5.16 + PostgreSQL + Flyway. Luồng:
Đăng nhập → danh mục MOCK → Retail nhập tay → lưu execution → worker mock chấp nhận → đọc kết quả/lịch sử.
Chống trùng theo người dùng + khóa, hash do server tính. Resolve chỉ đọc. TESTER chỉ xem execution của mình; ADMIN xem mọi execution.
Snapshot, sự kiện, bản tin MOCK_JSON đã giới hạn dữ liệu và send_attempt được lưu.

Có giao diện web demo Retail/MOCK tại http://localhost:8080/. Codec NAPAS ASCII v1 hỗ trợ cấu trúc 49 DE; profile Retail mới đóng dữ liệu thẻ từ/TID/MID và đối chiếu phản hồi từ mock Go độc lập.
Hướng dẫn bật profile mới và thử lỗi: [NAPAS Retail v1](docs/napas-codec.md). [TCP lab tối giản](docs/retail-tcp-lab.md) vẫn được giữ; mặc định vẫn dùng MOCK_JSON.
Chưa có mobile app, xác nhận tương thích NAPAS bên ngoài, PIN/MAC, kết nối WAY4, Cash/Balance/Mini Statement/Reversal hoặc API quản trị/test engine.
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
Nếu Windows dành riêng cổng 55433, thêm `DB_PORT=15433` vào .env rồi chạy lại Compose.
Khi chạy Java trực tiếp cũng đổi DB_URL sang cổng đó; backend trong Docker không cần đổi.
Flyway tự chạy V1 → V2 → V3 → V4 → V5 → V6 → V7 → V8 → V9 → V10. V6 tạo bộ dữ liệu MOCK/VND, V7 đổi tên thành danh mục dùng chung, V8 thêm nguồn thẻ mã hóa, V9 thêm profile NAPAS Retail và bộ cấp STAN, V10 thêm phiên bản kết nối TCP lâu dài; không chạy lại SQL bằng tay.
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
Đăng nhập bằng tester/admin và mật khẩu bootstrap, chọn POS, cách đọc thẻ (PAN tổng hợp nhập tay hoặc fixture thẻ từ), giữ NO_PIN mock, nhập số tiền rồi xác nhận gửi.
Trang hiển thị kết quả, timeline và lịch sử có phân trang. ADMIN xem lịch sử của mọi người dùng theo quyền backend.
Giao diện chính là React trong `frontend/`; bản Docker đóng gói dist cùng backend nên UI/API dùng chung địa chỉ.
Demo HTML/JavaScript cũ trong `backend/src/main/resources/static/` được giữ ở giai đoạn chuyển đổi; bản build React ghi đè index đóng gói.
Token chỉ giữ trong bộ nhớ; tải lại trang cần đăng nhập lại. Tham chiếu yêu cầu và khóa chống trùng lưu trong localStorage theo ID người dùng trước khi gửi; không lưu PAN/expiry/track/PIN hoặc ghi chú; sau khi đăng nhập lại có thể tra cứu yêu cầu đã lưu.
Timeout/mất kết nối không tự phát lại. Tra cứu chưa tìm thấy không chứng minh yêu cầu chưa được tiếp nhận; tiếp tục tra cứu thay vì tạo lại giao dịch.
Nếu yêu cầu lưu trên máy chưa có executionId và tra cứu chưa thấy, chọn **Khép yêu cầu và mở form**.
Backend sẽ khép khóa chưa sử dụng để chặn yêu cầu đến trễ, hoặc trả execution đã tồn tại để tiếp tục theo dõi.
Resolve vẫn chỉ đọc; khóa đã được khép trả 410 SUBMISSION_CLOSED để giao diện mở lại form.

### Công cụ còn sử dụng
- `scripts/set-retail-transport.ps1`: đổi binding giữa MOCK_JSON, TCP lab và NAPAS Retail v1; dùng đến khi có màn hình quản trị cấu hình.
- `tools/retail-tcp-mock/`: chương trình Go nhận 0200 và trả 0210 để thử TCP. Xem [hướng dẫn TCP](docs/retail-tcp-lab.md).
- Script demo PowerShell cũ đã bỏ; thử giao dịch qua giao diện và kiểm tra hồi quy bằng bộ test.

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
- Thay đổi local cần được review và commit trước khi chuyển sang máy khác.

Tham khảo framework: https://docs.spring.io/spring-boot/3.5/system-requirements.html

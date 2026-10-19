# Backend Slice 1 — 08/10/2026

> Tài liệu lịch sử của Slice 1. Sau refactor 16/10, tên package và cấu trúc hiện tại xem
> [architecture.md](architecture.md); kế hoạch/tiến độ xem [project-roadmap.md](project-roadmap.md).

## Phạm vi
Hoàn thiện backend Retail/MOCK/VND/MANUAL và hợp đồng API đích MVP. Mobile M01–M04 là bước tiếp theo.
Mọi operation chưa triển khai được đánh dấu planned trong docs/api/openapi.yaml, không coi là đã có chỉ vì nằm trong Swagger.

## Đọc code theo luồng
1. AuthController: đăng nhập, BCrypt, tạo JWT subject từ người dùng database.
2. SecurityConfig: kiểm tra chữ ký/issuer/hết hạn, phân biệt quyền ADMIN.
3. ExecutionController: nhận dữ liệu HTTP, xác định người dùng từ JWT.
4. IdempotencyService: chuẩn hóa UUID và hash dữ liệu đã chuẩn hóa.
5. ExecutionService.create: khóa theo người dùng + idempotency key, tìm lần cũ trước khi kiểm tra danh mục hiện tại; ghi execution và ACCEPTED trong transaction.
6. ExecutionWorker.claim: khóa execution ACCEPTED, kiểm tra danh mục, ghi SENDING và send_attempt rồi commit.
7. MockWay4Connector: trả APPROVED nội bộ, không có thao tác mạng.
8. ExecutionWorker.complete: ghi phản hồi mock, APPLIED, kết quả và timeline trong transaction.
9. GET/resolve: đọc lại dữ liệu; không gọi adapter.

## Những quyết định triển khai
- Spring JDBC giúp nhìn rõ SQL, không thêm ORM/JPA ở bước đầu.
- Worker poll database, nên đóng app không hủy execution.
- Cạnh tranh cùng khóa dùng pg_advisory_xact_lock cộng UNIQUE; không dựa vào khóa nút UI.
- Tạo execution chỉ hỗ trợ MOCK Retail. Way4/Cash/Balance trả 422 rõ ràng.
- Snapshot public không chứa credentialRef hoặc settings mạng; bản tin chỉ chứa các trường mock cho phép.
- Phục hồi SENDING/WAITING_RESPONSE thành SENT_UNKNOWN, không phát lại. ACCEPTED có thể được worker nhận.
- Timeout demo cố định 5 giây, đồng bộ với seed MOCK v1; chưa phải tham số WAY4.
- Endpoint Cash/Reversal chưa có. actions luôn chặn tương ứng trong slice này.
- Quyền được triển khai: TESTER xem/tạo execution của mình, ADMIN đọc tất cả; resolve luôn theo chính tài khoản gọi.
- API quản trị chưa triển khai, matcher hiện chặn TESTER toàn bộ /admin. Ma trận GET chỉ xem sẽ được mở theo từng endpoint khi thêm controller; không cấp rộng trước.

## Dữ liệu seed
V3: admin/tester; nguồn MOCK; merchant/POS/ATM mock; connection profile MOCK và WAY4 disabled; chỉ MOCK có connection version.
Seed template Retail/Cash/Balance, policy mock disabled, ba test case. Cash/Balance case đánh dấu chưa triển khai.
Chưa có binding Reversal, chưa seed chính sách “chuẩn WAY4” khi thiếu đặc tả.
Mật khẩu sentinel không đăng nhập được; ApplicationRunner thay bằng BCrypt từ ACQ_BOOTSTRAP_PASSWORD lần đầu.

## API đã có
POST /api/v1/auth/login
GET /api/v1/master-data/profiles
GET /api/v1/master-data/terminals
POST /api/v1/executions
POST /api/v1/executions/resolve
GET /api/v1/executions
GET /api/v1/executions/{id}

## Giới hạn xác minh
Xem báo cáo surefire và kết quả kiểm thử trong lần bàn giao. OpenAPI pass validator chỉ xác nhận cấu trúc, không chứng minh mọi endpoint đã có.
Chưa có nghiệm thu mobile hoặc tích hợp WAY4.

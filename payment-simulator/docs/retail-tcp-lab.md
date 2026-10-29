# Retail qua TCP: bài thử tích hợp

Tài liệu này mô tả connector `ISO8583_TCP_LAB` cũ. Codec 49 DE và connector `NAPAS_RETAIL_V1` mới có [hướng dẫn riêng](napas-codec.md).

Luồng: giao diện/API → execution → worker Java → TCP 0200 → mock Go → TCP 0210 → database → giao diện.

Đây là môi trường MOCK. Codec chỉ gửi DE3, DE4, DE7, DE11, DE37, DE49; phản hồi thêm DE39.
Không có PAN, PIN, MAC, sign-on hoặc định tuyến issuer. Profile/merchant/POS vẫn được kiểm tra trong backend
nhưng chưa ánh xạ thành trường thẻ/terminal trên wire. Không dùng bài lab này để kết luận đạt đặc tả NAPAS.
JSON spec của mock Go được lấy từ bộ test-server; Go dùng igo8583 để kiểm tra frame do Java đóng gói.

## 1. Khởi động mock Go

Yêu cầu Go theo go.mod (máy hiện tại dùng Go 1.27).
Mở PowerShell tại thư mục payment-simulator:

```powershell
cd tools/retail-tcp-mock
go run . -addr 0.0.0.0:12345
```

Thêm `-trace` để xem bitmap, độ dài và từng DE ngay trên console: `go run . -addr 0.0.0.0:12345 -trace`.
Không bật cờ thì giữ log tóm tắt STAN/RRN như trước. Trace chi tiết dùng danh sách trường công khai và che trường nhạy cảm; xem [cách lưu/theo dõi log ở terminal khác](napas-codec.md#xem-message-ngay-trên-console-tcp-mock).

Bind 0.0.0.0 cho phép backend Docker kết nối từ container vào máy host.
Nếu backend chạy Java trực tiếp cùng máy, có thể dùng mặc định chỉ lắng nghe 127.0.0.1:
`go run .`.
Cổng 12345 tách khỏi test-server nhập lệnh tay ở cổng 1234. Bộ cũ không tự trả lời yêu cầu backend.

## 2. Chạy backend và chọn TCP

Giữ .env riêng như README. Tại thư mục payment-simulator:

```powershell
docker compose --env-file .env -f infra/compose.yaml up -d --build
./scripts/set-retail-transport.ps1 -Mode DockerTcp
```

Chờ log backend báo khởi động xong và Flyway V4 đã chạy rồi mới đổi binding.
Backend Docker dùng host.docker.internal:12345. Backend Java chạy trực tiếp dùng:

```powershell
./scripts/set-retail-transport.ps1 -Mode LocalTcp
```

Script này dùng database Compose và ghi audit với tài khoản admin seed; chỉ dành cho quản trị môi trường lab.
Nếu database nằm ở nơi khác, cần áp dụng thay đổi binding tương ứng tại database đó.
Không sửa migration đã áp dụng. Mỗi execution giữ connection_version_id riêng, đổi binding chỉ ảnh hưởng giao dịch mới.

## 3. Thử trên giao diện

Mở http://localhost:8080, đăng nhập, tạo Retail MOCK với số tiền 150000 VND.
Không đổi API payload hoặc quy tắc Idempotency-Key.

Kết quả:
- Mock Go in RX 0200 và TX 0210 cùng STAN/RRN.
- Giao diện có RESPONSE_RECEIVED / APPROVED / responseCode 00.
- Timeline có SENDING → WAITING_RESPONSE → RESPONSE_RECEIVED.
- Snapshot configuration.connector là ISO8583_TCP_LAB.

Khi đã nhận trạng thái cuối, nút chính của form đổi thành **Tạo giao dịch mới**.
Chọn nút đó để xem lại dữ liệu và xác nhận lần tiếp theo; hệ thống sinh khóa mới khi xác nhận gửi.
Nếu yêu cầu chưa có executionId hoặc vẫn đang xử lý, form giữ khóa và cho tra cứu yêu cầu đã lưu.
Kết quả UNKNOWN cần được kiểm tra trước khi thử lại cùng nghiệp vụ.

Database giữ 150000 đồng. DE4 gửi 000015000000 theo quy ước hai chữ số thập phân ngầm của profile test.
Giới hạn số tiền TCP là 9.999.999.999 VND, vượt giới hạn trả 422 trước khi tạo execution.

## 4. Thử lỗi có kiểm soát

Dừng mock bằng Ctrl+C rồi chạy một trong các lệnh:

```powershell
go run . -addr 0.0.0.0:12345 -response-code 05
go run . -addr 0.0.0.0:12345 -delay 5s
```

Tạo giao dịch mới có khóa mới cho mỗi kịch bản:

| Kịch bản | Kết quả |
|---|---|
| DE39=00 | RESPONSE_RECEIVED / APPROVED |
| DE39=05 | RESPONSE_RECEIVED / DECLINED |
| Không kết nối được trước khi write | FAILED_NOT_SENT / NOT_EVALUATED |
| Đã write, chờ quá 3 giây | TIMED_OUT / UNKNOWN / REQUIRED |
| Phản hồi sai STAN/RRN/số tiền/mã tiền tệ, frame hỏng hoặc bị ngắt | SENT_UNKNOWN / UNKNOWN / REQUIRED |
| Phản hồi hợp lệ có mã chưa ánh xạ | RESPONSE_RECEIVED / UNKNOWN / REQUIRED |

Không tự reconnect hoặc phát lại. Replay HTTP cùng khóa chỉ trả execution cũ.
Mỗi execution dùng một socket và đóng sau phản hồi hoặc lỗi; chưa có kết nối lâu dài,
nhận phản hồi muộn sau timeout, lưu raw frame lỗi hoặc xử lý unmatched messages.
Worker hiện xử lý tuần tự, một instance; không dùng làm thử tải.
send_attempt WRITE_COMPLETED chỉ có nghĩa đã ghi xong vào socket, không chứng minh phía nhận xử lý thành công.

## 5. Quay về mock trong bộ nhớ

```powershell
./scripts/set-retail-transport.ps1 -Mode MockJson
```

## 6. Kiểm thử và vị trí code

- backend/.../RetailIsoCodec.java: framing 4 ký tự độ dài ASCII, bitmap hex, ánh xạ số tiền và đối chiếu.
- backend/.../RetailTcpConnector.java: socket, thời hạn đọc toàn bộ frame và phân loại lỗi trước/sau write.
- backend/.../ExecutionWorker.java: dùng cấu hình đã gắn với execution, lưu trạng thái và trace.
- V4__retail_tcp_lab.sql: thêm hai cấu hình localhost/Docker và mẫu lab; mặc định vẫn MOCK_JSON.
- tools/retail-tcp-mock: mock tự phản hồi bằng codec Go độc lập.

Chạy `mvn test` tại backend (cần Docker cho PostgreSQL Testcontainers).
Chạy `go test ./...` tại tools/retail-tcp-mock.

## Kết quả xác minh local ngày 16/10/2026

- `mvn test`: 17 tests, không lỗi; có PostgreSQL thật qua Testcontainers.
- `go test ./...`: build mock thành công (chưa có unit test Go riêng).
- Docker backend → Go mock: execution `8926352c-1927-4716-8781-a1786699fb76`,
  RESPONSE_RECEIVED / APPROVED / DE39=00; replay cùng khóa trả execution cũ.
- Log Go có đúng một RX 0200 và một TX 0210 với RRN 000000000001.
- Máy này dùng DB_PORT=15433 trong .env do Windows dành riêng dải cổng chứa 55433.

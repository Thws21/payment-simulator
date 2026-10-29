# POS Retail và TCP lâu dài

Phạm vi: một instance ACQ, Retail/VND/thẻ từ fixture/NO_PIN, Simulator Go trong repo.
Đây là profile lab; chưa có PIN/MAC, sign-on/echo, NAPAS bên ngoài hoặc tự động reversal.

## Chạy bằng cấu hình hiện có

Nếu Windows báo `An Application Control policy has blocked this file` khi chạy `go run`,
dùng môi trường Docker trong mục **Môi trường nghiệm thu độc lập** bên dưới.
Simulator khi đó chạy trong Linux container, có sẵn `-persistent -trace`; xem log bằng
`docker compose -f infra/retail-acceptance.compose.yaml logs -f mock` từ thư mục `payment-simulator`.
Các lệnh chạy mock trực tiếp trên host dưới đây chỉ áp dụng khi chính sách hệ điều hành cho phép.

Flyway áp dụng V10, tạo hai connection version mới: `...006` cho localhost và `...007` cho backend Docker.
Các version cũ và binding hiện tại giữ nguyên. Từ thư mục `payment-simulator`:

```powershell
# Chạy Simulator ở terminal riêng (Go 1.27 theo go.mod).
cd tools/retail-tcp-mock
go run . -addr 0.0.0.0:12346 -profile napas-retail-v1 -persistent -trace
```

```powershell
# Sau khi backend đã áp dụng V10, chọn theo nơi chạy backend.
./scripts/set-retail-transport.ps1 -Mode DockerPersistent
# Hoặc LocalPersistent nếu chạy Java trực tiếp.
```

Mở `/pos`, chọn Retail, POS và hồ sơ thẻ thử. Nhập 1–9.999.999.999 VND, kiểm tra terminal/thẻ/số tiền/môi trường rồi xác nhận.
HTTP 202 là đã tiếp nhận. Màn hình tiếp tục đọc kết quả và hiển thị deadline, timeout, phản hồi muộn.
Khóa pending được giữ khi tải lại trang; không tự POST lại giao dịch tài chính.

## Môi trường nghiệm thu độc lập

```powershell
docker compose -f infra/retail-acceptance.compose.yaml up -d --build db backend mock
./scripts/test-persistent-retail.ps1 -ReportPath "$PWD/docs/retail-persistent-validation-2026-10-29.json"
docker compose -f infra/retail-acceptance.compose.yaml run --rm go-tests
```

UI tại `http://127.0.0.1:18081/pos`; tài khoản test `tester` / `AcceptanceOnly123!`.
Compose dùng database tmpfs riêng với dữ liệu giả, không dùng `.env` hoặc database demo.
Script nghiệm thu tạo connection version riêng trỏ tới service `mock`, thử 12 kịch bản gồm restart ACQ rồi trả mock về `normal`.
Các cổng HTTP/TCP chỉ publish trên loopback. Dừng môi trường bằng:

```powershell
docker compose -f infra/retail-acceptance.compose.yaml down
```

Database tmpfs mất khi container bị xóa. Chỉ chạy lệnh này đối với môi trường nghiệm thu.

## Giao thức và vòng đời

- Connection manager sở hữu một reader và writer tuần tự trên mỗi connection version. Worker gửi không chờ response; không có map pending tăng vô hạn trong RAM.
- ACQ kiểm tra binding active mỗi giây để mở kết nối trước giao dịch đầu tiên, kể cả khi chuyển profile lúc đang chạy.
- Connect/write/response timeout độc lập, mặc định 3.000 ms. Sau connect, ACQ commit send intent, correlation, outbound trace và deadline trước khi ghi frame. Write watchdog đóng socket khi ghi bị treo.
- Reconnect theo 1–2–4–8–16–30 giây, chỉ nối lại socket. Không phát lại request, kể cả restart ACQ.
- Correlation trong DB dùng connection version + MTI mong đợi + DE7/11/32/37/41, index unique. Sau lookup vẫn kiểm tra đầy đủ response/echo; PAN kiểm tra bằng HMAC SHA-256 có ngữ cảnh riêng. Giữ nguyên secret bảo vệ thẻ qua restart.
- `00` là APPROVED, `05` là DECLINED, mã khác UNKNOWN/review. Timeout không phải từ chối.
- Response muộn cập nhật kết quả nhưng giữ timedOutAt. Mốc receivedAt ghi khi reader đọc đủ frame, không lấy thời điểm xử lý DB.
- Duplicate so với bản tin đã APPLIED không lặp tác dụng; nội dung mâu thuẫn giữ kết quả cũ và review REQUIRED. HMAC toàn response phân biệt cả thay đổi ở trường đã che.
- Frame sai độ dài đóng socket. Body đọc đủ nhưng không hợp lệ và response unmatched lưu evidence đã lọc; không kết thúc chờ của execution.
- State, message và event cập nhật cùng transaction DB. Khóa hàng bảo vệ race timer/response/callback gửi. Không giữ transaction DB khi chờ mạng.
- Trước ghi thất bại: FAILED_NOT_SENT. Sau khi có thể đã ghi: SENT_UNKNOWN; hết deadline: TIMED_OUT/UNKNOWN. Restart không gửi lại SENDING/WAITING_RESPONSE.

## Kiểm tra và quan sát

Backend: `mvn test '-DforkCount=0'`. Frontend: `npm test`, `npm run build`. Go: `go test -race ./...` hoặc service `go-tests` trên Linux nếu Windows Application Control chặn test executable.

Go hỗ trợ `-scenario normal|silent|late|wrong-correlation|duplicate|conflict|malformed|disconnect|reorder`, `-response-code 00|05|91`, `-delay`.
Trace có `conn`, STAN và RRN để đối chiếu số request/socket; dữ liệu nhạy cảm được che. Log `Persistent connection accepted` dùng cho readiness trong nghiệm thu.
Database lưu evidence trong `messages`, `message_processing_events`, `transaction_events`, `send_attempts`; không cần bật raw frame logging.

Việc nhận lại response sau một lần ACQ restart phụ thuộc Simulator/đối tác gửi response trên socket mới; ACQ không yêu cầu phát lại tài chính để lấy response.

## Bằng chứng ngày 29/10/2026

- Backend: 95 tests đạt, gồm PostgreSQL thật, Flyway V1–V10, đổi binding trước execution đầu tiên, race giữa socket cũ/mới, watchdog ghi, phản hồi muộn/trùng/mâu thuẫn và recovery.
- Frontend: 9 tests đạt; production build trong Docker đạt. Có kiểm tra số tiền, màn hình xác nhận, chống click lặp, pending/đổi route và phân quyền.
- Go: `go test -race ./...` đạt trong Linux container Go 1.27.
- [Nghiệm thu API–ACQ–Go](retail-persistent-validation-2026-10-29.json): 12 kịch bản, 14 execution đều đạt; normal/reorder dùng chung socket, mỗi execution có đúng một send attempt; restart backend không phát lại request.
- UI trực tiếp chưa xác minh: công cụ browser báo `The browser access host is unavailable`. B07 vẫn mở; không dùng kết quả component/API để thay cho nghiệm thu thao tác trực tiếp.

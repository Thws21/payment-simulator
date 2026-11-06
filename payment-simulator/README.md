# ACQ Simulator — bốn nghiệp vụ qua ISO 8583/TCP

POS/ATM gửi yêu cầu JSON tới backend ACQ. Retail, Cash, Balance Inquiry và Reversal mới đều dùng profile `ACQ_ISO8583_LAB_V1`, đóng gói ISO 8583 và gửi tới Go Simulator qua TCP lâu dài. Không có lựa chọn JSON mock trong backend cho giao dịch mới. Các execution cũ giữ snapshot và lịch sử để tra cứu.

Đây là môi trường lab dùng dữ liệu thẻ test, VND, thẻ từ fixture và `NO_PIN`; không chuyển tiền thật và chưa xác nhận tương thích NAPAS/WAY4 bên ngoài. Chưa triển khai PIN/MAC/HSM. Cấu hình JSON cũ không còn dùng để tạo giao dịch; lịch sử vẫn đọc được. Các profile TCP khác chỉ hoạt động với peer tương thích.

## Chạy môi trường chính tại cổng 18081

Cần Docker Desktop với Linux containers. Từ `payment-simulator`:

```powershell
.\scripts\start-iso-business-acceptance.ps1
```

Hoặc chạy trực tiếp:

```powershell
docker compose -f infra/retail-acceptance.compose.yaml up -d --build
```

Mở [POS Retail](http://127.0.0.1:18081/pos/retail), [POS Balance](http://127.0.0.1:18081/pos/balance), [ATM Cash](http://127.0.0.1:18081/atm/cash) hoặc [ATM Balance](http://127.0.0.1:18081/atm/balance). Mini Statement tại `/atm/mini-statement` chưa triển khai. Đăng nhập `tester` hoặc `admin`, mật khẩu `AcceptanceOnly123!`. Reversal nằm trong chi tiết giao dịch đủ điều kiện.

Service `mock` là Go Simulator ngoài backend, chạy `-profile acq-iso-lab-v1 -addr 0.0.0.0:12347 -persistent -trace`. Tên service được giữ để tương thích Compose. Backend chọn connection version `60000000-0000-0000-0000-000000000013` tới `mock:12347` bằng `ACQ_LAB_CONNECTION_VERSION_ID` sau Flyway; startup không tạo giao dịch kiểm thử. Migration V16 dùng connection 12 tới `127.0.0.1:12347` làm mặc định khi chạy Java trên host. Cả database mới và database nâng cấp đều dùng cùng migration, không thay SQL theo môi trường.

Database nghiệm thu dùng tmpfs và mất dữ liệu khi container database dừng hoặc bị xóa. Các cổng 18081 và 12347 cần trống. Không chạy đồng thời hai môi trường dùng cùng cổng Go.

```powershell
docker compose -f infra/retail-acceptance.compose.yaml logs -f backend mock
docker compose -f infra/retail-acceptance.compose.yaml down
```

Môi trường tách biệt cũ tại web 18082 vẫn có thể khởi động bằng `start-iso-business-acceptance.ps1 -SeparateEnvironment`; nó dùng cùng cổng Go 12347 nên phải dừng môi trường chính trước.

## Database local lưu bền vững

Chỉ tạo `.env` nếu chưa có:

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
```

Điền `DB_PASSWORD`, `ACQ_JWT_SECRET` và `ACQ_BOOTSTRAP_PASSWORD`. JWT secret ít nhất 32 byte; mật khẩu bootstrap 8–20 ký tự ASCII, có chữ hoa, chữ số và ký tự đặc biệt. Giữ nguyên secret bảo vệ thẻ qua restart.

```powershell
docker compose --env-file .env -f infra/compose.yaml up -d --build
docker compose --env-file .env -f infra/compose.yaml logs -f backend mock
```

Web tại [8080](http://127.0.0.1:8080/pos), PostgreSQL tại `127.0.0.1:55433`, Go tại `12347`. Compose chọn connection 13 tới service `mock`; tài khoản dùng mật khẩu bootstrap đã đặt. Restart không reset mật khẩu. `down` giữ volume database; không chạy lại migration bằng tay.

## Chạy Java và Go trên host

Cần Java 21, Maven 3.9.16, Node.js từ 22.12.0, npm 11.11.0, Go 1.27 và PostgreSQL 17. Chỉ khởi động service `db` trong Compose local khi chạy Java trực tiếp.

```powershell
cd tools/retail-tcp-mock
go run . -addr 127.0.0.1:12347 -profile acq-iso-lab-v1 -persistent -trace
```

Trong terminal khác, build frontend bằng `npm ci` và `npm run build` tại `frontend`. Tại `backend`, đặt `DB_URL`, `DB_USER`, `DB_PASSWORD`, `ACQ_JWT_SECRET`, `ACQ_BOOTSTRAP_PASSWORD` theo `.env`, rồi chạy `mvn spring-boot:run`. Không đặt `ACQ_LAB_CONNECTION_VERSION_ID` khi dùng connection local mặc định. Nếu database trước đó đã chạy Docker và giữ binding13, đặt biến này thành `60000000-0000-0000-0000-000000000012` để chọn lại connection local khi startup. Không sửa phiên bản kết nối đã tồn tại.

Nếu Windows chặn executable Go do Application Control, dùng môi trường Docker. `npm run dev` tại `frontend` phục vụ [5173](http://127.0.0.1:5173) và proxy API tới backend 8080.

## Thao tác và kết quả

Chọn nghiệp vụ, terminal phù hợp, thẻ từ fixture và `NO_PIN`. Retail/Cash nhập số tiền VND nguyên; Balance không gửi amount. Xem lại rồi xác nhận gửi. HTTP `202` chỉ thể hiện đã tiếp nhận. Mã `00` là `APPROVED`, `05` là `DECLINED`; mã chưa ánh xạ là `UNKNOWN`.

Cash chỉ cho ghi nhận kết quả thiết bị khi đủ điều kiện; kết quả đó tách biệt phản hồi tài chính. Balance hiển thị chất lượng DE54 riêng với kết quả nghiệp vụ. Reversal là yêu cầu thủ công, dùng cấu hình/snapshot giao dịch gốc và chống đảo trùng. Không tự gửi lại giao dịch tài chính hoặc tự reversal khi timeout, mất kết nối hay restart. Timeout không đồng nghĩa từ chối; phản hồi muộn hợp lệ giữ dấu vết timeout.

Token ở bộ nhớ nên reload cần đăng nhập lại. Dùng tra cứu yêu cầu đã lưu khi mất HTTP response; resolve chỉ đọc và `404` không chứng minh yêu cầu chưa được tiếp nhận.

## Kiểm thử theo yêu cầu

Startup chỉ khởi động dịch vụ. Script sau chủ động tạo giao dịch test, thay kịch bản Go và có thể restart backend; chỉ chạy trong môi trường nghiệm thu khi muốn kiểm tra:

```powershell
.\scripts\test-iso-business.ps1 -Quick
.\scripts\test-iso-business.ps1
```

Mặc định dùng Compose chính/web 18081, in kết quả ra terminal và không tạo báo cáo. `test-mvp-business.ps1` và `test-persistent-retail.ps1` là entry point tương thích chuyển tới cùng bộ kiểm thử TCP. Với môi trường 18082, truyền `-ComposeFile infra/iso-business-acceptance.compose.yaml -BaseUrl http://127.0.0.1:18082`. Các kịch bản accept/decline/timeout/late/lỗi DE54 do Go tạo, không dùng tham số fake response trong yêu cầu API.

```powershell
# Tại backend (cần Docker cho PostgreSQL Testcontainers)
mvn test '-DforkCount=0'
# Tại frontend
npm test
npm run build
# Tại payment-simulator
docker compose -f infra/retail-acceptance.compose.yaml run --rm go-tests
```

Xem [kiến trúc](docs/architecture.md), [bảng lệnh/cổng](docs/run-commands.md), [quy tắc nghiệp vụ](docs/mvp-business-rules.md) và [OpenAPI](docs/api/openapi.yaml). Tài liệu nghiệm thu cũ mô tả trạng thái tại ngày ghi nhận, không phải lựa chọn runtime hiện tại.

# ACQ Simulator — Retail TCP lab và nghiệp vụ MVP mock

Cập nhật: 30/10/2026. Môi trường mô phỏng với dữ liệu thẻ test, không chuyển tiền thật.

Hệ thống mô phỏng phía ACQ: POS/Mobile web gửi JSON tới backend. Retail có thể tạo ISO 8583 gửi tới Simulator Go qua TCP;
Cash, Balance và Reversal dùng profile JSON mock riêng. Backend kiểm tra phản hồi, lưu giao dịch và trả kết quả lên giao diện.

## 1. Chức năng hiện có

- **POS Retail/VND:** chọn POS, thẻ test, nhập số tiền, xem lại thông tin và xác nhận gửi. Profile NAPAS Retail lab dùng thẻ từ fixture và `NO_PIN`, số tiền từ 1 đến 9.999.999.999 VND.
- **Cash/Balance/Reversal JSON mock:** rút tiền ATM và ghi kết quả thiết bị riêng; vấn tin số dư từ phản hồi mock; Reversal thủ công theo policy, giữ kết quả gốc và chống đảo trùng. Có kịch bản từ chối/timeout/muộn và dữ liệu số dư hỏng/zero/overflow. [Hướng dẫn](docs/mvp-mock-business-flows.md).
- **ISO 8583:** codec NAPAS ASCII v1 hỗ trợ cấu trúc 49 DE, bitmap phụ, LLVAR/LLLVAR, framing và TLV. Profile Retail dựng `0200`, kiểm tra `0210`, có dữ liệu thẻ, TID/MID, STAN/RRN và quy tắc đối chiếu riêng.
- **TCP lâu dài:** một reader/socket và writer tuần tự theo connection version; nhiều giao dịch có thể chờ phản hồi, kể cả phản hồi đảo thứ tự. ACQ theo dõi binding active để mở kết nối trước giao dịch đầu tiên.
- **Xử lý lỗi:** connect/write/response timeout độc lập, write watchdog và reconnect theo backoff 1–30 giây. Không tự phát lại giao dịch tài chính hoặc tự reversal khi timeout/mất kết nối/restart.
- **Kết quả và truy vết:** lưu execution, snapshot cấu hình, send attempt, message đã lọc và timeline. Nhận phản hồi muộn, ghi nhận duplicate/unmatched, giữ kết quả trước và yêu cầu review khi phản hồi mâu thuẫn.
- **Bảo vệ dữ liệu:** nguồn thẻ được mã hóa; kiểm tra PAN echo bằng HMAC. Kết quả, snapshot và trace được lọc dữ liệu nhạy cảm trước khi hiển thị/lưu log.
- **Đăng nhập và chống trùng:** JWT, idempotency theo người dùng + khóa; TESTER xem giao dịch của mình, ADMIN xem theo quyền backend.
- **Simulator Go độc lập:** hỗ trợ chấp nhận/từ chối, silent, late, disconnect, sai correlation, duplicate, conflict, frame hỏng và reorder; trace có connection ID, STAN/RRN và DE đã lọc.

Backend dùng Java 21, Spring Boot 3.5.16, PostgreSQL/JDBC và Flyway V1–V11 theo kiến trúc modular monolith.
Frontend là một React/Vite app với các route `/pos/*`, `/mobile/*`, `/admin/*`; Docker đóng gói frontend cùng backend.

Phạm vi hiện tại là **một instance ACQ, Retail TCP lab và bốn nghiệp vụ JSON mock/VND**. Chưa triển khai PIN/MAC/HSM,
sign-on/echo, profile NAPAS Cash/Balance/Reversal qua TCP, Mini Statement, QR/NFC/IBFT, mobile native hoặc xác nhận tương thích NAPAS/WAY4 bên ngoài.
Hỗ trợ cấu trúc 49 DE không đồng nghĩa đã triển khai tất cả nghiệp vụ NAPAS.

## 2. Chạy nhanh môi trường nghiệm thu riêng

Cần Docker Desktop đang chạy với Linux containers. Từ thư mục `payment-simulator`:

```powershell
cd D:\Cty\payment-simulator
docker compose -f infra/retail-acceptance.compose.yaml up -d --build db backend mock
```

Sau khi backend sẵn sàng, chạy script để cấu hình binding tới Go Simulator trong mạng Docker và kiểm tra toàn bộ luồng:

```powershell
.\scripts\test-persistent-retail.ps1
```

Script tạo 14 execution test trong 12 kịch bản, bao gồm restart backend không phát lại request; kết thúc sẽ trả mock về `normal`.
Sau đó mở **http://127.0.0.1:18081/pos**, đăng nhập bằng `tester` hoặc `admin`, mật khẩu **`AcceptanceOnly123!`**.

Cash: **http://127.0.0.1:18081/pos/cash**; Balance: **http://127.0.0.1:18081/pos/balance**.
Reversal nằm trong chi tiết giao dịch đủ điều kiện; Retail NAPAS vẫn bị chặn đảo vì chưa có MAC/policy tương thích.
Chạy `.\scripts\test-mvp-business.ps1` để kiểm tra ba nghiệp vụ JSON mock trong môi trường nghiệm thu.

Đây là Compose riêng, không đọc `.env` hoặc dùng database demo. Database dùng tmpfs với dữ liệu giả;
các cổng 18081 và 12346 cần còn trống. Cấu hình mẫu và tài khoản trên chỉ dùng cho môi trường nghiệm thu này.

Xem log:

```powershell
docker compose -f infra/retail-acceptance.compose.yaml logs -f backend mock
```

Dừng và xóa các container nghiệm thu:

```powershell
docker compose -f infra/retail-acceptance.compose.yaml down
```

Database tmpfs bị mất khi dừng/khởi động lại container database hoặc xóa container. Cách chạy từng kịch bản và giới hạn nằm trong [hướng dẫn TCP lâu dài](docs/retail-persistent.md).

## 3. Chạy môi trường local có database lưu bền vững

Từ `payment-simulator`, chỉ tạo `.env` nếu chưa có:

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
```

Điền `DB_PASSWORD`, `ACQ_JWT_SECRET` và `ACQ_BOOTSTRAP_PASSWORD` bằng giá trị riêng.
JWT secret ít nhất 32 byte. Mật khẩu bootstrap gồm 8–20 ký tự ASCII, có ít nhất một chữ hoa,
một chữ số và một ký tự đặc biệt; không có dấu hoặc khoảng trắng.

```powershell
docker compose --env-file .env -f infra/compose.yaml up -d --build
docker compose --env-file .env -f infra/compose.yaml logs -f backend
```

- POS: http://127.0.0.1:8080/pos.
- PostgreSQL mặc định: `127.0.0.1:55433`, database `acq_simulator`, user `acq`. Đặt `DB_PORT=15433` trong `.env` nếu cổng mặc định không dùng được.
- Tài khoản `admin` và `tester` dùng mật khẩu bootstrap đã đặt. Chỉ tạo hash lần đầu; restart không reset mật khẩu.
- Flyway tự chạy V1–V11. V8 thêm nguồn thẻ mã hóa, V9 thêm profile NAPAS Retail/bộ cấp STAN, V10 thêm phiên bản kết nối TCP lâu dài. Không chạy lại SQL migration bằng tay.

Binding ban đầu dùng `MOCK_JSON`. Các chế độ có thể chọn cho giao dịch mới:

| Chế độ | Connector/cách kết nối | Giá trị `-Mode` |
|---|---|---|
| Mock trong backend | `MOCK_JSON`, không cần Go/TCP | `MockJson` |
| TCP lab tối giản | `ISO8583_TCP_LAB`, mỗi giao dịch một socket | `LocalTcp`, `DockerTcp` |
| NAPAS Retail lab | `NAPAS_RETAIL_V1`, mỗi giao dịch một socket | `LocalNapas`, `DockerNapas` |
| NAPAS Retail TCP lâu dài | `NAPAS_RETAIL_V1`, bật persistent | `LocalPersistent`, `DockerPersistent` |

Trên Windows, nếu `go run` báo `An Application Control policy has blocked this file`,
dùng môi trường Docker ở mục 2 để chạy Simulator trong Linux container. Với môi trường 18081,
service `mock` đã chạy Go kèm `-persistent -trace`; xem trace bằng:

```powershell
docker compose -f infra/retail-acceptance.compose.yaml logs -f mock
```

Các lệnh dưới đây dành cho mock chạy trực tiếp trên host khi chính sách hệ điều hành cho phép chạy chương trình Go.
Để bật TCP lâu dài theo cách này, chạy Go 1.27 tại một terminal riêng:

```powershell
cd D:\Cty\payment-simulator\tools\retail-tcp-mock
go run . -addr 0.0.0.0:12346 -profile napas-retail-v1 -persistent -trace
```

Sau khi backend đã áp dụng V10, tại thư mục `payment-simulator`:

```powershell
.\scripts\set-retail-transport.ps1 -Mode DockerPersistent
```

`DockerPersistent` dùng khi backend chạy trong Docker và mock chạy trên Windows host;
`LocalPersistent` dùng khi Java chạy trực tiếp. Script này thao tác Compose local ở cổng 8080,
không dùng để cấu hình môi trường nghiệm thu 18081. Việc đổi binding không thay snapshot/cấu hình của execution đã tạo.

Không chạy đồng thời mock trên host và mock của môi trường nghiệm thu nếu cùng chiếm cổng 12346.
Dừng Compose local và giữ database trong volume:

```powershell
docker compose --env-file .env -f infra/compose.yaml down
```

## 4. Thao tác trên POS và đọc kết quả

1. Đăng nhập, vào POS và chọn Retail.
2. Chọn Terminal POS và hồ sơ thẻ test phù hợp. Với profile NAPAS Retail, dùng thẻ từ fixture và giữ `NO_PIN`; nhánh PAN nhập tay bị khóa.
3. Nhập số tiền VND nguyên, bấm **Xem lại và xác nhận**. Kiểm tra terminal, thẻ đã che, số tiền và môi trường.
4. Bấm **Xác nhận gửi**, theo dõi Execution ID, trạng thái gửi, kết quả nghiệp vụ, mã phản hồi và timeline.
5. Chọn giao dịch trong lịch sử để xem snapshot đã lọc, deadline, thời điểm nhận và dấu vết phản hồi muộn.

HTTP `202` nghĩa là backend đã tiếp nhận, chưa phải giao dịch được chấp nhận.
Trong profile lab, mã `00` là `APPROVED`, `05` là `DECLINED`; mã chưa ánh xạ là `UNKNOWN` và cần kiểm tra.
Timeout không được suy thành từ chối; nếu nhận phản hồi muộn hợp lệ, kết quả được cập nhật nhưng vẫn giữ dấu vết timeout.

Token chỉ giữ trong bộ nhớ nên tải lại trang cần đăng nhập lại. Khóa yêu cầu và tham chiếu execution
được lưu trong localStorage theo người dùng, dùng chung giữa POS/Mobile trên cùng origin;
không lưu PAN/expiry/track/PIN hoặc ghi chú. Dùng nhất quán `127.0.0.1` hoặc `localhost` vì hai địa chỉ có storage khác nhau.

Mất kết nối HTTP không tự gửi lại giao dịch. Dùng **Tra cứu yêu cầu đã lưu**; resolve chỉ đọc,
404 không chứng minh yêu cầu chưa được tiếp nhận. Nếu chưa có Execution ID và tra cứu chưa thấy,
**Khép yêu cầu và mở form** sẽ chặn khóa chưa dùng hoặc trả lại execution đã tồn tại.
Thao tác này không hủy giao dịch tài chính đã tiếp nhận.

## 5. Phát triển frontend/backend riêng

Cần Java 21, Maven 3.9.16, Node.js từ 22.12.0 và PostgreSQL 17. Stack được giữ theo code hiện có:
Spring Boot 3.5.16 quản lý phiên bản Java dependencies/plugins; frontend khóa chính xác các dependency
theo `package-lock.json` (React 19.3.1, React Router 7.18.4, Vite 7.3.7, Vitest 5.0.5).
Dùng npm 11.11.0 và `npm ci`; không đổi stack hoặc tạo app thứ hai. Nếu chạy mock ngoài Docker, cần thêm Go 1.27.
Chưa có Maven wrapper vì bộ wrapper chưa có trong cache offline; dùng Maven đã cài với phiên bản trên.
Chỉ khởi động service `db` trong Compose local khi chạy Java trực tiếp để tránh tranh cổng 8080.

Build frontend trước để JAR/backend phục vụ đúng React app:

```powershell
cd D:\Cty\payment-simulator\frontend
npm ci
npm run build
```

Trong terminal backend, đặt biến môi trường theo `.env` local của bạn; đổi cổng DB nếu có `DB_PORT` riêng:

```powershell
cd D:\Cty\payment-simulator\backend
$env:DB_URL = "jdbc:postgresql://localhost:55433/acq_simulator"
$env:DB_USER = "acq"
$env:DB_PASSWORD = "<DB_PASSWORD của bạn>"
$env:ACQ_JWT_SECRET = "<ACQ_JWT_SECRET của bạn>"
$env:ACQ_BOOTSTRAP_PASSWORD = "<mật khẩu bootstrap của bạn>"
mvn spring-boot:run
```

Giữ nguyên secret bảo vệ thẻ qua restart. Nếu đã đặt riêng `ACQ_CARD_INPUT_SECRET` trong `.env`,
cũng đặt biến đó khi chạy Java trực tiếp; mặc định dùng `ACQ_JWT_SECRET` làm nguồn dẫn xuất khóa.

Khi sửa giao diện, tại `frontend` chạy `npm run dev`; mở http://127.0.0.1:5173.
Vite proxy `/api` tới backend 8080. Xem [frontend/README.md](frontend/README.md) và [bảng lệnh/cổng](docs/run-commands.md).

## 6. Kiểm thử và bằng chứng

Backend, tại thư mục `backend`, với Docker Desktop đang chạy:

```powershell
mvn test '-DforkCount=0'
```

Testcontainers tạo PostgreSQL 17 riêng, chạy Flyway thật và dọn container sau test; không dùng database demo.
Nếu máy hạn chế RAM, dùng cấu hình JVM trong [hướng dẫn chạy](docs/run-commands.md).

Frontend, tại thư mục `frontend`:

```powershell
npm test
npm run build
```

Go trên Linux container, từ `payment-simulator`:

```powershell
docker compose -f infra/retail-acceptance.compose.yaml run --rm go-tests
```

Hoặc tại `tools/retail-tcp-mock`, chạy `go test -race ./...` khi môi trường Go hỗ trợ race detector.

Kết quả xác minh ngày **29/10/2026**: **95 backend tests**, **9 frontend tests**, Go race tests và frontend/Docker build đạt.
[Báo cáo API–ACQ–Go](docs/retail-persistent-validation-2026-10-29.json) có **12 kịch bản/14 executions** đều đạt,
gồm cùng socket, đảo thứ tự, timeout/phản hồi muộn, duplicate/conflict, sai correlation, frame hỏng,
mất kết nối, mã 05/91 và restart không phát lại.

Cập nhật ngày **30/10/2026**: **98 backend tests**, **10 frontend tests**, frontend/Docker build và [12 kịch bản ACQ–Go/14 executions](docs/retail-persistent-validation-2026-10-30.json) đạt sau refactor.
[Nghiệm thu trực tiếp UI](docs/retail-ui-validation-2026-10-30.md) đã kiểm tra xác nhận, hai giao dịch, đổi POS/Mobile,
reload/đóng mở tab, mất HTTP response, resolve 404/khép khóa và quyền Admin. Đối chiếu DB mỗi execution thử chỉ một attempt/outbound.
Đã sửa lỗi giữ kết quả APPROVED cũ khi giao dịch mới mất phản hồi. Nghiệm thu này áp dụng desktop/in-app browser, chưa thay thế kiểm tra mọi thiết bị.

## 7. Tài liệu thiết kế và triển khai

Nghiệm thu nghiệp vụ MVP ngày **30/10/2026**: **120 backend tests**, **12 frontend tests**, frontend/Docker build đạt;
[20 ca Cash/Balance/Reversal](docs/mvp-business-validation-2026-10-30.json) và [12 kịch bản Retail TCP](docs/retail-persistent-mvp-validation-2026-10-30.json) đạt.
Xem [hướng dẫn và bằng chứng](docs/mvp-mock-business-flows.md) cho UI, policy và giới hạn tích hợp ngoài.

- [Kiến trúc, ranh giới module và cây thư mục](docs/architecture.md).
- [Quy tắc bốn nghiệp vụ MVP và các điều kiện tích hợp còn thiếu](docs/mvp-business-rules.md).
- [Cash, Balance và Reversal: cách dùng, API, policy và kiểm thử](docs/mvp-mock-business-flows.md).
- [Roadmap, checklist và nhật ký bằng chứng](docs/project-roadmap.md).
- [POS Retail và TCP lâu dài](docs/retail-persistent.md).
- [Codec NAPAS, quy ước lab và giới hạn](docs/napas-codec.md), [danh mục 49 DE](docs/napas-field-catalog.md).
- [Mapping Retail theo NAPAS Part I/II](docs/retail-message-mapping.md).
- [TCP lab tối giản](docs/retail-tcp-lab.md).
- [Luồng nguồn thẻ và API chuẩn bị thẻ](docs/card-input-flow.md), [bộ dữ liệu test dùng chung](docs/test-data.md).
- [Trạng thái giao dịch](docs/transaction-states.md), [thiết kế database](docs/database-design.md).
- [Hợp đồng OpenAPI](docs/api/openapi.yaml): `x-implementation-status` phân biệt endpoint đã có và dự kiến.
- [Slice 1 ban đầu](docs/slice1-implementation.md): tài liệu lịch sử.

## ISO/TCP bốn nghiệp vụ (30/10/2026)

Profile riêng `ACQ_ISO8583_LAB_V1` hỗ trợ Retail, Cash, Balance và Reversal tới Go; thẻ từ fixture, NO_PIN, không MAC. Migration V12 không tự chuyển binding. Xem [hướng dẫn chạy, mapping và ngoại lệ](docs/iso-business-lab.md). Môi trường nghiệm thu riêng dùng web 18082/Go 12347; script `scripts/start-iso-business-acceptance.ps1` kiểm tra cổng và kích hoạt binding có audit.

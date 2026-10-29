# Hướng dẫn câu lệnh chạy ACQ Simulator

Cập nhật: 29/10/2026. Lệnh dành cho PowerShell trên Windows.
Thư mục dự án trên máy hiện tại: `D:\Cty\payment-simulator`.

Luồng Retail với socket lâu dài, profile `LocalPersistent`/`DockerPersistent` và môi trường
nghiệm thu độc lập trên cổng 18081 được hướng dẫn tại [retail-persistent.md](retail-persistent.md).

## 1. Bảng cổng và địa chỉ

| Thành phần | Địa chỉ/cổng trên máy | Khi nào sử dụng |
|---|---|---|
| Backend Spring Boot | http://127.0.0.1:8080 | API; cũng phục vụ frontend đã build trong Docker/JAR |
| Frontend React qua Vite | http://127.0.0.1:5173 | Khi sửa giao diện và muốn xem thay đổi ngay |
| Frontend preview | http://127.0.0.1:4173 | Xem thử frontend đã build; vẫn cần backend để gọi API |
| PostgreSQL trên máy này | 127.0.0.1:15433 | Kết nối từ Java chạy trực tiếp hoặc công cụ quản lý DB |
| PostgreSQL mặc định của Compose | 127.0.0.1:55433 | Khi .env không có DB_PORT; máy này đã đổi vì Windows chặn cổng cũ |
| PostgreSQL bên trong Docker | db:5432 | Backend container dùng; không đổi thành 15433 |
| Mock Retail TCP Go | 127.0.0.1:12345 | Nhận 0200 và trả 0210 cho bài thử TCP |
| Mock NAPAS Retail v1 | 127.0.0.1:12346 | Profile thẻ từ/VND/NO_PIN, có PAN/track/TID/MID trên wire; hỗ trợ console `-trace` |
| POS nghiệm thu TCP lâu dài | http://127.0.0.1:18081/pos | Compose riêng trong `infra/retail-acceptance.compose.yaml`, database tmpfs với dữ liệu giả |

Cổng 8080 và các cổng PostgreSQL được Compose publish trên địa chỉ loopback 127.0.0.1.
Mock chạy với `-addr 0.0.0.0:12345` để backend trong Docker Desktop có thể kết nối từ container.
Backend Docker đi tới mock bằng `host.docker.internal:12345`.

Các trang của cùng một frontend:

- http://127.0.0.1:8080/pos/retail
- http://127.0.0.1:8080/mobile/retail
- http://127.0.0.1:8080/admin

Khi dùng Vite, thay 8080 bằng 5173. Dùng **http://** vì local hiện chưa cấu hình HTTPS.
Các route POS/Mobile/Admin không phải ba server riêng.

## 2. Chọn cách chạy

| Nhu cầu | Chọn phần | Thành phần cần chạy |
|---|---|---|
| Dùng thử dự án nhanh | Phần 4 | Docker backend + database; frontend nằm trong backend |
| Thử bản tin TCP | Phần 4 rồi phần 5 | Thêm mock Go và chọn binding TCP |
| Sửa frontend | Phần 6 | Backend/database Docker + Vite |
| Sửa backend bằng IDE/Maven | Phần 7 | Chỉ database Docker + Java trực tiếp; frontend có thể dùng Vite |

Không chạy backend Docker và backend Java trực tiếp cùng lúc trên cổng 8080.
Không cần mở Vite nếu chỉ sử dụng giao diện đã đóng gói tại 8080.

## 3. Chuẩn bị lần đầu

### Công cụ cần có

- Chạy Docker: Docker Desktop đã mở, engine đang hoạt động.
- Chạy frontend trực tiếp: Node.js theo frontend/package.json (>= 22.12), npm.
- Chạy backend trực tiếp: JDK 21, Maven.
- Chạy mock TCP: Go theo tools/retail-tcp-mock/go.mod (hiện khai báo 1.27.0).

```powershell
# Kiểm tra công cụ; chỉ cần kiểm tra những công cụ dùng trong cách chạy bạn chọn.
docker --version
docker compose version
node --version
npm --version
java -version
mvn -version
go version
```

### Tạo .env nếu chưa có

```powershell
cd D:\Cty\payment-simulator
# Giữ file cấu hình đang có; chỉ tạo từ mẫu khi chưa tồn tại.
if (-not (Test-Path -LiteralPath .env)) {
    Copy-Item -LiteralPath .env.example -Destination .env
}
```

Mở .env trong editor và đặt giá trị riêng cho:

- `DB_PASSWORD`: mật khẩu PostgreSQL.
- `ACQ_JWT_SECRET`: chuỗi ít nhất 32 byte.
- `ACQ_BOOTSTRAP_PASSWORD`: 8–20 ký tự ASCII, có chữ hoa, chữ số, ký tự đặc biệt; không có khoảng trắng.
- `DB_PORT=15433`: cấu hình local trên máy này. Nếu không đặt, Compose dùng 55433.

Không commit .env. Đăng nhập bằng admin hoặc tester với mật khẩu bootstrap đã khởi tạo.
Đổi ACQ_BOOTSTRAP_PASSWORD không tự đổi mật khẩu tài khoản đã có trong database.

## 4. Cách A — Chạy toàn bộ bằng Docker

Mở Docker Desktop trước. Tất cả lệnh phần này chạy từ thư mục dự án:

```powershell
cd D:\Cty\payment-simulator
# Build frontend, đóng gói backend và khởi động database cùng backend ở chế độ nền.
docker compose --env-file .env -f infra/compose.yaml up -d --build
```

Lần đầu có thể lâu vì tải image/thư viện. Khi đã build và code không thay đổi:

```powershell
cd D:\Cty\payment-simulator
docker compose --env-file .env -f infra/compose.yaml up -d
```

Kiểm tra trạng thái và theo dõi log:

```powershell
cd D:\Cty\payment-simulator
docker compose --env-file .env -f infra/compose.yaml ps
docker compose --env-file .env -f infra/compose.yaml logs -f --tail 80 backend
```

Chờ log báo backend đã khởi động, rồi mở http://127.0.0.1:8080/pos/retail.
Nhấn Ctrl+C chỉ dừng việc xem log; container chạy nền vẫn hoạt động.
Flyway tự áp dụng migration khi backend khởi động; không chạy lại SQL migration bằng tay.

Sau khi sửa frontend/backend hoặc Dockerfile:

```powershell
cd D:\Cty\payment-simulator
docker compose --env-file .env -f infra/compose.yaml up -d --build backend
```

Chỉ khởi động lại backend hiện có, không build code mới:

```powershell
cd D:\Cty\payment-simulator
docker compose --env-file .env -f infra/compose.yaml restart backend
```

Dừng backend và database, giữ volume dữ liệu:

```powershell
cd D:\Cty\payment-simulator
docker compose --env-file .env -f infra/compose.yaml down
```

## 5. Thêm mock TCP để thử Retail

### Cửa sổ PowerShell 1 — chạy mock, giữ cửa sổ mở

```powershell
cd D:\Cty\payment-simulator\tools\retail-tcp-mock
go run . -addr 0.0.0.0:12345
```

Kết quả mong đợi: `Retail TCP LAB đang nghe tại 0.0.0.0:12345`.
Đây là **cửa sổ mock**: nơi xem log RX/TX khi tạo giao dịch trên web.

### Cửa sổ PowerShell 2 — chọn TCP cho backend Docker

Sau khi backend đã khởi động và migration đã chạy:

```powershell
cd D:\Cty\payment-simulator
.\scripts\set-retail-transport.ps1 -Mode DockerTcp
```

Tạo Retail mới ở 8080, hoặc ở 5173 nếu đang dùng Vite. Cửa sổ mock sẽ in:

```text
RX 0200 STAN=... RRN=...
TX 0210 STAN=... RRN=... DE39=00
```

Trên web kiểm tra `RESPONSE_RECEIVED / APPROVED`, responseCode `00`,
connector `ISO8583_TCP_LAB`.

Nếu backend chạy Java trực tiếp, chọn:

```powershell
cd D:\Cty\payment-simulator
.\scripts\set-retail-transport.ps1 -Mode LocalTcp
```

Quay về mock trong bộ nhớ, không cần Go server:

```powershell
cd D:\Cty\payment-simulator
.\scripts\set-retail-transport.ps1 -Mode MockJson
```

Đổi binding chỉ ảnh hưởng giao dịch tạo sau đó. Binding lưu trong database, không tự reset khi restart.
Script này sử dụng database Compose và tài khoản admin seed; chưa phải API quản trị.

### Thử từ chối hoặc timeout

Dừng mock bằng Ctrl+C rồi chạy **một** trong hai lệnh:

```powershell
cd D:\Cty\payment-simulator\tools\retail-tcp-mock
# Từ chối giao dịch, DE39=05.
go run . -addr 0.0.0.0:12345 -response-code 05
```

```powershell
cd D:\Cty\payment-simulator\tools\retail-tcp-mock
# Trả lời sau 5 giây, vượt thời gian chờ phản hồi của cấu hình lab.
go run . -addr 0.0.0.0:12345 -delay 5s
```

Chỉ một mock được giữ cổng 12345. Đừng tự gửi lại giao dịch UNKNOWN để thay thế việc tra cứu.
Mock này phục vụ transport lab, chưa phải profile NAPAS đầy đủ hoặc hệ thống chuyển tiền thật.

### Xem từng DE trên console

Cả hai profile đều hỗ trợ `-trace`. Với profile Retail mới, dùng:

```powershell
cd D:\Cty\payment-simulator\tools\retail-tcp-mock
go run . -profile napas-retail-v1 -addr 0.0.0.0:12346 -trace
```

Backend Docker cần binding `DockerNapas` thay cho `DockerTcp`. Xem [hướng dẫn console trace và mở log ở terminal khác](napas-codec.md#xem-message-ngay-trên-console-tcp-mock).
Trace hiển thị RX/TX, MTI, STAN/RRN, độ dài, bitmap và từng DE đã lọc. Không bật cờ thì giữ hành vi log mặc định; log không chứa raw PAN/track/PIN/MAC hoặc raw frame.

## 6. Cách B — Chạy frontend riêng để sửa giao diện

Giữ backend/database chạy bằng Docker theo phần 4. Mở PowerShell mới:

```powershell
cd D:\Cty\payment-simulator\frontend
# Cài theo package-lock: chạy lần đầu hoặc khi dependency thay đổi.
npm ci
# Cố định 5173; báo lỗi nếu cổng đã bận thay vì tự chuyển sang cổng khác.
npm run dev -- --port 5173 --strictPort
```

Mở http://127.0.0.1:5173/pos/retail.
Vite chuyển request /api đến http://127.0.0.1:8080; nó không thay thế backend hay database.
Giữ cửa sổ này mở, Ctrl+C để dừng. Thay đổi mã frontend sẽ được cập nhật ở 5173.
Muốn giao diện tại 8080 nhận code mới thì build lại image theo phần 4.

Nếu backend Java trực tiếp dùng cổng khác, đặt proxy trước khi chạy Vite, ví dụ:

```powershell
cd D:\Cty\payment-simulator\frontend
$env:ACQ_API_TARGET = "http://127.0.0.1:8081"
npm run dev -- --port 5173 --strictPort
```

Đây chỉ là đổi đích API của Vite, không tự đổi cổng backend.

### Build và xem thử bản build

```powershell
cd D:\Cty\payment-simulator\frontend
npm run build
npm run preview -- --port 4173 --strictPort
```

Mở http://127.0.0.1:4173. Build tạo thư mục dist; preview chỉ phục vụ bản frontend đã build.
Khi thử đầy đủ luồng API, ưu tiên cách Docker tại 8080 hoặc dev Vite tại 5173 đã mô tả ở trên.
Các origin 8080/5173/4173 có localStorage riêng; localhost và 127.0.0.1 cũng khác origin.
Chọn một địa chỉ nhất quán để theo dõi yêu cầu đã lưu.

## 7. Cách C — Chạy backend Java trực tiếp

### Bước 1 — chỉ giữ database Docker

```powershell
cd D:\Cty\payment-simulator
# Tránh backend Docker chiếm cổng 8080 khi Java chạy trực tiếp.
docker compose --env-file .env -f infra/compose.yaml stop backend
docker compose --env-file .env -f infra/compose.yaml up -d db
```

### Bước 2 — cấu hình và chạy Maven trong cửa sổ khác

Compose đọc .env, nhưng `mvn spring-boot:run` không tự đọc file .env của dự án.
Đặt các biến trong chính cửa sổ PowerShell chạy Maven, thay nội dung trong dấu <> bằng giá trị của bạn:

```powershell
cd D:\Cty\payment-simulator\backend
$env:DB_URL = "jdbc:postgresql://127.0.0.1:15433/acq_simulator"
$env:DB_USER = "acq"
$env:DB_PASSWORD = "<DB_PASSWORD trong .env>"
$env:ACQ_JWT_SECRET = "<ACQ_JWT_SECRET trong .env>"
$env:ACQ_BOOTSTRAP_PASSWORD = "<mật khẩu bootstrap đã cấu hình>"
$env:PORT = "8080"
mvn spring-boot:run
```

Giữ cửa sổ mở. API chạy ở http://127.0.0.1:8080/api/v1.
Nếu .env dùng DB_PORT khác 15433, sửa DB_URL tương ứng.
Để phát triển UI, mở Vite ở cửa sổ khác theo phần 6.

### Đóng gói frontend vào JAR chạy trực tiếp

Đặt biến DB/JWT như bước trên, sau đó:

```powershell
cd D:\Cty\payment-simulator\frontend
npm ci
npm run build
cd D:\Cty\payment-simulator\backend
# Chỉ đóng gói; chạy kiểm thử riêng ở phần 8.
mvn -DskipTests package
java -jar target/acq-simulator-0.1.0-SNAPSHOT.jar
```

Frontend build được đưa vào static của JAR; mở UI tại 8080.
Nếu đã xóa frontend/dist sau khi dọn file, chạy npm run build để tạo lại trước khi đóng gói.
Ctrl+C dừng Java/Maven. Khi quay lại Docker, dừng Java rồi chạy lại phần 4.

## 8. Kiểm thử

Các lệnh test không khởi động một giao diện web mới.

```powershell
cd D:\Cty\payment-simulator\frontend
npm test
```

```powershell
cd D:\Cty\payment-simulator\backend
# Cần Docker Desktop cho PostgreSQL Testcontainers; không dùng database demo.
mvn test
```

```powershell
cd D:\Cty\payment-simulator\tools\retail-tcp-mock
go test ./...
```

Go có test golden vectors Java–Go và console trace, gồm redaction, bitmap, lỗi I/O, kết nối đồng thời và hai giao dịch TCP liên tiếp.
Nếu máy thiếu bộ nhớ, chạy các bộ test lần lượt. Tham khảo cấu hình JVM/Node nhẹ trong [architecture.md](architecture.md).

## 9. Kiểm tra lỗi thường gặp

### Không mở được giao diện

```powershell
cd D:\Cty\payment-simulator
docker compose --env-file .env -f infra/compose.yaml ps -a
docker compose --env-file .env -f infra/compose.yaml logs --tail 80 backend
Test-NetConnection 127.0.0.1 -Port 8080
```

Kiểm tra địa chỉ bắt đầu bằng http://. Sau khi cập nhật bản build, dùng Ctrl+F5 để tải lại giao diện.
Giao diện 5173 cần cửa sổ Vite còn mở; 8080 cần backend còn chạy.

### Cổng đang được sử dụng

```powershell
Get-NetTCPConnection -LocalPort 8080,5173,12345 -State Listen -ErrorAction SilentlyContinue |
    Select-Object LocalAddress,LocalPort,OwningProcess
```

OwningProcess là PID tiến trình giữ cổng. Kiểm tra đúng cửa sổ đang chạy rồi dùng Ctrl+C;
không cần khởi động thêm một mock/backend thứ hai.

### Kiểm tra TCP

```powershell
Test-NetConnection 127.0.0.1 -Port 12345
```

TcpTestSucceeded=True chỉ chứng minh kết nối cổng được. Để chứng minh giao dịch đi qua TCP,
phải có log RX 0200 / TX 0210 ở mock và kết quả tương ứng ở backend.
Lệnh thử cổng có thể tạo log EOF ở mock vì nó mở rồi đóng socket mà không gửi bản tin.

### Database không mở được cổng 55433

Máy này đã đặt DB_PORT=15433 trong .env. Sau khi đổi DB_PORT, chạy lại Compose.
Java chạy trực tiếp cũng phải đổi DB_URL; backend Docker vẫn dùng db:5432.

### Form bị khóa bởi yêu cầu đã lưu

Tra cứu yêu cầu. Khi chưa có execution và backend chưa tìm thấy, dùng **Khép yêu cầu và mở form**.
Khi đã có kết quả, chọn **Tạo giao dịch mới**. Không xóa localStorage để coi giao dịch cũ là chưa gửi.

## 10. Thứ tự dễ nhớ

**Dùng thử thông thường:** Docker Desktop → Compose → mở web 8080.

**Dùng thử TCP:** Docker Desktop → mock Go 12345 → Compose → chọn DockerTcp → tạo Retail trên web.

**Sửa frontend:** Compose → Vite 5173 → sửa code trong frontend/src.

**Sửa backend:** chỉ database Docker → Java 8080 → Vite 5173 nếu cần UI → chọn LocalTcp nếu thử TCP.

Xem thêm: [kiến trúc](architecture.md), [kế hoạch từng bước](project-roadmap.md), [chi tiết TCP lab](retail-tcp-lab.md).

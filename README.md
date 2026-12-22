# Payment Simulator — Web POS và ACQ Server v2

Hệ thống mô phỏng giao dịch thẻ phục vụ học tập, trình diễn và kiểm thử tích hợp. Người dùng thao tác trên Web POS; máy chủ ACQ (Acquirer Server) tiếp nhận yêu cầu, lưu giao dịch, chuyển đổi sang bản tin ISO 8583 và trao đổi qua TCP với NAPAS Simulator. Kết quả và diễn biến xử lý được cập nhật về trình duyệt qua WebSocket.

Phiên bản hiện hành nằm trong [`payment-simulator-v2/`](payment-simulator-v2/). Thư mục `payment-simulator/` của phiên bản cũ đã được thay thế trên nhánh `main`.

## Repo này dùng để làm gì?

Repo cung cấp giao diện và máy chủ để theo dõi một giao dịch từ lúc gửi yêu cầu đến khi nhận phản hồi, bao gồm các tình huống hết thời gian chờ, phản hồi đến muộn hoặc mất kết nối. Lịch sử lưu cả dữ liệu đầu vào tại thời điểm giao dịch, sự kiện xử lý và các trường ISO đã che dữ liệu nhạy cảm để hỗ trợ đối chiếu.

Phạm vi sử dụng là môi trường mô phỏng với dữ liệu thử. NAPAS Simulator và hệ thống phát hành ISS/WAY4 là các hệ thống bên ngoài cần được cung cấp riêng; Docker Compose trong repo chỉ khởi động Web, ACQ và PostgreSQL.

## Chức năng và phạm vi hiện tại

| Nhóm | Nội dung |
|---|---|
| Web POS | Khởi tạo thanh toán hàng hóa (Retail/Purchase) và vấn tin số dư (Balance Inquiry) bằng thiết bị, thẻ thử trong danh mục |
| Theo dõi giao dịch | Danh sách, bộ lọc, chi tiết, tiến trình truyền nhận, kết quả nghiệp vụ, nhật ký ISO và sự kiện; cập nhật qua WebSocket |
| Quản trị | Quản lý TESTER, đơn vị chấp nhận thẻ (merchant), thiết bị POS, thẻ thử; điều khiển và theo dõi kết nối NAPAS |
| Rà soát | Ghi nhận thao tác rà soát giao dịch; không dùng thao tác này để thay kết quả tài chính |
| Reversal | Có API và giao diện yêu cầu đảo giao dịch; việc cho phép thực hiện phụ thuộc policy đã xác minh với peer, hiện vẫn bị chặn khi thiếu policy |
| ATM | Có mã nguồn Cash, Balance và Mini Statement, nhưng giao diện ATM đang tắt bằng `ATM_ENABLED = false`; chưa thuộc luồng sử dụng mặc định |
| Giao diện | Tiếng Việt/Anh, chế độ sáng/tối |

Hai vai trò sử dụng:

- **ADMIN:** quản lý tài khoản, danh mục và kết nối NAPAS; tra cứu giao dịch trên toàn hệ thống.
- **TESTER:** thực hiện nghiệp vụ bằng danh mục được cấp và tra cứu giao dịch do mình tạo.

Phân quyền được kiểm tra ở backend. Khi khởi tạo, hệ thống tạo tài khoản `Admin` và `Tester`, chưa tự tạo merchant, thiết bị hoặc thẻ thử.

## Kiến trúc và luồng xử lý

```mermaid
flowchart LR
    User[Người dùng] --> Web[Web POS · React / Nginx]
    Web <-->|HTTP JSON / WebSocket| ACQ[ACQ Server · Spring Boot]
    ACQ <--> DB[(PostgreSQL v2)]
    ACQ <-->|ISO 8583 / TCP| NAPAS[NAPAS Simulator bên ngoài]
    NAPAS <--> ISS[ISS / WAY4 trong môi trường tích hợp]
```

1. Người dùng chọn thiết bị, thẻ thử và nghiệp vụ, sau đó xác nhận yêu cầu.
2. ACQ kiểm tra quyền và dữ liệu, ghi nhận lệnh với khóa chống trùng (idempotency key), lưu giao dịch trước khi gửi qua mạng.
3. Worker đóng gói bản tin ISO 8583, gửi qua kết nối NAPAS đã ở trạng thái `READY` và đối sánh phản hồi theo ngữ cảnh giao dịch.
4. Backend lưu kết quả và nhật ký; WebSocket thông báo cập nhật để giao diện đọc trạng thái mới nhất. Khi tải lại trang, giao diện tra cứu giao dịch thay vì tự gửi lại lệnh tài chính.

Trạng thái truyền nhận được tách khỏi kết quả nghiệp vụ: kết nối TCP thành công chưa có nghĩa đã `READY`, gửi xong chưa có nghĩa được phê duyệt và timeout chưa có nghĩa bị từ chối. Xác nhận tiếp nhận Reversal cũng chưa chứng minh tài khoản đã được hoàn tiền.

| Thành phần | Công nghệ |
|---|---|
| Frontend | React 19, React Router 7, Vite, WebSocket |
| Backend | Java 21, Spring Boot 3.5, Spring Security, Spring Data JPA |
| Dữ liệu | PostgreSQL 17, Flyway; 13 bảng nghiệp vụ |
| Triển khai | Docker Compose, Nginx; HTTP hoặc HTTPS cùng origin cho Web/API/WebSocket |
| Kiểm thử | JUnit, Spring Boot Test, PostgreSQL Testcontainers, Vitest, Testing Library, Node Test Runner |

## Cấu trúc repository

```text
payment-simulator-v2/
├── backend/        # ACQ, ISO/TCP, nghiệp vụ, migration và kiểm thử Java
├── frontend/       # Giao diện React và kiểm thử giao diện
├── infra/          # Docker Compose, cấu hình Nginx HTTP/HTTPS
├── scripts/        # Khởi động, kiểm tra ứng dụng, quản lý kết nối/mật khẩu
├── docs/
│   ├── api/        # Hợp đồng OpenAPI
│   ├── baocao/     # Báo cáo đề tài và tài liệu minh họa
│   └── plans/      # Kế hoạch, tiến độ và các giới hạn tích hợp
├── .env.example    # Danh sách biến cấu hình; không chứa secret thực
└── README.md       # Hướng dẫn vận hành chi tiết
NAPAS SPECIFICATION/ # Tài liệu đặc tả tham khảo
```

## Chạy ứng dụng

### Chuẩn bị

- Java 21 và Maven 3.9; đặt `JAVA_HOME` trỏ tới JDK 21.
- Node.js từ 22.12 và npm.
- PowerShell 7 để chạy script khởi động.
- Docker Desktop ở chế độ Linux containers và Docker Compose v2 hỗ trợ thẻ YAML `!override` khi chạy HTTP.
- OpenSSL nếu khởi tạo chứng chỉ HTTPS tự ký.

Các lệnh sau chạy trong PowerShell, với `git`, `mvn`, `npm` và `docker` có trong `PATH`:

```powershell
git clone https://github.com/Thws21/payment-simulator.git
cd payment-simulator/payment-simulator-v2
```

Nếu đã clone repo, mở terminal tại thư mục `payment-simulator-v2/` hiện có.

### Khởi động HTTP để thử trên máy local

```powershell
./scripts/start-app.ps1 -Initialize -Protocol http
```

Script tạo `.env` nếu chưa có, sinh mật khẩu và khóa riêng, build backend/frontend, build image rồi khởi động ba dịch vụ. Script build dùng `-DskipTests`; bước này không thay thế chạy bộ kiểm thử.

Mở [http://localhost:8084](http://localhost:8084). Tài khoản mặc định là `Admin` và `Tester` (phân biệt hoa/thường); đọc mật khẩu tương ứng trong file `.env` local. `.env` và `.runtime/` đã được Git ignore.

HTTP mặc định bind `0.0.0.0`; nếu chỉ dùng trên máy local, khởi tạo cấu hình trước rồi đổi `V2_HTTP_BIND=127.0.0.1` trong `.env`:

```powershell
./scripts/start-app.ps1 -Initialize -ConfigureOnly -Protocol http
# Sửa V2_HTTP_BIND trong .env, sau đó khởi động:
./scripts/start-app.ps1 -Protocol http
```

Chế độ HTTP dành cho mạng kiểm thử được kiểm soát. Để chạy HTTPS với chứng chỉ local, dùng `./scripts/start-app.ps1 -Initialize -Protocol https` rồi truy cập `https://localhost:8443`. Xem [hướng dẫn vận hành](payment-simulator-v2/README.md) về chứng chỉ, truy cập LAN và chuyển giao thức.

### Sử dụng lần đầu

1. Đăng nhập bằng **ADMIN**, tạo hoặc nhập danh mục merchant, thiết bị POS và thẻ thử được cấp cho môi trường tích hợp. Lúc mới chạy, danh mục và lịch sử để trống.
2. Cấu hình `V2_NAPAS_HOST`, `V2_NAPAS_PORT`, `V2_ISO_ACQUIRER_ID` trong `.env`, rồi chạy lại script khởi động để áp dụng. Nếu peer chạy trên Windows host, dùng địa chỉ truy cập được từ container, ví dụ `host.docker.internal`.
3. Vào trang quản trị **NAPAS**, thực hiện kết nối và chờ trạng thái `READY` sau sign-on. Mặc định `V2_NAPAS_AUTO_CONNECT=false`.
4. Đăng nhập **TESTER**, vào **POS**, chọn Thanh toán hoặc Vấn tin số dư, chọn thiết bị/thẻ thử và xác nhận.
5. Theo dõi trang chi tiết hoặc mở **Lịch sử giao dịch** để xem kết quả, sự kiện và bản tin ISO đã che dữ liệu nhạy cảm.

Không cần peer để mở Web, đăng nhập và quản trị danh mục. Giao dịch toàn tuyến cần NAPAS Simulator đang hoạt động, cấu hình đúng và dữ liệu thử khớp với phía phát hành.

### Kiểm tra và dừng ứng dụng

Trong thư mục `payment-simulator-v2/`:

```powershell
node scripts/verify-app.mjs http://localhost:8084
docker compose --project-name acq-v2 --env-file .env -f infra/compose.v2.yaml -f infra/compose.http.yaml ps
docker compose --project-name acq-v2 --env-file .env -f infra/compose.v2.yaml -f infra/compose.http.yaml stop
```

`verify-app.mjs` kiểm tra Web/API/phiên/phân quyền/WebSocket, không tạo giao dịch tài chính và không chứng minh tích hợp Issuer đã đạt. PostgreSQL dùng volume riêng của project `acq-v2`; lệnh `stop` giữ dữ liệu. Không dùng `down -v` nếu muốn giữ lịch sử và danh mục.

## Kiểm thử mã nguồn

Chạy từ `payment-simulator-v2/`; kiểm thử backend cần Docker để tạo PostgreSQL Testcontainers tạm:

```powershell
$v2Root = (Get-Location).Path.Replace('\', '/')
mvn -f backend/pom.xml "-Dv2.build.directory=$v2Root/backend/target/cli" clean verify
npm --prefix frontend ci
npm --prefix frontend test
npm --prefix frontend run build
node --test scripts/napas-connection.test.mjs scripts/start-app.test.mjs scripts/compose-protocol.test.mjs scripts/reset-admin-password.test.mjs
```

Các kiểm thử tự động dùng fixture và peer thử nghiệm. Kết quả local không thay thế nghiệm thu với NAPAS/Issuer của môi trường tích hợp.

## Giới hạn cần biết

- Profile hiện tại phục vụ VND, thẻ từ, NO_PIN/no-MAC trong lab; chưa bao gồm EMV/chip, xử lý PIN, HSM hay quyết toán.
- ATM chưa được mở trên giao diện. Reversal vẫn phụ thuộc policy và vector peer được xác nhận; không coi việc có API/UI là đã hỗ trợ hoàn tiền toàn tuyến.
- Các điều kiện nghiệm thu về Reversal, dữ liệu thẻ đã dùng, Mini Statement rỗng, mã phản hồi và catalog được duyệt còn được theo dõi tại [kế hoạch v2](payment-simulator-v2/docs/plans/2026-12-10-acq-web-pos-atm-v2-plan.md).
- Phiên đăng nhập lưu trong bộ nhớ backend; khởi động lại backend cần đăng nhập lại.

## Tài liệu

- [Hướng dẫn vận hành v2](payment-simulator-v2/README.md): cấu hình HTTP/HTTPS/LAN, tài khoản, catalog và điều khiển kết nối.
- [Báo cáo đề tài Web POS và ACQ](payment-simulator-v2/docs/baocao/Bao-cao-de-tai-Web-POS-ACQ-v2.docx): bối cảnh, kiến trúc, thiết kế và phương pháp kiểm thử.
- [OpenAPI v2](payment-simulator-v2/docs/api/openapi.yaml): hợp đồng API.
- [Cơ sở dữ liệu](payment-simulator-v2/docs/database-documentation.md) và [DBML](payment-simulator-v2/docs/database.dbml): cấu trúc và quan hệ dữ liệu.
- [Đặc tả NAPAS tham khảo](NAPAS%20SPECIFICATION/).

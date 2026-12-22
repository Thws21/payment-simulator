# Vận hành Payment Simulator v2

Tài liệu này hướng dẫn cấu hình, khởi động và quản trị phiên bản v2. Xem [README ở gốc repo](../README.md) để tìm hiểu mục đích, chức năng, kiến trúc và quy trình sử dụng lần đầu.

Web POS và ACQ Server nằm riêng trong thư mục này, dùng PostgreSQL v2 độc lập. Compose không khởi động NAPAS Simulator hoặc ISS/WAY4; các peer này cần được cung cấp riêng. Giao diện ATM hiện bị tắt (`ATM_ENABLED = false`), còn Reversal phụ thuộc policy tích hợp đã xác minh. Tiến độ và giới hạn ở [kế hoạch](docs/plans/2026-12-10-acq-web-pos-atm-v2-plan.md); hợp đồng API ở [OpenAPI](docs/api/openapi.yaml).

Các lệnh bên dưới chạy từ thư mục `payment-simulator-v2/`. Dùng PowerShell 7, Java 21, Maven 3.9, Node.js >=22.12, npm và Docker Desktop Linux containers. Docker Compose v2 cần hỗ trợ `!override` để chạy cấu hình HTTP. Khi Java/Maven/npm chưa có trong `PATH`, cấu hình `JAVA_HOME` hoặc truyền đường dẫn công cụ qua các tham số script.

## Khởi động độc lập

### Chế độ HTTP để kiểm thử LAN

HTTP và HTTPS chạy luân phiên dưới cùng project `acq-v2`, dùng chung DB/volume v2. Không tạo project Compose thứ hai khi đổi giao thức. Chế độ HTTP dùng file override `infra/compose.http.yaml`; cấu hình HTTPS gốc giữ nguyên.

Các biến HTTP riêng trong `.env`:

```dotenv
V2_HTTP_BIND=0.0.0.0
V2_HTTP_PORT=8084
V2_HTTP_ALLOWED_ORIGINS=http://localhost:8084,http://127.0.0.1:8084
```

Nếu chỉ dùng trên máy local, đổi `V2_HTTP_BIND=127.0.0.1`. Khi mở qua LAN, giữ bind phù hợp và thêm `http://<IP-LAN-máy-chủ>:8084` vào `V2_HTTP_ALLOWED_ORIGINS`. Các biến `V2_WEB_BIND`, `V2_WEB_PORT`, `V2_WS_ALLOWED_ORIGINS` vẫn dành cho HTTPS, không cần đổi qua lại bằng tay. Origin phải khớp giao thức/IP hoặc hostname/cổng, không có path hoặc dấu `/` cuối.

Lần đầu chạy HTTP, không cần OpenSSL:

```powershell
./scripts/start-app.ps1 -Initialize -Protocol http
node scripts/verify-app.mjs http://localhost:8084
```

Khi artifact đã build, chuyển sang HTTP:

```powershell
./scripts/start-app.ps1 -Protocol http -SkipBuild
node scripts/verify-app.mjs http://localhost:8084
```

Truy cập từ máy khác qua `http://<IP-LAN-máy-chủ>:8084` sau khi đã thêm origin tương ứng. WebSocket tự dùng `ws://`. Trên bản cài mới, `-Initialize -ConfigureOnly -Protocol http` chỉ tạo cấu hình, cho phép sửa `.env` trước khi build/chạy. Bỏ `-SkipBuild` khi cần build lại source.

HTTP dùng cookie `ACQV2HTTPSESSION`, vẫn HttpOnly nhưng không Secure; HTTPS giữ cookie `ACQV2SESSION` với Secure=true. Hai tên khác nhau tránh xung đột với cookie HTTPS cũ. UUID chống trùng dùng `crypto.getRandomValues()` nếu `randomUUID()` không có trên HTTP LAN. Không dùng Math.random hoặc tự gửi lại giao dịch. HTTP không mã hóa kênh truyền, chỉ dùng trong mạng kiểm thử được kiểm soát.

Nếu máy khác không kết nối được, kiểm tra địa chỉ bind, danh sách origin và firewall máy chủ. Từ máy khách có thể kiểm tra cổng bằng lệnh sau, thay địa chỉ giữ chỗ bằng IP máy chủ:

```powershell
Test-NetConnection -ComputerName '<IP-LAN-máy-chủ>' -Port 8084
```

Nếu cần mở firewall, chỉ cho phép cổng HTTP trên interface/subnet kiểm thử phù hợp. HTTP không yêu cầu chứng chỉ.

Đổi về HTTPS:

```powershell
./scripts/start-app.ps1 -Protocol https -SkipBuild
node scripts/verify-app.mjs
```

HTTPS lại dùng cấu hình `V2_WEB_*`, TLS và Secure cookie. Nếu khởi tạo HTTP trước và chưa có chứng chỉ, lần chuyển HTTPS đầu tiên thêm `-Initialize -OpenSsl <đường-dẫn-openssl>` hoặc cung cấp chứng chỉ/key trong `.runtime/tls`. Đổi giao thức làm backend khởi động lại nên cần đăng nhập lại; dữ liệu và danh mục v2 vẫn giữ. Nếu chạy Compose trực tiếp, HTTP cần cả hai `-f infra/compose.v2.yaml -f infra/compose.http.yaml`, HTTPS chỉ dùng file đầu. Không dùng `down -v` để chuyển chế độ.

### Khởi tạo HTTPS

`openssl` chỉ cần cho lần tạo chứng chỉ HTTPS local đầu tiên; có thể truyền đường dẫn bản OpenSSL của Git for Windows. Khi các công cụ đã có trong `PATH`:

```powershell
./scripts/start-app.ps1 -Initialize -Protocol https
```

Nếu công cụ nằm ngoài `PATH`, truyền `-Maven <đường-dẫn-mvn.cmd>`, `-Npm <đường-dẫn-npm.cmd>` hoặc `-OpenSsl <đường-dẫn-openssl.exe>`; đặt `JAVA_HOME` theo JDK 21 đã cài.

Script sinh `.env` riêng với mật khẩu ADMIN/TESTER, mật khẩu DB, khóa mã hóa thẻ và management secret ngẫu nhiên. Không in chúng ra terminal và không thay file đã có. Xem thông tin đăng nhập trong `.env` local đã Git ignore. Tên tài khoản mặc định là `Admin` và `Tester`, phân biệt hoa/thường. Tester ban đầu được tạo bằng service quản trị, có `created_by` trỏ ADMIN. Seed chạy lại giữ mật khẩu, auth_version, khóa/mở khóa và các sửa đổi hiện hữu.

`-ConfigureOnly` chỉ chuẩn bị cấu hình/chứng chỉ, chưa build hoặc chạy container. `-BuildOnly` build image nhưng chưa chạy. `-SkipBuild` dùng JAR và frontend `dist` đã build; vẫn dựng image từ các artifact đó. Backend JAR luôn lấy từ `backend/target/cli` để tách khỏi output IDE. Bước build trong script bỏ qua Java tests; chạy bộ kiểm thử riêng theo mục cuối tài liệu.

Compose project cố định `acq-v2` gồm:

| Thành phần | Phạm vi |
|---|---|
| Web | `https://localhost:8443`, mặc định chỉ bind loopback |
| ACQ | Chỉ trong Docker network; không publish API port |
| PostgreSQL 17 | DB `acq_simulator_v2`, volume `acq-v2_postgres_data`; không publish DB port |
| Management | `http://127.0.0.1:18082`, secret riêng; không đi qua Web proxy |

Chứng chỉ tự ký trong `.runtime/tls` phục vụ local; trình duyệt cần tin cậy chứng chỉ này trước khi kiểm tra. Không coi chứng chỉ local là TLS được cấp cho triển khai công khai. Khi mở cho máy khác, cấu hình địa chỉ bind/port, chứng chỉ hợp lệ với hostname và `V2_WS_ALLOWED_ORIGINS` đúng origin HTTPS. Cookie triển khai luôn `Secure`/`HttpOnly`; `/api` và `/ws` cùng origin. API lỗi không bị SPA fallback nuốt; đường `/internal` không được proxy.

```powershell
docker compose --project-name acq-v2 --env-file .env -f infra/compose.v2.yaml ps
node scripts/verify-app.mjs
```

`verify-app.mjs` tin cậy đúng chứng chỉ local v2, kiểm tra HTTPS/SPA/API/cookie/CSRF/quyền/tách phiên/WebSocket và Origin; chỉ đăng nhập, tra cứu, đăng xuất, không tạo giao dịch hay sửa danh mục. Không in password/cookie/token. Khi dừng v2 dùng cùng project/file và `stop`; không cần xóa volume để cập nhật. Không dùng `down -v` hoặc reset DB để nghiệm thu lại.

## Đổi hoặc khôi phục mật khẩu ADMIN

ADMIN chọn **Đổi mật khẩu** trong menu quản trị, nhập mật khẩu hiện tại, mật khẩu mới và xác nhận. Mật khẩu gồm 8–128 ký tự ASCII, không khoảng trắng/Unicode. Đổi thành công kết thúc mọi phiên ADMIN và WebSocket tương ứng; đăng nhập lại bằng mật khẩu mới. Phiên TESTER giữ nguyên.

`V2_ADMIN_PASSWORD` trong `.env` dùng khởi tạo lần đầu và khôi phục có chủ đích trên server. Sửa `.env` hoặc khởi động lại ACQ bình thường không ghi đè mật khẩu đã đổi; giá trị này không phải mật khẩu đăng nhập dự phòng trên Web.

Khi quên mật khẩu, tại máy chủ chạy PowerShell (hỗ trợ 5.1), trong thư mục v2:

```powershell
.\scripts\reset-admin-password.ps1
```

Script đọc trực tiếp `V2_ADMIN_PASSWORD` và `V2_MANAGEMENT_SECRET` từ `.env`, đặt lại mật khẩu cho ADMIN khởi tạo theo `V2_ADMIN_USERNAME` backend đang cấu hình, rồi kết thúc các phiên ADMIN. Có thể sửa `V2_ADMIN_PASSWORD` trước khi chạy; không cần restart Docker nếu chỉ đổi mật khẩu khôi phục trong file. Không đổi username bằng thao tác này. Nếu đổi management secret, phải áp dụng cấu hình mới cho backend trước để secret hai bên khớp.

Cổng quản trị mặc định `http://127.0.0.1:18082`, chỉ publish loopback máy chủ, không mở qua LAN/reverse proxy. Script không in mật khẩu/key và không tự tạo tài khoản, mở khóa hay thay đổi TESTER. Tùy chọn `-EnvFile <path>` và `-BaseUri http://127.0.0.1:<port>` dành cho cấu hình server riêng. Endpoint khôi phục thuộc listener quản trị riêng `POST /internal/v1/admin-password/recover`, yêu cầu management key, cấm Origin/Cookie; không cung cấp qua Web API.

Sau khi đổi mật khẩu Web, `verify-app.mjs` cần mật khẩu đăng nhập hiện tại qua biến môi trường tiến trình `V2_VERIFY_ADMIN_PASSWORD`; không sửa `.env` về mật khẩu Web chỉ để nghiệm thu. Script nghiệm thu không đổi mật khẩu.

## Danh mục và kết nối NAPAS

Mặc định seed tạo hai tài khoản, lịch sử trống. Không tự nhập thẻ/POS/ATM giả vào DB demo hoặc đọc volume cũ. Gate G5 cần danh mục được cấp và xác minh khớp Issuer; khi chưa có, các danh mục để trống và nghiệm thu toàn tuyến chưa đạt.

Để nhập danh mục đã được xác minh, đặt file JSON riêng tại `.runtime/catalog/approved.json`, đặt `V2_DEMO_CATALOG_FILE=/run/acq-catalog/approved.json` trong `.env`, rồi tạo lại backend bằng cùng script. File ngoài Git, tối đa 1 MiB, gồm:

- `merchants`: mảng `{mid,name,mcc,location}`, MID 1–15 ASCII (DE42 được đệm dấu cách bên phải tới 15 ký tự khi gửi ISO), MCC 4 số.
- `terminals`: mảng `{terminalType,name,tid,merchantMid,operatorName,acceptorId,mcc,location}`. POS dùng `merchantMid` trong danh sách merchant, ba trường ATM là null. ATM dùng operator/acceptor/MCC, `merchantMid` là null. TID 8 ASCII, acceptor 15 ASCII, location 1–40 ASCII.
- `cards`: mảng `{name,pan,expiryYymm,track2}`. Dùng bộ dữ liệu thử được cấp; không PIN/chip/DE23. Không sao chép ciphertext từ DB cũ: loader kiểm tra và mã hóa lại bằng khóa v2.

Import nguyên tử qua các service v2: một lỗi rollback cả bootstrap. Sau một lần import thành công, marker trong `events` ngăn import lại ghi đè danh mục đã sửa/ngừng hoạt động; không thêm bảng seed. Điều chỉnh tiếp bằng giao diện quản trị. Marker chỉ chứa số lượng, không payload thẻ. Loader không chứng minh dữ liệu được Issuer chấp nhận thay cho người xác minh G5.

NAPAS mặc định chưa cấu hình và `V2_NAPAS_AUTO_CONNECT=false`, không tự mở TCP hoặc gửi tài chính khi startup. Điền host/port/acquirer ID trong `.env`, khởi động lại backend để áp dụng. Nếu NAPAS chạy trên Windows host, dùng địa chỉ truy cập được từ Docker, ví dụ `host.docker.internal`. ADMIN điều khiển trong trang NAPAS; TCP connected chỉ ready sau sign-on hợp lệ. Thất bại/ngắt không tự reconnect; chờ thao tác mới.

Script server dùng cùng manager, không cần restart Docker khi connect/status/disconnect:

```powershell
./scripts/napas-connection.ps1 status
./scripts/napas-connection.ps1 connect
./scripts/napas-connection.ps1 disconnect
```

Script tự nạp thư viện HTTP cho PowerShell 5.1 và đọc `V2_MANAGEMENT_SECRET` trực tiếp từ `.env` ở gốc project v2, theo vị trí script (không phụ thuộc thư mục terminal). Không cần gán biến môi trường hay chạy `Add-Type` trước. Nếu terminal đang ở `backend`, dùng `..\scripts\napas-connection.ps1 connect`. Có thể chỉ định file khác bằng `-EnvFile <path>`; biến môi trường cùng tên không ghi đè khóa trong file. Khóa được đọc dưới dạng giá trị literal, có thể bọc trong dấu nháy đơn/kép, không chạy hoặc nội suy nội dung file. Script không sửa `.env` và không in khóa quản trị.

## Kiểm chứng và giới hạn nghiệm thu

```powershell
$v2Root = (Get-Location).Path.Replace('\', '/')
mvn -f backend/pom.xml "-Dv2.build.directory=$v2Root/backend/target/cli" clean verify
npm --prefix frontend ci
npm --prefix frontend test
npm --prefix frontend run build
node --test scripts/napas-connection.test.mjs scripts/start-app.test.mjs scripts/compose-protocol.test.mjs scripts/reset-admin-password.test.mjs
docker compose --project-name acq-v2 --env-file .env -f infra/compose.v2.yaml config --quiet
```

Java tests dùng PostgreSQL Testcontainers tạm riêng, không DB demo hoặc DB cũ. Các fixture synthetic trong tests không phải seed Issuer. Kết quả test được đọc trực tiếp terminal, không tạo report/evidence phụ trong source. Docker/artifact và `.env`/`.runtime` đều nằm ngoài nội dung commit.

G1 Reversal vẫn chặn dispatch/policy khi thiếu vector peer/settlement/no-MAC được xác nhận; có API/UI không đồng nghĩa đã hỗ trợ hoàn tiền toàn tuyến. G2 giữ chặn thay payload thẻ đã dùng khi chưa có policy kết thúc reversal; G3 giữ `BLOCKED_EMPTY` khi chưa có vector mini rỗng; G4 mã ngoài applicability xác minh giữ `UNKNOWN`; G5 chưa có catalog được duyệt. Không gọi các gate này PASS bằng kiểm thử local, không tự gửi giao dịch tới Issuer thật để lấp dữ liệu thiếu.

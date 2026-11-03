# Kiến trúc và tổ chức thư mục ACQ Simulator

Quyết định ngày 16/10/2026: backend Spring Boot modular monolith, một Maven project;
frontend React + Vite, một app chia route; mock TCP chạy ở tiến trình riêng.
Kế hoạch theo bước: [project-roadmap.md](project-roadmap.md).

Cập nhật 27/10/2026: [codec NAPAS ASCII v1 và Retail lab](napas-codec.md) thêm định nghĩa 49 DE, framing, bitmap phụ, TLV, validator Purchase và adapter `NapasTcpConnector`. `CardWireSource` chỉ cấp dữ liệu rõ cho adapter protocol; lifecycle lưu context công khai và trace đã lọc. Các adapter mock/TCP lab cũ được giữ để hồi quy.

## 1. Ranh giới hệ thống

Cập nhật 29/10/2026: profile Retail có thể bật TCP lâu dài bằng connection version V10.
`RetailTransport` tách gửi và nhận; một reader/socket tra correlation bền vững qua lifecycle,
kiểm tra HMAC echo và lưu evidence phản hồi muộn/trùng/mâu thuẫn. ACQ theo dõi binding đang active
để mở socket trước giao dịch đầu tiên; reconnect không phát lại request. Xem [cách chạy và giới hạn](retail-persistent.md).

```text
Một frontend React
  /pos/*       /mobile/*       /admin/*
          REST JSON + JWT
                   |
Backend ACQ: auth → validator nghiệp vụ → transaction lifecycle
                                          |
                                    RetailTransport (port)
                                          |
                                  napas adapter/router
                                    /             \
                            MOCK_JSON         codec + TCP
                                               |
                                     Mock Go / môi trường training
Backend ACQ ── JDBC/Flyway ── PostgreSQL
```

Port ở đây là interface Java nội bộ, khác với cổng mạng TCP.
Nó giúp lifecycle không biết adapter đang dùng phản hồi trong bộ nhớ hay socket.
Tên module napas nói về trách nhiệm protocol/transport; đích kết nối thực tế được chọn bằng cấu hình.
Không mặc định mọi triển khai đều kết nối trực tiếp NAPAS; khi có WAY4 training phải chốt lại sơ đồ thực tế.

Hợp đồng tích hợp ngoài hệ thống nằm trong `acq.integration-contract` của `application.yml`, được bind
thành record bất biến `contract.BindingProfile`. `ContractValidator.validateContract(BindingProfile)`
trả `ValidationReport(readiness, issues)`; mỗi issue chỉ có `path` và `code`, không chứa giá trị cấu hình.
`GET /api/v1/admin/integration-contract` dành cho ADMIN còn active, chỉ đọc báo cáo này.
`READY` ở đây chỉ có nghĩa hợp đồng đủ thông tin, không xác nhận socket, sign-on, provider hoặc NAPAS/WAY4 đã kiểm chứng.
Runtime lab vẫn dùng connection version trong DB; hợp đồng này không mở socket hay kích hoạt nghiệp vụ.

Hai chặng bắt buộc: `acqNapas` có local là ACQ; `napasWay4` có local là NAPAS.
Theo đặc tả UC 00, ACQ Client/NAPAS Server là baseline S4 §6.1.1 tr.25–26; WAY4 TS Client/NAPAS Server
hoặc NAPAS Client/WAY4 TS Server phải chốt bằng adapter thực tế. Config chưa điền role, địa chỉ hoặc port khi chưa có xác nhận.
Mỗi chặng cần `logicalPeerId`, `localRole` (CLIENT/SERVER), `localEndpoint`/`remoteEndpoint` (`host`, `port`),
`adapterRef`, `dialectRef`, `networkManagementRef`, `correlationRef`; timeout `connectMillis`, `responseMillis`, `echoMillis`.
Framing phải chốt `lengthEncoding`, `prefixBytes`, `lengthIncludesPrefix`, `lengthIncludesHeader`, `headerHex`,
`charset`, `bitmap`, `maxFrameBytes`. `headerHex: ""` xác nhận không có header; null là chưa biết.
`security` chỉ chứa `transportRef`, `messageProviderRef`, `approvalRef`, không chứa keys/PIN.
Toàn hợp đồng cần `responseCodeMappingRef` (dịch vụ, nguồn RC và ngữ nghĩa reversal ACK), `goldenVectorsRef`
(byte mẫu request/response độc lập theo từng nghiệp vụ, cả hai chặng) và `approvalRef`.
Nguồn baseline: S2 §5 tr.19–20 / bảng nghiệp vụ tr.65–88, S4 §6.1.1 tr.25–26, S5 §4 tr.9–16;
baseline không thay cho dialect/vector/phê duyệt của môi trường được cấp.
Thiếu bất kỳ đầu vào bắt buộc, disabled hoặc endpoint placeholder đều `BLOCKED`; giá trị mẫu lab không chứng minh tích hợp ngoài hệ thống.

| Thành phần | Làm gì | Không giao trách nhiệm này cho nó |
|---|---|---|
| POS/Mobile web | Nhập nghiệp vụ, xác nhận, lưu khóa yêu cầu, tra cứu, hiển thị kết quả | Không build/parse ISO, không tự quyết định approved/reversal |
| Backend ACQ | Xác thực, kiểm tra danh mục, lifecycle, snapshot, gửi/nhận, đối chiếu | Không tự quản lý số dư khách hàng như ISS |
| Mock Go | Bóc frame bằng codec độc lập và tạo phản hồi lab | Không đại diện bằng chứng đạt chuẩn NAPAS |
| Admin web | Gọi API được phép, hiển thị dữ liệu đã lọc | Không truy cập DB trực tiếp hoặc nhận keys/PIN/raw frame nhạy cảm |

## 2. Backend: cây thư mục đang sử dụng

```text
backend/
├── pom.xml
└── src/
    ├── main/
    │   ├── java/vn/acq/simulator/
    │   │   ├── AcqApplication.java
    │   │   ├── auth/
    │   │   │   ├── AuthController.java
    │   │   │   ├── CurrentUserService.java
    │   │   │   └── PasswordPolicy.java
    │   │   ├── transaction/
    │   │   │   ├── api/ExecutionController.java
    │   │   │   ├── port/
    │   │   │   │   ├── SubmissionValidator.java
    │   │   │   │   └── RetailTransport.java
    │   │   │   ├── ExecutionService.java
    │   │   │   ├── ExecutionWorker.java
    │   │   │   ├── ExecutionRepository.java
    │   │   │   ├── ExecutionJournal.java
    │   │   │   ├── ExecutionSnapshotBuilder.java
    │   │   │   └── IdempotencyService.java
    │   │   ├── retail/RetailRequestValidator.java
    │   │   ├── profile/TestProfileController.java
    │   │   ├── terminal/TerminalController.java
    │   │   ├── iso8583/codec/RetailIsoCodec.java
    │   │   ├── napas/
    │   │   │   ├── RetailTransportRouter.java
    │   │   │   ├── connection/RetailTcpConnector.java
    │   │   │   └── mock/MockWay4Connector.java
    │   │   ├── common/
    │   │   │   ├── EnvironmentValidator.java
    │   │   │   ├── config/{SecurityConfig,SpaController}.java
    │   │   │   └── exception/{ApiException,ApiErrors}.java
    │   │   ├── cash/       # CashRequestValidator cho JSON mock
    │   │   ├── balance/    # BalanceRequestValidator, MockBalanceReader
    │   │   ├── reversal/   # ManualMockReversalRules, không tự đổi trạng thái gốc
    │   └── resources/
    │       ├── application.yml
    │       ├── db/migration/
    │       └── static/     # demo cũ trong giai đoạn chuyển đổi
    └── test/java/vn/acq/simulator/
```

Giữ package gốc vn.acq.simulator để Spring scan các module con; không thêm tầng “backend” chỉ để đổi tên.
Không tạo các class Transaction/Repository rỗng cho đủ cây thư mục.
Schema transaction_executions hiện có được giữ; chưa đổi tên bảng thành transactions hoặc tạo bảng reversals trùng chức năng.
ExecutionService giữ phần tiếp nhận/idempotency/đọc, ExecutionWorker giữ cập nhật trạng thái gửi/nhận.
Cập nhật 30/10/2026 (B08): `ExecutionRepository` giữ SQL execution, danh mục phục vụ tiếp nhận/gửi và send attempt;
`ExecutionJournal` giữ message, processing event, timeline và audit append-only;
`ExecutionSnapshotBuilder` dựng snapshot Retail công khai. `ExecutionService` và `ExecutionWorker`
không còn JDBC/SQL trực tiếp; vẫn quyết định lifecycle và giữ `TransactionTemplate` quanh toàn bộ thay đổi.
Journal ghi với propagation MANDATORY trên cùng datasource, không mở transaction độc lập;
rollback không để lại execution/message/event rời nhau. Giữ API JSON và schema V1–V10.

Cập nhật nghiệp vụ MVP 30/10: V11 thêm cấu hình/template/policy JSON mock; `ExecutionService` tiếp nhận cả Cash/Balance,
ghi kết quả Cash và tạo Reversal dưới khóa hàng gốc. `ExecutionWorker` dùng chung claim/attempt/timeout/recovery và
ghi đúng cột businessOutcome/reversalOutcome. Port `ReversalRules` quyết định eligibility; `BalanceResponseReader`
kiểm tra dữ liệu số dư trước khi lifecycle lưu observations cùng response. Tên `RetailTransport` được giữ tương thích,
nhánh MOCK_JSON nhận transactionType từ execution; các profile TCP trước V12 chỉ Retail; profile ACQ_ISO8583_LAB_V1 trong V12 mở rộng cả bốn nghiệp vụ.
Xem [luồng nghiệp vụ và giới hạn](mvp-mock-business-flows.md).

## 3. Quy tắc phụ thuộc

1. auth và common không import handler Retail/Cash/Reversal.
2. transaction chỉ biết các port và dữ liệu chung; không import codec/socket concrete.
3. retail cung cấp SubmissionValidator. Nghiệp vụ mới thêm implementation theo phạm vi hỗ trợ.
4. napas cung cấp RetailTransportRouter và adapter TCP/mock, gọi iso8583 để đóng/giải mã.
5. iso8583 không truy cập DB, JWT, HTTP controller hay sửa trạng thái execution.
6. Các nghiệp vụ không sửa trạng thái của nhau; cập nhật chung phải qua transaction lifecycle.
7. Bản tin, event và cấu hình phiên bản giữ bất biến theo schema; thay đổi binding chỉ áp dụng giao dịch mới.
8. Repository thực hiện SQL có tên theo mục đích; journal nhận dữ liệu đã lọc từ transport, không nhận raw frame. Lifecycle sở hữu transaction và quyết định trạng thái.

POS/Mobile là kênh giao diện. Retail/Cash/Balance/Reversal/Transfer là nghiệp vụ.
Không đặt toàn bộ Part I trong một NapasPart1PosService; một Part có thể mô tả nhiều nghiệp vụ và vai trò.
Nếu sau này kênh có quy tắc riêng, thêm lớp nhận đầu vào kênh rồi gọi handler nghiệp vụ chung.

## 4. Frontend: một app, module theo route

```text
frontend/
├── package.json
├── package-lock.json
├── index.html
├── vite.config.js
└── src/
    ├── main.jsx
    ├── App.jsx
    ├── routes/
    │   ├── pos/
    │   │   ├── pages/{PosHomeScreen,PosTransactionPage}.jsx
    │   │   └── pos.routes.jsx
    │   ├── mobile/
    │   │   ├── pages/{MobileHomeScreen,MobileRetailPage}.jsx
    │   │   └── mobile.routes.jsx
    │   └── admin/
    │       ├── pages/{AdminDashboard,TransactionDetailPage}.jsx
    │       └── admin.routes.jsx
    ├── features/
    │   ├── retail/{RetailWorkbench.jsx,useRetail.js}
    │   └── transaction/{ExecutionHistory,ExecutionDetail}.jsx
    ├── layouts/{PosLayout,MobileLayout,AdminLayout}.jsx
    └── shared/
        ├── auth/SessionContext.jsx
        ├── components/{AppShell,AuthGate}.jsx
        ├── services/{api,pendingSubmission}.js
        ├── constants/execution.js
        ├── utils/format.js
        └── styles/app.css
```

routes chỉ chứa phần gắn với màn hình/kênh. features chứa UI và xử lý client cho nghiệp vụ dùng ở nhiều route.
shared chỉ chứa thứ thật sự dùng chung; không đưa mọi business rule vào shared.
Khi có Numpad/VirtualReceipt/QrCamera thật mới tạo components tương ứng trong module dùng nó.

api.js dùng fetch để giảm số thư viện cần học; không bắt buộc thêm Axios khi chưa có nhu cầu.
Polling là cách theo dõi hiện tại. Chưa tạo websocket.js rỗng.
Không có iso8583Parser.js ở frontend; inspector tương lai nhận JSON đã parse và redacted từ backend.
Nhãn response code có thể hiển thị ở client, nhưng kết luận businessOutcome do backend cung cấp.

| Route | Chức năng hiện tại |
|---|---|
| / | Chuyển tới /pos/retail |
| /pos | Trang vào POS |
| /pos/retail | Form Retail, pending, kết quả, timeline và lịch sử |
| /mobile | Trang vào Mobile web; nêu rõ QR/NFC/IBFT chưa triển khai |
| /mobile/retail | Cùng nghiệp vụ Retail, dùng layout Mobile |
| /admin | ADMIN tra cứu lịch sử |
| /admin/executions/:id | ADMIN xem snapshot và timeline của execution |

Giao diện Mobile hiện là web responsive, chưa phải ứng dụng Android/iOS.
Frontend guard chỉ giúp điều hướng; quyền thật luôn kiểm tra ở backend.

## 5. Luồng tạo Retail và phục hồi

1. Đăng nhập lấy token trong bộ nhớ.
2. Chọn profile/POS, nhập số tiền, xem lại rồi xác nhận.
3. Lưu body và Idempotency-Key theo user trước POST.
4. Backend validate/canonicalize, khóa theo user+key, kiểm tra closed key, ghi execution ACCEPTED.
5. Worker claim, lưu send_attempt/outbound intent và commit trước I/O.
6. Adapter gửi hoặc mô phỏng; phản hồi TCP phải khớp correlation.
7. Lifecycle ghi kết quả/timeline; frontend chỉ đọc để cập nhật.
8. Có executionId: tiếp tục GET; chưa có ID: resolve chỉ đọc.
9. Resolve 404: giữ pending. Khép khóa bằng API riêng rồi mới mở form.
10. Nếu execution đã có, close-submission trả execution đó, không hủy giao dịch.
11. Mã 410 SUBMISSION_CLOSED xác nhận khóa đã được chặn; frontend bỏ pending cục bộ.

POS và Mobile dùng cùng định dạng localStorage `acq-retail-pending:<userId>`, bao gồm dữ liệu lưu từ demo cũ.
Đổi route không tự POST và không sinh khóa mới.
Không mở tự động retry hoặc reversal trong lần đổi cấu trúc.

## 6. Những điểm trong đề xuất cần kiểm chứng

| Đề xuất | Quyết định |
|---|---|
| Balance luôn là 0100 | Chưa dùng giả định này; xác định theo bảng nghiệp vụ/profile trong Part I/II |
| Gán DE22 theo nhãn Chip/Contactless/QR | Phải đối chiếu đúng entry mode/PIN capability trong tài liệu, không copy ví dụ chưa xác minh |
| IBFT dùng 40xxxx/42xxxx và không có DE41/42 | Cần chốt đúng sản phẩm, hướng truyền và bộ trường bắt buộc trước khi triển khai |
| Quét VietQR mặc định là POS Purchase | Phân loại QR chuyển khoản hay QR merchant trước; giao diện quét không quyết định bản chất giao dịch |
| Timeout tự động Reversal 0400/0420 | Thiết kế policy, eligibility, original-data, chống trùng và race trước khi bật |
| Admin nhận rawHex | Trước mắt nhận trace đã lọc. Raw nhạy cảm không được xuất nguyên bản |
| Reversal ACK nghĩa là hoàn tiền | Phân biệt delivery/reversal outcome/bằng chứng ISS |

Các bảng mã cuối cùng phải có tài liệu, phiên bản và mục/trang tham chiếu.
Không dùng file đề xuất kiến trúc làm nguồn quy định giao thức.

## 7. Build và chạy

### Docker: một địa chỉ cho frontend và API

Từ payment-simulator:

```powershell
docker compose --env-file .env -f infra/compose.yaml up -d --build
```

Compose build context là thư mục payment-simulator. Dockerfile backend build frontend trước,
chép dist vào static của backend, rồi tạo JAR. Mở http://127.0.0.1:8080/pos/retail.
SpaController phục vụ index React khi refresh /pos/*, /mobile/*, /admin/*; không bắt các API vào SPA.
Mock Go vẫn chạy riêng theo retail-tcp-lab.md.

### Dev frontend riêng

```powershell
cd frontend
npm ci
npm run dev
```

Vite mặc định cổng 5173, proxy /api đến backend 8080. Có thể đặt ACQ_API_TARGET nếu backend ở địa chỉ khác.
Một session ở 5173 có localStorage riêng với 8080; các origin localhost và 127.0.0.1 cũng khác nhau.
Dùng một origin nhất quán khi theo dõi pending.

### Java trực tiếp

Chạy npm run build tại frontend trước, sau đó chạy Maven ở backend.
pom.xml lấy frontend/dist làm tài nguyên static bổ sung. Không cần commit dist.
static/demo.js, demo.css và index demo cũ đang được giữ làm tương thích chuyển tiếp;
bản build React ghi đè index trong tài nguyên đóng gói. Kế hoạch B09 sẽ loại bỏ nguồn UI cũ sau nghiệm thu.

## 8. Tiêu chí nghiệm thu lần đổi cấu trúc

- Backend tests chạy với PostgreSQL thật; endpoint/quyền/idempotency vẫn đúng.
- Frontend tests kiểm tra nhiều giao dịch, pending chưa có ID, đổi route và quyền Admin.
- npm run build tạo một app; package-lock được lưu.
- Refresh route sâu trả frontend; truy cập API không có JWT vẫn bị chặn.
- Docker build được cả frontend/backend; Retail TCP vẫn gửi đúng một lần.
- Nghiệp vụ chưa làm được ghi planned; không tạo handler giả trả thành công.

Kết quả kiểm tra code ngày 16/10/2026:
- Backend: 20 tests đạt, gồm PostgreSQL/Testcontainers, TCP, phân quyền và đóng khóa pending.
- Frontend: 5 tests đạt, gồm hai giao dịch liên tiếp, 404/410, đổi route giữ pending và quyền Admin.
- Frontend production build đạt; dependency lockfile được lưu, npm audit sau cập nhật không còn cảnh báo.
- Docker build frontend + backend thành công. GET /, /pos/retail, /mobile/retail, /admin
  đều trả HTTP 200 cùng React entry; asset JavaScript trả 200; API executions chưa đăng nhập trả 401.
- Việc phục vụ route đã xác minh bằng HTTP và kiểm thử component. Nghiệm thu thao tác của người dùng
  trên trình duyệt vẫn theo bước B07.
- Máy thiếu bộ nhớ ở các lượt đầu. Bộ Java được chạy trong một JVM giới hạn bộ nhớ:

```powershell
$env:MAVEN_OPTS='-Xmx256m -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=48m -XX:+UseSerialGC -XX:ActiveProcessorCount=2 -Xss512k'
mvn test '-DforkCount=0'
```

Trường hợp Node thiếu bộ nhớ, chạy riêng sau Java với
`$env:NODE_OPTIONS='--max-old-space-size=256 --max-semi-space-size=4'` rồi `npm test`.
Đây là cách kiểm tra trên máy local hạn chế tài nguyên, không phải cấu hình hiệu năng mục tiêu.

Nguồn công cụ: [Vite guide](https://vite.dev/guide/), [React Router routing](https://reactrouter.com/start/declarative/routing).

## 9. Nguồn thẻ dùng chung (19/10/2026)

Package `cardinput` cung cấp options/API chuẩn bị nguồn, fixture lookup và mã hóa payload.
Lifecycle chỉ gọi port `CardInputResolver`, nhận reference/profile ID và snapshot đã che.
Không truyền PAN/track vào snapshot, timeline hoặc pending storage. Frontend dùng feature `card-input`
chung cho POS/Mobile. Xem [luồng và API](card-input-flow.md); codec TCP lab vẫn giữ tập DE cũ.

## Mở rộng ISO/TCP bốn nghiệp vụ — 30/10/2026

`ExecutionTransport` là port chung; `RetailTransport` giữ làm tên tương thích. Adapter router dựng `ACQ_ISO8583_LAB_V1` qua `AcqIsoLabProfile`, dùng chung persistent socket/reader/writer/deadline/reconnect. Correlation hỗ trợ 0210 và 0430, kiểm tra processing code cùng echo; dữ liệu correlation cũ không có cờ lab vẫn qua validator Retail cũ. Balance reader đánh giá DE54 sau kết quả tài chính. Reversal dùng context gốc bền vững và nguồn thẻ mã hóa, không dựng từ trace.

V12 mở rộng card_inputs cho Cash ATM/Balance POS hoặc ATM, thêm ATM fixture có acceptor 15 byte, thêm connection/template/policy lab riêng. UI đọc profile/scenarioControl từ card-options, chuẩn bị fixture theo đúng nghiệp vụ và không gửi mockScenario trong TCP. Các trạng thái và cập nhật vẫn thuộc lifecycle chung. Hướng dẫn và ngoại lệ: [iso-business-lab.md](iso-business-lab.md).


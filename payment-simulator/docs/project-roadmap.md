# Kế hoạch phát triển ACQ Simulator theo từng bước

Cập nhật: 30/10/2026. Đây là checklist làm việc, không phải xác nhận toàn bộ đặc tả NAPAS đã được đáp ứng.

## 1. Mục tiêu và cách dùng checklist

Mục tiêu MVP: mô phỏng phía ACQ cho Retail, Cash, Balance Inquiry và Reversal; có nhập giao dịch,
theo dõi trạng thái, truy vết và kiểm thử. Chuyển khoản, VietQR, NFC và giao dịch quốc tế là phần mở rộng.
Ưu tiên đặc tả NAPAS Part I, II, III theo phạm vi đã thống nhất.

- `[x]`: có triển khai hoặc tài liệu tương ứng; đọc cột bằng chứng để biết mức đã xác minh.
- `[ ]`: chưa hoàn tất; thư mục, database seed hoặc OpenAPI dự kiến không đủ để đánh dấu xong.
- Mỗi phiên làm việc chọn một bước nhỏ, ghi thay đổi, chạy kiểm tra liên quan và cập nhật bảng cuối tài liệu.
- Không đánh dấu hoàn thiện nghiệp vụ nếu mới có mock hoặc chỉ thử được trường hợp thành công.
- Các mốc không gắn số ngày khi chưa xác định lịch học/làm việc và quyền truy cập môi trường tích hợp.

## 2. Những phần mock hiện tại ứng dụng thế nào?

| Phần hiện có | Mục đích sử dụng | Bằng chứng thu được | Bước tiếp theo |
|---|---|---|---|
| MOCK_JSON trong backend | Làm API, database, UI trước khi có mạng thanh toán | Lưu execution, chống trùng, quyền đọc, timeline | Giữ làm kiểm thử nhanh |
| Mock Go qua TCP | Kiểm tra chương trình Java thực sự gửi/nhận byte với chương trình khác | Framing, codec tối giản, correlation, timeout | Mở rộng mock theo bảng kịch bản và profile đã xác minh |
| Web Retail | Thử nhập liệu, xác nhận, tra cứu, phục hồi request | Trải nghiệm người dùng và luồng API | Chia route POS/Mobile/Admin và bổ sung nghiệp vụ |
| Profile/merchant/terminal giả | Chuẩn bị danh mục và kiểm tra active | Không gửi giao dịch bằng danh mục vô hiệu hóa | CRUD Admin, snapshot, mapping trường ISO |
| Tests với PostgreSQL thật | Kiểm tra ràng buộc và xử lý đồng thời | Không tạo hai execution bằng cùng khóa | Thêm trường hợp khi mở từng nghiệp vụ |

Mock không thực sự trừ tiền ngân hàng. Nếu cần mô phỏng số dư/hạn mức, đặt tại Mock ISS và lưu rõ đó là dữ liệu giả.
ACQ điều phối yêu cầu và xử lý bằng chứng phản hồi; không tự quyết định khách hàng đủ tiền.

## 3. Hiện trạng trước khi mở rộng nghiệp vụ

- [x] Java 21, Spring Boot, PostgreSQL, JDBC, Flyway V1–V8.
- [x] Đăng nhập JWT, BCrypt; TESTER xem dữ liệu của mình, ADMIN đọc theo quyền backend.
- [x] Retail / MOCK / VND / MANUAL qua API.
- [x] Idempotency theo người dùng + khóa, hash ở backend.
- [x] Resolve chỉ đọc; không gửi lại bản tin tài chính.
- [x] Khép khóa chưa tạo execution; chặn request đến trễ; không hủy execution đã có.
- [x] Lưu snapshot, execution, send_attempt, messages đã lọc và timeline.
- [x] MOCK_JSON và bài thử TCP ISO8583_TCP_LAB.
- [x] Lab TCP có đối chiếu phản hồi, timeout, kết quả chưa xác định; không tự phát lại.
- [x] Đã chạy API → backend Docker → mock Go và nhận 0210/00 trong lần thử trước.
- [x] Nghiệm thu UI desktop cho Retail hiện tại: xác nhận, hai giao dịch, đổi route, reload/đóng mở tab, phục hồi thiếu ID và khép khóa; chạy lại sau thay đổi UI tiếp theo.
- [ ] Profile NAPAS đầy đủ, PIN/MAC, kết nối thật WAY4.
- [x] Cash, Balance, Reversal thủ công qua JSON mock: [hướng dẫn và bằng chứng](mvp-mock-business-flows.md).
- [ ] Profile NAPAS Cash/Balance/Reversal qua TCP, CRUD Admin và test engine.

## 4. Giai đoạn A — Chốt phạm vi và hợp đồng

**Mục đích:** thống nhất hệ thống phải làm gì trước khi mở thêm code.

| Checklist | Bước nhỏ | Nội dung cần làm | Tiêu chí hoàn thành |
|---|---|---|---|
| [x] | A01 | Viết use case và chuyển trạng thái | Có use-cases.md, transaction-states.md; đây là bản thiết kế |
| [x] | A02 | Thiết kế database và OpenAPI đích | Có database-design.md, migrations, api/openapi.yaml |
| [x] | A03 | Rà lại use case theo 4 nghiệp vụ MVP | [Hợp đồng MVP/lab](mvp-business-rules.md): actor/quyền, đầu vào, kết quả, lỗi, eligibility và cổng chặn tích hợp; chưa mở handler mới |
| [x] | A04 | Lập bảng truy xuất đặc tả Part I/II | [Ma trận Retail/Cash/Balance ATM-POS/Reversal](mvp-business-rules.md): MTI/DE3/DE22/DE bắt buộc, nguồn và trang; giữ rõ điểm nguồn chưa thống nhất và PIN/MAC còn thiếu |
| [ ] | A05 | Phân tích phạm vi Part III | Chọn loại file nào cần mô phỏng/đối soát; phần nào ngoài MVP phải ghi rõ |
| [ ] | A06 | Đối chiếu OpenAPI với code | Endpoint implemented/planned chính xác; không coi outline là API đã chạy |

Đã có [mapping Retail/POS Purchase](retail-message-mapping.md), đối chiếu Part I trang 19 và Part II trang 83–86.
A04 đã bổ sung bảng Cash, Balance ATM/POS và Reversal ATM/POS ngày 30/10. Hoàn thành truy xuất tài liệu không xác nhận profile tích hợp: nguồn DE15/38 của reversal, chú thích DE32, PIN/MAC và tham số WAY4 vẫn là cổng chặn được ghi riêng.

**Chốt trước khi đi tiếp:** không mặc định Balance là 0100, không suy ra DE22 từ tên thiết bị,
không coi mọi VietQR là Purchase, không chọn 0400/0420 bằng suy đoán.

## 5. Giai đoạn B — Tổ chức lại code, giữ Retail chạy được

**Mục đích:** tạo ranh giới rõ ràng để thêm nghiệp vụ mà không sao chép toàn bộ luồng.

| Checklist | Bước nhỏ | Nội dung cần làm | Tiêu chí hoàn thành |
|---|---|---|---|
| [x] | B01 | Backend package theo trách nhiệm | auth, transaction, retail, profile, terminal, iso8583, napas, common có code |
| [x] | B02 | Khai báo ranh giới nghiệp vụ tương lai | cash/balance/reversal/transfer/merchant/messaging có package-info; chưa có handler |
| [x] | B03 | Tách validator Retail | Lifecycle gọi SubmissionValidator; không import implementation Retail |
| [x] | B04 | Tách hợp đồng transport | Lifecycle gọi RetailTransport; router chọn MOCK_JSON/TCP_LAB |
| [x] | B05 | Một React app, route theo module | /pos/*, /mobile/*, /admin/*; đăng nhập dùng chung, API JSON |
| [x] | B06 | Dùng chung Retail giữa POS/Mobile | Dữ liệu pending và chống trùng không bị tách thành hai bộ logic |
| [x] | B07 | Nghiệm thu UI sau chuyển đổi | [Báo cáo trực tiếp 30/10](retail-ui-validation-2026-10-30.md): hai giao dịch, route/pending thiếu ID, reload/đóng mở, 404/close; đối chiếu DB một attempt/execution |
| [x] | B08 | Tách persistence còn nằm trong lifecycle | ExecutionRepository, ExecutionJournal, ExecutionSnapshotBuilder; 98 backend tests, gồm rollback execution/evidence và close/audit; journal MANDATORY |
| [ ] | B09 | Bỏ tài nguyên demo cũ sau nghiệm thu | Chỉ giữ frontend React làm nguồn UI; kiểm tra route refresh và build Java trực tiếp |

**Giới hạn bước refactor:** chưa tạo microservices hoặc nhiều Maven module. ExecutionService và ExecutionWorker
vẫn là lớp điều phối cho Retail hiện có; sẽ chia nhỏ dần khi có nghiệp vụ thứ hai.

## 6. Giai đoạn C — Hoàn thiện Retail và protocol

**Mục đích:** đi từ bài thử transport sang một luồng Retail được kiểm chứng bằng đặc tả.

| Checklist | Bước nhỏ | Nội dung cần làm | Tiêu chí hoàn thành |
|---|---|---|---|
| [x] | C01 | Lab framing/bitmap/DE | Gửi 0200, nhận 0210 bằng codec Java và Go độc lập |
| [x] | C02 | Phản hồi không chắc chắn | Mã chưa ánh xạ không tự coi là declined/approved; yêu cầu review |
| [ ] | C03 | Chốt mapping Retail | PAN giả qua credential reference, terminal/merchant, entry mode; nguồn từng trường rõ ràng |
| [x] | C03a | Lập bảng đối chiếu Retail | [Ma trận 38 DE](retail-message-mapping.md), nguồn dữ liệu, quy tắc và khoảng thiếu so với code lab; hoàn thành phần tài liệu |
| [ ] | C03b | Chốt profile và fixture Retail | Chọn cách đọc thẻ/PIN, xác minh điểm mở trong mapping, chuẩn bị ID và golden vectors hợp lệ |
| [x] | C03c | Chuẩn bị danh mục thử V1 | [Catalog, V6 và V7](test-data.md): 5 Merchant, 10 POS, 5 nguồn thử, 5 tài khoản nhận MOCK/VND; tên dùng chung, chưa có handler đọc thẻ/PIN |
| [x] | C03e | Đổi tên danh mục dùng chung | V7 và catalog payment-v1: PAYMENT-V1-*, giữ UUID/wire ID/tài khoản và snapshot lịch sử; không giới hạn nguồn thẻ theo tên Retail |
| [x] | C03d | Form/API nguồn thẻ | [V8 và luồng nguồn thẻ](card-input-flow.md): PAN tổng hợp nhập tay/fixture thẻ từ, NO_PIN mock; chip/PIN khác khóa, pending không lưu bí mật; TCP lab chưa thêm DE |
| [x] | C04 | Codec theo profile NAPAS lab v1 | [49 DE](napas-field-catalog.md), framing/bitmap phụ/LLVAR/LLLVAR/TLV, builder/validator Retail, vectors cố định Java–Go; quy ước lab và giới hạn kết nối ngoài [ghi riêng](napas-codec.md) |
| [x] | C04a | Retail thẻ từ qua codec mới | V9, nguồn mã hóa qua CardWireSource, TID/MID và STAN/RRN; hai execution qua Go thật, config được chụp và mỗi execution chỉ gửi một lần |
| [ ] | C05 | Trace đã lọc | Lưu/đọc MTI, bitmap, DE; che dữ liệu trước khi serialize JSON/log |
| [x] | C05a | Console trace tại TCP mock | `-trace` cho lab/NAPAS Retail; RX/TX, bitmap từ wire, DE đã lọc, lỗi theo giai đoạn; log từng khối và TX sau khi ghi đủ frame |
| [x] | C06 | Bộ kịch bản mock độc lập | Go persistent hỗ trợ 00/05/91, silent/late/disconnect/duplicate/conflict/wrong-correlation/malformed/reorder; Java–Go nghiệm thu 12 kịch bản, xem retail-persistent.md |
| [ ] | C07 | Kết nối lâu dài nếu profile yêu cầu | Sign-on/echo/reconnect và ghép nhiều pending; reconnect không phát lại tài chính |
| [x] | C07a | TCP lâu dài cho Retail lab | V10, một reader/socket và writer tuần tự theo connection version; nhiều execution chờ, theo dõi binding active, reconnect 1–30 giây không phát lại; chưa sign-on/echo |
| [ ] | C08 | Phản hồi muộn và unmatched | Lưu evidence append-only, ghép sau, đưa conflict vào review |
| [x] | C08a | Nhận phản hồi Retail qua correlation bền vững | HMAC echo PAN, lookup DB theo connection version + trường ISO, late/duplicate/conflict và unmatched evidence; chưa có công cụ ghép lại unmatched thủ công |
| [ ] | C09 | Tách transport/protocol deadline | Không coi write socket xong là phía nhận đã xử lý; kiểm tra giới hạn mỗi timeout |
| [x] | C09a | Deadline riêng cho Retail persistent | Connect/write/response 3 giây; response deadline bắt đầu trước ghi frame, write watchdog đóng socket bị treo, timestamp nhận frame tách khỏi xử lý DB |

**Nghiệm thu:** Retail qua mock ngoài tiến trình chạy được cả luồng thành công và lỗi, có bằng chứng bản tin
và không làm mất kết quả khi reload UI/restart backend.

## 7. Giai đoạn D — Reversal có kiểm soát

**Mục đích:** xử lý rủi ro giao dịch gốc đã gửi nhưng kết quả hoặc việc trả tiền chưa chắc chắn.

| Checklist | Bước nhỏ | Nội dung cần làm | Tiêu chí hoàn thành |
|---|---|---|---|
| [x] | D01 | Chốt ma trận eligibility | Policy JSON mock V1: gốc approved đúng hạn trong 24 giờ, không review; Cash cần NOT_DISPENSED; timeout chưa đủ điều kiện |
| [x] | D02 | API Reversal thủ công | POST /executions/{id}/reversals; chủ giao dịch, Idempotency-Key, khóa gốc và UNIQUE chặn hai reversal |
| [x] | D03 | Snapshot cấu hình Reversal | Giữ connection version gốc, template/policy V11; đổi binding không sửa lần đã tiếp nhận |
| [ ] | D04 | Bản tin gốc và đối chiếu | Chốt MTI, DE90/các trường liên quan theo profile; có golden vectors |
| [x] | D05 | Mock phản hồi Reversal | ACKNOWLEDGED/REJECTED/UNKNOWN riêng; kịch bản timeout/late; gốc không bị ghi đè |
| [x] | D06 | Cuộc đua response/timeout/reversal | Test hai khóa cùng gốc, conflict gốc độc lập với timeout/ACK muộn của reversal; không nhân đôi tác dụng |
| [ ] | D07 | UI/Admin review | Nút disabled có lý do; quyết định review có evidence và audit |
| [x] | D07a | UI Reversal thủ công | Xác nhận toàn phần, lý do chặn, liên kết gốc/đảo; audit theo actor. Chưa có quyết định review Admin |
| [ ] | D08 | Tự động Reversal nếu đã chốt policy | Thiết kế và duyệt điều kiện trước; không tự bật chỉ vì có timeout |

**Nghiệm thu:** biết rõ đang xác nhận việc nhận bản tin đảo hay kết quả xử lý tại ISS; không ghi “đã hoàn tiền”
nếu chưa có đủ bằng chứng.

## 8. Giai đoạn E — Balance Inquiry

**Mục đích:** bổ sung nghiệp vụ vấn tin và kiểm chứng khả năng dùng chung lifecycle.

| Checklist | Bước nhỏ | Nội dung cần làm | Tiêu chí hoàn thành |
|---|---|---|---|
| [x] | E01 | Use case và terminal capabilities | JSON mock hỗ trợ POS/ATM active; API bỏ amount hoặc null, DB giữ NULL |
| [x] | E02 | Validator/handler Balance | BalanceRequestValidator/BalanceResponseReader dùng shared lifecycle |
| [ ] | E03 | Mapping request/response | MTI/DE3/DE số dư và mã tiền tệ có nguồn tham chiếu |
| [x] | E03a | Mapping JSON và dữ liệu số dư | Mock trả additionalAmounts hai block theo định nghĩa; validate currency/sign/overflow; chưa encode profile NAPAS Balance |
| [x] | E04 | Mock dữ liệu số dư | Mock ISS cung cấp fixture; ACQ lưu observation theo message, không tính số dư |
| [x] | E05 | UI kết quả và tests | Available/ledger/currency/thời điểm; zero hợp lệ, lỗi zero-fill, denied/timeout/late/malformed/overflow |

## 9. Giai đoạn F — Cash Withdrawal

**Mục đích:** phân biệt ngân hàng chấp thuận giao dịch với ATM thực sự trả tiền.

| Checklist | Bước nhỏ | Nội dung cần làm | Tiêu chí hoàn thành |
|---|---|---|---|
| [x] | F01 | Use case ATM/Cash | Chỉ ATM active; JSON mock/VND/nguồn tham chiếu, số tiền nguyên dương có giới hạn |
| [x] | F02 | Handler/mapping Cash | Shared lifecycle, template/profile JSON riêng ở V11; chưa profile wire NAPAS/PIN |
| [x] | F03 | Kết quả mô phỏng trả tiền | FULL_DISPENSED/NOT_DISPENSED; khóa hàng gốc, cùng kết quả idempotent, khác kết quả 409 |
| [x] | F04 | Liên kết Reversal | Policy mock V1 chỉ cho Cash NOT_DISPENSED, thao tác đảo thủ công; không tự đảo |
| [x] | F05 | UI ATM và tests | Approved chưa trả tiền; chặn trả khi timeout/late/review/reversal; test cạnh tranh và recovery không phát lại |

## 10. Giai đoạn G — Admin và test engine

**Mục đích:** cấu hình và đánh giá kịch bản qua giao diện thay vì sửa SQL thủ công.

| Checklist | Bước nhỏ | Nội dung cần làm | Tiêu chí hoàn thành |
|---|---|---|---|
| [x] | G01 | Khung route Admin | Lịch sử/chi tiết bằng API hiện có; cần ADMIN |
| [ ] | G02 | CRUD profile/merchant/terminal | Validation, active, quyền, audit; không làm thay snapshot cũ |
| [ ] | G03 | Quản lý cấu hình phiên bản | Tạo version, đổi binding có audit, kiểm tra compatibility |
| [ ] | G04 | ISO inspector qua JSON | Backend parse; frontend hiển thị MTI/bitmap/DE đã lọc |
| [ ] | G05 | Bản tin chưa ghép và review | Truy vấn append-only; resolve review không sửa businessOutcome gốc |
| [ ] | G06 | Single test run | Snapshot expected/actual, observation deadline, chống trùng |
| [ ] | G07 | Lịch sử đánh giá | PASS/FAIL/INCONCLUSIVE có evidence và revision |
| [ ] | G08 | Cập nhật thời gian thực | Giữ polling trước; chỉ thêm SSE/WebSocket khi có nhu cầu đã rõ |

Raw hex chỉ cân nhắc cho fixture đã làm sạch và có quyền; không trả bản tin thô chứa PAN/PIN/track data/keys.
Chuỗi bắt đầu bằng “0200” ở dạng text không tự chứng minh đó là hex dump của byte trên wire.

## 11. Giai đoạn H — Part III và môi trường tích hợp

**Mục đích:** bổ sung xử lý file và chứng minh tương thích với môi trường đích theo phạm vi được cấp.

| Checklist | Bước nhỏ | Nội dung cần làm | Tiêu chí hoàn thành |
|---|---|---|---|
| [ ] | H01 | Chốt file Part III trong MVP | Danh sách file/record/trường, lịch xử lý và mẫu được phép sử dụng |
| [ ] | H02 | Parser/validator file | Charset, header/detail/trailer, count/totals, file sai và duplicate |
| [ ] | H03 | Đối chiếu dữ liệu | Liên kết execution/message/file; báo cáo sai lệch có evidence |
| [ ] | H04 | Profile môi trường training | Endpoint, framing, network management, chứng thư/khóa được cấp |
| [ ] | H05 | PIN/MAC theo đặc tả bảo mật | Credential reference, provider, test vectors; không dùng fixture khóa lab làm khóa thật |
| [ ] | H06 | Thử tích hợp WAY4/NAPAS được cấp | Chạy bộ ca thống nhất và lưu bằng chứng; không suy ra đạt chuẩn từ mock |

Part I/II/III là trọng tâm nghiệp vụ; khi kết nối môi trường đích vẫn phải đọc phần bảo mật/giao tiếp liên quan.

## 12. Giai đoạn I — Triển khai và mở rộng sau MVP

**Mục đích:** chạy lại được trên máy khác, sau đó mới thêm nghiệp vụ/kênh mới.

- [x] Compose backend + PostgreSQL; biến môi trường và migration; hỗ trợ đổi DB_PORT.
- [x] Build frontend cùng image backend, một địa chỉ phục vụ UI/API.
- [ ] Nghiệm thu cài mới từ repository sạch, không phụ thuộc thư mục tmp hay file local.
- [ ] Healthcheck backend, hướng dẫn port/mock, backup/restore và log có redaction.
- [ ] CI chạy build frontend, test backend và kiểm tra migration trên PostgreSQL.
- [ ] Quy định secrets theo môi trường, HTTPS cho môi trường dùng chung, quản lý tài khoản.
- [ ] Sau nghiệm thu một instance mới thiết kế nhiều worker/instance và thử tải.
- [ ] IBFT: use case, beneficiary inquiry, transfer, kết quả chưa chắc chắn và đối chiếu.
- [ ] VietQR: phân biệt QR chuyển khoản/QR merchant trước khi chọn handler.
- [ ] NFC/EMV: xác định trình duyệt/thiết bị có hỗ trợ gì, fixture hay phần cứng, phạm vi DE55.
- [ ] Mobile native chỉ khi có yêu cầu riêng; /mobile hiện là route trong web app.

## 13. Thứ tự làm ngay sau đợt refactor

1. B07, A03–A04 và B08 đã có bằng chứng ngày 30/10; xem báo cáo nghiệm thu và hợp đồng nghiệp vụ.
2. C03b/C05: hoàn thiện profile/fixture và trace theo các điểm còn mở; không suy profile NAPAS mới từ Retail NO_PIN.
3. D/E/F JSON mock đã có implementation và nghiệm thu. D04/E03 wire, D07 quyết định review Admin và PIN/MAC/tích hợp ngoài còn mở.
4. G: quản trị danh mục/cấu hình, inspector và test engine. Khi mở profile NAPAS cần PIN/MAC, vectors và policy tích hợp được xác nhận.

## 14. Mẫu giao việc từng bước cho Codex

> Thực hiện bước [mã bước] trong docs/project-roadmap.md. Đọc architecture.md và code liên quan.
> Nêu mục đích, chỉ sửa phạm vi bước đó, giữ các ràng buộc idempotency/snapshot/redaction.
> Kiểm tra thành công và lỗi liên quan. Cập nhật checklist và bằng chứng; phần chưa xác minh để trống.
> Giải thích ngắn gọn file thay đổi và cách tôi tự kiểm tra.

## 15. Nhật ký bằng chứng

| Ngày | Phần | Bằng chứng | Giới hạn |
|---|---|---|---|
| 16/10/2026 | Retail TCP lab | API → Java → Go → 0210/00; replay cùng khóa giữ execution | Tập trường lab, chưa PIN/MAC |
| 16/10/2026 | Khép pending key | 20 tests Java trước refactor; xử lý cạnh tranh create/close | Không thay thế hủy giao dịch tài chính |
| 16/10/2026 | Đợt tổ chức lại | 20 tests Java, 5 tests React đạt; frontend/Docker build đạt; 4 route React và asset trả 200, API chưa đăng nhập trả 401 | Cần nghiệm thu UI thực tế B07; nghiệp vụ planned vẫn để trống |
| 19/10/2026 | Mapping và dữ liệu Retail V1 | Ma trận 38 DE; 21 tests Java đạt trên PostgreSQL 17, gồm V6, liên kết 10 POS/5 Merchant/5 tài khoản, API che PAN và tạo execution bằng nguồn/POS mới | Chưa nhận PAN nhập tay, provider fixture/chip/PIN, chọn scenario hoặc quyết toán |
| 19/10/2026 | Nạp dữ liệu local | Docker build/up backend thành công; Flyway V6 success; query DB local đếm đúng 5 Merchant, 10 POS, 5 profile, 5 tài khoản nhận V1 | Dữ liệu sẵn cho luồng Retail hiện có; không chứng minh xử lý thẻ/PIN |
| 19/10/2026 | Danh mục dùng chung | 22 tests Java đạt; test nâng V6→V7 giữ UUID, liên kết và snapshot cũ, đồng bộ catalog payment-v1 | Tái sử dụng nguồn dữ liệu theo nghiệp vụ; không mở Cash/Balance/Reversal hoặc đổi POS thành ATM |
| 19/10/2026 | V7 trên local | Flyway V7 success; 5/10/5/5 bản ghi PAYMENT-V1; 8 executions, 14 messages và fingerprint snapshot giữ nguyên; Retail HTTP 200 | Cần reload danh mục để thấy tên mới |
| 19/10/2026 | Form/API nguồn thẻ V8 | 27 tests Java, 7 tests React đạt; OpenAPI hợp lệ, frontend/Docker build đạt; local V8 success, hai nhánh chuẩn bị nguồn hoạt động, page/asset 200 | PAN tổng hợp nhập tay/thẻ từ, NO_PIN mock; chip/PIN khác khóa; TCP lab chưa thêm DE; chưa có retention/rotation khóa |
| 27/10/2026 | Codec NAPAS ASCII v1 / Retail lab | 49 DE có bảng nguồn; Java/Go so 3 golden vectors; 89 backend tests, 8 frontend tests; Docker build đạt, V9 chạy trên DB riêng; HTTP 2 approved, 05 declined, 91 unknown, timeout; replay giữ 1 send/execution; trace/context/log không lộ PAN rõ | NO_PIN lab, chưa provider PIN/MAC/HSM hoặc xác nhận kết nối NAPAS ngoài; C03b/C05/C06 còn phạm vi rộng hơn. B07 chưa nghiệm thu trình duyệt vì công cụ UI không khả dụng |
| 27/10/2026 | Console trace TCP mock | 11 nhóm Go tests đạt; build `.exe`; kiểm tra executable trace bật/tắt, mỗi chế độ hai request TCP khớp golden response; log RX/TX có bitmap phụ rỗng, che PAN/track/account; test lỗi decode/write và log đồng thời | Không có raw frame hoặc giá trị đã che; TX xác nhận ghi socket, không xác nhận ACQ xử lý; C05 toàn hệ thống và B07 còn mở |
| 29/10/2026 | POS Retail và TCP lâu dài | 95 backend tests đạt trên PostgreSQL/Testcontainers; 9 React tests; Go race tests; frontend/Docker build đạt. [Báo cáo Java–Go](retail-persistent-validation-2026-10-29.json): 12 kịch bản/14 executions, cùng socket, đảo thứ tự, timeout/muộn, duplicate/conflict, sai correlation, frame hỏng, mất kết nối, 05/91 và restart không phát lại. Kiểm tra đổi binding khi chưa có execution | Một instance ACQ, Retail/VND/thẻ từ/NO_PIN lab; chưa PIN/MAC/sign-on/echo hoặc NAPAS ngoài. B07 chưa nghiệm thu UI trực tiếp vì browser access host không khả dụng; bộ component và API đã đạt |
| 30/10/2026 | A03/A04/B07/B08 | [Nghiệm thu UI và nền tảng](retail-ui-validation-2026-10-30.md): 98 backend tests, 10 React tests, Docker build; 12 kịch bản ACQ–Go/14 executions; UI trực tiếp và DB xác nhận một attempt/execution. Tách Repository/Journal/SnapshotBuilder, rollback nguyên tử, sửa stale APPROVED. [Quy tắc bốn nghiệp vụ](mvp-business-rules.md) đối chiếu PDF gốc Part I/II/V | MVP lab một instance; nghiệp vụ mới vẫn planned; chưa provider PIN/MAC, profile WAY4 hoặc nghiệm thu mọi trình duyệt/thiết bị |
| 30/10/2026 | D/E/F — MVP JSON mock | [Luồng và nghiệm thu](mvp-mock-business-flows.md): Cash/Balance/Reversal dùng shared lifecycle; V11; 120 backend tests đạt, 12 React tests, build Docker; báo cáo API 20 ca/25 execution. UI Cash không trả tiền → Reversal ACK và mở lại gốc; Balance hợp lệ/malformed; ownership, concurrency, timeout/late/recovery được kiểm thử | JSON mock một instance; wire NAPAS nghiệp vụ mới, PIN/MAC, WAY4 và màn hình quyết định review Admin còn mở |


## 16. Tài liệu liên quan

- [Nghiệm thu UI, refactor và kiểm thử ngày 30/10](retail-ui-validation-2026-10-30.md): 98 backend, 10 frontend, build Docker và 12 kịch bản ACQ–Go đạt; ảnh UI/đối chiếu DB. Chốt A03/A04/B07/B08 trong phạm vi MVP lab, không xác nhận tích hợp ngoài.
- [Quy tắc và mapping bốn nghiệp vụ MVP](mvp-business-rules.md).

- [Kiến trúc và cây thư mục](architecture.md)
- [Use case](use-cases.md)
- [Trạng thái giao dịch](transaction-states.md)
- [Database](database-design.md)
- [Hợp đồng API](api/openapi.yaml)
- [Cách chạy TCP lab](retail-tcp-lab.md)
- [Codec NAPAS và Retail v1: cách bật, quy ước và kiểm thử](napas-codec.md)
- [POS Retail và TCP lâu dài: chạy, nghiệm thu và giới hạn](retail-persistent.md)
- [Slice 1 ban đầu — tài liệu lịch sử](slice1-implementation.md)

## Bổ sung ISO/TCP bốn nghiệp vụ (V12, 30/10/2026)

- [x] Profile ACQ_ISO8583_LAB_V1: Retail/Cash/Balance 0200–0210 và Reversal 0420–0430, nguồn fixture NO_PIN/không MAC; ghi rõ ngoại lệ NAPAS.
- [x] Port ExecutionTransport chung, socket lâu dài, correlation phân biệt MTI/processing code/echo; không phát lại khi timeout/restart.
- [x] Card input theo user/nghiệp vụ/terminal; Cash ATM, Balance POS/ATM; Reversal giữ nguồn/context gốc và DE90.
- [x] UI dùng fixture khi TCP và ẩn kịch bản; Simulator Go điều khiển kết quả. Balance tách dữ liệu DE54 khỏi kết quả tài chính.
- [x] Compose nghiệm thu riêng 18082/12347; migration V12 không tự đổi binding; script chuyển nguyên tử có audit và rollback JSON.
- [x] 68 ca API/Go thực; 72 execution đối chiếu DB/Go, mọi chỉ số sai lệch bằng 0. Bốn ca UI trên cùng conn=2, mỗi ca một RX/TX.
- [x] Go race tests và 14 frontend tests; hồi quy Retail cũ 12 kịch bản/14 execution.

Bằng chứng và giới hạn: [nghiệm thu ISO/TCP](iso-business-acceptance-2026-10-30.md), [hướng dẫn lab](iso-business-lab.md). Các kết quả này không xác nhận tương thích host NAPAS/WAY4 bên ngoài; PIN/MAC và nghiệp vụ ngoài profile vẫn cần đặc tả/kiểm chứng riêng.

- [x] Kiểm tra cuối: 127 backend tests không lỗi/bỏ qua; 4 ca smoke trên image cuối; Balance POS trên UI; API hiện tại/lịch sử lọc wire DE54; rollback MOCK_JSON và phục hồi ISO có audit. Tổng hợp: [iso-business-checks-2026-10-30.json](iso-business-checks-2026-10-30.json).

## Thiết kế lại frontend — 02/11/2026

- [x] Áp dụng design-taste-frontend/framed-sheet; giữ route và lifecycle hiện có, tách trình bày Thu ngân/POS theo breakpoint 1024px.
- [x] 14 frontend tests PASS, production build PASS; 16 lượt chụp fixture ở 4 độ rộng không tràn ngang/Runtime exception. Inspector đăng nhập: 0 fail, 1 cảnh báo khoảng trống có giải thích.
- [ ] Nghiệm thu đầy đủ UXT 01–28 và tích hợp backend sau thiết kế; chưa xác minh trong phiên này.

Bằng chứng, so sánh ảnh và giới hạn: [frontend art direction](evidence/frontend-art-direction-2026-11-02.md).

## Rà soát tái sử dụng theo đặc tả mới
Đã dọn output render và package rỗng; giữ module runtime và migration. Xem [báo cáo giữ sửa xóa](code-reuse-review.md). Checklist cũ không xác nhận hoàn thành đặc tả mới.

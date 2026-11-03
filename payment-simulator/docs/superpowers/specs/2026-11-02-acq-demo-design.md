# Phân tích và thiết kế đề tài Web POS/ATM và ACQ Server

Phiên bản: 0.1, ngày 02/11/2026. Trạng thái: BẢN NHÁP ĐỂ DUYỆT.

Tài liệu được xây dựng lại từ yêu cầu của sinh viên và đặc tả NAPAS, không đánh giá hoặc kế thừa khả năng của code hiện tại. Các nội dung ghi “đề xuất” chưa phải quyết định đã được người hướng dẫn hoặc người dùng xác nhận.

Tài liệu đi kèm:
- [Đặc tả nghiệp vụ và giao tiếp](2026-11-02-acq-business-spec.md).
- [Đặc tả kiểm thử và nghiệm thu](2026-11-02-acq-test-spec.md).

## 1. Mục đích và tiêu chí thành công

Đề tài thực tập tại OpenWay, thời gian khoảng một tháng từ 02/11/2026; mốc đích đề xuất 02/12/2026, cần xác nhận ngày báo cáo thực tế. Đầu ra là sản phẩm triển khai được để demo, tài liệu thiết kế và bằng chứng kiểm thử. Chưa có thang đánh giá chính thức từ công ty.

Luồng mục tiêu: Web mô phỏng thẻ từ tại POS/ATM → API ACQ → TCP/ISO 8583 → NAPAS Simulator → WAY4 Issuer; phản hồi quay lại theo chiều ngược lại.

Thành công được đề xuất là: demo đủ năm nghiệp vụ, truy ra request/response của từng giao dịch, xử lý lỗi có kết quả rõ ràng, khởi chạy lại được theo hướng dẫn và giao đủ tài liệu/bằng chứng đúng hạn. Trạng thái NAPAS stub PASS không thay thế kết quả WAY4 PASS.

## 2. Yêu cầu đã được người dùng xác nhận

| ID | Yêu cầu |
|---|---|
| UR-01 | Hoàn thành đề tài trong khoảng một tháng; sản phẩm demo triển khai được |
| UR-02 | Người dùng xây Web, UI/UX và ACQ; thực tập sinh khác xây NAPAS Simulator |
| UR-03 | Cho phép mô phỏng thiết bị và dữ liệu thẻ từ trên Web; Web gọi API tới ACQ |
| UR-04 | ACQ trao đổi ISO 8583/TCP với NAPAS Simulator theo tài liệu NAPAS |
| UR-05 | NAPAS chuyển tiếp sang WAY4 Issuer và chuyển kết quả về ACQ/Web |
| UR-06 | Bắt buộc Retail Purchase, Cash Withdrawal, Balance Inquiry, Mini Statement, Reversal |
| UR-07 | Thiết kế cả hai kết nối, matching, keep connection, cấu hình, lỗi/timeout, UI/UX và DB |
| UR-08 | Thiết kế tổng thể; phát triển từng luồng, ưu tiên Retail đầu tiên |
| UR-09 | Môi trường WAY4 và bộ dữ liệu test chưa có tại thời điểm lập tài liệu |

## 3. Phạm vi và trách nhiệm

| Thành phần | Trách nhiệm | Chủ trì |
|---|---|---|
| Web POS/ATM | Chọn terminal/thẻ test, nhập dữ liệu, xác nhận, theo dõi và xem kết quả | Sinh viên ACQ |
| ACQ | API, validation, lifecycle, ISO encode/decode, TCP, DB, matching và trace | Sinh viên ACQ |
| NAPAS Simulator | Nhận ACQ, routing BIN/IIN, giao tiếp WAY4, matching hai chặng, timeout và chuyển phản hồi | Sinh viên NAPAS |
| WAY4 Issuer/TS | Adapter/transport/dialect, thẻ/tài khoản test, xử lý nghiệp vụ | Người phụ trách môi trường; chưa xác định |
| Hợp đồng tích hợp | Vai trò TCP, framing, mapping, bảo mật, deadline và bằng chứng toàn tuyến | Hai sinh viên cùng chốt; cấu hình WAY4 cần người quản lý xác nhận |

Ngoài phạm vi đề xuất: thẻ/tiền thật, thiết bị vật lý, chip/contactless, QR, IBFT, đổi PIN, refund độc lập, partial reversal, đối soát file Part III, mobile native, nhiều instance ACQ, tải production. Các nội dung này cần xác nhận khi duyệt thiết kế; không loại bỏ năm nghiệp vụ bắt buộc.

PIN/PIN block/MAC là phụ thuộc tích hợp, không được mặc định ngoài phạm vi chỉ vì chưa có HSM. Nếu không có cơ chế phù hợp phải thống nhất ngoại lệ lab bằng văn bản; ngoại lệ không chứng minh tương thích đầy đủ.

Không được coi đề tài đạt nếu chỉ có UI đẹp nhưng chưa có trao đổi ISO thực; nếu báo thành công khi kết quả chưa xác định; hoặc nếu gọi kết quả mock là kết quả WAY4.

## 4. Phương án và lựa chọn

| Phương án | Lợi ích | Đánh đổi |
|---|---|---|
| A. Theo từng luồng xuyên suốt | Phát hiện sớm lỗi TCP/dialect; dùng Retail làm nền cho nghiệp vụ còn lại | Phải chốt hợp đồng với nhóm NAPAS sớm |
| B. Hoàn thiện từng khối rồi tích hợp | Web/API/DB phát triển độc lập nhanh | Rủi ro lỗi tích hợp dồn cuối tháng |

Người dùng đã chọn A. Phân rã kỹ thuật phía dưới là đề xuất của người soạn. Retail chạy với peer test khi chưa có WAY4; ngay khi môi trường có, Retail phải kiểm chứng toàn tuyến trước khi tuyên bố tích hợp thành công.

## 5. Danh sách chức năng

| ID | Chức năng | Tiêu chí đầu ra |
|---|---|---|
| F-01 | Danh mục terminal/merchant/thẻ test | POS/ATM đúng capability; chỉ hiển thị thẻ đã che; cấu hình tái lập được |
| F-02 | Phiên truy cập và quyền demo | Có actor; kiểm tra quyền tại API; cơ chế xác thực cần duyệt tại Q-09 |
| F-03 | Mô phỏng đọc thẻ từ | Chọn thẻ test; hiển thị thông tin che; server lấy track từ nguồn test được quản lý |
| F-04 | Retail POS | Xác nhận số tiền, gửi và hiển thị kết quả có trace |
| F-05 | Cash ATM | Kết quả tài chính và kết quả trả tiền mô phỏng được lưu riêng |
| F-06 | Balance POS/ATM | Không nhập amount; hiển thị số dư có loại/tiền tệ/thời điểm |
| F-07 | Mini Statement ATM | Hiển thị tối đa 10 mục từ DE48 và trạng thái dữ liệu |
| F-08 | Reversal | Liên kết gốc; đúng policy; kết quả riêng; không tuyên bố hoàn tiền từ ACK |
| F-09 | API tiếp nhận và chống trùng | Một ý định/một khóa; mất HTTP không tự tạo giao dịch mới |
| F-10 | Codec và profile ISO | Có bảng M/C/O theo chiều, golden vectors và validation |
| F-11 | TCP lâu dài và network management | Trạng thái socket khác trạng thái phiên nghiệp vụ; reconnect có kiểm soát |
| F-12 | Matching, timeout và phục hồi | Đối chiếu bền vững; phân biệt chưa gửi/không rõ/đã phản hồi |
| F-13 | Lịch sử và chi tiết | Tìm theo ID/thời gian/loại/TID/STAN/RRN; xem event và gốc/reversal |
| F-14 | Cấu hình demo | Endpoint, phiên bản profile, timeout và ID; đổi cấu hình không sửa giao dịch cũ |
| F-15 | Theo dõi và bằng chứng | Connection ID, request/response đã lọc, kết quả test và phiên bản |
| F-16 | Triển khai | Hướng dẫn chạy mới, cấu hình mẫu không có secret, health/readiness |

Đề xuất cấu hình demo bằng file/seed có validation; chưa yêu cầu trình sửa ISO tự do hoặc CRUD Admin đầy đủ. Giao diện cấu hình tối thiểu hiển thị cấu hình đã lọc và trạng thái kết nối. Cần duyệt mức cấu hình có thể sửa trên UI.

## 6. Kiến trúc đề xuất

Web chỉ nhận/trả JSON. ACQ gồm API, validation nghiệp vụ, transaction lifecycle, repository/journal, ISO profile/codec, TCP connection manager và security provider. Nghiệp vụ dùng chung lifecycle nhưng validator/parser riêng. NAPAS/WAY4 là hệ thống bên ngoài ACQ.

Đề xuất một backend modular monolith, một Web app và một database quan hệ cho một instance demo. Chưa chốt ngôn ngữ/framework theo code cũ; Java/Spring Boot, React và PostgreSQL là phương án người soạn đề xuất, cần xác nhận Q-09. Không cần microservices cho thời hạn này.

Luồng tiếp nhận:
1. Người dùng chọn terminal/thẻ/nghiệp vụ, nhập dữ liệu và xác nhận.
2. Web tạo request key và gửi; ACQ xác thực, kiểm tra trùng, validation và snapshot.
3. ACQ ghi execution và event trong một DB transaction trước I/O.
4. Worker claim độc quyền, lưu send intent/attempt và correlation trước ghi socket.
5. Writer gửi frame; reader độc lập ghép frame, parse, validate và matching.
6. Lifecycle cập nhật kết quả/event nguyên tử; Web đọc theo execution ID.

API đề xuất trả 202 + executionId khi tiếp nhận; polling 1 giây cho demo, có backoff khi lỗi và dừng polling dày sau deadline. 202 chưa phải APPROVED. Nếu HTTP mất phản hồi, Web resolve theo request key; 404 vẫn chưa chứng minh request không tới. Retry API cùng khóa phải có kết quả xác định; không tạo khóa mới để tự phát lại.

## 7. Hai kết nối TCP

### 7.1 Vai trò và cấu hình

| Chặng | Phương án đề xuất | Căn cứ và trạng thái |
|---|---|---|
| ACQ ↔ NAPAS | ACQ Client, NAPAS Server | Theo Part IV §6.1.1 tr.25; chờ hai nhóm chốt endpoint |
| NAPAS ↔ WAY4 | WAY4 TS Client, NAPAS Server | Phù hợp mô hình member Client trong Part IV; phải kiểm tra adapter thực tế |
| NAPAS ↔ WAY4 thay thế | NAPAS Client, WAY4 TS Server | Chỉ dùng nếu cấu hình TS được cấp yêu cầu; không suy từ vai trò Issuer |

TCP Client vẫn nhận request trên kết nối đã mở. WAY4 chủ động connect không có nghĩa WAY4 chỉ gửi request. NAPAS có thể gửi 0200 tới WAY4 trên socket do WAY4 khởi tạo.

NAPAS cần listener/binding riêng để phân biệt ACQ và Issuer trong phương án hai member Client. LISTEN chỉ có ở đầu Server; ESTABLISHED cho biết socket đã kết nối, chưa chứng minh sign-on/key/dialect sẵn sàng.

| Tham số cần bàn giao | ACQ–NAPAS | NAPAS–WAY4 |
|---|---|---|
| logical connection ID, TCP role | Bắt buộc | Bắt buộc |
| remote host/port hoặc local bind host/port | TBD, nhóm NAPAS cấp | TBD, người quản lý TS xác nhận |
| adapter/transport/dialect/version | Profile ACQ–NAPAS phải ký nhận | Tên/version và cấu hình TS thực tế |
| charset, bitmap, header/TPDU, length prefix | TBD; có byte mẫu | TBD; có byte mẫu |
| connect/write/response/idle/echo timeout | Có đơn vị và giá trị cấu hình | Có đơn vị, thống nhất với timeout NAPAS |
| sign-on/sign-off/echo/key exchange | Theo profile đã chốt | Theo TS đã xác minh |
| BIN/IIN, DE32, TID/MID, MCC, currency | Danh sách dữ liệu test được cấp | Routing và terminal/account tương ứng |
| PIN/MAC/key reference | Q-04 | Q-04; không chia sẻ khóa rõ trong tài liệu |

Không điền IP/port giả thành thông số đã được cấp. Đề xuất timeout lab khởi điểm: connect 3s, write 3s, response 30s, echo idle 30s và echo response 5s; tất cả là cấu hình để thử, không phải thời hạn NAPAS. Timeout hai chặng cần thống nhất theo Q-05, không dùng mặc định để kết luận đạt chuẩn.

### 7.2 Keep connection và gửi/nhận

Một socket lâu dài cho mỗi binding trong demo; một reader, một hàng writer tuần tự; nhiều pending được matching độc lập. TCP có thể chia một frame thành nhiều read hoặc gộp nhiều frame trong một read: parser giữ buffer và giới hạn frame size theo profile. Không coi một read là một message.

Connection state: DISCONNECTED → CONNECTING → CONNECTED → SESSION_READY, khi sign-on/key yêu cầu đã hoàn tất. Nếu profile không cần sign-on, điều kiện READY là socket + kiểm tra cấu hình; phải có quyết định này trong hợp đồng. Readiness nghiệp vụ khác liveness HTTP.

Đề xuất reconnect backoff 1, 2, 4, 8, 16, 30s có jitter; không replay giao dịch tài chính gốc. TCP keepalive phát hiện lỗi transport, không thay thế 0800/0810 nếu profile yêu cầu. Echo timeout đóng phiên và reconnect có event. Không để sign-on/echo dùng chung correlation như giao dịch tài chính.

### 7.3 NAPAS chuyển phản hồi và matching hai chặng

NAPAS lưu liên kết ACQ request ↔ Issuer request: inbound logical connection, connection generation, khóa gốc, khóa sau transform, route BIN, outbound peer, deadline và trạng thái. Khi nhận Issuer response phải tìm đúng pending, xác thực MTI/echo, thực hiện transform theo dialect đã chốt và chuyển về ACQ tương ứng. Không broadcast hoặc chọn socket gần nhất.

Nếu WAY4 tạo STAN/RRN khác, NAPAS cần bảng ánh xạ hai chặng và khôi phục trường echo cho ACQ. Việc NAPAS ACK reversal trước khi WAY4 xử lý phải được ghi nhận thành hai sự kiện riêng.

Đề xuất ACQ matching bằng logical peer/profile + expected response MTI + DE7/11/32/37/41 và kiểm tra echo DE3/4/49, PAN nếu có bằng token/HMAC nội bộ. Khóa cuối cùng phải được hai bên kiểm chứng bằng vector, không dùng amount hoặc STAN riêng lẻ. DE63 ghi sau khi nhận từ NAPAS và dùng cho liên kết/reversal theo profile. Connection generation phục vụ chẩn đoán, không phải điều kiện duy nhất khiến response sau reconnect bị bỏ. Pending/correlation phải sống qua restart và có thời hạn lưu đủ dài so với cửa sổ late response đã thỏa thuận.

## 8. Trạng thái và quy tắc dữ liệu

| Chiều trạng thái | Giá trị đề xuất | Ý nghĩa |
|---|---|---|
| Delivery | ACCEPTED, SENDING, WAITING_RESPONSE, RESPONSE_RECEIVED, FAILED_NOT_SENT, SENT_UNKNOWN, TIMED_OUT | Bằng chứng gửi/nhận |
| Business | NOT_EVALUATED, APPROVED, DECLINED, UNKNOWN | Kết quả từ profile và response hợp lệ |
| Cash device | NOT_ATTEMPTED, FULL_DISPENSED, NOT_DISPENSED | Mô phỏng thiết bị, độc lập tài chính |
| Reversal | NOT_EVALUATED, ACKNOWLEDGED, REJECTED, UNKNOWN | Không ghi đè business của gốc |
| Data quality | NOT_PRESENT, VALID, INVALID, OVERFLOW | Chất lượng số dư/sao kê |
| Review | NONE, REQUIRED, RESOLVED | Bất thường cần xem xét; quyết định có audit |

Giữ timedOutAt dù sau đó nhận response. Response trùng không gây tác dụng lặp; response mâu thuẫn giữ bằng chứng trước và đánh dấu review. Nếu late response đang đua với reversal, khóa gốc và quy tắc chuyển trạng thái phải bảo đảm không ghi nhận đã trả tiền hoặc hủy nghĩa vụ reversal một cách suy đoán.

ACQ không tự tính số dư, không ghi ledger của Issuer. Tiền trong DB dùng integer minor units hoặc decimal chính xác; đề xuất minor units + currency exponent theo profile. Web VND nguyên phải chuyển sang minor units đúng một lần. Không dùng floating point. Giới hạn amount cấu hình theo profile/dữ liệu được cấp; chưa chốt mức tối đa từ fixture cũ.

## 9. Thiết kế UI/UX mức chức năng

| Màn hình | Nội dung và hành vi |
|---|---|
| Trang vào | Chọn POS/ATM; nhãn môi trường test; trạng thái kết nối đã lọc |
| POS | Retail, Balance; terminal/MID, thẻ che; amount chỉ Retail |
| ATM | Cash, Balance, Mini Statement; bàn phím nhập amount nếu Cash |
| Xác nhận | Nghiệp vụ, terminal, thẻ che, amount/currency nếu áp dụng, môi trường; chỉ gửi sau xác nhận |
| Đang xử lý | Execution ID, trạng thái tiếp nhận/chờ; khóa nút gửi; có thể rời màn hình rồi tra lại |
| Kết quả | Approved/declined/unknown rõ; RC; số dư/sao kê có quality; Cash có bước ghi kết quả trả tiền riêng |
| Lịch sử/chi tiết | Bộ lọc, timeline, trace đã lọc, timeout/late, liên kết reversal và lý do bị chặn |
| Cấu hình/trạng thái | Peer, profile/version, READY/disconnected, thời điểm lỗi; không lộ key/track/PIN |

Đây là bố cục chức năng để duyệt, chưa phải mockup giao diện đã được chọn. Responsive web, trạng thái không chỉ biểu diễn bằng màu; nhãn tiếng Việt; hiển thị thời gian Asia/Saigon kèm offset khi cần. UI giữ request key/ID nhưng không lưu PIN/track/PAN rõ trong localStorage. In Mini Statement là preview/in trình duyệt đề xuất, không cần máy in vật lý.

## 10. API đề xuất

| API | Ý nghĩa |
|---|---|
| GET /api/catalog | Terminal, merchant, thẻ test che và capabilities |
| POST /api/executions | Tạo Retail/Cash/Balance/Mini; Idempotency-Key bắt buộc |
| GET /api/submissions/{key} | Resolve chỉ đọc, đúng actor |
| GET /api/executions, GET /api/executions/{id} | Lịch sử và chi tiết đã lọc |
| POST /api/executions/{id}/cash-result | Ghi kết quả thiết bị sau kiểm tra điều kiện |
| GET /api/executions/{id}/reversal-eligibility | Lý do cho phép/chặn/cần review |
| POST /api/executions/{id}/reversals | Reversal gốc xác định; có khóa và policy |
| GET /api/connections | Trạng thái peer/session; quyền phù hợp |

Tạo mới: 202; replay hợp lệ: cùng execution; sai input: 400/422 theo hợp đồng được chốt; chưa xác thực: 401; không có quyền: 403 hoặc 404 chống lộ ID; key khác body: 409. Payload không cho client tự đặt STAN/RC/businessOutcome/DE tùy ý. Card reference được kiểm tra theo môi trường/capability.

## 11. Thiết kế DB khái niệm

| Thực thể | Nội dung chính / ràng buộc |
|---|---|
| actors | ID, role; không lưu mật khẩu rõ nếu dùng đăng nhập |
| merchants | internal ID, MID wire, tên, MCC, active, environment |
| terminals | TID wire, POS/ATM, merchant nullable cho ATM, capabilities, acceptor config |
| test_card_refs | Alias, PAN masked, BIN metadata, fixture/provider reference, environment; không chứa full track/PIN |
| connection_versions | Peer/role/endpoint/profile/framing/timeouts/security references; version bất biến |
| executions | UUID, actor, type, channel, amount nullable, currency, terminal/card ref, trạng thái, timestamps, config snapshot |
| submissions | Actor + key UNIQUE, canonical payload hash, execution ID; giữ qua thời gian retry đã thỏa thuận |
| send_attempts | Execution, intent time, write start/end, certainty, connection generation; ràng buộc claim một worker |
| correlations | Expected MTI, DE7/11/32/37/41, echo digest, profile, deadline; index lookup và chống trùng khóa đang hoạt động |
| messages | Execution nullable, direction, MTI/RC, DE đã lọc, receivedAt, fingerprint; append-only |
| events | Execution, event type, actor, timestamp, evidence reference; append-only |
| balance_observations | Execution/message, available/ledger, sign/currency/value, quality; không coi là balance hiện tại |
| statement_items | Execution/message, thứ tự, date/type/C-D/amount/balance/overflow; tối đa 10 mục hợp lệ |
| reversal_links | Original, reversal, reason, policy version, trigger, status; khóa chống child trùng theo policy |
| audit_events | Thay config, thao tác Cash/review/reversal; trước/sau đã lọc |

Quan hệ: actor 1–N execution; execution 1–N attempts/messages/events; execution 0–N observations/items; original 0–N reversal attempts theo policy được duyệt. Một nghĩa vụ reversal chỉ có một logical child; protocol retransmission nếu được duyệt là attempt của child đó, không tạo reversal mới. DB transaction khóa gốc khi Cash/reversal cạnh tranh.

Không lưu full track/PIN/PIN block/key vào DB hoặc trace. Dữ liệu fixture tổng hợp lấy từ provider/secret file có quyền giới hạn; sau restart muốn dựng reversal phải có nguồn hợp lệ và context gốc, không lấy lại từ trace đã che. Chốt retention (đề xuất 30 ngày cho bằng chứng demo) trước triển khai; không tự áp quy định retention production.

## 12. Phi chức năng và triển khai

- Đề xuất một instance, tối đa 5 giao dịch pending đồng thời cho demo; đây là mục tiêu thử nghiệm, chưa phải yêu cầu công ty.
- Lưu ACCEPTED/snapshot/event nguyên tử; DB lỗi trước nhận thì không gửi; lỗi DB sau I/O phải giữ kết quả chưa chắc chắn và có recovery.
- Log có executionId/connectionId/STAN/RRN đã lọc; lỗi theo giai đoạn connect/frame/parse/match/business.
- Secret qua cấu hình môi trường/provider reference; không commit key hoặc tài khoản được cấp.
- Docker Compose hoặc phương án tương đương tái lập được; config mẫu; schema migration; health và readiness riêng.
- Demo dùng dữ liệu test và mạng được cấp. Không có tuyên bố đạt chuẩn PCI/NAPAS từ bộ test nội bộ.

## 13. Mốc một tháng đề xuất

Đây là khung khả thi để duyệt, chưa phải kế hoạch task triển khai. Các ngày tính theo Asia/Saigon.

| Mốc | Đầu ra | Điều kiện |
|---|---|---|
| 02–08/11 | Chốt hợp đồng hai chặng, skeleton thiết kế; Retail Web/API/DB/ISO tới peer NAPAS | Framing, TID/MID, vectors và người phụ trách TS được xác định |
| 09–15/11 | Retail toàn tuyến khi có WAY4; TCP/timeout/matching ổn định; Balance | Chốt môi trường/data/PIN và mapping RC |
| 16–22/11 | Cash/device outcome, Mini Statement và Reversal theo policy | DE48, DE54, bảo mật và reversal được xác nhận |
| 23–29/11 | Kiểm thử đủ năm luồng, lỗi/restart/concurrency; triển khai máy sạch | Có cửa sổ test tích hợp được đặt trước |
| 30/11–02/12 | Sửa lỗi cuối, tập demo, báo cáo và bàn giao | Không mở chức năng mới |

Reversal được thiết kế ngay tuần đầu để Retail không bị sai lifecycle; mốc tuần ba là hoàn thiện và demo chức năng. Đề xuất có peer NAPAS test trước 06/11, quyền/môi trường WAY4 trước 09/11 và kiểm chứng Retail WAY4 trước 12/11. Nếu trễ, báo người hướng dẫn tác động tới nghiệm thu; không tự bỏ nghiệp vụ hoặc đổi nghiệm thu toàn tuyến thành mock.

## 14. Điểm mở và cổng kiểm chứng

| ID | Cần quyết định/kiểm chứng | Ai trả lời | Chặn phần nào |
|---|---|---|---|
| Q-01 | Ngày báo cáo chính thức và lịch nhận môi trường/dữ liệu WAY4 | Sinh viên/người hướng dẫn | Chốt lịch và nghiệm thu toàn tuyến |
| Q-02 | Vai trò TCP chặng WAY4; adapter/transport/dialect và endpoints hai chặng | Nhóm NAPAS + quản lý TS | Kết nối thực |
| Q-03 | Length prefix, header/TPDU, bitmap, charset, byte mẫu và transformation | Hai nhóm + TS | Codec/profile wire |
| Q-04 | PIN format, key/provider/TPK-ZPK-MAC, HSM hoặc ngoại lệ lab được duyệt | Người hướng dẫn + TS | ATM và Reversal tương thích |
| Q-05 | Timeout, sign-on/echo, trách nhiệm auto reversal, retransmission và nghĩa ACK | Hai nhóm + TS | Lifecycle ngoại lệ |
| Q-06 | Thẻ/account/BIN/TID/MID và hỗ trợ năm nghiệp vụ tại WAY4 | TS + hai nhóm | Nghiệp vụ toàn tuyến |
| Q-07 | DE48 trailer/charset/0 dòng, DE54 và trường mâu thuẫn DE15/38/32 | Hai nhóm + TS | Parser và reversal golden vectors |
| Q-08 | RC mapping và cách kiểm chứng Issuer đã xử lý reversal | TS/người hướng dẫn | Kết quả và test oracle |
| Q-09 | Stack, xác thực demo và mức sửa cấu hình trên UI | Sinh viên | Thiết kế kỹ thuật chi tiết |

Chưa có câu trả lời không có nghĩa bỏ chức năng. Phần đã rõ có thể phát triển độc lập sau khi thiết kế được duyệt; profile đích chưa có dữ liệu thì test tích hợp ghi BLOCKED. Không điền giả các đáp án này vào hợp đồng chính thức.

## 15. Hồ sơ bàn giao và duyệt

Thiết kế này + business spec + test spec; hợp đồng tích hợp hai nhóm có version; cấu hình mẫu; bộ golden vectors; hướng dẫn triển khai; báo cáo kết quả kèm evidence; kịch bản demo năm nghiệp vụ; danh sách giới hạn/điểm chưa nghiệm thu.

Người dùng đã duyệt phương án theo từng luồng; chưa duyệt bản thiết kế 0.1. Không có kết quả test hoặc tính năng nào được tuyên bố đã triển khai trong bộ tài liệu này. Sau khi duyệt thiết kế mới lập kế hoạch triển khai chi tiết.

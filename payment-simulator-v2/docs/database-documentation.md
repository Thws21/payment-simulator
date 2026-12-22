# Cơ sở dữ liệu ACQ Simulator v2

## Phạm vi và nguồn đáng tin cậy

Tài liệu ngày 11/12/2026, chỉ bao gồm toàn bộ schema ứng dụng trong payment-simulator-v2, theo ngữ cảnh yêu cầu DB mới v2. Không gộp payment-simulator/backend (legacy), SQL đề xuất trong tmp/db-validation hoặc kế hoạch cũ vì chúng không nằm trên đường migration chạy của v2.

Nguồn chính là backend/src/main/resources/db/v2-migration/V1__acq_v2_schema.sql. Đây là migration duy nhất trong đường Flyway được cấu hình; đã rà CREATE/ALTER TABLE và các function, trigger, index. application.yml đặt Hibernate ddl-auto: validate nên entity không tự tạo hay thay đổi schema. infra/compose.v2.yaml chỉ định PostgreSQL 17, database acq_simulator_v2; DatabaseSafetyGuard yêu cầu URL khớp tên DB kết thúc _v2 và cùng datasource cho Flyway.

Không truy vấn được DB đang chạy: Docker API từ chối quyền truy cập. Vì vậy đây là cấu trúc có thể tái lập từ source hiện tại, chưa xác nhận có hay không drift trên instance triển khai. flyway_schema_history là bảng kỹ thuật do Flyway quản lý, không có DDL sở hữu bởi dự án và chưa đọc catalog trực tiếp; không tự suy đoán cột hoặc thêm vào ERD. Tổng số bên dưới không bao gồm bảng đó. Session HTTP không có migration bảng session và cấu hình persistent: false; không tự thêm bảng session.

## Thống kê

| Hạng mục | Số lượng |
|---|---:|
| Bảng nghiệp vụ | 13 |
| Cột | 104 |
| Khóa chính | 13 |
| Khóa ngoại / quan hệ khai báo | 19 |
| PK phức hợp / FK phức hợp | 0 / 0 |
| Quan hệ FK có cột duy nhất (1:1 tối đa) | 4 |
| Quan hệ FK còn lại (1:N tối đa) | 15 |
| UNIQUE ngoài PK | 6 |
| Index CREATE INDEX bổ sung | 9 |

Không có PostgreSQL enum tự định nghĩa: các danh mục trạng thái được lưu bằng varchar kèm CHECK; DBML giữ nguyên kiểu varchar. events.id là bigint GENERATED ALWAYS AS IDENTITY; các UUID có default gen_random_uuid() được giữ nguyên. Không có bảng nối thuần túy N:N hay khóa phức hợp. transactions, submissions, transaction_reviews liên kết nhiều đối tượng nhưng là bản ghi nghiệp vụ độc lập, không phải lý do để tự thêm quan hệ N:N.

## Phân hệ và danh sách bảng

| Phân hệ | Bảng | Chức năng | Số cột |
|---|---|---|---:|
| identity | users | Tài khoản, phân quyền và hiệu lực xác thực | 11 |
| catalog | merchants | Đơn vị chấp nhận thanh toán POS | 8 |
| catalog | terminals | Danh mục thiết bị POS và ATM | 12 |
| catalog | test_cards | Danh mục thẻ kiểm thử với dữ liệu nhạy cảm mã hóa | 8 |
| transaction_lifecycle | transactions | Thông tin gốc và snapshot giao dịch | 9 |
| transaction_lifecycle | transaction_processing | Trạng thái gửi, quyền worker và thời hạn phản hồi | 8 |
| transaction_lifecycle | transaction_results | Kết quả nghiệp vụ, nhả tiền, đảo và rà soát | 8 |
| transaction_lifecycle | submissions | Receipt lệnh và chống thực hiện trùng | 8 |
| transaction_lifecycle | send_attempts | Lần gửi duy nhất của mỗi giao dịch | 7 |
| journal_review | messages | Nhật ký bản tin ISO 8583 đã lọc dữ liệu | 10 |
| journal_review | events | Nhật ký sự kiện nghiệp vụ và audit | 7 |
| journal_review | transaction_reviews | Lịch sử ghi chú và xác nhận rà soát | 6 |
| iso_numbering | stan_counters | Bộ đếm STAN theo ngày UTC | 2 |

## Từ điển cột

Dấu — trong default nghĩa là SQL không khai báo DEFAULT; NULL được phép nếu cột không NOT NULL. PK ngầm NOT NULL trong PostgreSQL. Các CHECK được giữ nguyên biểu thức trong database.dbml, không đổi tên hay rút gọn điều kiện.

### users

| Cột | Kiểu SQL | NOT NULL | Khóa | Default | Ý nghĩa |
|---|---|---|---|---|---|
| id | uuid | Có | PK | gen_random_uuid() | Định danh bản ghi |
| username | varchar(50) | Có | UNIQUE | — | Tên đăng nhập |
| display_name | varchar(100) | Có | — | — | Tên hiển thị |
| password_hash | text | Có | — | — | Mật khẩu đã băm |
| role | varchar(10) | Có | — | — | Vai trò ADMIN hoặc TESTER |
| status | varchar(10) | Có | — | 'ACTIVE' | Trạng thái tài khoản |
| auth_version | bigint | Có | — | 1 | Phiên bản xác thực để kiểm tra hiệu lực phiên |
| created_by | uuid | Không | FK | — | Người tạo |
| created_at | timestamptz | Có | — | now() | Thời điểm tạo |
| updated_at | timestamptz | Có | — | now() | Thời điểm cập nhật |
| deleted_at | timestamptz | Không | — | — | Thời điểm xóa mềm |

### merchants

| Cột | Kiểu SQL | NOT NULL | Khóa | Default | Ý nghĩa |
|---|---|---|---|---|---|
| id | uuid | Có | PK | gen_random_uuid() | Định danh bản ghi |
| mid | varchar(15) | Có | UNIQUE | — | Mã merchant, đúng 15 ký tự ASCII in được |
| name | varchar(200) | Có | — | — | Tên hiển thị của đối tượng |
| mcc | varchar(4) | Có | — | — | Mã ngành nghề, 4 chữ số |
| location | varchar(40) | Có | — | — | Địa điểm, ASCII in được |
| active | boolean | Có | — | true | Cho phép sử dụng |
| created_at | timestamptz | Có | — | now() | Thời điểm tạo |
| updated_at | timestamptz | Có | — | now() | Thời điểm cập nhật |

### terminals

| Cột | Kiểu SQL | NOT NULL | Khóa | Default | Ý nghĩa |
|---|---|---|---|---|---|
| id | uuid | Có | PK | gen_random_uuid() | Định danh bản ghi |
| name | varchar(200) | Có | — | — | Tên hiển thị của đối tượng |
| terminal_type | varchar(3) | Có | — | — | Loại POS hoặc ATM |
| tid | varchar(8) | Có | UNIQUE | — | Mã terminal, đúng 8 ký tự ASCII in được |
| merchant_id | uuid | Không | FK | — | Merchant của POS; ATM để NULL |
| operator_name | varchar(200) | Không | — | — | Tên đơn vị vận hành ATM |
| acceptor_id | varchar(15) | Không | — | — | Mã đơn vị chấp nhận của ATM, 15 ký tự |
| mcc | varchar(4) | Không | — | — | Mã ngành nghề, 4 chữ số |
| location | varchar(40) | Có | — | — | Địa điểm, ASCII in được |
| active | boolean | Có | — | true | Cho phép sử dụng |
| created_at | timestamptz | Có | — | now() | Thời điểm tạo |
| updated_at | timestamptz | Có | — | now() | Thời điểm cập nhật |

### test_cards

| Cột | Kiểu SQL | NOT NULL | Khóa | Default | Ý nghĩa |
|---|---|---|---|---|---|
| id | uuid | Có | PK | gen_random_uuid() | Định danh bản ghi |
| name | varchar(200) | Có | — | — | Tên hiển thị của đối tượng |
| masked_pan | varchar(32) | Có | — | — | Số thẻ che bằng dấu sao, giữ 4 số cuối |
| protected_payload | bytea | Có | — | — | PAN, expiryYymm và track2 mã hóa AES-256-GCM; không phải dữ liệu rõ |
| active | boolean | Có | — | true | Cho phép sử dụng |
| created_by | uuid | Có | FK | — | Người tạo |
| created_at | timestamptz | Có | — | now() | Thời điểm tạo |
| updated_at | timestamptz | Có | — | now() | Thời điểm cập nhật |

### transactions

| Cột | Kiểu SQL | NOT NULL | Khóa | Default | Ý nghĩa |
|---|---|---|---|---|---|
| id | uuid | Có | PK | gen_random_uuid() | Định danh bản ghi |
| transaction_type | varchar(20) | Có | — | — | RETAIL, CASH, BALANCE_INQUIRY, MINI_STATEMENT hoặc REVERSAL |
| requested_by | uuid | Có | FK | — | Người yêu cầu giao dịch |
| terminal_id | uuid | Có | FK | — | Thiết bị thực hiện |
| test_card_id | uuid | Có | FK | — | Thẻ kiểm thử sử dụng |
| original_transaction_id | uuid | Không | FK, UNIQUE | — | Giao dịch gốc của REVERSAL; UNIQUE giới hạn một đảo trên mỗi giao dịch gốc |
| amount_minor | bigint | Không | — | — | Số tiền nguyên theo đơn vị ứng dụng; SQL không có cột currency |
| transaction_snapshot | jsonb | Có | — | — | Snapshot requestedBy, terminal, card và settings tại lúc tạo |
| iso_context | jsonb | Có | — | '{}' | Ngữ cảnh ISO: profile, acquirerId, STAN, RRN, MTI, processingCode, thời gian và timeout |

### transaction_processing

| Cột | Kiểu SQL | NOT NULL | Khóa | Default | Ý nghĩa |
|---|---|---|---|---|---|
| transaction_id | uuid | Có | PK, FK | — | Giao dịch liên quan |
| delivery_status | varchar(30) | Có | — | 'ACCEPTED' | Trạng thái truyền nhận; độc lập với kết quả nghiệp vụ |
| dispatch_token | uuid | Không | — | — | Token worker nhận quyền xử lý gửi |
| accepted_at | timestamptz | Có | — | now() | Thời điểm tiếp nhận giao dịch |
| send_started_at | timestamptz | Không | — | — | Thời điểm bắt đầu gửi |
| response_deadline_at | timestamptz | Không | — | — | Hạn chờ phản hồi |
| timed_out_at | timestamptz | Không | — | — | Thời điểm ghi nhận timeout |
| response_received_at | timestamptz | Không | — | — | Thời điểm nhận phản hồi |

### transaction_results

| Cột | Kiểu SQL | NOT NULL | Khóa | Default | Ý nghĩa |
|---|---|---|---|---|---|
| transaction_id | uuid | Có | PK, FK | — | Giao dịch liên quan |
| business_outcome | varchar(20) | Không | — | — | Kết quả nghiệp vụ giao dịch không phải REVERSAL |
| cash_outcome | varchar(20) | Không | — | — | Kết quả nhả tiền; chỉ áp dụng CASH |
| reversal_outcome | varchar(20) | Không | — | — | Kết quả đảo; chỉ áp dụng REVERSAL |
| response_code | varchar(2) | Không | — | — | Mã phản hồi nghiệp vụ, tối đa 2 ký tự; SQL không kiểm tra định dạng |
| result_message_id | uuid | Không | FK | — | Bản tin nhận hợp lệ làm căn cứ kết quả |
| result_data | jsonb | Không | — | — | Dữ liệu kết quả bổ sung, như số dư hoặc sao kê |
| review_status | varchar(10) | Có | — | 'NONE' | NONE, REQUIRED hoặc REVIEWED |

### submissions

| Cột | Kiểu SQL | NOT NULL | Khóa | Default | Ý nghĩa |
|---|---|---|---|---|---|
| id | uuid | Có | PK | gen_random_uuid() | Định danh bản ghi |
| actor_id | uuid | Có | FK | — | Người thực hiện; NULL được phép ở audit hệ thống |
| idempotency_key | uuid | Có | — | — | Khóa chống lặp trong phạm vi actor |
| command_type | varchar(30) | Có | — | — | Loại lệnh được tiếp nhận |
| request_hash | varchar(64) | Có | — | — | Hash yêu cầu dạng 64 ký tự hex thường |
| transaction_id | uuid | Có | FK | — | Giao dịch liên quan |
| result_snapshot | jsonb | Có | — | — | Kết quả lệnh đã lưu để trả lại cho yêu cầu lặp |
| created_at | timestamptz | Có | — | now() | Thời điểm tạo |

### send_attempts

| Cột | Kiểu SQL | NOT NULL | Khóa | Default | Ý nghĩa |
|---|---|---|---|---|---|
| id | uuid | Có | PK | gen_random_uuid() | Định danh bản ghi |
| transaction_id | uuid | Có | FK, UNIQUE | — | Giao dịch liên quan |
| started_at | timestamptz | Có | — | now() | Thời điểm bắt đầu lần gửi |
| finished_at | timestamptz | Không | — | — | Thời điểm kết thúc lần gửi |
| result | varchar(20) | Có | — | 'STARTED' | Mức chắc chắn của lần gửi |
| error_code | varchar(100) | Không | — | — | Mã lỗi gửi |
| error_summary | text | Không | — | — | Mô tả lỗi gửi |

### messages

| Cột | Kiểu SQL | NOT NULL | Khóa | Default | Ý nghĩa |
|---|---|---|---|---|---|
| id | uuid | Có | PK | gen_random_uuid() | Định danh bản ghi |
| transaction_id | uuid | Không | FK | — | Giao dịch liên quan |
| direction | varchar(10) | Có | — | — | OUTBOUND hoặc INBOUND |
| mti | varchar(4) | Không | — | — | Message Type Indicator, 4 chữ số khi có |
| safe_fields | jsonb | Có | — | — | Các trường ISO đã lọc để lưu an toàn |
| parse_status | varchar(10) | Có | — | — | VALID, INVALID hoặc UNKNOWN |
| parse_error | text | Không | — | — | Chi tiết lỗi phân tích |
| fingerprint | varchar(64) | Không | — | — | Dấu vân tay bản tin nhận dạng hex 64 ký tự; OUTBOUND phải NULL |
| observed_at | timestamptz | Có | — | — | Thời điểm quan sát bản tin |
| recorded_at | timestamptz | Có | — | now() | Thời điểm ghi bản tin vào DB |

### events

| Cột | Kiểu SQL | NOT NULL | Khóa | Default | Ý nghĩa |
|---|---|---|---|---|---|
| id | bigint | Có | PK | GENERATED ALWAYS AS IDENTITY | Định danh bản ghi |
| transaction_id | uuid | Không | FK | — | Giao dịch liên quan |
| message_id | uuid | Không | FK | — | Bản tin liên quan |
| actor_id | uuid | Không | FK | — | Người thực hiện; NULL được phép ở audit hệ thống |
| event_type | varchar(100) | Có | — | — | Loại sự kiện; không có enum CHECK toàn bộ danh mục |
| details | jsonb | Có | — | '{}' | Chi tiết sự kiện dạng object JSON |
| occurred_at | timestamptz | Có | — | now() | Thời điểm xảy ra sự kiện |

### transaction_reviews

| Cột | Kiểu SQL | NOT NULL | Khóa | Default | Ý nghĩa |
|---|---|---|---|---|---|
| id | uuid | Có | PK | gen_random_uuid() | Định danh bản ghi |
| transaction_id | uuid | Có | FK | — | Giao dịch liên quan |
| reviewed_by | uuid | Có | FK | — | Người rà soát |
| action | varchar(20) | Có | — | — | NOTE_ADDED hoặc MARKED_REVIEWED |
| note | varchar(2000) | Có | — | — | Nội dung ghi chú bắt buộc, 1–2000 ký tự sau trim |
| created_at | timestamptz | Có | — | now() | Thời điểm tạo |

### stan_counters

| Cột | Kiểu SQL | NOT NULL | Khóa | Default | Ý nghĩa |
|---|---|---|---|---|---|
| utc_day | date | Có | PK | — | Ngày UTC, khóa của bộ đếm |
| last_value | integer | Có | — | — | STAN gần nhất trong khoảng 1–999999 |

## Quan hệ

Bảng dưới ghi hướng cha → con. Cột con NOT NULL tham chiếu đúng một cha; cột nullable tham chiếu 0..1 cha. Ở phía cha thường có 0..N con; cột FK UNIQUE/PK giới hạn 0..1 con. processing/result còn được trigger nâng thành bắt buộc 1:1 tại commit. Tất cả FK không chỉ định ON DELETE/ON UPDATE nên PostgreSQL mặc định NO ACTION cho cả hai; DBML ghi rõ mặc định này. FK không khai báo DEFERRABLE; các constraint trigger deferred bên dưới là cơ chế riêng.

| Cha | FK ở bảng con | Con → cha | Cha → con |
|---|---|---|---|
| users.id | users.created_by | 0..1 | 0..N |
| merchants.id | terminals.merchant_id | 0..1 | 0..N |
| users.id | test_cards.created_by | 1 | 0..N |
| users.id | transactions.requested_by | 1 | 0..N |
| terminals.id | transactions.terminal_id | 1 | 0..N |
| test_cards.id | transactions.test_card_id | 1 | 0..N |
| transactions.id | transactions.original_transaction_id | 0..1 | 0..1 |
| transactions.id | transaction_processing.transaction_id | 1 | 1 (trigger tại commit) |
| transactions.id | transaction_results.transaction_id | 1 | 1 (trigger tại commit) |
| users.id | submissions.actor_id | 1 | 0..N |
| transactions.id | submissions.transaction_id | 1 | 0..N |
| transactions.id | send_attempts.transaction_id | 1 | 0..1 |
| transactions.id | messages.transaction_id | 0..1 | 0..N |
| transactions.id | events.transaction_id | 0..1 | 0..N |
| messages.id | events.message_id | 0..1 | 0..N |
| users.id | events.actor_id | 0..1 | 0..N |
| transactions.id | transaction_reviews.transaction_id | 1 | 0..N |
| users.id | transaction_reviews.reviewed_by | 1 | 0..N |
| messages.id | transaction_results.result_message_id | 0..1 | 0..N |

Có hai FK tự tham chiếu: users.created_by và transactions.original_transaction_id. Quan hệ đảo là 0..1 ↔ 0..1 về mặt FK UNIQUE nullable, nhưng CHECK buộc chỉ REVERSAL mới có original_transaction_id. result_message_id không có UNIQUE: giữ quan hệ FK N:1 trên sơ đồ; trigger kiểm tra nguồn kết quả giới hạn thêm theo transaction_id, không tự thêm UNIQUE không tồn tại. Không khai báo trùng inline ref và Ref.

## Index và tính duy nhất

13 PK tạo index duy nhất ngầm. Sáu UNIQUE ngoài PK gồm users.username, merchants.mid, terminals.tid, transactions.original_transaction_id, send_attempts.transaction_id và submissions(actor_id, idempotency_key). UNIQUE nullable của PostgreSQL cho phép nhiều NULL. Ngoài ra có partial unique index one_application_per_message, chỉ áp dụng với RESPONSE_APPLIED.

```sql
CREATE UNIQUE INDEX one_application_per_message ON events(message_id) WHERE event_type = 'RESPONSE_APPLIED';
CREATE INDEX transaction_actor ON transactions(requested_by);
CREATE INDEX transaction_terminal ON transactions(terminal_id);
CREATE INDEX transaction_card ON transactions(test_card_id);
CREATE INDEX transaction_recent ON transaction_processing(accepted_at DESC, transaction_id);
CREATE INDEX message_timeline ON messages(transaction_id, recorded_at, id);
CREATE INDEX event_timeline ON events(transaction_id, id);
CREATE INDEX review_timeline ON transaction_reviews(transaction_id, created_at, id);
CREATE INDEX transaction_iso_context ON transactions USING gin(iso_context);
```

DBML khai báo các index B-tree thông thường và composite index. Do giới hạn tương thích: GIN giữ tên/cột và note USING gin, không khai báo sai type: btree; partial UNIQUE giữ tên/cột và SQL đầy đủ trong note/comment, không đặt unique trên toàn bộ message_id; DESC được giữ bằng cú pháp `(accepted_at [desc], transaction_id)` cùng SQL gốc. Các biểu diễn này phục vụ ERD, không đảm bảo xuất DBML thành SQL khôi phục chính xác mọi index. COLLATE "C" của username được giữ bằng note. IDENTITY dùng increment kèm note GENERATED ALWAYS AS IDENTITY để phân biệt với BY DEFAULT.

## CHECK và trigger liên bảng

Mọi CHECK cấp cột và cấp bảng trong baseline được đưa vào DBML. Các giới hạn độ dài, regex, danh mục trạng thái, cấu trúc object JSON và điều kiện NULL phụ thuộc loại nghiệp vụ được giữ nguyên. Các quy tắc bổ sung do trigger không thể thay thế bằng đường nối FK:

- immutable_history: cấm UPDATE/DELETE trên messages, events, transaction_reviews, submissions. Các bảng còn lại không có trigger bất biến này.
- transaction_state, processing_state, result_state: AFTER INSERT/UPDATE/DELETE, DEFERRABLE INITIALLY DEFERRED; giao dịch phải có đủ processing và result khi commit.
- REVERSAL có business_outcome NULL và reversal_outcome khác NULL; giao dịch khác thì ngược lại. cash_outcome khác NULL khi và chỉ khi CASH.
- Giao dịch gốc của REVERSAL phải là RETAIL/CASH, trùng số tiền, terminal và thẻ. UNIQUE original_transaction_id giới hạn tối đa một giao dịch đảo cho một giao dịch gốc.
- RETAIL bắt buộc POS; CASH/MINI_STATEMENT bắt buộc ATM. BALANCE_INQUIRY không bị trigger này giới hạn loại terminal; REVERSAL dùng cùng terminal giao dịch gốc.
- ACCEPTED/FAILED_NOT_SENT yêu cầu outcome NOT_EVALUATED; SENDING/WAITING_RESPONSE/SENT_UNKNOWN/TIMED_OUT yêu cầu UNKNOWN. RESPONSE_RECEIVED phải có result_message_id và outcome không phải NOT_EVALUATED; không diễn giải quá mức thành chỉ APPROVED/DECLINED.
- result_message_id phải trỏ tới INBOUND VALID cùng giao dịch, có event RESPONSE_APPLIED tương ứng. applied_response_source kiểm tra chiều ngược lại khi INSERT event, cũng deferred.
- Partial unique index ngăn cùng một message được áp dụng RESPONSE_APPLIED nhiều lần. Nó không biến mọi events.message_id thành duy nhất.

## Đối chiếu ORM và những điểm cần lưu ý

Đã rà toàn bộ entity, repository và các đường truy cập persistence trong backend/src/main/java; danh mục 13 @Table và @Column được đối chiếu với baseline. Các FK được map thành UUID ở entity thay vì @ManyToOne/@OneToOne, do đó không thể suy ra quan hệ chỉ từ annotation ORM. Entity cũng không khai báo đầy đủ UNIQUE, CHECK, default và index; migration là nguồn quyết định cho các phần này. UUID dùng GenerationType.UUID ở Java trong khi DB có default gen_random_uuid(): hai cơ chế cấp ID theo đường ghi, không phải cột khác nhau. events dùng GenerationType.IDENTITY.

Không có migration v2 thêm/xóa/đổi tên sau V1 trong source hiện tại. Test hoặc SQL tạm không được xem là migration production. Không phát hiện chênh lệch danh mục bảng/cột qua đối chiếu tự động; kết quả kiểm tra cụ thể ghi ở phần cuối.

Không có cột created_at trong transactions: thời điểm tiếp nhận nằm tại transaction_processing.accepted_at. Tên send_attempts ở dạng số nhiều nhưng UNIQUE(transaction_id) chỉ cho tối đa một bản ghi gửi mỗi giao dịch. Snapshot/JSON không được tách thành bảng hoặc quan hệ FK không có thật. updated_at có DEFAULT now(), baseline không có trigger tự cập nhật mỗi lần UPDATE; việc cập nhật thuộc code ứng dụng.

## Nguồn mã nguồn

- backend/src/main/resources/db/v2-migration/V1__acq_v2_schema.sql: DDL, FK, CHECK, index và trigger.
- backend/src/main/resources/application.yml: đường Flyway, Hibernate validate, session.
- infra/compose.v2.yaml và backend/src/main/java/vn/acq/simulator/config/DatabaseSafetyGuard.java: PostgreSQL và cách ly DB v2.
- backend/src/main/java/vn/acq/simulator/**/entity/*.java: mapping 13 bảng và các cột.
- Các repository/service/worker trong backend/src/main/java/vn/acq/simulator: cách sử dụng dữ liệu và truy vấn.
- transaction/dto/TransactionSnapshot.java, transaction/dto/IsoContextView.java, card/crypto/CardPayloadCipher.java: nghĩa snapshot, ISO và protected_payload.
- backend/src/test/java/vn/acq/simulator/SchemaMappingTest.java và SchemaConstraintsTest.java: đối chiếu ý định kiểm thử, không thay cho kết quả chạy test mới.
- [Cú pháp DBML chính thức](https://dbml.dbdiagram.io/docs/): cột, CHECK, index, Ref và cardinality.

## Kiểm tra

Đã chạy parser @dbml/core 13.1.1 ở chế độ dbmlv2: PASS. Chế độ parser dbml cũ không hỗ trợ CHECK; sử dụng parser mới để kiểm tra cú pháp CHECK hiện tại theo tài liệu chính thức.

Đã thực thi nguyên baseline SQL trên PGlite trong bộ nhớ (instance tạm, không có dữ liệu thực), đọc information_schema và pg_constraint để đối chiếu: PASS.

| Kiểm tra | Kết quả |
|---|---|
| 13 bảng, 104 cột | Khớp |
| Kiểu SQL và độ dài của từng cột | Khớp |
| NOT NULL và IDENTITY | Khớp |
| DEFAULT của từng cột | Khớp sau chuẩn hóa cast PostgreSQL |
| 13 PK, 19 FK và đầu tham chiếu | Khớp, không FK trùng |
| 51 CHECK | Khớp toàn bộ biểu thức, kể cả regex/backslash |
| ON DELETE / ON UPDATE | NO ACTION trong DBML, đúng mặc định DDL |
| 13 entity và danh sách @Column | Khớp với schema |

Đã rà 6 UNIQUE ngoài PK và 9 index bổ sung với DDL gốc; partial UNIQUE và GIN được ghi rõ giới hạn biểu diễn. Không chạy bộ test nghiệp vụ vì chỉ tạo tài liệu. Không kết nối hoặc chạy migration trên DB hiện có. Kiểm tra trên PGlite xác nhận cấu trúc baseline độc lập, không thay thế việc xác nhận catalog PostgreSQL 17 của môi trường triển khai. Công cụ parser chỉ được cài vào thư mục tạm ngoài repository.

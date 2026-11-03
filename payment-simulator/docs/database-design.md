# Thiết kế database — ACQ Simulator
Phiên bản 0.1 — 07/10/2026. PostgreSQL 16+; thiết kế đề xuất cho MVP.
Căn cứ: [Use case](use-cases.md), [Bảng chuyển trạng thái](transaction-states.md).
DDL: [V1__initial_acq_schema.sql](../backend/src/main/resources/db/migration/V1__initial_acq_schema.sql).

Bổ sung 19/10/2026: [V6__retail_mock_dataset.sql](../backend/src/main/resources/db/migration/V6__retail_mock_dataset.sql)
thêm `merchant_settlement_accounts` và danh mục [dữ liệu dùng chung V1](test-data.md).
Bảng mới lưu tài khoản nhận quyết toán giả lập của Merchant, chỉ MOCK/VND; chưa có hạch toán hoặc API quản trị.
FK `(merchant_id, environment)` giữ cùng môi trường; unique index giới hạn một tài khoản mặc định đang active cho mỗi Merchant.
Đây không phải tài khoản đích người dùng nhập cho Purchase và không thay đổi các snapshot cũ.
V7 (`V7__shared_payment_fixture_names.sql`) đổi mã danh mục thành `PAYMENT-V1-*` và đồng bộ reference
với `fixtures/payment-v1.json`; giữ nguyên UUID, số tài khoản và lịch sử. Thẻ/tài khoản nguồn có thể tái sử dụng
giữa các nghiệp vụ theo policy; tài khoản quyết toán Merchant vẫn có vai trò riêng.

V8 thêm `card_inputs`: owner/context, capture/PIN mode, masked PAN, payload mã hóa và expires_at.
Execution có unique FK `card_input_id`; source_profile_id nullable khi có nguồn nhập tay, nhánh legacy vẫn cần profile.
Thời hạn nguồn chỉ kiểm tra khi tiếp nhận mới; replay cùng khóa đọc execution cũ. Xem [luồng nguồn thẻ](card-input-flow.md).

## Ánh xạ đặc tả đầy đủ DE vào schema hiện có — Task 02

Nguồn: [đặc tả kỹ thuật đầy đủ DE](superpowers/specs/dac-ta-ky-thuat-va-kiem-thu-acq-pos-atm-day-du-de.docx),
§2.6, BR-05/13 và DB-01. Mô hình 15 thực thể được ánh xạ vào backend hiện có;
V1–V12 giữ nguyên, thay đổi schema bằng migration bổ sung.

| Thực thể trong đặc tả | Nơi lưu hiện tại / phần còn lại |
|---|---|
| actors | `app_users`; `requested_by` và các FK actor |
| merchants | `merchants`; thông tin lúc tiếp nhận giữ trong snapshot |
| terminals | `terminals`; POS/ATM, acceptor và defaults hiện có; capabilities đầy đủ thuộc task danh mục |
| test_card_refs | `test_profiles` giữ alias/reference đã che; `card_inputs` là nguồn được chuẩn bị theo owner/context; hợp đồng provider còn cần mở rộng |
| connection_configs | `connection_profiles`, `connection_versions`, `message_template_versions`, `reversal_policy_versions` và binding hiện hành |
| executions | `transaction_executions` với snapshot bất biến, số tiền `bigint` nullable, thời gian `timestamptz` và `version` |
| submissions | `requested_by`, `idempotency_key`, `request_hash`, `id` trên execution; UNIQUE(actor,key); `closed_submission_keys` giữ khóa đã khép |
| send_attempts | Execution `ACCEPTED` là nghĩa vụ gửi bền vững chưa claim; `send_attempts` ghi lần bắt đầu gửi thực tế, tối đa một lần theo policy hiện có |
| correlations | `correlation_data`, `execution_references`; V10 có UNIQUE(connection version, verification key), nghiêm hơn chỉ khóa đang active |
| messages | `messages` bất biến; `message_processing_events` ghi liên kết/áp dụng/trùng/mâu thuẫn nối tiếp |
| events | `transaction_events` bất biến |
| balance_observations | `balance_observations`; quality trong event `BALANCE_DATA_EVALUATED`; V13 bảo vệ nguồn phản hồi |
| statement_items | Chưa có; schema/parser Mini Statement thuộc Task 15, chưa quảng bá là nghiệp vụ đã hỗ trợ |
| reversal_links | `original_execution_id`, reason, policy version, outcome của child; UNIQUE(original) theo policy MVP, không tạo bảng liên kết trùng nghĩa |
| audit_events | `admin_audit_events` và event thao tác nghiệp vụ có actor |

`ExecutionService.create`/`reverse` là ranh giới tiếp nhận hiện có thay cho một wrapper
`persistAccepted` mới: khóa actor/key, lưu snapshot và event ACCEPTED trong cùng transaction.
Sau commit, `ExecutionRepository.nextRetail` tìm nghĩa vụ `ACCEPTED` bằng `FOR UPDATE SKIP LOCKED`
(tên lịch sử của phương thức; truy vấn dùng chung các nghiệp vụ). `start` chuyển sang SENDING,
tăng `version` và ghi attempt trong transaction trước socket I/O. Nếu chưa commit tiếp nhận
thì worker khác không thấy nghĩa vụ; rollback không để lại execution, intent hoặc event.
Phục hồi các lần đã bắt đầu gửi chuyển sang trạng thái chưa chắc chắn, không tự gửi lại.
Claim nhiều instance và session READY là phần lifecycle/transport tiếp theo.

V13 kiểm tra observation thuộc Balance approved, có bản tin INBOUND/VALID đúng môi trường và
connection version, cùng execution hoặc bản tin ban đầu chưa ghép đã có event APPLIED đúng execution.
Constraint được hoãn đến commit để observation và APPLIED có thể được ghi theo hai thứ tự
trong cùng transaction; vi phạm rollback toàn bộ transaction. Migration kiểm tra cả lịch sử cũ
và dừng nếu chưa nhất quán, không sửa hoặc xóa lịch sử để vượt ràng buộc.
Các FK lịch sử không cascade; trigger snapshot/history và revision V1 tiếp tục được dùng.

`SchemaTest` dùng PostgreSQL 17/Testcontainers để kiểm tra tiếp nhận nguyên tử, rollback,
queue claim/attempt, snapshot/history, revision, nguồn số dư và nâng cấp từ V12.

## 1. Mục tiêu và quyết định
- Một database cho một backend ACQ; chưa tách microservice.
- Retail, Cash, Balance Inquiry và Reversal cùng bảng transaction_executions.
- Mỗi lần thực thi là một bản ghi; Reversal có original_execution_id trỏ tới lần gốc.
- Dùng các bảng con cho bản tin, sự kiện, số dư và đánh giá kiểm thử để không phình một bảng duy nhất.
- Không có bảng sổ cái hoặc “số dư hiện tại” trong ACQ.
- Snapshot lưu dữ liệu đã dùng tại thời điểm chạy, không phụ thuộc tên/cấu hình đang sửa.
- MOCK và WAY4 là môi trường riêng; khóa ngoại nhiều cột chặn tham chiếu chéo.
- Không thiết kế trường MTI/processing code cố định khi chưa có giao diện WAY4. Các tham chiếu giao thức được lưu bằng execution_references và correlation_data.
- Dùng varchar + CHECK thay cho enum PostgreSQL để đổi danh sách bằng migration dễ hơn cho người mới.

**Giới hạn MVP có chủ đích:** một execution Reversal cho mỗi giao dịch gốc và một send_attempt cho mỗi execution. Kể cả Reversal FAILED_NOT_SENT/REJECTED, MVP chưa cho tạo lần Reversal khác. Đây là chính sách bảo thủ bổ sung của thiết kế, nghiêm hơn mức “một reversal đang hoạt động”; nếu cần retry phải đổi cả nghiệp vụ và migration. Không xóa bản ghi cũ để vượt giới hạn.

## 2. ERD tổng quan
Sơ đồ nhóm các quan hệ quan trọng; các khóa ngoại chi tiết có trong SQL.

```mermaid
erDiagram
    APP_USERS ||--o{ TRANSACTION_EXECUTIONS : requests
    TEST_PROFILES o|--o{ TRANSACTION_EXECUTIONS : source
    APP_USERS ||--o{ CARD_INPUTS : prepares
    CARD_INPUTS o|--o| TRANSACTION_EXECUTIONS : consumed_by
    MERCHANTS o|--o{ TERMINALS : owns_POS
    MERCHANTS ||--o{ MERCHANT_SETTLEMENT_ACCOUNTS : settles_to
    TERMINALS ||--o{ TRANSACTION_EXECUTIONS : used_by
    CONNECTION_PROFILES ||--o{ CONNECTION_VERSIONS : versions
    CONNECTION_VERSIONS ||--o{ TRANSACTION_EXECUTIONS : connects
    MESSAGE_TEMPLATE_VERSIONS ||--o{ TRANSACTION_EXECUTIONS : maps
    REVERSAL_POLICY_VERSIONS o|--o{ TRANSACTION_EXECUTIONS : governs
    TRANSACTION_EXECUTIONS o|--o| TRANSACTION_EXECUTIONS : reverses
    TRANSACTION_EXECUTIONS ||--o| SEND_ATTEMPTS : sends
    TRANSACTION_EXECUTIONS ||--o{ EXECUTION_REFERENCES : identifies
    TRANSACTION_EXECUTIONS ||--o{ TRANSACTION_EVENTS : records
    TRANSACTION_EXECUTIONS o|--o{ MESSAGES : initially_matches
    MESSAGES ||--o{ MESSAGE_PROCESSING_EVENTS : processing
    TRANSACTION_EXECUTIONS o|--o{ MESSAGE_PROCESSING_EVENTS : matched_to
    MESSAGES ||--o{ BALANCE_OBSERVATIONS : reports
    TRANSACTION_EXECUTIONS ||--o{ BALANCE_OBSERVATIONS : observes
    TEST_CASE_VERSIONS ||--o{ TEST_RUNS : runs
    TRANSACTION_EXECUTIONS o|--o{ TEST_RUNS : tested_by
    TEST_RUNS ||--o{ TEST_EVALUATIONS : evaluated
```

Đọc ví dụ: một execution có nhiều events, nhưng tối đa một execution Reversal trong MVP. Một message có thể chưa tìm thấy execution khi nhận.

## 3. Nhóm bảng và dữ liệu chính
| Bảng | Trường chính ngoài id | Trách nhiệm |
|---|---|---|
| app_users | username, password_hash, role, active | ADMIN/TESTER; hash mật khẩu do backend tạo |
| currencies | code, minor_units | Số chữ số phần nhỏ nhất; seed VND=0 |
| test_profiles | environment, code, display_name, masked_identifier, credential_ref, active | Hồ sơ thử; chỉ mã đã che và tham chiếu dữ liệu bảo vệ |
| merchants | environment, code, communication_code, name, active | Merchant bán lẻ |
| terminals | environment, code, communication_code, terminal_type, merchant_id, operator_name, defaults, active | POS thuộc merchant; ATM thuộc đơn vị quản lý |
| connection_profiles | environment, code, name, active | Danh tính logic và bật/tắt kết nối |
| connection_versions | profile_id, version_no, settings, secret_ref, created_by | Cấu hình không bí mật có phiên bản bất biến |
| message_template_versions | environment, code, version_no, transaction_type, definition, source_reference | Mẫu/mapping theo nghiệp vụ và căn cứ |
| reversal_policy_versions | environment, code, version_no, rules, source_reference | Chính sách reversal có phiên bản, không sửa lịch sử |
| transaction_executions | Xem mục 4 | Trung tâm vòng đời |
| execution_references | execution_id, reference_type, reference_value | STAN/RRN/tham chiếu do giao diện xác định |
| send_attempts | execution_id, started_at, finished_at, result, bytes_written, error_code | Dấu vết thao tác gửi |
| messages | environment, connection_version_id, execution_id nullable, direction, received_at, redacted_fields | Bản tin đã làm sạch, kể cả chưa ghép được |
| message_processing_events | message_id, execution_id nullable, result, related_message_id, detail | Lịch sử ghép/trùng/mâu thuẫn/áp dụng |
| transaction_events | execution_id, event_type, actor_id, occurred_at, recorded_at, details | Timeline bất biến |
| balance_observations | execution_id, message_id, balance_type, currency, amount_minor, observed_at | Một hoặc nhiều loại số dư của phản hồi |
| test_case_versions | code, version_no, title, transaction_type, input_definition, expected_result | Phiên bản định nghĩa ca kiểm thử |
| test_runs | test_case_version_id, environment, execution_id nullable, input_snapshot, expected_snapshot, local_validation_result, observation_deadline_at | Chạy đơn, kể cả ca sai đầu vào chưa tạo execution |
| test_evaluations | test_run_id, revision, verdict, evidence, evaluated_by | Mỗi lần đánh giá là một bản ghi mới |
| admin_audit_events | actor_id, entity_type, entity_id, action, redacted_changes | Truy vết thay đổi cấu hình/người dùng |

20 bảng phục vụ phạm vi đầy đủ; không cần xây 20 màn hình. Giai đoạn lập trình đầu dùng nhóm hồ sơ/terminal/cấu hình/execution/truy vết; nhóm kiểm thử triển khai tiếp.

## 4. Bảng transaction_executions
### Nhận diện, chống trùng và quan hệ
| Cột | Kiểu | Quy tắc |
|---|---|---|
| id | uuid | Khóa chính, mã lần thực thi |
| environment | varchar(10) | MOCK hoặc WAY4 |
| transaction_type | varchar(20) | RETAIL/CASH/BALANCE_INQUIRY/REVERSAL |
| requested_by | uuid | Người yêu cầu; FK app_users |
| idempotency_key | varchar(128) | Duy nhất cùng requested_by, xuyên mọi môi trường/nghiệp vụ |
| request_hash | varchar(64) | SHA-256 của dữ liệu yêu cầu chuẩn hóa |
| original_execution_id | uuid nullable, unique | Chỉ Reversal có; tự tham chiếu bảng |
| reversal_reason | text nullable | Bắt buộc và không rỗng cho Reversal |
| reversal_policy_version_id | uuid nullable | Bắt buộc cho Reversal |
| source_profile_id | uuid | Hồ sơ nguồn |
| terminal_id, terminal_type | uuid, varchar(10) | Retail dùng POS, Cash dùng ATM |
| connection_version_id | uuid | Cấu hình kết nối cố định |
| message_template_version_id | uuid | Mẫu đúng loại giao dịch và môi trường |

Không lưu merchant_id lặp trong execution: quan hệ hiện tại qua terminal, còn merchant tại thời điểm chạy nằm trong snapshot. Nếu merchant của terminal đổi, lịch sử hiển thị snapshot, không dùng JOIN hiện tại để diễn giải quá khứ.

### Nội dung nghiệp vụ
| Cột | Quy tắc |
|---|---|
| amount_minor bigint | Retail/Cash > 0; Balance NULL; Reversal bằng gốc, kể cả NULL của Balance |
| currency | FK currencies; mã chữ nghiệp vụ, mapping mã trên dây do adapter quyết định |
| source_input_method | MANUAL trong MVP; mở rộng bằng migration |
| request_snapshot jsonb | Chỉ dữ liệu không bí mật; bất biến |
| note | Ghi chú nội bộ; không mặc định ánh xạ ra bản tin |
| correlation_data jsonb | Tham chiếu vận hành; chỉ backend cập nhật theo quy tắc ghép |

Ví dụ 100.000 VND: amount_minor=100000, currency=VND. Nếu sau này thêm tiền có minor_units=2 thì 12,34 đơn vị lưu 1234. Backend chuyển đổi chính xác, không float; API nên truyền số tiền bằng chuỗi để tránh giới hạn số nguyên JavaScript. bigint cũng có giới hạn; kiểm tra tràn trước khi ghi.

Snapshot đề xuất:
```json
{
  "schemaVersion": 1,
  "source": {"profileCode": "TEST-01", "maskedIdentifier": "****1111", "credentialVersionRef": "fixture:TEST-01:v1"},
  "terminal": {"code": "POS-01", "communicationCode": "configured-value", "type": "POS"},
  "merchant": {"code": "SHOP-01", "name": "Cửa hàng thử"},
  "amount": {"minor": "100000", "currency": "VND", "minorUnits": 0},
  "configuration": {"connectionVersionId": "uuid", "templateVersionId": "uuid"}
}
```
credentialVersionRef là định danh không bí mật, không phải token/bearer credential. Nơi lưu fixture an toàn cung cấp dữ liệu thực khi đóng gói, giữ phiên bản đủ để dùng lại cho reversal.

### Trạng thái và thời gian
- delivery_status, business_outcome, reversal_outcome, cash_outcome, review_status khớp tài liệu trạng thái.
- business_outcome NULL cho Reversal; reversal_outcome NULL cho giao dịch gốc; cash_outcome NULL nếu không phải Cash. NULL có nghĩa “không áp dụng”, không dùng APPROVED giả.
- response_code lưu mã gốc; việc suy ra kết quả phải theo mapping được xác nhận.
- accepted_at, send_started_at, response_deadline_at, timed_out_at, response_received_at, response_processed_at, late_response_received_at là timestamptz.
- timed_out_at không bị xóa khi nhận phản hồi muộn.
- version tăng mỗi cập nhật; backend dùng để ngăn cập nhật đè trạng thái.
- updated_at được trigger cập nhật. Thời gian bảng danh mục updated_at do backend cập nhật.
- Các mốc received/processed tách riêng vì worker có thể xử lý trễ.

## 5. Quan hệ Reversal
MVP dùng original_execution_id trực tiếp, không cần bảng reversal_links riêng.
Trigger khóa bản ghi gốc và kiểm tra:
1. Gốc có thật, không phải Reversal, không ở trạng thái chắc chắn chưa gửi.
2. Cùng môi trường, hồ sơ, terminal, phiên bản kết nối, số tiền và tiền tệ.
3. UNIQUE(original_execution_id) chặn mọi Reversal thứ hai.
4. Dữ liệu gốc/snapshot không được sửa sau tạo.
Backend vẫn kiểm tra chính sách nghiệp vụ: quyền, loại/lý do, settlement, thời hạn, trách nhiệm đảo, thiếu tham chiếu và ý nghĩa phản hồi.
Ví dụ RETAIL E1 được chấp nhận; REVERSAL E2 trỏ E1. E1.business_outcome vẫn APPROVED, E2.reversal_outcome có thể ACKNOWLEDGED. Không có cột “đã hoàn tiền”.

## 6. Chống trùng và xử lý đồng thời
### Nhận yêu cầu
1. Xác thực người dùng.
2. Tìm theo requested_by + idempotency_key trước khi xét lại cấu hình hiện tại.
3. Nếu tồn tại: so request_hash; giống thì trả execution cũ, khác thì HTTP 409.
4. Nếu chưa có: kiểm tra nghiệp vụ; INSERT execution và sự kiện ACCEPTED trong một transaction.
5. Nếu hai INSERT tranh chấp UNIQUE: rollback transaction thất bại, đọc lại execution và so hash. Không bỏ qua lỗi rồi gửi tiếp.
Hash phải gồm môi trường, nghiệp vụ và dữ liệu nghiệp vụ chuẩn hóa; không phụ thuộc thứ tự khóa JSON hay thời gian server.

### Nhận quyền gửi
Backend dùng cập nhật có điều kiện:
```sql
-- :id và :version là tham số bind của backend, không phải giá trị ghép chuỗi.
UPDATE transaction_executions
SET delivery_status = 'SENDING',
    business_outcome = CASE WHEN transaction_type <> 'REVERSAL' THEN 'UNKNOWN' END,
    reversal_outcome = CASE WHEN transaction_type = 'REVERSAL' THEN 'UNKNOWN' END,
    send_started_at = :started_at,
    response_deadline_at = :deadline
WHERE id = :id AND version = :version AND delivery_status = 'ACCEPTED'
RETURNING id, version;
```
Cùng transaction ghi send_attempts và transaction_events, commit rồi mới ghi mạng. Không nhận được dòng nào thì không gửi.
Nếu chết giữa commit và ghi mạng, không biết đã gửi hay chưa: SENT_UNKNOWN. Không tự retry khi worker khởi động lại.
Không giữ khóa database trong thời gian chờ TCP. Database không bảo đảm “exactly once” với hệ thống bên ngoài.

### Reversal và thao tác trả tiền Cash
Cả hai bắt đầu transaction bằng SELECT ... FOR UPDATE trên cùng execution gốc, kiểm tra lại điều kiện, rồi ghi thay đổi/sự kiện. UNIQUE và trigger là lớp bảo vệ bổ sung.
Cần kiểm thử đồng thời trên PostgreSQL server nhiều kết nối trước triển khai; kiểm tra nhúng hiện tại chưa chứng minh các race thực tế.

## 7. Bản tin, phản hồi trùng và số dư
- messages là bất biến. INBOUND chưa ghép có execution_id NULL.
- Khi ghép muộn, thêm message_processing_events, không sửa messages.execution_id; màn hình truy vết phải đọc cả liên kết ban đầu và các sự kiện MATCHED/APPLIED.
- Một message_id chỉ có một sự kiện APPLIED nhờ partial unique index.
- Hai bản tin mạng trùng nhau vẫn có hai message_id: backend phải phát hiện tương đương theo giao diện dưới khóa execution. Index APPLIED không tự chống trùng giữa hai message khác nhau.
- Phản hồi mâu thuẫn tạo CONFLICT, đặt review REQUIRED; không ghi đè kết quả cuối.
- received_at ghi ngay khi nhận; recorded_at là lúc database lưu.
- Chỉ ghi balance_observations từ phản hồi đúng execution, chấp nhận và dữ liệu số dư hợp lệ. Backend kiểm tra điều kiện này; FK chỉ bảo vệ tham chiếu/môi trường.
- Có thể có số dư âm; không đặt CHECK amount_minor > 0 cho số dư.
- Dữ liệu số dư không dùng để quyết định đủ tiền tại ACQ.

## 8. Database bảo vệ gì; backend vẫn làm gì?
| Quy tắc | Database | Backend |
|---|---|---|
| Hai request cùng người và khóa | UNIQUE | So hash, trả lại kết quả cũ |
| Không trộn môi trường hồ sơ/terminal/mẫu | FK nhiều cột | Quyền truy cập, chọn đúng cấu hình |
| Số tiền và loại terminal | CHECK | Giới hạn nghiệp vụ và chuyển đổi tiền tệ |
| Reversal toàn phần và một lần/gốc | Trigger + UNIQUE | Chính sách đủ điều kiện, xác nhận |
| Lịch sử/snapshot bất biến | Trigger | Ghi sự kiện đúng cùng transaction |
| Không xóa timeout | Trigger | Phát hiện muộn theo deadline |
| Không đổi kết quả Cash đã xác nhận | Trigger | Khóa gốc, kiểm tra quyền/kịch bản |
| Các tổ hợp trạng thái cơ bản | CHECK | Toàn bộ đồ thị chuyển trạng thái |
| Không áp dụng một message_id hai lần | Partial UNIQUE | Trùng giữa nhiều message_id |
| Bản tin/snapshot không có PIN, khóa | Không thể bảo đảm chỉ bằng kiểu JSON | Danh sách trường được phép lưu và kiểm thử redaction |
| Mã terminal duy nhất | UNIQUE theo environment | MVP giả định một đơn vị ACQ; đa đơn vị cần thêm phạm vi |
| Không xóa lan lịch sử | FK mặc định NO ACTION, trigger | Dùng active=false; quyền runtime tối thiểu |
| Kiểm thử có snapshot đúng | FK và kiểu JSON | Khớp nghiệp vụ, môi trường, dữ liệu mong đợi |

Các CHECK không kiểm tra dữ liệu của bảng khác; quan hệ dùng FK hoặc trigger. Tham khảo [PostgreSQL constraints](https://www.postgresql.org/docs/18/ddl-constraints.html).
Partial unique index chỉ áp dụng cho các dòng thỏa điều kiện. Tham khảo [CREATE INDEX](https://www.postgresql.org/docs/current/sql-createindex.html).

## 9. Bảo mật dữ liệu và giữ lịch sử
- password_hash do thư viện backend tạo, không tự hash bằng SQL và không lưu mật khẩu thuần.
- credential_ref/secret_ref chỉ là tên tham chiếu, không chứa PIN, khóa, PIN block hoặc thông tin xác thực kết nối.
- Không có cột raw_hex/raw_payload; redacted_fields phải được làm sạch trước khi vào database. Redaction ở UI là quá muộn.
- Ghi chú tự do và nội dung lỗi cũng cần lọc, tránh vô tình ghi bí mật.
- Vai trò ADMIN/TESTER trong app không phải vai trò PostgreSQL. Khi triển khai phải tách tài khoản migration và runtime; runtime không có ALTER/DROP/TRUNCATE.
- Trigger chống sửa/xóa không chống được superuser hoặc người có quyền tắt trigger. Chính sách lưu giữ/backup/restore phải triển khai sau.
- Audit/snapshot bất biến không có nghĩa mọi bảng vận hành đều chỉ thêm. test_runs được backend gắn execution/result khi chạy; backend phải giữ snapshot cũ, không cho API chỉnh kỳ vọng của lần đã chạy.
- Không có chức năng xóa giao dịch hoặc xóa hồ sơ đang được lịch sử tham chiếu.

## 10. Chỉ mục và truy vấn thường dùng
Chỉ mục đã có cho lịch sử môi trường/thời gian, terminal, người dùng, nguồn, deadline đang chờ, review, correlation JSON, lookup tham chiếu và timeline.
Không tạo GIN cho mọi JSON; chỉ thêm khi truy vấn thực tế cần.

```sql
-- Lấy lịch sử gần nhất trong một môi trường.
SELECT id, transaction_type, amount_minor, currency,
       delivery_status, business_outcome, reversal_outcome, cash_outcome, accepted_at
FROM transaction_executions
WHERE environment = :environment
ORDER BY accepted_at DESC, id DESC
LIMIT 50;

-- Lấy giao dịch gốc và Reversal liên quan.
SELECT id, original_execution_id, transaction_type, delivery_status,
       business_outcome, reversal_outcome
FROM transaction_executions
WHERE id = :original_id OR original_execution_id = :original_id;

-- Xem timeline theo thứ tự ghi; occurred_at cho biết thời điểm sự kiện thực tế.
SELECT event_type, occurred_at, recorded_at, details
FROM transaction_events WHERE execution_id = :id ORDER BY id;
```

## 11. Migration và cách dùng
File V1 nằm đúng thư mục resources/db/migration để Flyway dùng khi backend được tạo.
Hiện chưa có Spring Boot project/pom.xml hoặc database server được triển khai; chỉ tạo cấu trúc SQL và bộ kiểm tra.

Khi có PostgreSQL và database trống:
```powershell
# Thực hiện từ thư mục payment-simulator; DSN dùng thông tin của môi trường local.
psql -v ON_ERROR_STOP=1 --single-transaction -d acq_simulator -f backend/src/main/resources/db/migration/V1__initial_acq_schema.sql
```
Hoặc để Flyway chạy V1, không chạy cả hai cách trên cùng database. Không thêm IF NOT EXISTS để che việc migration đã chạy.
Sau khi V1 đã được áp dụng và dùng chung, thay đổi schema bằng V2 trở đi, không sửa V1.
MVP chưa tạo database/user server, chưa deploy, chưa cấu hình backup.

## 12. Kiểm tra đã thực hiện
Migration thực thi thành công trên PGlite 0.5.8 (PostgreSQL nhúng); 20 bảng, 22 kiểm tra PASS.
Kết quả: [database-validation.json](database-validation.json).
Bộ kiểm tra có thể chạy lại: [infra/database-tests](../infra/database-tests/README.md).
Kiểm tra gồm luồng hợp lệ và các ràng buộc chống trùng, reversal, snapshot, môi trường, Cash, timeout, bản tin.

Giới hạn: chưa chạy PostgreSQL server 16/17/18 độc lập, Flyway, nhiều kết nối đồng thời hoặc WAY4. Chưa kiểm thử toàn bộ state machine của backend vì chưa có backend.

## 13. Mở rộng sau
- NFC: thêm nfc_links → test_profiles, mở danh sách source_input_method.
- VietQR/chuyển khoản: thêm dữ liệu bên nhận và nghiệp vụ; không ghép nguồn với người nhận.
- Batch: thêm batch_definitions, batch_runs, batch_items → test_runs/executions.
- Retry reversal: thay unique gốc bằng cơ chế một reversal hoạt động và send_attempts có attempt_no; phải có quy tắc giao thức trước.
- Đối soát: thêm reconciliation_files/entries liên kết execution_references; không dùng test_runs thay file đối soát.
- Đa đơn vị ACQ: thêm organization_id vào phạm vi mã, quyền và khóa ghép; hiện chưa giả định hỗ trợ.
- Thêm tiền tệ: seed có kiểm soát, không sửa minor_units của mã đã dùng.

Bước tiếp theo: thiết kế API tạo/lấy execution, ghi kết quả Cash, tạo Reversal và truy vấn lịch sử dựa trên khóa/ràng buộc này.

## Cập nhật triển khai 08/10/2026
Đã thêm V2: active_configuration_bindings, reversal_configuration_bindings và khóa chống trùng bắt buộc của test_runs (database mới/bảng test_runs trống). V3 seed dữ liệu MOCK; WAY4 chỉ có profile disabled, chưa có cấu hình kết nối hoặc policy sử dụng. Backend Spring Boot Slice 1 đã được tạo. Xem [phạm vi triển khai](slice1-implementation.md) và [kết quả kiểm thử](slice1-test-results.txt). Báo cáo PGlite ở mục 12 là kiểm tra V1 ban đầu; kiểm thử backend mới dùng PostgreSQL thật.

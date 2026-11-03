# ACQ POS ATM Greenfield Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development hoặc superpowers:executing-plans để thực hiện từng task. Theo dõi bằng checkbox. Chỉ bắt đầu triển khai sau khi người dùng duyệt kế hoạch và chọn cách thực hiện.

**Goal:** Xây mới Web mô phỏng thẻ từ POS/ATM và ACQ, hoàn thiện năm nghiệp vụ qua NAPAS Simulator đến WAY4.

**Architecture:** Một ACQ modular monolith, một Web app và PostgreSQL. Web gọi API JSON; ACQ sở hữu lifecycle, persistence, codec và TCP. NAPAS Simulator do bên phối hợp xây dựng; kế hoạch chỉ thiết kế hợp đồng, kiểm thử và tích hợp với hệ thống đó.

**Tech Stack:** Đề xuất Java với Spring Boot, Maven, PostgreSQL/Flyway, React/TypeScript/Vite, JUnit/Testcontainers, Vitest/Testing Library và Playwright. Đây là lựa chọn cho dự án mới, không phải kết luận từ code hiện tại. Chốt và khóa dependency tương thích trong Task 01 trước khi tạo scaffold.

**Spec:** Đọc cả hai tài liệu trong `../specs/`: `dac-ta-ky-thuat-va-kiem-thu-acq-pos-atm-day-du-de.docx` và `dac-ta-ui-ux-pos-atm.md`. DB tham khảo `diagrams/acq-pos-atm-database-model.json`; mô hình ảnh là đề xuất, phải kiểm tra constraints trước migration.

## Global Constraints

- Bắt đầu từ đầu; không dùng tiến độ hoặc cấu trúc code hiện tại làm căn cứ hoàn thành. Tất cả task ban đầu chưa hoàn thành.
- Chỉ lập kế hoạch trong lượt này. Không xóa, ghi đè hoặc di chuyển implementation cũ. Khi triển khai tạo checkout/worktree phù hợp và xác lập cây source mới trước khi viết.
- Năm nghiệp vụ đều thuộc phạm vi bắt buộc. Retail là lát cắt xuyên suốt đầu tiên, không thay thế các nghiệp vụ khác.
- Giữ tất cả DE M/C/O/ME/CE/OE trong profile đúng POS/ATM; mỗi DE một định nghĩa, có nguồn và điều kiện. Không sao chép mã minh họa thành giá trị chuẩn.
- Không tự gán endpoint, framing, RC mapping, security provider hoặc policy reversal chưa được xác minh.
- Không tự replay giao dịch gốc sau timeout/reconnect/restart. Resolve chỉ đọc; 404 không chứng minh chưa gửi.
- Persist intent trước I/O; snapshot bất biến; event/message append-only; idempotency theo actor và key.
- Delivery, business outcome, data quality và cash status là các trạng thái độc lập.
- Không lưu full PAN/track/PIN/PIN block/keys vào log, DB journal hoặc API công khai. Security references không chứa khóa.
- Thu ngân và POS cạnh nhau; ATM riêng. POS có Retail và Balance; ATM có Cash, Balance, Mini. Số dư POS chỉ hiện ở vùng khách theo quyền.
- Chưa xác nhận cuối thì chưa gửi. ACK reversal không chứng minh đã hoàn tiền. Approval Cash không chứng minh đã trả tiền.

## Review Focus

1. HTTP mất sau DB commit và resolve trả 404 tạm thời: Task 04/12 phải giữ cùng key, không gửi lại.
2. Response đến đảo thứ tự và sau restart: Task 08/10/12 phải matching bền vững và bỏ bản đọc cũ.
3. Race giữa dispense và reversal: Task 14/16 khóa cùng giao dịch gốc, chỉ một quyết định hợp lệ.
4. Approved nhưng DE48/54 thiếu hoặc overflow: Task 13/15 giữ business outcome, báo quality lỗi, không dựng số dư 0.
5. Actor khác mở execution hoặc xem số dư từ vùng thu ngân: Task 03/17 chặn ở API và dữ liệu trả về, không chỉ CSS.

## Phạm vi file và giao diện dùng chung

Mọi đường dẫn triển khai dưới đây là đường dẫn đích dự kiến tính từ root dự án mới; không phải yêu cầu sửa file cũ. Backend dùng package `com.openway.acq`; prefix Java là `acq/src/main/java/com/openway/acq/`, test là `acq/src/test/java/com/openway/acq/`. Frontend đặt tại `web/src/`.

- `contract/openapi.yaml`: JSON API và error schema; không có raw ISO/PIN.
- `contract/napas-binding.yaml`: hai chặng TCP, framing, timeouts, security và evidence phê duyệt.
- `contract/profiles/`: field presence, codec, RC mapping và nguồn NAPAS theo từng nghiệp vụ/kênh.
- `acq/.../catalog/`: terminal, merchant, card references và capability.
- `acq/.../transaction/`: lifecycle, idempotency, persistence và recovery; nghiệp vụ không tự sửa trạng thái của nhau.
- `acq/.../iso/`, `transport/`, `security/`: codec, socket và provider; transaction chỉ gọi port.
- `acq/.../inquiry/`, `cash/`, `reversal/`: parser kết quả và policy nghiệp vụ.
- `web/src/routes/`, `features/`, `shared/`: màn hình, luồng dùng chung và control; shared không chứa quy tắc ISO.
- `integration/fixtures/`, `integration/evidence/`: vector đã duyệt và bằng chứng đã lọc; không đưa secrets vào Git.

Task 01 định nghĩa các DTO bất biến: `ActorContext(actorId, permissions)`, `ExecutionCommand(type, channel, terminalId, cardRefId, accountRef, amountMinor, currency)`, `SubmissionResult(executionId, revision, acceptedAt)`, `ExecutionView(id, revision, delivery, business, quality, cashStatus, reversalOutcome, maskedResult, timestamps)`, `CorrelationContext`, `ValidatedMessage`, `BindingProfile`, `Eligibility(allowed, reason, policyRef)`. Amount là integer minor units hoặc null; không floating point. Tất cả ID execution là UUID. API chỉ trả fields theo quyền; record nội bộ và DTO công khai tách riêng.

## Thứ tự và điều kiện chuyển bước

Task 01–10 tạo nền tảng và Retail backend qua peer test; Task 11–12 hoàn tất Retail Web; Task 13–16 bổ sung bốn nghiệp vụ và xử lý sự cố; Task 17–20 hoàn thiện vận hành, tích hợp và bàn giao. Bắt đầu liên hệ hợp đồng NAPAS/WAY4 ở Task 01, kiểm chứng Retail ở Task 19 ngay sau Task 12 nếu môi trường sẵn sàng, không đợi toàn bộ UI.

L1 kiểm thử unit/codec/UI; L2 ACQ với TCP peer test; L3 ACQ–NAPAS; L4 ACQ–NAPAS–WAY4. PASS tầng thấp không thay PASS tầng cao. Thiếu cấu hình/vector/provider: ghi BLOCKED cùng đầu vào còn thiếu; tiếp tục task độc lập nhưng không bỏ capability bắt buộc khỏi nghiệm thu.

## Quy ước thực hiện task

Mỗi task có một chu kỳ kiểm thử đỏ → triển khai → xanh → commit chọn đúng file. Không commit secrets hoặc thay đổi ngoài task. Chỉ checkbox thực sự có evidence mới được đánh dấu. Các test name dưới đây là hợp đồng hành vi, triển khai bằng test framework tương ứng; không dùng encode/decode roundtrip làm oracle duy nhất.

### Task 01 Hợp đồng tích hợp và bootstrap

**Phụ thuộc:** Không phụ thuộc. **Truy xuất:** CN-01/02; DP-01.

**Files:** Tạo `contract/openapi.yaml`, `contract/napas-binding.yaml`, `docs/decisions/stack.md`, `acq/pom.xml`, `web/package.json`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/contract/ContractTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `validateContract(BindingProfile) -> ValidationReport`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `missingFramingBlocksBinding: assert readiness == BLOCKED; no placeholder endpoint is accepted`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=ContractTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Định nghĩa DTO ở trên, API catalog/executions/submissions/cash-result/reversals/connections; chốt dependency và tạo wrappers. Ghi TCP role hai chặng, adapter/transport/dialect WAY4, header/length/charset/bitmap, nguồn RC và golden vectors. Thiếu đầu vào làm binding blocked, không ngăn unit test.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=ContractTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 01"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 02 Schema và repository giao dịch

**Phụ thuộc:** 01. **Truy xuất:** DB-01; BR-05/13.

**Files:** Tạo `acq/src/main/resources/db/migration/V001__initial_schema.sql`, `transaction/ExecutionRepository.java`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/transaction/SchemaTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `persistAccepted(command, actor, key, snapshot) -> SubmissionResult`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `rollbackLeavesNoIntent: assert executions == 0 && sendAttempts == 0`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=SchemaTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Tạo 15 bảng từ mô hình đề xuất; UUID FK, unique(actor,key), numeric minor units, UTC, indexes matching active. Đồng nhất original FK và reversal_links, chặn cascade lịch sử, lưu intent/event cùng transaction.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=SchemaTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 02"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 03 Catalog quyền và dữ liệu test

**Phụ thuộc:** 01,02. **Truy xuất:** AP-04; SC-01/02; UXT-25/26.

**Files:** Tạo `catalog/CatalogService.java`, `security/AccessPolicy.java`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/catalog/CatalogTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `getCatalog(ActorContext) -> CatalogView; authorize(actor, execution, action) -> void`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `cashierCatalogContainsNoTrack: assert no PAN/PIN/track; otherActorRead == FORBIDDEN`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=CatalogTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Seed alias thẻ/provider refs, TID/MID, currency/exponent và capabilities; phân quyền server, actor hệ thống rõ; thiếu security thì capability chưa sẵn sàng.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=CatalogTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 03"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 04 Tiếp nhận và idempotency

**Phụ thuộc:** 02,03. **Truy xuất:** AP-01/03; DB-01; UXT-05/19.

**Files:** Tạo `transaction/SubmissionService.java`, `transaction/ExecutionController.java`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/transaction/SubmissionServiceTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `submit(ActorContext, String key, ExecutionCommand) -> SubmissionResult; resolve(actor,key) -> Optional<SubmissionResult>`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `sameKeyDifferentAmountConflicts: assert status == 409; concurrentSameBodyCreatesOneExecution`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=SubmissionServiceTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Canonical payload hash; commit execution/snapshot/intent trước I/O; resolve chỉ đọc, giữ key qua retry window cấu hình. GET không tạo execution.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=SubmissionServiceTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 04"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 05 Catalog ISO đầy đủ và codec

**Phụ thuộc:** 01. **Truy xuất:** IS-01/03/04; toàn bộ bảng DE.

**Files:** Tạo `iso/IsoCodec.java`, `iso/FieldCatalog.java`, `contract/profiles/*.yaml`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/iso/IsoCodecTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `encode(ExecutionCommand, CorrelationContext, BindingProfile) -> byte[]; decode(byte[], BindingProfile) -> ValidatedMessage`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `goldenRetailMatchesBytes: assertArrayEquals(approvedVector, encoded); optionalPresentAndAbsentBothValid`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=IsoCodecTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Định nghĩa cả 9 bảng profile gồm POS/ATM, reversal và network/key exchange. Kiểm tra bitmap/LLVAR/LLLVAR, DE riêng tăng dần, điều kiện M/C/O; vector từ spec/peer được duyệt. Đánh dấu xung đột DE54 Retail và Mini trailer, không tự sửa nguồn.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=IsoCodecTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 05"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 06 TCP framing và connection manager

**Phụ thuộc:** 01,05. **Truy xuất:** CN-01/03/04; IS-02/03.

**Files:** Tạo `transport/FrameDecoder.java`, `transport/TcpConnectionManager.java`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/transport/TcpConnectionTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `feed(ByteBuffer) -> List<byte[]>; send(byte[]) -> WriteEvidence`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `fragmentedThenCoalescedFrames: assert frames == expectedFrames; oversizedFrameClosesBoundedly`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=TcpConnectionTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Một socket/binding, một reader và hàng writer tuần tự; bounded buffer/queue, backoff có jitter, connect/write/read deadlines; không replay gốc khi reconnect.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=TcpConnectionTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 06"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 07 Network session và security provider

**Phụ thuộc:** 05,06. **Truy xuất:** CN-05/06; IS-05; SEC-02/04.

**Files:** Tạo `transport/NetworkSession.java`, `security/SecurityProvider.java`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/transport/NetworkSessionTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `ready(BindingProfile) -> Readiness; protect(message, refs) -> ProtectedMessage`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `establishedWithoutSignonNotReady: assert ready == false; missingMacProviderBlocksRequiredMessage`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=NetworkSessionTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Sign-on/off/echo và key exchange đúng profile DE32/48/53/70; tách TCP khỏi session READY. PIN/MAC provider tương thích và key refs; lab stub chỉ chế độ test có nhãn, không zero block thay dữ liệu chuẩn.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=NetworkSessionTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 07"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 08 Matching response và lifecycle

**Phụ thuộc:** 02,04,05,06. **Truy xuất:** MT-01/03/05/06.

**Files:** Tạo `transaction/ResponseMatcher.java`, `transaction/TransactionLifecycle.java`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/transaction/ResponseMatcherTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `match(ValidatedMessage) -> MatchResult; applyResponse(MatchResult) -> ExecutionView`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `reorderedResponsesMatchOriginal: assert responseB.executionId == B; changedEchoIsRejected`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=ResponseMatcherTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Composite peer/profile/MTI/DE7/11/32/37/41 và echo digest; durable context, duplicates idempotent, conflict/unmatched có evidence. Update revision đơn điệu; source RC được giữ.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=ResponseMatcherTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 08"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 09 Retail backend xuyên suốt

**Phụ thuộc:** 04–08. **Truy xuất:** RT-01/04; IS-04.

**Files:** Tạo `transaction/RetailHandler.java`, `integration/fixtures/retail/*`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/transaction/RetailFlowTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `prepareRetail(ExecutionCommand, BindingProfile) -> PreparedTransaction`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `retailApproved: assert outcome == APPROVED; assert sentCount == 1; invalidAmountNeverSent`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=RetailFlowTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Điều phối validate → persist → encode/security → TCP → match → journal → API read. Peer test TCP độc lập, kiểm tra expected bytes; amount/currency và terminal đúng nguồn.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=RetailFlowTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 09"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 10 Timeout restart và phản hồi muộn

**Phụ thuộc:** 08,09. **Truy xuất:** DB-02/04; MT-04; BR-06/08.

**Files:** Tạo `transaction/RecoveryWorker.java`, `transaction/DeadlineService.java`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/transaction/RecoveryTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `recoverPending(Instant now) -> RecoveryReport; expire(UUID id, Instant now) -> ExecutionView`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `restartAfterUncertainWriteDoesNotReplay: assert sentCountUnchanged; lateApprovalKeepsTimedOutAt`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=RecoveryTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Claim atomically, persist certainty; chưa attempt có thể claim lần đầu; đã attempt uncertain không replay. Local timeout khác NAPAS issuer timeout; response muộn không xóa lịch sử.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=RecoveryTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 10"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 11 Web shell và trải nghiệm thu ngân POS

**Phụ thuộc:** 01,03. **Truy xuất:** UXT-01/04/09/27; POS-01/09.

**Files:** Tạo `web/src/routes/StorePage.tsx`, `web/src/features/pos/PosFlow.tsx`, `web/src/shared/DeviceKeypad.tsx`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `web/src/features/pos/PosFlow.test.tsx`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `PosFlow({catalog, onConfirm(command)}) -> ReactElement`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `handoffAndSwipeDoNotSubmit: expect(onConfirm).not.toHaveBeenCalled(); finalConfirmCallsOnce`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd web; npm test -- --run src/features/pos/PosFlow.test.tsx`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Bố cục cạnh nhau desktop, xếp dọc màn hẹp; tiền chỉ Retail; quẹt qua kéo/bấm tương đương; PIN theo mode; xác nhận cuối mới gọi API. Không thu PIN thật bằng bàn phím prototype.
- [ ] **4. Chạy lại:** `cd web; npm test -- --run src/features/pos/PosFlow.test.tsx`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 11"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 12 Web theo dõi và khôi phục Retail

**Phụ thuộc:** 09–11. **Truy xuất:** UXT-05/17/21/28; AP-03.

**Files:** Tạo `web/src/features/executions/useExecution.ts`, `web/src/features/executions/submission.ts`, `web/src/features/pos/Receipt.tsx`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `web/src/features/executions/recovery.test.tsx`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `submit(command,key) -> Promise<SubmissionResult>; useExecution(id) -> ExecutionView`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `lostPostThenResolve404DoesNotResubmit: expect(postCount).toBe(1); staleRevisionIsIgnored`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd web; npm test -- --run src/features/executions/recovery.test.tsx`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Giữ key/id không nhạy cảm theo actor, polling chỉ đọc 2s/backoff10s; không coi 202 là approved. Reload/login lại resolve; nhãn UNKNOWN rõ; biên lai từ snapshot, không gửi lại.
- [ ] **4. Chạy lại:** `cd web; npm test -- --run src/features/executions/recovery.test.tsx`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 12"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 13 Balance POS và ATM

**Phụ thuộc:** 05,08,12. **Truy xuất:** BI-01/05; UXT-06/08/15/25.

**Files:** Tạo `inquiry/BalanceParser.java`, `web/src/features/inquiry/BalanceResult.tsx`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/inquiry/BalanceParserTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `parseBalance(ValidatedMessage, BindingProfile) -> BalanceObservation[]`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `approvedMalformedBalanceIsNotZero: assert quality == INVALID; validZeroRemainsZero`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=BalanceParserTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Cả profile POS/ATM; amount null API, DE4 theo spec; DE54 types/sign/currency/overflow, trường optional giữ nguyên. Số dư không tới DTO thu ngân; account selection theo catalog.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=BalanceParserTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 13"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 14 ATM và rút tiền với trạng thái thiết bị

**Phụ thuộc:** 09,10,11. **Truy xuất:** CW-01/05; UXT-10/14/18.

**Files:** Tạo `cash/CashService.java`, `web/src/routes/AtmPage.tsx`, `web/src/features/atm/CashFlow.tsx`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/cash/CashServiceTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `recordCashResult(actor, UUID id, CashResult result, String key) -> ExecutionView`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `lateApprovedCannotDispense: assert eligible == false; approvedOnTimeStartsNotAttempted`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=CashServiceTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Đưa thẻ → PIN → nghiệp vụ/tài khoản → amount → xác nhận; FULL_DISPENSED/NOT_DISPENSED được server kiểm tra và khóa gốc; lặp cùng kết quả idempotent, khác conflict; trả thẻ không hủy tài chính.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=CashServiceTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 14"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 15 Mini Statement và in kết quả

**Phụ thuộc:** 05,08,14. **Truy xuất:** MS-01/05; UXT-16/17.

**Files:** Tạo `inquiry/StatementParser.java`, `web/src/features/inquiry/StatementResult.tsx`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/inquiry/StatementParserTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `parseStatement(ValidatedMessage, BindingProfile) -> StatementResult`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `truncatedStatementIsInvalid: assert noPrintableRows; confirmedEmptyVectorIsEmpty`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=StatementParserTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** DE48 đúng cấu trúc Mini, giữ thứ tự tối đa 10 mục hợp lệ, C/D/date/trailer/overflow; rỗng cần vector chốt. Preview/in lại dùng kết quả Issuer đã lưu, không lịch sử ACQ.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=StatementParserTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 15"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 16 Reversal và cạnh tranh với trả tiền

**Phụ thuộc:** 10,14. **Truy xuất:** RV-01/07; DB-05; UXT-22/23.

**Files:** Tạo `reversal/ReversalService.java`, `web/src/features/reversal/ReversalDialog.tsx`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/reversal/ReversalServiceTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `eligibility(actor,id) -> Eligibility; reverse(actor,id,reason,key) -> SubmissionResult`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `dispenseVersusReversalSerialized: assert onlyOneAllowedDecision; ackIsNotRefundConfirmed`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=ReversalServiceTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Khóa gốc, child riêng và unique obligation; DE90 từ snapshot, DE7/11 mới theo spec; không sửa amount/thẻ. Recheck eligibility; policy ACQ/NAPAS xác minh trước automation, ACK/reject/unknown độc lập.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=ReversalServiceTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 16"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 17 Lịch sử chi tiết audit và riêng tư

**Phụ thuộc:** 12–16. **Truy xuất:** HIS-01/07; SC-01; UXT-25/26.

**Files:** Tạo `transaction/ExecutionQueryService.java`, `web/src/routes/HistoryPage.tsx`, `web/src/routes/ExecutionDetailPage.tsx`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/transaction/ExecutionQueryTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `list(actor, filters, page) -> Page<ExecutionView>; get(actor,id) -> ExecutionView`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `cashierCannotRetrieveBalanceViaDetails: assert maskedResult.balanceAbsent; foreignActorForbidden`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=ExecutionQueryTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Filters/pagination, timeline nguồn rõ, gốc/child liên kết, trace lọc; chống leak cả list/detail/export/notification. Review actions có audit trước/sau lọc; không endpoint raw ISO editor.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=ExecutionQueryTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 17"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 18 Trang kết nối và đóng gói triển khai

**Phụ thuộc:** 07,17. **Truy xuất:** DP-01/02; UXT-24/28.

**Files:** Tạo `web/src/routes/ConnectionPage.tsx`, `compose.yaml`, `acq/Dockerfile`, `web/Dockerfile`, `config/example.env`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/integration/DeploymentTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `getConnections(actor) -> ConnectionView[]; readiness() -> Readiness`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `healthyApiDisconnectedNapasIsNotReady: assert readiness == DEGRADED; issuerUnknownNotGreen`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=DeploymentTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Container reproducible, migration DB sạch, config validation, health/readiness tách riêng, secrets ngoài Git. NAPAS→WAY4 chỉ hiển thị theo evidence được cung cấp; không suy từ socket ACQ.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=DeploymentTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 18"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 19 Kiểm chứng với NAPAS và WAY4

**Phụ thuộc:** 01,09,12; mở rộng sau13–18. **Truy xuất:** CN; MT-05/06; RT/CW/BI/MS/RV.

**Files:** Tạo `integration/scenarios/*.yaml`, `integration/evidence/manifest.json`, `docs/integration-runbook.md`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `acq/src/test/java/com/openway/acq/integration/NapasWay4AcceptanceTest.java`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `runScenario(Scenario, BindingProfile) -> EvidenceReport`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `retailL4RequiresIssuerEvidence: assert PASS implies webAcqNapasIssuerMatched`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd acq; ./mvnw.cmd -Dtest=NapasWay4AcceptanceTest test`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Chốt hai binding và TS LISTEN/ESTABLISHED đúng role; peer mapping/echo khi STAN/RRN biến đổi, issuer response khi ACQ đứt. Chạy năm nghiệp vụ, timeout/reversal đúng trách nhiệm; record từng tầng L2/L3/L4 và BLOCKED riêng.
- [ ] **4. Chạy lại:** `cd acq; ./mvnw.cmd -Dtest=NapasWay4AcceptanceTest test`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 19"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

### Task 20 Nghiệm thu UI và bàn giao

**Phụ thuộc:** 13–19. **Truy xuất:** Toàn bộ 59 ca nghiệp vụ và 28 UXT.

**Files:** Tạo `web/e2e/acceptance.spec.ts`, `docs/acceptance-matrix.md`, `docs/demo-runbook.md`. File Java tương đối dùng prefix đã định nghĩa. **Test:** `web/e2e/acceptance.spec.ts`.

**Interfaces:** Sử dụng DTO và port từ Task 01 cùng kết quả các task phụ thuộc. Cung cấp `runAcceptance() -> perCaseEvidence`. Các helper/private type còn lại do implementer quyết định; không thay đổi DTO chung mà chưa cập nhật contract và consumer test.

- [ ] **1. Viết test đỏ:** `allRequiredCasesHaveEvidence: expect(unexplainedMissingCases).toEqual([])`. Tạo fixture độc lập có nguồn, không lấy output implementation làm expected.
- [ ] **2. Chạy test:** `cd web; npx playwright test e2e/acceptance.spec.ts`. Kỳ vọng FAIL đúng assertion do hành vi chưa có, không chấp nhận lỗi môi trường làm bằng chứng đỏ.
- [ ] **3. Triển khai:** Chạy toàn bộ UXT01–28 tại1440/1024/768/390, keyboard/focus/privacy; lặp crash/late/race suites. Hướng dẫn setup, test cards, cấu hình, demo và xử lý UNKNOWN. Báo mock riêng tích hợp; bàn giao source/config/schema/evidence.
- [ ] **4. Chạy lại:** `cd web; npx playwright test e2e/acceptance.spec.ts`. Kỳ vọng exit 0, tất cả assertion của task PASS; lưu evidence đã lọc.
- [ ] **5. Kiểm tra liên kết:** chạy test contract và consumer trực tiếp của interface vừa thay đổi; không đánh dấu tích hợp ngoài hệ thống là PASS từ mock.
- [ ] **6. Commit:** stage đúng danh sách file task bằng đường dẫn cụ thể; `git commit -m "feat: complete task 20"`. Ghi case PASS/BLOCKED và nguyên nhân vào acceptance matrix.

## Kiểm tra kế hoạch trước bàn giao

- [x] Phạm vi năm nghiệp vụ, 9 profile ISO, hai kết nối, 15 thực thể DB và 6 màn hình đều có task chịu trách nhiệm.
- [x] Năm tình huống Review Focus đều có test tại task sở hữu.
- [x] Retail có lát cắt Web–ACQ–TCP peer trước mở rộng, đồng thời có bước kiểm chứng NAPAS/WAY4 thật.
- [x] Điều kiện chưa được cấp nằm trong binding/profile có trạng thái BLOCKED, không bị thay bằng dữ liệu giả.
- [x] Kế hoạch không xác nhận task triển khai nào đã hoàn thành và không dựa vào code cũ.

## Cách triển khai sau khi duyệt

Đề xuất triển khai trực tiếp từng task trong cùng phiên theo executing-plans vì các interface liên kết chặt; kiểm tra độc lập ở các mốc Retail và nghiệm thu. Có thể chọn subagent-driven-development nếu muốn mỗi task có người thực hiện và reviewer riêng. Đây là lựa chọn cho bước sau, chưa khởi động implementation trong tài liệu này.

# ACQ Server và Web POS/ATM v2 — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans để triển khai từng task. Chỉ dùng superpowers:subagent-driven-development nếu người dùng chọn delegation; không tự spawn agent. Tiến độ và các ruling hiện hành ở mục Phạm vi triển khai được duyệt và tiến độ.

**Goal:** Triển khai Web POS/ATM và ACQ theo chức năng đã duyệt, DB mới 13 bảng, session/HTTP/WS, một nhánh NAPAS Simulator mở rộng Reversal, giữ nguyên DB cũ.

**Architecture:** Một project Spring Boot modular monolith, module bằng package chức năng; React frontend triển khai riêng. JPA/Flyway/PostgreSQL, row lock/lifecycle chung, worker/token tạm giữ, TCP manager dùng chung Web/script/startup. HTTP cho lệnh/query, WS trực tiếp kết quả theo quyền và trạng thái NAPAS cho ADMIN.

**Tech Stack:** Java21/Spring Boot3.5.16 và React19/React Router7/Vite/Vitest hiện có; thêm Boot-managed JPA/WebSocket, không nâng các dependency không liên quan. PostgreSQL17 từ compose hiện tại. Không Maven multi-module, Redis, STOMP hoặc broker mới.

**Spec:** [PRD](../../PRD.md), [ARCHITECTURE](../../ARCHITECTURE.md), [DATA-SCHEMA](../../DATA-SCHEMA.md), [API-CONTRACTS](../../API-CONTRACTS.md), [UI-DESIGN](../../UI-DESIGN.md), [PROJECT-RULES](../../PROJECT-RULES.md). Chỉ phần trước nhãn Tài liệu lịch sử là baseline hiện hành. API mục15 là các làm rõ kỹ thuật đề xuất trong lần rà soát này, cần duyệt cùng kế hoạch.

## Phạm vi triển khai được duyệt và tiến độ

- Người dùng duyệt kế hoạch và các làm rõ kỹ thuật; sau đó chốt toàn bộ implementation ở `D:\Cty\payment-simulator-v2`.
- Code/config/dependency/test/runtime và DB cũ chỉ đọc. Tài liệu/kế hoạch hiện có vẫn được cập nhật để theo dõi, không sao chép cả bộ tài liệu vào v2.
- Mọi từ "sửa/refactor" đường dẫn code trong task bên dưới được hiểu là tạo/điều chỉnh bản v2 tại root mới; tuyệt đối không sửa file tương ứng ở root cũ. Baseline v2 không chạy component/route/migration legacy, không cần duy trì hai security chain.
- Kế hoạch này là nơi ghi tiến độ/ruling, không tạo ledger/log/evidence phụ trái AGENTS. Không tự commit. Nhánh triển khai `codex/acq-v2-isolated`; không worktree ngoài đường dẫn người dùng đã chọn.
- Task1: đã tạo đủ 13 entity/repository, @MapsId, migration và guard DB/Flyway riêng. PostgreSQL 17 Testcontainers đã chạy; schema validate, three-row commit/rollback, giữ projection, FK, nhật ký bất biến, nguồn RESPONSE_APPLIED, race actor/key và reversal, khóa parent, STAN đồng thời/giới hạn/ngày UTC đều đạt. SQL chưa dùng cho DB demo. Task6 đã kiểm tra eventId/lastEventId chuỗi vượt 2^53 trên DTO HTTP; WS consumer vẫn ở Task9.
- Task2: đã có api-responses.yml (84 mã), envelope/factory, VI/EN, requestId/no-store/Vary, exception adapter và OpenAPI riêng v2. Các kiểm thử response/lỗi che dữ liệu đã đạt; catalog có thể bổ sung reason nghiệp vụ ở task sử dụng nó.
- Task3: đã có login/csrf/me/logout, PBKDF2 không cắt 72 byte, phiên memory HttpOnly/idle30ngày, đổi session ID/token CSRF, guard active/auth_version và sự kiện thu hồi phiên. MockMvc và HTTP thật với PostgreSQL riêng đã đạt, gồm CSRF cũ/DELETED/Secure. WebSocket consumer của sự kiện thu hồi nối ở Task9; chưa coi phần WS hoàn tất.
- Task4: đã triển khai controllers/services/DTO/mappers/audit cho tester, merchant và POS/ATM; quyền admin, auth_version/thu hồi phiên sau commit, xóa mềm/cứng, trạng thái merchant, type/TID, purpose=HISTORY theo ownership đều có kiểm thử PostgreSQL/HTTP đạt.
- Task5: đã có thẻ thử dùng chung, AES-256-GCM với nonce ngẫu nhiên/AAD UUID, khóa ngoài DB bắt buộc V2_CARD_KEY, PAN scan dưới advisory lock, khóa hàng khi thay dữ liệu, reveal admin/CSRF/no-store/audit và response thường chỉ PAN 4 cuối. Kiểm thử mã hóa, CRUD, lỗi decrypt, concurrent PAN create và edit/accept race đạt.
- Task6 đã triển khai tiếp nhận/idempotency/lifecycle/journal/query và 4 operation HTTP. Một aggregate + receipt + event cùng transaction; replay trước readiness/danh mục, mutex actor/key; parent lock cho mọi transition, token/attempt duy nhất, timeout/late/duplicate/conflict, DTO đọc snapshot REPEATABLE_READ và che ISO.
- Task7 đã triển khai TCP manager dùng chung startup/Web/script, sign-on/echo, timeout và điều khiển ADMIN/internal listener riêng. Task9 đã nối worker và WebSocket với transport/ISO; giao diện ADMIN vẫn ở Task13. Task8 đã có profile/codec adapter, mapping RC, parser inquiry và reversal candidate/gate. Task9 đã triển khai worker/recovery và WebSocket backend. Task10 đã triển khai API Cash/Reversal/review, giữ gate Reversal production. Task11–13 đã hoàn tất. Task14 đã triển khai Docker v2 local và bootstrap hai tài khoản; nghiệm thu peer và seed catalog khớp Issuer vẫn chưa hoàn tất theo G1–G5.
- Kiểm chứng sau Task7: Maven clean verify → BUILD SUCCESS, 90 tests, 0 failures/errors/skipped; script Node 3/3 đạt. OpenAPI có 35 operation. Chỉ dùng TCP peer loopback và PostgreSQL Testcontainers riêng, chưa xác nhận tương thích Issuer thực. Checksum 547 file cũ vẫn 640A8FAF8D3044477DDEFE3CBFCDDA00187729F495395A94DC8CF31BC24F978A; không thao tác DB cũ.
- Kiểm chứng sau Task5: Maven clean verify tại payment-simulator-v2/backend/pom.xml → BUILD SUCCESS, 53 tests, 0 failures/errors/skipped; JAR trong target đã Git ignore. OpenAPI riêng v2 có 28 operation, YAML parse/tham chiếu/operationId đạt. Chỉ dùng PostgreSQL tạm riêng; chưa thực hiện deploy/seed/reset.
- Kiểm chứng sau Task6: Maven clean verify tại payment-simulator-v2/backend/pom.xml → BUILD SUCCESS, 77 tests, 0 failures/errors/skipped; JAR Git ignore. OpenAPI có 32 operation. Đã test HTTP thật, race key/claim/timeout-response, rollback, after-commit nhìn thấy từ transaction riêng, snapshot không trộn journal mới và ID chuỗi lớn. Checksum 547 file code/config/script cũ vẫn 640A8FAF8D3044477DDEFE3CBFCDDA00187729F495395A94DC8CF31BC24F978A; không thao tác DB cũ.
- Ruling: dùng application.yml của project v2 thay application-v2.yml vì đây là runtime độc lập, không chung Spring profile/bean với code cũ. OpenAPI v2 ở payment-simulator-v2/docs/api/openapi.yaml để giữ nguyên hợp đồng triển khai cũ.
- Ruling: audit quản lý tài khoản có details.userId được tính là phụ thuộc khi xóa; tester đã có audit được xóa mềm và giữ username. Hard delete chỉ khi LOCKED và không có phụ thuộc/audit cần giữ. Thao tác khóa/reset/xóa thu hồi session sau DB commit.
- Ruling G2: khi chưa xác minh cửa sổ reversal/settlement, payload thẻ có bất kỳ transaction nào bị chặn thay bằng TEST_CARD_DATA_IN_USE; name/active vẫn sửa được. Chưa tự suy điều kiện mở lại chỉ từ review hoặc thời gian.
- Ruling AAD: UUID TestCard do ứng dụng cấp trước persist để mã hóa gắn đúng ID; không có cột mới hoặc key_version.
- Docker đã sẵn sàng trong lượt tiếp tục; toàn bộ PostgreSQL kiểm thử dùng container Testcontainers tạm, không gắn volume cũ. Gate Issuer vẫn giữ riêng, không tự gửi giao dịch thật.
## Global Constraints

- 13 bảng ứng dụng + flyway_schema_history; DB cũ giữ nguyên, không chuyển lịch sử. DB mới ADMIN + TESTER do admin tạo + merchant/thiết bị/thẻ chọn từ DB cũ và xác minh Issuer; không tự lộ dữ liệu vào seed Git.
- Chỉ VND/thẻ từ/NO_PIN/no MAC lab; không chip/PIN/biên nhận/export/test-run UI/quyết toán. ISO scale nhánh NAPAS hiện VND*100 cho DE4, không suy từ DB exponent0.
- POS Retail/Balance, ATM Cash/Balance/Mini; manual full reversal theo policy gốc, tối đa một child. Cash chỉ người tạo xác nhận, admin không thay tester. Review không đổi business outcome/mở dispense.
- Session memory/cookie HttpOnly, idle30ngày, logout riêng phiên, restart login lại. Username case-sensitive/bất biến, password8–128 ASCII hiển thị không whitespace/Unicode; không giới hạn số lần thử login. auth_version giữ, không JWT/refresh token/session table.
- PAN chỉ4 cuối, DE35 [REDACTED] trong journal/query/WS. Ngoại lệ chỉ admin chủ động reveal để điền form sửa, no-store/CSRF/no body logging, chỉ state form, không storage/URL. Không plaintext ở snapshot/audit/fixture công khai.
- Không transaction version/@Version; row lock/token/transaction DB. Không auto replay gốc, auto reversal, close key/CLOSED hoặc TTL key. Lệnh retry chỉ user yêu cầu cùng key/body; sessionStorage namespace user/key không chứa dữ liệu thẻ rõ.
- ASCII4 length không tính prefix, max body9995; connect5s/write3s/frame read5s/response5s/echo30s/idle read60s. autoConnectOnStartup=false mặc định; true mở startup; không auto reconnect/fallback/connect ngầm lúc POST. Mở socket rồi tự sign-on, sign-on hợp lệ mới ready.
- Script và Web ADMIN connect/status/disconnect cùng manager. Cổng script loopback host/auth secret không ra browser; Web session/CSRF. Không config edit/restart qua Web. Không thêm bảng state TCP.
- WS thuần /ws, transaction after commit, NAPAS state sau manager update, đúng quyền/session. GET khôi phục snapshot; không exactly-once/replay guarantee. Không heartbeat giữ phiên vô hạn.
- 9 nhóm màn hình, POS/ATM có trang chủ chọn nghiệp vụ trước; light/dark icon đơn sắc và VI/EN góc phải, localStorage chỉ preferences, mặc định VI/theme OS. Không nhãn môi trường thử sau login. History refresh icon không tự chèn giao dịch mới.
- Chỉ file source/test/config/tài liệu phục vụ yêu cầu. Không evidence/log/report/ảnh/video/backup hoặc script một lần trong repo. Đọc kết quả terminal; file tạm OS temp và dọn. Build/test output chỉ thư mục Git ignore. Không stage/commit/reset DB/deploy trong lượt lập kế hoạch.

## Rà soát tính nhất quán UI–API–DB

Rà soát tĩnh ngày10/12/2026, không phải kiểm thử runtime. Source hiện còn JDBC/JWT, migrationV1–V25 và frontend đóng trong backend image; không tuyên bố đã là v2.

| Nội dung | UI | API | DB/cách thực hiện | Kết luận |
|---|---|---|---|---|
| Login/role | ADMIN/TESTER, từng phiên | auth/csrf/login/me/logout | users.auth_version, session memory | Khớp; thay JWT/security cũ |
| Password128 | Form ASCII8–128 | Input policy chung | Source dùng BCrypt72-byte | Cần encoder không cắt128, đề xuất PBKDF2 |
| Tester CRUD | Panel/menu theo trạng thái | users CRUD/lock/unlock/reset | users/events | Khớp; hard chỉ không FK/audit cần giữ |
| Merchant/POS/ATM | Tabs và merchant dialog | merchants/terminals CRUD | merchants/terminals, snapshot cũ | Khớp; không xóa merchant vì hủy form POS |
| History inactive | Filter chọn thiết bị cũ | Tester catalog mặc định chỉ active | FK terminal vẫn giữ | Bổ sung purpose=HISTORY đúng ownership |
| Card reveal | Admin prefill plaintext khi mở mục | POST reveal riêng | Giải mã test_cards, không journal plaintext | Đã thêm ngoại lệ vào schema/rules |
| Card mutation | Chặn sửa nhạy cảm nếu pending/reversible | PATCH recheck, proposed TEST_CARD_DATA_IN_USE | global PAN lock + card lock + eligibility | Chờ policy settlement cho predicate cuối |
| Idempotency | User-triggered same key/body | submissions resolve/create/cash/reversal | UNIQUE actor/key, atomic receipt | Khớp; không status/CLOSED/TTL |
| Giao dịch/JSON | Entity snapshot + tiến độ + kết quả | DTO không entity | transactions/processing/results 1:1 | Khớp; tạo ba dòng cùng commit |
| Cash | Creator xác nhận | Owner-only kể cả admin | results + events + submissions | Làm rõ403 khi admin đọc được nhưng không là creator |
| Reversal | Dialog/linked detail | child/0420–0430 | original unique, iso_context + original TRN | NAPAS current chặn0420; cần mở rộng/vector |
| RC | Nhãn đúng outcome/MTI | Mapping 61 mã từ spec, UNKNOWN ngoài applicability | response_code + result outcome | Danh mục đủ spec, chưa biết mọi mã riêng Issuer |
| Balance/Mini | Chỉ available; mini rows/quality | resultData chuẩn hóa | result_data + source message | Khớp; EMPTY cần vector, không tự mở parser |
| Fingerprint | Không hiện nội bộ | Inbound semantic canonical | messages.fingerprint, result_message_id | Khớp; ledger có thể chỉ trong canonical memory |
| History detail | Thu gọn timeline/ISO/reviews | Một GET detail, không endpoint riêng | join messages/events/reviews | Khớp; DTO projection snapshot nhất quán |
| WebSocket transaction | Update trực tiếp, GET detail bổ sung | eventId/lastEventId | events.id per transaction | Cần test commit/GET/event ordering |
| NAPAS control | ADMIN connect/disconnect/refresh | POST control + WS status | manager memory, audit events | Cần code receipt/readiness/sequence memory cụ thể |
| VI/EN | Mọi screen/error/action | Accept-Language và catalog bilingual | Không bảng locale | Làm rõ kỹ thuật mục15, không sửa payload Issuer |
| Deployment | Frontend/backend riêng | Cùng origin proxy api/ws đề xuất | DB mới volume riêng | Source image/compose còn gộp, phải tách |
| Retention | Không xóa lịch sử UI | Không close/reset endpoint | Giữ keys/journal/STAN tới reset chủ động | Đã bỏ ghi chú retention chưa chốt ở phần hiện hành |

### Lựa chọn triển khai đề xuất để duyệt cùng kế hoạch

1. Bổ sung GET terminals purpose=CATALOG|HISTORY mặc định CATALOG; HISTORY lấy inactive theo quyền lịch sử, không ảnh hưởng rule tạo giao dịch.
2. Accept-Language vi/en, defaultvi; api-responses.yml message.vi/en + reason/field templates, codes ổn định. WS dùng machine fields và i18n frontend.
3. NAPAS DTO thêm signedOn/ready/blockedReason, runtimeId UUID/connectionSequence chuỗi tăng trong memory; không version cột DB. GET/event snapshot manager nguyên tử. Không dùng transaction event ID cho state socket.
4. 202 NAPAS_CONNECT_REQUEST_ACCEPTED/NAPAS_DISCONNECT_REQUEST_ACCEPTED; no-op200 NAPAS_CONTROL_NO_CHANGE; busy409 NAPAS_CONTROL_BUSY; invalid config422 NAPAS_CONFIGURATION_INVALID. Card blocked409 TEST_CARD_DATA_IN_USE; Cash owner403 CASH_RESULT_OWNER_REQUIRED. Tất cả vào response catalog, không code tự do trong controller.
5. PBKDF2 qua Spring Security với ID/version trong password_hash, không BCrypt trực tiếp cắt72 byte. Không import password hashes cũ: admin/tester khởi tạo mới từ secrets.
6. Default dev/deploy same-origin reverse proxy, frontend/backend vẫn riêng. Vite proxy /api và /ws, không CORS wildcard credentials. Chọn port nội bộ qua env khi thực hiện, không cố định hoặc publish trước.

### Gate còn phụ thuộc peer, không tự chọn thay người cấp môi trường

- **G1 Reversal:** golden request0420/response0430 cho simulator, echo/DE63/DE15/settlement day/no-MAC được peer xác nhận. Unit codec có thể làm trước; không bật/hứa reversal toàn tuyến khi chưa có nguồn này.
- **G2 Card edit window:** điều kiện hết khả năng reversal theo settlement/policy, không mặc định UTC midnight hoặc maxAgeSeconds lab. Thiếu căn cứ thì tiếp tục chặn sửa nhạy cảm, vẫn CRUD tên/active được.
- **G3 Mini EMPTY:** vector0 dòng Issuer; chưa có giữ BLOCKED_EMPTY, không báo không có giao dịch như dữ liệu hợp lệ.
- **G4 Issuer RC extensions:** 61 mã spec có descriptions/applicability; legacy/ngoài bảng0430/mã riêng không tự gán approve/decline. Chỉ mở rule có nguồn peer.
- **G5 Seed:** danh mục source DB có không đồng nghĩa Issuer hợp lệ. Chọn IDs thực tế và cấu hình acquirer/MID/TID/MCC/expiry/track được cấp, không hardcode thẻ/secrets vào repo. Gate chặn test peer tương ứng, không chặn phát triển fake peer nội bộ.

## Review Focus

1. Hai trình duyệt cùng user: logout một phiên không khóa phiên khác; reset/lock thu hồi cả hai và WS — Task3/9.
2. Card payload edit chạy đồng thời với tiếp nhận hoặc thêm trùng PAN — Task5/6; không gửi payload mới thay request đã nhận.
3. Response đến trước write callback hoặc sau timeout/restart/mất HTTP — Task6/8/9; không resend/double apply hoặc mất timeout evidence.
4. Admin và tester có cùng quyền đọc nhưng quyền Cash khác nhau, hoặc sửa/reversal cùng original — Task10; không admin dispense hộ.
5. GET snapshot cũ tới sau WS mới, refresh history hoặc đổi user với sessionStorage cũ — Task9/12; không lùi outcome hoặc gửi lại ý định user khác.

## Cấu trúc file và thứ tự triển khai

Đường dẫn triển khai dưới tính từ D:/Cty/payment-simulator-v2. Source/config/tests v2 được tạo mới ở đây; đường dẫn code cũ chỉ để đọc tham khảo. Không sửa source, dependency, Dockerfile hoặc DB của D:/Cty/payment-simulator. File mới dưới src chỉ tạo ở task tương ứng, không scaffold rỗng. Không tạo báo cáo kiểm thử hoặc script dùng một lần. Tên lớp/signature là hợp đồng nội bộ đề xuất của kế hoạch, không tuyên bố tồn tại.

- Java root vn.acq.simulator: auth/user/merchant/terminal/card/submission/transaction/journal/review/integration/notification/config/common theo ARCHITECTURE. Entity, repository, DTO, mapper trong module; dùng port thay repository xuyên module.
- Frontend: routes/auth, routes/pos, routes/atm, routes/transactions, routes/admin; shared auth/api/preferences/components; features theo nghiệp vụ. Tạo ứng dụng v2 trong thư mục mới; không sửa hoặc copy nguyên ứng dụng cũ. Chỉ tái sử dụng thuật toán đã đối chiếu qua test, không mang theo connector ngoài scope.
- Flyway v2 trong backend mới dùng src/main/resources/db/v2-migration, cấu hình application-v2.yml; không sửa db/migration/V1..V25 hoặc gắn baseline-on-migrate để che schema cũ.
- Không khởi động v2 với các legacy JDBC/controller/auto TCP initializer cùng active. Tests từng task dùng context nhỏ/import rõ; runtime scan/wiring cuối được đổi có kiểm soát ở Task14. Không tắt cả suite để che lỗi contract cũ; cập nhật tests khi hợp đồng đổi và giữ kiểm thử codec/frame còn đúng.
- Runtime v2 cuối dùng AcqRuntimeConfiguration để import/scan có kiểm soát các package mới và adapter đã chọn; không để @SpringBootApplication mặc định quét mọi component cũ. Task1 chỉ chạy mapping context test, chưa chuyển entry point thật; Task14 đổi entry point một lần sau khi các module mới đã đủ. Tests Testcontainers dùng datasource riêng tự cấp, không fallback DB localhost của người dùng.
- Các giai đoạn phụ thuộc: (0,1,2) -> (3,4,5) -> (6,7,8,9,10) -> (11,12,13) ->14. Không triển khai trước khi người dùng duyệt kế hoạch. Không tự commit hoặc stage chỉ vì skill nêu commit.

## Task 0: Chốt fixture nguồn và ranh giới chuyển đổi

**Files:** đọc infra/napas-simulator.json, backend/src/main/java/vn/acq/simulator/napas/AcqIsoLabProfile.java, napas/NapasCorrelation.java, napas/RetailTransportRouter.java, retail/NapasRetailProfile.java, transport/NetworkSession.java, transport/TcpConnectionManager.java, inquiry/BalanceParser.java, inquiry/StatementParser.java và tests tương ứng. Cập nhật docs/API-CONTRACTS.md mục14 chỉ khi có căn cứ peer mới.

**Interfaces:** Produces danh sách vector không secret/reference cho G1–G5; không thay API/DE theo phỏng đoán.

- [ ] Kiểm tra branch/worktree/git status và hướng dẫn con; bảo toàn thay đổi có sẵn. Dùng skill using-git-worktrees lúc bắt đầu implementation nếu cần isolation; không tạo worktree trong lượt lập kế hoạch.
- [ ] Đọc lại profile NAPAS thật đang dùng và byte vectors được cấp; phân biệt as-is source với hợp đồng mới. Liệt kê rule0420/0430/RC mà unit fake được phép chứng minh và phần phải chờ peer.
- [ ] Chuẩn bị fixture tổng hợp an toàn trong các test thuộc Task7/8; không copy raw thẻ/log thật hoặc tự tạo file evidence. Ghi nguồn không secret vào comment/test name.
- [ ] Đối chiếu seed selection bằng đọc DB cũ trong phạm vi được phép, không đổi active/config/khởi chạy giao dịch peer. Nếu cần thực hiện I/O để xác minh, xác định scope/env trước; kết quả chưa có giữ BLOCKED ở gate liên quan.

**Verify:** file nguồn/vector đã đọc đúng profile; không mutation runtime/DB, G1–G5 có nguồn hoặc trạng thái chưa xác minh rõ. Task này không tuyên bố PASS tích hợp.

## Task 1: Baseline 13 bảng và JPA mapping

**Files:** tạo backend/pom.xml mới; tạo backend/src/main/resources/application-v2.yml; db/v2-migration/V1__acq_v2_schema.sql. Entity paths dưới backend/src/main/java/vn/acq/simulator/: user/entity/User.java; merchant/entity/Merchant.java; terminal/entity/Terminal.java; card/entity/TestCard.java; submission/entity/Submission.java; transaction/entity/Transaction.java, TransactionProcessing.java, TransactionResult.java; journal/entity/SendAttempt.java, Message.java, Event.java; review/entity/TransactionReview.java; integration/napas/entity/StanCounter.java. Tạo repositories tương ứng cùng module. Test backend/src/test/java/vn/acq/simulator/v2/SchemaMappingTest.java và SchemaConstraintsTest.java.

**Interfaces:** entity ID UUID; processing/results @MapsId quan hệ1:1; `TransactionRepository.lockById(UUID): Optional<Transaction>`; `StanCounterRepository.next(LocalDate): OptionalInt`. Không expose entities ngoài service.

- [x] Viết SchemaMappingTest kiểm tra13 bảng đúng cột/nullable, jsonb/bytea, không extra session/version/code/CLOSED; three-row creation rollback cùng nhau.
- [x] Chạy `mvn -f backend/pom.xml -Dtest=SchemaMappingTest,SchemaConstraintsTest test`, xác nhận fail vì thiếu schema/mapping, không nhầm fail Docker unavailable là test đúng.
- [x] Thêm Boot JPA starter, schema/mapping/repository khóa; giữ legacy compile dependencies tới khi thay references có kiểm soát. Flyway chỉ db/v2-migration khi v2 profile; ddl-auto=validate, open-in-view=false.
- [x] Constraints unique actor/key, original, attempt/transaction, username case-sensitive/mid/tid; amount/type/outcome checks, immutable journal/review, RESPONSE_APPLIED partial unique và đúng source message. Two FKs result/message tạo sau bảng để không circular DDL.
- [x] Test PostgreSQL thật qua Testcontainers: FK/delete/race/invariant và STAN atomic 999999 -> không cấp tiếp, sang UTC mới reset, repository mới tiếp tục số đã commit. Kiểm tra restart process đầy đủ và BIGINT/API string tiếp nối Task14/Task9 khi có runtime/DTO liên quan.
- [x] Chạy lại scoped tests; kỳ vọng PASS. Không tạo DB demo/đụng old volume ở task mapping test. Hoàn tất review diff rồi đánh dấu task, không auto commit.

## Task 2: Response catalog, DTO chung và i18n lỗi

**Files:** tạo backend/src/main/resources/api-responses.yml; common/api/ApiResponse.java, ApiResponseFactory.java, ResponseCatalog.java, ApiExceptionHandler.java; common/security/Actor.java. Test v2/ResponseCatalogTest.java, ApiErrorContractTest.java; cập nhật docs/api/openapi.yaml theo từng task, không để cuối mới đồng bộ.

**Interfaces:** `Actor(UUID id,String role)`; `ApiResponseFactory.success(String code,T data,Locale locale,String requestId): ResponseEntity<ApiResponse<T>>`; lỗi theo code/reasonCode/fieldErrors và ErrorDetails allowlist, không Map entity tự do. Tạo exception domain chuyển code ổn định.

- [x] Viết tests mọi code/spec reason có HTTP/message vi/en, locale fallbackvi, no-store/requestId và field error không phản chiếu PAN/password, catalog thiếu cấu hình/message fail lúc khởi tạo, code không có trong catalog bị từ chối.
- [x] Chạy `mvn -f backend/pom.xml -Dtest=ResponseCatalogTest,ApiErrorContractTest test`, xác nhận red đúng thiếu implementation.
- [x] Cài factory/catalog/exception adapter, tất cả mã API hiện hành và mã làm rõ mục15. JSON lỗi auth/CSRF cùng envelope, không HTML/stack trace; code ISO tách catalog RC riêng.
- [x] Chạy lại tests green; mọi operation Task3–10 dùng factory, không controller string message riêng. OpenAPI đánh dấu schema/error example mới, không ghi credentials.

## Task 3: Session auth và user service

**Files:** tạo config/SessionSecurityConfiguration.java; auth/controller/SessionAuthController.java; auth/service/SessionAuthenticationService.java, ActiveSessionGuard.java; user/service/UserAccessService.java; auth/dto/LoginRequest.java, CurrentUserResponse.java. Điều chỉnh legacy common/config/SecurityConfig.java, auth/AuthController.java/CurrentUserService.java theo wiring mới khi chuyển runtime, không để hai security chain chồng nhau. Test v2/SessionAuthTest.java, PasswordPolicyV2Test.java.

**Interfaces:** `UserAccessService.requireActive(UUID): Actor`; `SessionAuthenticationService.login(LoginRequest,HttpServletRequest): CurrentUserResponse`; guard kiểm tra user/authVersion và làm nguồn đóng WS theo session ID; PasswordEncoder PBKDF2 tagged, không silent truncation128.

- [x] Viết tests username case-sensitive, passwordASCII8–128/no whitespace/Unicode, hai password khác sau byte72 không tương đương; INVALID_CREDENTIALS/LOCKED/DELETED chỉ sau password đúng, không rate limit429.
- [x] Test hai sessions cùng user, logout chỉ một, lock/reset thu hồi cả hai, auth_version tăng đúng, CSRF rotate sau login/logout, anonymous me401 không redirect, expires30ngày với clock giả, cookie persistent sliding/Secure theo env/HttpOnly.
- [x] Run `mvn -f backend/pom.xml -Dtest=SessionAuthTest,PasswordPolicyV2Test test` red trước implementation.
- [x] Cài Spring session memory, cookie refresh đủ max-age trên hoạt động hợp lệ; heartbeatWS không gia hạn. Không reset last activity chỉ do push. Định danh browser/profile chung session, không hứa logout từng tab riêng.
- [x] Run green cho HTTP/session; không bảng session/refresh token, không JPA entity/password/hash/cookie vào response/log. Origin/CSRF và đóng socket WS nối Task9/7, chưa nghiệm thu tại đây.

## Task 4: CRUD tester/merchant/terminal

**Files:** tạo user/controller/TesterController.java, user/service/TesterService.java, user/dto/CreateTesterRequest.java, UpdateTesterRequest.java, ResetPasswordRequest.java, TesterResponse.java; merchant/controller/MerchantController.java, service/MerchantService.java, dto/MerchantRequest.java, MerchantResponse.java; terminal/controller/TerminalController.java, service/TerminalService.java, dto/CreateTerminalRequest.java, UpdateTerminalRequest.java, TerminalResponse.java, TerminalFilter.java; mapper classes trong mỗi module. Test v2/TesterManagementTest.java, CatalogAccessTest.java.

**Interfaces:** `TesterService.create(Actor,CreateTesterRequest): TesterResponse`; `resetPassword(Actor,UUID,String): void`; `MerchantService.update(Actor,UUID,MerchantRequest)`; `TerminalService.list(Actor,TerminalFilter): Page<TerminalResponse>` và `requireForTransaction(UUID,String): TerminalSnapshot` dưới khóa phù hợp. DTO snapshot immutable, không entity xuyên module.

Tạo thêm terminal/dto/TerminalSnapshot.java cho hợp đồng immutable: terminalId/type/name/TID, merchant snapshot hoặc operator/acceptor, MCC/location, active-derived availability; không credentials. Signature update trả MerchantResponse, không Entity.

- [x] Tests hard/soft user delete sau lock, username reserved, admin ID không qua tester CRUD, reset không unlock, session invalidation; merchant active ảnh hưởng POS, type immutable/TID unique, không fields sai loại.
- [x] Tests purpose=HISTORY tester chỉ terminal lịch sử của mình gồm inactive, không xem thiết bị của user khác; catalog/create vẫn active rules. Backend recheck mọi action, không tin UI.
- [x] Run `mvn -f backend/pom.xml -Dtest=TesterManagementTest,CatalogAccessTest test` red.
- [x] Cài controllers/services/DTO/mappers/audit theo API, không FK cascade xóa history. Merchant thêm riêng không rollback vì user hủy form POS. Không thêm route/screen quản trị không cần thiết.
- [x] Run green; cập nhật OpenAPI request/filter/pagination/ownership, audit không password. Sau mỗi task kiểm tra git status/diff không commit output.

## Task 5: CRUD/reveal thẻ và khóa bất biến nguồn

**Files:** card/controller/TestCardController.java; card/service/TestCardService.java, CardDataService.java; card/crypto/CardPayloadCipher.java; card/dto/TestCardRequest.java, TestCardResponse.java, RevealedCardResponse.java; card/mapper/TestCardMapper.java; transaction/service/CardMutationPolicy.java. Port giao dịch transaction/port/CardDataSource.java. Test v2/CardManagementTest.java, CardMutationRaceTest.java.

**Interfaces:** `TestCardService.reveal(Actor,UUID): RevealedCardResponse`; `CardDataSource.forCard(UUID cardId): CardWireData` dùng nội bộ không toString plaintext; `CardMutationPolicy.canReplace(UUID): CardEditDecision` theo trạng thái/policy, không tự midnight/maxAge lab. Worker dùng test_card_id của transaction đã chốt; CardDataSource không phải API công khai hoặc cần gọi ngược query service. Khóa card còn cần khi tiếp nhận Task6.

CardWireData là class nội bộ transaction/port/CardWireData.java chứa PAN/expiry/Track2 chỉ để encode, toString không dữ liệu rõ, không DTO Web. CardEditDecision record thuộc transaction/service/CardEditDecision.java gồm allowed/reasonCode. CardMutationPolicy chỉ đọc repositories giao dịch, không gọi ngược TestCardService; tránh Spring constructor cycle. CardDataService triển khai CardDataSource.

- [x] Test create/patch đủ PAN+YYMM+track, expiry/track khớp, unique PAN kể inactive, lỗi decrypt không bỏ qua, scan không log; hai creates cùng PAN chỉ một commit.
- [x] Test admin reveal no-store đúng dữ liệu, tester403, ordinary GET masked, error không echo raw; reveal không mở quyền PATCH. Pending/reversible/unknown chặn payload, name/active vẫn sửa; race receive/create vs edit dưới shared lock.
- [x] Run `mvn -f backend/pom.xml -Dtest=CardManagementTest,CardMutationRaceTest test` red.
- [x] Cài cipher với nonce ngẫu nhiên/authenticated encryption/AAD ID, khóa ngoài DB không fallback jwt-secret. PAN scan dùng advisory lock transaction-scoped, phối hợp thứ tự khóa tại schema. Không version/newtable/ciphertext uniqueness.
- [x] Green, test logger/JSON serialization không toString plaintext. Gate G2 chưa có thì conservative block; không nói chức năng sửa payload đã đủ nghiệm thu khi cửa sổ reversal chưa xác minh.

## Task 6: Tiếp nhận/idempotency/lifecycle/journal/query

**Files:** submission/controller/SubmissionController.java, service/SubmissionService.java; transaction/controller/TransactionController.java; service/TransactionSubmissionService.java, TransactionLifecycleService.java, TransactionQueryService.java; dto/CreateTransactionRequest.java, TransactionView.java, TransactionSummary.java, TransactionFilter.java; journal/service/ExecutionJournalService.java, JournalQueryService.java. Test v2/SubmissionConcurrencyTest.java, LifecycleAtomicityTest.java, TransactionQueryContractTest.java.

**Interfaces:** `SubmissionService.execute(Actor,String key,CanonicalCommand,Supplier<CommandReceipt>): CommandReceipt` cùng transaction; `TransactionSubmissionService.create(Actor,String,CreateTransactionRequest): TransactionSubmissionResult`; `TransactionQueryService.detail(Actor,UUID): TransactionView`; `TransactionLifecycleService.apply(UUID,ValidatedResponse,Instant): void`. Define DTO/record CommandReceipt, CanonicalCommand, ValidatedResponse trong module tương ứng; target/path nằm canonical hash.

Tạo submission/dto/CommandReceipt.java (transactionId/commandType/resultSnapshot), submission/service/CanonicalCommand.java (commandType/targetId/canonical payload), transaction/port/ValidatedResponse.java (MTI/RC/outcome/normalized inquiry/safe trace/correlation proof). Adapter integration chỉ tạo ValidatedResponse sau validation; transaction không import codec/socket concrete. Readiness đi qua transaction/port/ConnectionReadiness.java, không gọi manager concrete.

- [x] Tests concurrent same key/body một transaction/attempt, different body409; response HTTP bị mất replay ID cũ, không gửi ISO; chưa nhận replay tạo bình thường; readiness/danh mục thay đổi không chặn replay cũ; resolve404 không mutation.
- [x] Tests three-row atomicity + event, parent lock response/timeout race, foreign result message reject, RESPONSE_APPLIED unique; source card locked trước nhận để edit không vượt nhau. STAN/context được chốt trước socket write, không plaintext.
- [x] Tests query owner/admin, exact filters chỉ những đã duyệt, pagination/datetimefrom inclusive/to exclusive, stable ordering, snapshot danh mục cũ, detail gộp events/messages/reviews, transaction event boundary consistent. Cash admin read nhưng action false.
- [x] Run `mvn -f backend/pom.xml -Dtest=SubmissionConcurrencyTest,LifecycleAtomicityTest,TransactionQueryContractTest test` red.
- [x] Cài services/repos/projection read-only snapshot nhất quán, event sequence per transaction dưới parent lock, no entity serialization/extra endpoints. readiness qua port, không dependency socket concrete.
- [x] Green, cập nhật OpenAPI đầy đủ receipts/detail/list/resolve. Đảm bảo rollback trước send intent không outbound, chỉ notify sau commit.

**Ruling Task6:** create trả wrapper nội bộ replayed + TransactionReceipt để controller chọn 202/200 và giữ đúng receipt gọn trong API-CONTRACTS; GET detail vẫn trả TransactionView đầy đủ. Canonical hash bao gồm command type/path/body; thứ tự key không ảnh hưởng, UUID chuẩn hóa, số tiền chuỗi được chuẩn hóa bỏ số 0 đầu, không hash dữ liệu thẻ rõ.

**Ruling tích hợp:** ConnectionReadiness đã nối manager qua NapasReadiness ở Task7; không có cờ Web ép ready hoặc lazy TCP. Acquirer ID lấy V2_ISO_ACQUIRER_ID, profile NAPAS_SIMULATOR_V1 và timeout chốt theo cấu hình khi tiếp nhận. STAN/RRN/DE7/DE12/DE13 chốt cùng acceptance trước send intent, giờ UTC/+07 theo công thức source; deadline tính từ send_started_at, không từ accepted_at. accepted_at dùng microsecond để receipt không đổi sau PostgreSQL commit. Worker Task9 phải gọi DB boundary beginSend từ ngoài outer transaction, commit thành công rồi mới I/O; event after-commit hiện chỉ là hook, không gửi socket hoặc WS. Parser/correlation proof/fingerprint canonical từ wire nối ở Task8; lifecycle hiện chỉ nhận port ValidatedResponse nội bộ.

**Giới hạn theo task:** Cash allowedActions đã tính owner-only/đúng hạn/review blocker, nhưng lệnh cash/reversal/review vẫn Task10. Reversal eligibility fail closed REVERSAL_POLICY_UNAVAILABLE khi chưa có policy đã xác minh. Không thay MTI/DE hoặc gửi peer thật để làm xanh kiểm thử.

## Task 7: TCP manager và điều khiển Web/script

**Files:** tái dùng/refactor transport/TcpConnectionManager.java, FrameDecoder.java, NetworkSession.java sau review phạm vi; tạo integration/napas/NapasConnectionManager.java, NapasConnectionProperties.java, controller/NapasConnectionController.java, dto/NapasConnectionView.java; config/ManagementControlConfiguration.java; scripts/napas-connection.ps1 (script vận hành bền vững, không script một lần). Test v2/NapasConnectionControlTest.java, ManualReconnectTest.java, scripts/napas-connection.test.mjs.

**Interfaces:** `NapasConnectionManager.connect(ControlActor): ConnectionCommandReceipt`, `disconnect(ControlActor)`, `snapshot(): NapasConnectionView`; DTO có runtimeId/connectionSequence/status/signedOn/ready/blockedReason. `TransactionTransport` port nhận immutable body/callback để manager gửi, không static/global socket. Web và listener internal dùng chung manager bean.

- [x] Tests defaultfalse không connectstartup; true một attempt, failure không backoff/reconnect; explicitconnect saufailure được; simultaneous Web/script một socket; GET status không connect, post financial không lazy connect.
- [x] Tests ASCII4 bodylength/split/coalesced/max9995; các timeout5/3/5/5/30/60, echo/sign-on không thành reconnect; disconnect khi pending phân loại evidence không retry. Giữ tests codec/frame hiện có còn đúng, không nới validator để pass.
- [x] Tests admin+CSRF required cho Web, tester403; script secret internal listener riêng, không qua proxy/cookie; Web không được lấy secret. Audit actor Web hoặc system source, không secret.
- [x] Run `mvn -f backend/pom.xml -Dtest=NapasConnectionControlTest,ManualReconnectTest,TcpConnectionTest,NetworkSessionTest test` và `node --test scripts/napas-connection.test.mjs` red. Hai test cuối đã có trong repository; cập nhật assertion chỉ ở phần auto-connect/reconnect chủ đích đổi, giữ kiểm tra frame/echo/security còn đúng, không bỏ test chỉ để xanh.
- [x] Cài manager/commands/config/script; explicit write timeout đặt3s, không fallback Go hoặc read DB config version. Internal port env loopback deploy; opposite transitionbusy, repeatedno-op, receipt acceptedkhôngready. Cùng runtime snapshot/sequence tại một điểm lock.
- [x] Green local fake peer, không kết nối mạng Issuer ngoài scope. Script env/header không echo secret. Listener port/path cuối được chọn ở task với cấu hình không xung đột; chưa chạy Docker thay user.

**Triển khai thực tế Task7:** Transport mới dùng NIO SocketChannel/selectors và writer duy nhất; chỉ tái dùng sáu lớp codec thuần sau review, đổi package vào v2. Không nhập socket bean, auto-reconnect hoặc security legacy. NapasReadiness là adapter riêng; không thêm bảng hoặc migration. Sign-on 0800/001 và echo 0800/301 chỉ ready khi 0810 khớp DE7/11/32/70 và DE39=00. TCP CONNECTED chưa đồng nghĩa ready. Mất socket phân loại từng dispatch dưới khóa parent trước khi cho phép thế hệ kết nối mới; giữ WRITE_COMPLETED, chuyển kết quả chưa rõ sang cần kiểm tra, không replay.

**Vận hành:** Cấu hình ACQ v2 qua V2_NAPAS_HOST, V2_NAPAS_PORT, V2_ISO_ACQUIRER_ID. V2_NAPAS_AUTO_CONNECT mặc định false; true chỉ thử một lần lúc khởi động, lỗi vẫn chờ thao tác thủ công. Đổi cấu hình cần khởi động lại ACQ. Lệnh connect/disconnect không khởi động lại ACQ hoặc Docker.

Listener script mặc định tắt. Bật V2_MANAGEMENT_ENABLED=true, đặt V2_MANAGEMENT_SECRET ngoài source (32–256 ký tự ASCII in được, không khoảng trắng); mặc định bind 127.0.0.1:18082. Dùng X-ACQ-Management-Key trên /internal/v1/napas-connection (GET), /connect và /disconnect (POST); không cookie, Origin, body, query, redirect hoặc proxy frontend. Khi triển khai container ở Task14 mới cân nhắc explicit allow-container-bind, bind 0.0.0.0 và publish host 127.0.0.1; không mở cổng công khai.

Từ thư mục payment-simulator-v2, shell có cùng V2_MANAGEMENT_SECRET:
```powershell
pwsh -NoProfile -File .\scripts\napas-connection.ps1 status
pwsh -NoProfile -File .\scripts\napas-connection.ps1 connect
pwsh -NoProfile -File .\scripts\napas-connection.ps1 disconnect
```
Có thể chỉ định -BaseUri với địa chỉ loopback khác. Web dùng GET /api/v1/system/napas-connection và POST /connect, /disconnect dưới cùng đường dẫn; ADMIN + session/CSRF, không nhận cấu hình/secret từ browser. Receipt 202 chỉ là đã nhận lệnh. Audit lưu nguồn WEB/SERVER_SCRIPT/STARTUP. ConnectionChanged mới là hook nội bộ; consumer WebSocket ở Task9, màn hình ở Task13.

**Kiểm chứng:** 90 Java tests và 3 script tests đạt; gồm blocked-write timeout, split/coalesced/oversize frame, sign-on/echo/idle, startup/manual/no-reconnect, Web/script dùng một socket, quyền/CSRF/secret và disconnect pending không resend. Build dùng `-Dv2.build.directory=D:/Cty/payment-simulator-v2/backend/target/cli` để tránh IDE/JDT ghi đè bytecode tại target/classes; toàn bộ output vẫn trong target đã Git ignore. Không có kiểm thử Issuer thực hoặc ISO tài chính end-to-end ở bước này.
## Task 8: ISO NAPAS, RC, Balance/Mini và mở Reversal

**Files:** tạo integration/iso8583/NapasTransactionProfile.java, NapasResponseValidator.java, NapasResponseCodeCatalog.java, InquiryResultParser.java, ResponseFingerprint.java; resources/contract/napas-response-codes.yml; refactor napas/AcqIsoLabProfile.java, napas/NapasCorrelation.java, napas/RetailTransportRouter.java và inquiry parsers qua adapter có kiểm soát, không giữ routing Go trong runtime mới. Test v2/NapasV2ProfileTest.java, ResponseCodeCatalogTest.java, InquiryResultContractTest.java, FingerprintTest.java.

**Interfaces:** `NapasTransactionProfile.build(TransactionWireContext,CardWireData): IsoMessage`; `NapasResponseValidator.validate(RequestContext,IsoMessage): ValidatedResponse`; `NapasResponseCodeCatalog.resolve(String mti,String code): OutcomeMapping`; `ResponseFingerprint.of(NormalizedResponse): String`; inquiry parse trả đúng resultData đã chốt.

Tạo integration/iso8583/dto/TransactionWireContext.java và RequestContext.java (original/echo references, amount, thời gian, terminal snapshot không secrets); OutcomeMapping.java và NormalizedResponse.java (kiểu nội bộ kết quả/quality). ValidatedResponse/CardWireData dùng port từ Task5/6, không định nghĩa class trùng khác package. Không tạo mapper dịch payload Issuer như tên/description.

- [x] Tests 0200/0210 DE3 000000/010000/300000/350000 và fields theo as-is NAPAS, DE4 VND*100, inquiryzero; Retail DE15=DE13, DE22=022, DE49=704. Không áp settlement fields Go lên peer response.
- [x] Tests Reversal0420/0430: mới DE7/11, gốc DE12/13/RRN/amount/TID/MID/MCC, DE90đủ42, DE63 từoriginal response nếu có; không thêm DE15/35 chỉ vì builder lab cũ. No-MAC/body expected theo G1, không golden tự sinh bằng cùng codec rồi coi peer verified.
- [x] Tests61 mã duy nhất/38main/28compat rows, đúng applicability0210/0430, legacyalias không overwrite; RC68/91 là response, không local timeout; 0430/00 ACKnotrefund,94 reject; mã chưa confirmedUNKNOWN/review.
- [x] Tests available-only balance, mini10/order/CR/trailer/overflow/nozero, EMPTY chỉ confirmedvector; giữ current parserstrict khi chưa có vector khác. Fingerprint canonicalkeyorder/fieldsemantics, timestamps/messageIDs không đổi, balance/mini thay thì khác; raw PAN/track không hash.
- [x] Run `mvn -f backend/pom.xml -Dtest=NapasV2ProfileTest,ResponseCodeCatalogTest,InquiryResultContractTest,FingerprintTest test` red; implement và green. Test fixtures tổng hợp không thẻ/secret thực.
- [x] Ghi riêng test local pass và gate peer G1/G3/G4; thiếu vector thì chặn capability đúng phần, không claim nghiệm thu Issuer hoặc tự giả empty/RC extension.

**Triển khai thực tế Task8:** Profile v2 dựng bốn request 0200 từ IsoContextView và TerminalSnapshot đã lưu; không đọc lại danh mục để đổi TID/MID/MCC. POS lấy MID từ merchant snapshot, ATM lấy acceptorId; location ASCII được pad phải đủ40, không cắt giá trị quá dài. Retail giữ DE15=DE13, DE22=022, DE49=704; inquiry amount zero; không PIN/MAC/DE23/55. Reversal candidate giữ DE12/13/RRN/amount/acceptor gốc, dùng network context mới, DE90 đủ42; DE63 và các trường settlement/authorization tùy chọn chỉ lấy giá trị thật đã có từ response gốc, không sinh giả DE15/35.

NapasMessageAdapter là boundary cho worker Task9: prepare trả PreparedMessage/proof/fields đã che; receive decode rồi validate mới tạo ValidatedResponse cho lifecycle. PAN proof là HMAC-SHA256 có domain riêng, dùng khóa cấu hình V2_CARD_KEY ngoài DB; không lưu PAN/track trong RequestContext và không log key/proof. Validation giữ echo mandatory và optional theo nhánh simulator, chấp nhận response có DE23 nhưng không tự thêm vào request; không áp settlement rules riêng Go. Socket event, durable proof lookup và worker/runtime receive đã nối tại Task9.

Danh mục ISO riêng contract/napas-response-codes.yml có38 dòng chính/28 tương thích/61 code duy nhất, nguồn Part V và applicability ATM/POS. Alias không ghi đè nghĩa chính. 0210 có35 code áp dụng (00 approve và34 decline/pick-up); 0430 chỉ00 ACKNOWLEDGED,94 REJECTED. Ngoài allowlist giữ UNKNOWN/review; không cờ retry, không thay local timeout bằng RC68/91, không khẳng định Issuer origin hoặc refund. Không thêm bảng hay migration; HTTP response catalog và35 operation API giữ nguyên.

Balance giữ parser strict hai block DE54, chỉ đưa available vào resultData; ledger không có trường API riêng. Mini giữ nguyên thứ tự, mô tả3 ký tự, C/D, tối đa10 dòng, CR và trailer ';', chuyển wire /100 chính xác, invalid/overflow không zero-fill. Fingerprint canonical gồm MTI/RC/outcome, fields không PAN/track/security và inquiry chuẩn hóa; DE48/54 vẫn tham gia để phân biệt payload lỗi khác nhau. Không đưa thời điểm nhận/messageID hoặc raw PAN/track vào hash.

**Ruling STAN:** DE11 mới là giá trị cấp từ counter tại acceptance reversal; khác ngày UTC có thể trùng sáu chữ số. Builder từ chối dùng lại cả cặp DE7/DE11 của gốc, không cấm STAN trùng chữ số khi DE7 mới khác. Policy cùng settlement date vẫn ở gate G1/Task10, không tự mở chỉ vì builder chấp nhận tuple.

**Ruling gate:** G1 vẫn BLOCKED vì chưa có golden peer 0420/0430 xác nhận DE63/echo/settlement/no-MAC; profile.build chỉ dựng candidate để kiểm thử nguồn, adapter.prepare chặn dispatch reversal bằng REVERSAL_PEER_VECTOR_REQUIRED, không có cờ Web để vượt gate. API tạo reversal/eligibility nằm ở Task10. G3 vẫn BLOCKED_EMPTY cho trailer-only, không có cờ nhận EMPTY khi chưa vector. G4 giữ UNKNOWN cho legacy/extension/applicability chưa xác nhận; không mở rule dựa vào tên mã. Local fake/codec/PostgreSQL pass không thay nghiệm thu peer. Không gửi giao dịch tới NAPAS/Issuer thật.

**Kiểm chứng sau Task8:** Maven clean verify với output target/cli → BUILD SUCCESS, 108 tests, 0 failures/errors/skipped; JAR trong target đã Git ignore. Có18 test Task8 mới, gồm profile/RC/inquiry/fingerprint và adapter→lifecycle trên PostgreSQL tạm. Red→green đã quan sát cho class thiếu, MID/location POS, processing code sai nghiệp vụ, payload lỗi khác nhau, optional reversal và STAN khác ngày. OpenAPI vẫn35 operation; không có thay đổi schema. Checksum547 file code/config/script cũ giữ 640A8FAF8D3044477DDEFE3CBFCDDA00187729F495395A94DC8CF31BC24F978A; không thao tác DB cũ, không deploy/seed hoặc tạo artifact minh chứng.

## Task 9: Worker/recovery và WebSocket đồng bộ

**Files:** transaction/worker/TransactionWorker.java, TimeoutWorker.java, RecoveryService.java; transaction/port/TransactionTransport.java; notification/config/WebSocketConfiguration.java; notification/TransactionSocketHandler.java, AuthorizedSessionRegistry.java, UpdatePublisher.java; notification/dto/TransactionUpdated.java, NapasConnectionUpdated.java. Test v2/WorkerRecoveryTest.java, WebSocketAuthorizationTest.java, SnapshotOrderingTest.java.

**Interfaces:** `TransactionWorker.processNext(): void`; `UpdatePublisher.transactionChanged(UUID,long eventId): void` sau commit; `connectionChanged(NapasConnectionView): void` sau managerstate; `AuthorizedSessionRegistry.closeSession(String sessionId)`/`closeUser(UUID)` và verify khi send. Clock inject để test expiry.

TransactionTransport định nghĩa send cho immutable PreparedMessage qua adapter, callback beforeWrite/afterWrite và receive ValidatedResponse; các kiểu port trong transaction/port/TransactionTransport.java/PreparedMessage.java/SendCallbacks.java. Không truyền Entity hoặc socket vào port; body byte chỉ nội bộ backend, không JSON/journal. Worker nhận port ConnectionReadiness từ Task6. UpdatePublisher nhận domain notification sau commit, dựng DTO đúng actor; dùng adapter port/event để không transaction import notification concrete tạo vòng.

- [x] Tests token stale không callback update, receive trước written không regress, restart không replay uncertain, accepted chưa intent phục hồi đúng; timeout vs late duplicate/conflict có đủ messages/events giữ oldresult.
- [x] Tests tester chỉown/adminall, NAPASadminonly, WSOrigin/session invalid, logout một session/reset mọi session đóng kết nối. WS heartbeat không gia hạn idle30ngày, expiry sweep/permission-on-send đảm bảo không chỉ kiểm tra handshake.
- [x] Tests after-commit/no push rollback, snapshot/eventId nhất quán và cursor server bỏ event out-of-order/trùng, connectionSequence perruntime không dùng DBfinancialevent. WSdeliveryerror không rollback kết quả/sửa certainty. Code browser hợp nhất GET/WS và reconnect buffer ở Task12/13 theo ruling bên dưới.
- [x] Run `mvn -f backend/pom.xml -Dtest=WorkerRecoveryTest,WebSocketAuthorizationTest,SnapshotOrderingTest test` red; cài ports/workers/socket/service và green. Không thêm replayqueue/table/outbox nếu chưa có yêu cầu.
- [x] Notify projection theo recipient, không fields nhạy cảm/ciphertext/fingerprint/token. Update source auth Task3 với registry close hooks, session guard clock tests giữgreen.

**Triển khai thực tế Task9:** TransactionWorker lấy ACCEPTED theo thứ tự acceptance, claim dưới khóa parent và chuẩn bị từ snapshot bất biến. Worker không outer transaction; beforeWrite gọi lifecycle qua proxy, commit send intent + outbound đã che + responseProof trong iso_context rồi mới ghi socket. Token stale bị chặn trước I/O; response đến trước afterWrite không làm delivery lùi. Chỉ readiness hiện tại từ manager cho phép dispatch; không lazy connect/reconnect, không replay sau timeout/uncertainty. Worker và timeout chạy độc lập mỗi100ms trên scheduler4 thread; V2_WORKER_ENABLED mặc định true. Recovery chạy một lần trước dispatch; stop chờ job đang chạy kết thúc trước khi trả quyền đóng datasource.

ResponseProof chỉ gồm MTI/echo references và PAN HMAC có domain riêng; không raw PAN/track. Query/HTTP/WS vẫn chọn DTO whitelist, không lộ proof. FinancialResponseReceiver nối InboundFrame, đối chiếu tuple MTI/DE7/11/32/37/41, từ chối ambiguous và validate toàn bộ echo/PAN bằng adapter Task8 trước lifecycle.apply. Proof đã lưu cho phép nhận late/duplicate/conflict sau restart, không cần giữ raw request trong RAM. Invalid/unmatched ghi message không gán nhầm transaction; không lưu raw body/exception. Journal che cả track variants DE36/45, bỏ DE53 cùng các trường bảo mật bypass để bản tin ngoài profile không lộ thẻ.

Recovery chỉ nhả token ACCEPTED chưa có send_attempt; SENDING/WAITING_RESPONSE chuyển SENT_UNKNOWN/UNKNOWN/REQUIRED, giữ WRITE_COMPLETED nếu đã có. Timeout dùng deadline đã chốt; tiếp nhận RC68/91 vẫn là response. Không thêm queue/outbox/bảng hoặc migration. Reversal vẫn bị gate G1 tại adapter.prepare; API và eligibility thuộc Task10, không mở gửi do có worker.

WebSocket /ws thuần JSON dùng cookie HttpOnly hiện tại. Handshake bắt buộc Origin chính xác trong V2_WS_ALLOWED_ORIGINS, mặc định localhost/127.0.0.1 cổng5173/8082; không wildcard, missing Origin hoặc query credential. Cấu hình origin triển khai thay qua env/restart, không từ Web. HTTP vẫn chịu CSRF như cũ; WS không nhận lệnh tài chính (text đóng1008), binary bị từ chối. PING mỗi30s, sweep phiên mỗi5s và kiểm tra lại activity/auth_version/status/role trước dựng/gửi; không cập nhật LAST_ACTIVITY hoặc cookie từ WS. SessionRevoked đóng đúng phiên; invalidateUser sau commit đóng toàn bộ phiên của tài khoản; các tài khoản khác giữ nguyên.

Mỗi socket có queue32 tác vụ và sender riêng; client chậm/queue đầy được đóng1013 để reconnect+GET, lỗi gửi không chặn client khác hay rollback tài chính. Send timeout5s trên embedded Tomcat. Thu hồi phiên hủy việc gửi/clear queue nhưng không interrupt query đang chạy để tránh làm hỏng JDBC connection. Shutdown worker có gate chờ job đang chạy, test runtime dừng scheduler trước khi PostgreSQL tạm được hủy.

UpdatePublisher chỉ enqueue từ event sau DB commit; NotificationProjection đọc snapshot REQUIRES_NEW/REPEATABLE_READ theo quyền người nhận, gắn eventId của chính snapshot hiện tại thay vì gắn nhãn event cũ cho dữ liệu mới. Tester chỉ own, ADMIN tất cả; allowedActions tính riêng từng người. Payload chỉ kết quả/thời gian/tham chiếu đã chốt, không timeline/messages/reviews/proof/fingerprint/token. NAPAS_CONNECTION_UPDATED chỉ ADMIN, theo runtimeId/connectionSequence riêng của memory; WS mất kết nối không thay trạng thái TCP. Cursor server dùng BigInteger, bỏ event cũ/trùng per transaction và sequence cũ trong cùng runtime.

**Ruling phạm vi đồng bộ:** Server không replay WS hoặc cam kết exactly-once. GET detail vẫn trả lastEventId cùng snapshot nhất quán; event có đầy đủ kết quả. Browser connect/reconnect phải buffer event, GET list/detail rồi hợp nhất theo eventId/connectionSequence; phần code browser và kiểm thử stale GET sau WS/runtime change nằm ở Task12/13 vì frontend chưa triển khai. Không claim UI đã đồng bộ chỉ từ kiểm thử cursor/backend. G1/G3/G4 và nghiệm thu peer thật vẫn giữ nguyên; test TCP loopback tổng hợp không chứng minh hoàn tiền Issuer.
**Kiểm chứng sau Task9:** Maven clean verify với output target/cli → BUILD SUCCESS, 127 tests, 0 failures/errors/skipped (19 test Task9 mới). Đã kiểm chứng worker tự động + sign-on/0200/0210 qua TCP peer loopback thật, DB commit và nhận kết quả qua WebSocket thật; cookie/Origin exact/Origin thiếu403/không cookie401/logout một phiên/auth_version, ownership/admin actions, expiry/heartbeat, rollback/no-push, delivery error, concurrency, late/duplicate/conflict, proof sau recovery, shutdown gate và redaction. Chỉ dùng PostgreSQL Testcontainers tạm, không nghiệm thu Issuer ngoài môi trường. OpenAPI vẫn35 operation, không thêm migration/bảng; artifacts build trong target đã Git ignore. Checksum547 file cũ giữ 640A8FAF8D3044477DDEFE3CBFCDDA00187729F495395A94DC8CF31BC24F978A. Không thao tác DB cũ, không deploy/seed/stage/commit.

## Task 10: Cash result, manual reversal và review

**Files:** transaction/controller/CashResultController.java, ReversalController.java; transaction/service/CashResultService.java, ReversalService.java; review/controller/TransactionReviewController.java, service/TransactionReviewService.java; dto trong mỗi module gồm CashResultRequest, ReversalRequest, ReviewRequest, ReviewResponse. Test v2/CashResultAuthorizationTest.java, ReversalConcurrencyTest.java, ReviewLifecycleTest.java.

**Interfaces:** `CashResultService.record(Actor,UUID,String key,CashResultRequest): CommandReceipt`; `ReversalService.create(Actor,UUID,String key,ReversalRequest): TransactionView`; `TransactionReviewService.add(Actor,UUID,ReviewRequest): ReviewResponse`; chỉ lifecycle sửa trạng thái shared, không handler tự overwrite.

- [x] Tests creator-only gồm adminkhôngcreator403, approvedlate/timeout/review/reversal chặn, differentoutcome409, sameoutcome/noop, samekeyreceiptatomic. Đồng thời Cashresult/reversal dùng same parent lock không tạo hành vi xung đột.
- [x] Tests reversal owner/admin, fullamount/gốcbấtbiến, onechild với hai keys/actors, cashnotdispensed/retailapproved, không inquiry/fullcash/declined/notsent; policyunknown/settlementmissing không tự approveeligibility. Childtimeout không childmới hoặc retry.
- [x] Kiểm tra lock order Task5/6: đọc ID card của gốc, khóa card trước khóa transaction gốc, rồi đọc lại liên kết/eligibility; không giữ original lock rồi mới chờ card lock. Thử đồng thời sửa thẻ và tạo reversal phải kết thúc đúng hoặc conflict, không deadlock; thiếu policy vẫn block sửa payload.
- [x] Tests review note/mark required-only, uneditablehistory, ownerread/adminwrite, newconflict reopenreview, reviewkhôngmởcash/reversalunknown tự động. Input note1–2000/reason1–500 trim.
- [x] Run `mvn -f backend/pom.xml -Dtest=CashResultAuthorizationTest,ReversalConcurrencyTest,ReviewLifecycleTest test` red, implement minimal/green và OpenAPI. Không gửi peer thật để testconcurrency.

**Triển khai thực tế Task10:** Có POST /transactions/{id}/cash-result, /reversals và /reviews trong v2, cùng session/CSRF/common envelope. DTO chỉ nhận cashOutcome, reason hoặc action/note, không nhận amount/card/terminal/outcome tùy ý. Cash/Reversal dùng SubmissionService canonical actor+key+type/path/body; input reason/note trim trước validation/hash. Không thêm bảng/migration, vẫn13 bảng.

Cash creator-only: TESTER khác404, ADMIN không phải creator403 CASH_RESULT_OWNER_REQUIRED; ADMIN được xác nhận Cash do chính mình tạo. TransactionActionRules là predicate dùng chung cho query allowedActions và lifecycle command: approved đúng hạn, chưa trả tiền, review NONE và không child. Late/timeout và REVIEWED không mở lại trả tiền. Cùng key trả receipt đã lưu; key mới/cùng outcome tạo receipt no-op, không event hoặc ISO mới; khác outcome409. NOT_DISPENSED không tự tạo reversal. Result/submission/event cùng transaction; rollback không có receipt/effect/notification.

Reversal khóa actor, đọc tham chiếu card trong phạm vi quyền, khóa card trước rồi mới khóa/recheck original; không yêu cầu danh mục vẫn active. Chỉ toàn phần từ snapshot gốc, một child dưới parent lock và UNIQUE original_transaction_id. Child có requestedBy/snapshot creator mới, giữ terminal/card/settings/amount và RRN gốc; DE7/STAN mới, DE12/13 gốc, private originalFields/originalResponseFields trong iso_context không PAN/track và chỉ giữ optional values thực sự có từ response gốc (gồm DE63). DispatchStore đọc các context này cho builder, không đổi giao dịch gốc khi nhận ACK/timeout child. Lý do nằm trong events bất biến, parent và child nhận event riêng sau commit.

**Ruling receipt Reversal:** Service create trả TransactionView cho xử lý nội bộ; HTTP gọi submit và map receipt acceptance bất biến (202 hoặc replay200), không lấy trạng thái child mới nhất làm receipt cũ. Key mới/gốc có child409 kèm child ID chỉ sau kiểm tra quyền đọc original; replay cùng key được resolve trước readiness/eligibility mới. Child timeout/unknown không sinh child mới/retry.

**Ruling G1/policy:** ReversalPolicy production luôn unavailable khi chưa có căn cứ peer/settlement, không env/Web override. ReversalEligibilityService dùng cùng quyết định cho GET detail, WebSocket allowedActions và command; RETAIL approved hoặc CASH approved+NOT_DISPENSED mới qua kiểm tra cơ bản, rồi vẫn422 REVERSAL_POLICY_UNAVAILABLE nếu G1 chưa xác minh. UNKNOWN/late/reviewed không tự được cho phép; không dùng thời gian UTC hoặc thao tác review để đoán settlement. Các test ALLOWED dùng Mockito policy tổng hợp riêng để chứng minh atomicity/one-child/lock order, không phải chứng cứ Issuer và không gửi ISO reversal. Adapter Task8 vẫn chặn dispatch reversal, không mở gate vì có API.

Review chỉ ADMIN, note1–2000/reason1–500 sau trim. NOTE_ADDED thêm note bất biến, không đổi reviewStatus; MARKED_REVIEWED chỉ REQUIRED -> REVIEWED và chỉ một request đồng thời thắng. Lifecycle là nơi đổi result; review/result/event commit nguyên tử. Không sửa/xóa lịch sử hoặc đổi kết quả tài chính, không mở Cash/Reversal unknown. Response mâu thuẫn mới có thể đặt lại REQUIRED; owner được xem note qua GET detail. Không idempotency key hoặc auto retry review.

Đã bổ sung messages/reasons VI/EN vào api-responses.yml, gồm REVERSAL_ELIGIBLE phục vụ message eligibility (không thêm endpoint eligibility riêng). OpenAPI v2 có38 operation với payload và receipts cụ thể. Các event Task10 dùng publisher sau commit hiện có của Task9; không thêm kênh WS hoặc đẩy raw journal.

**Kiểm chứng sau Task10:** Maven clean verify với output target/cli → BUILD SUCCESS, 143 tests, 0 failures/errors/skipped (16 test Task10 mới). Có HTTP thật cho quyền/CSRF/validation/receipt replay/error details, PostgreSQL races hai actor/key/one-child, Cash vs Reversal, card edit vs Reversal và concurrent mark-reviewed; kiểm tra rollback, immutable original, inactive catalog, late/timeout/declined/not-sent/inquiry, conflict reopening review và JSON/OpenAPI reference contract. Không nghiệm thu peer thật hoặc hoàn tiền Issuer. Checksum547 file cũ giữ 640A8FAF8D3044477DDEFE3CBFCDDA00187729F495395A94DC8CF31BC24F978A; không thao tác DB cũ, không deploy/seed/stage/commit. Build artifacts vẫn trong target đã Git ignore.
## Task 11: Frontend shell, login, preferences và admin CRUD

**Files:** tạo frontend/src/App.jsx mới, shared/components/AppShell.jsx, shared/auth/SessionContext.jsx, shared/components/AuthGate.jsx, shared/preferences/UiPreferences.jsx, shared/preferences/translations.js (xác minh filename hiện có trước edit); tạo shared/api/client.js, routes/auth/LoginPage.jsx; routes/admin/pages/TesterManagementPage.jsx, TerminalManagementPage.jsx, TestCardManagementPage.jsx, components/EditorPanel.jsx, ConfirmDialog.jsx. Reuse form/styles hợp lý trong shared/styles/app.css, không tạo app/frontend thứ hai. Test features/auth/LoginPage.test.jsx, features/admin/CatalogScreens.test.jsx, shared/preferences/UiPreferences.test.jsx.

**Interfaces:** `apiRequest(path,{method,body,idempotencyKey,signal}): Promise<ApiResponse>` luôn credentials/CSRF/Accept-Language/request error; `useSession(): {user,login,logout,refresh}`; `useI18n` existinginterfacegiữ; preference localStorage acq-ui-preferences dùng lại nếu phù hợp.

- [x] Tests username/password/auth errors theo reasonCode, không nhớ token/password; systemthemefirst/VIdefault/manualpersist, monochromesunmoon/currentlocale, EN/VI cả errors; localStorage unavailable vẫn chạy không crash.
- [x] Tests admin-onlyroutes/menu, TESTERkhôngCRUD; forms/dialog/readonlyusername/terminaltype, delete outcomes, confirm frontend-onlypassword. Card reveal chỉ khi mở editsection, close clears state, không query ordinary/plaintextlog.
- [x] Run `npm --prefix frontend test -- src/features/auth/LoginPage.test.jsx src/features/admin/CatalogScreens.test.jsx src/shared/preferences/UiPreferences.test.jsx` red; nếu thư mục thực dưới shared thì dùng đúng test path đã tạo. Cài shell/pages/client/preferences green; không samplecredentials hardcode.
- [x] Không landingdashboard/nhãn môi trường sau login/biên nhận; footer thông tin không thiết yếu không tự thêm. Loading/empty/error/keyboardfocus/panel close confirm và mobile theo UI-DESIGN. Xác minh API và DTO task3–5 không route legacy.

**Tiến độ Task11 (2026-12-10):** Đã triển khai frontend riêng tại payment-simulator-v2/frontend: shell responsive, login/logout bằng cookie, CSRF trong bộ nhớ, route/menu ADMIN, tùy chọn sáng/tối theo hệ thống hoặc lựa chọn lưu cục bộ, VI/EN mặc định VI, lỗi theo code/reasonCode. Ba màn hình quản trị tester, thiết bị POS/ATM và thẻ thử có danh sách, lọc, phân trang, tải lại thủ công, panel tạo/sửa/xem và xác nhận hành động. Merchant thêm/sửa trong form POS; lọc POS theo merchant. Giữ username/loại thiết bị khi sửa; password confirmation chỉ ở frontend. Reveal thẻ chỉ theo yêu cầu, đóng/xếp mục xóa plaintext và bỏ phản hồi đến muộn; chặn PAN dài trong URL tra cứu. Không triển khai nghiệp vụ POS/ATM/history hoặc điều khiển NAPAS trong bước này; các route đó chỉ báo chưa khả dụng chờ Task12/13.

**Kiểm chứng Task11:** 4 file test, 17 tests passed; npm run build thành công (56 modules). Đã kiểm tra browser headless với HTTP API giả lập cục bộ, màn hình quản trị desktop 1440x900, thiết bị mobile 390px và login mobile 390x844 ở theme tối theo hệ thống; chưa nghiệm thu giao diện với backend/DB thật, light/EN được kiểm tra component. Không xem đây là nghiệm thu tích hợp Task14. Các file ảnh/profile tạm đặt ngoài repository và dọn sau dùng. Không tạo evidence/log/manifest/report trong repo. Quyết định áp dụng taste-skill: giữ bố cục ứng dụng đã chốt, không thêm hero, ảnh marketing, footer hoặc gate dành cho landing page; AGENTS.md ưu tiên hơn yêu cầu tạo artifact của skill. Components modal/panel dùng chung tại shared/components/Modal.jsx; các form editor dùng chung routes/admin/components/Editors.jsx (không tạo file trùng chức năng theo tên dự kiến).

**Bảo toàn:** Checksum 547 file code/config cũ vẫn 640A8FAF8D3044477DDEFE3CBFCDDA00187729F495395A94DC8CF31BC24F978A. Không thao tác DB, Docker, seed hoặc deploy; không stage/commit. Dependencies/build outputs chỉ ở node_modules/dist đã ignore. Tiếp theo Task12.

## Task 12: Frontend POS/ATM và history/detail

**Files:** tạo routes/pos/pages/PosHomeScreen.jsx mới, PosTransactionPage.jsx, routes/pos/pos.routes.jsx, routes/atm/atm.routes.jsx, routes/transactions/HistoryPage.jsx, DetailPage.jsx; tạo routes/atm/pages/AtmHomePage.jsx, AtmTransactionPage.jsx; features/transaction/useTransactionUpdates.js, PendingSubmissionStore.js, TransactionResult.jsx, IsoMessagePanel.jsx; sửa shared/api/client.js khi cần. Test features/pos/PosWorkflow.test.jsx, features/atm/AtmWorkflow.test.jsx, features/transaction/HistoryDetail.test.jsx, PendingSubmissionStore.test.jsx.

**Interfaces:** `PendingSubmissionStore.save(userId,key,body)`, `find(userId,key)`, `clear(userId,key)` không plaintext; `useTransactionUpdates(transactionId,initialView)` applyeventpertransaction đúnglastEventId; GETdetail giữ mở panels/scroll. Window/global WSconnection thuộc sharedclient, không tạo socketmỗirow.

- [x] Tests POS/ATM homechọnnghiệpvụtrước, nhậpPOS/thẻ/tiềnchỉRetailCash, Tiếp tục chưaPOST, finalconfirmonly; quayhomekhônghủyreceived, unresolvedkeypersist. Không PIN/receipt/reversal tile home.
- [x] Tests HTTPtimeout/404 chỉ user retrycùngkey, switchusermatchingnamespace, noreautopost, WSreconnectGET state. Cashbuttonscreatoronly/no late, reverse dialog/read-onlyamount, noteactions quyền.
- [x] Server có thể trả WS ACCEPTED trước response POST202: buffer event theo user/transaction và sau nhận ID áp mốc event mới nhất, không bỏ kết quả hoặc render trạng thái lùi về ACCEPTED. Khi socket mất phải GET, không tạo lại transaction.
- [x] Tests Historyexactfilters/inactiveoption, latestmanualrefreshicon/noinsertnewrows, rowupdates current, returnfromdetail giữ filter/page; detailtraces/reviews một GET, PAN4/DE35redacted, inquiryavailableonly/minirows/overflow, API locale errors.
- [x] Run `npm --prefix frontend test -- src/features/pos/PosWorkflow.test.jsx src/features/atm/AtmWorkflow.test.jsx src/features/transaction/HistoryDetail.test.jsx src/features/transaction/PendingSubmissionStore.test.jsx` red; implement/green. UIstate input không tự thay outcome theo đồng hồ browser.
- [x] Kiểm tra màn hình hẹp/desktop và light/dark/VI/EN bằng browser khi chạy local; không lưu screenshot/video/evidence trong repo. Ghi nhận lỗi trực tiếp terminal/chat, sửa rồi kiểm tra lại chỗ đổi.

**Tiến độ Task12 (2026-12-10):** Hoàn tất các trang chủ POS/ATM chọn nghiệp vụ, form Retail/Cash/Balance/Mini theo thiết bị, xác nhận cuối trước POST và khung thiết bị mô phỏng; Cash có bàn phím số. Danh mục thiết bị theo capability/active, thẻ dùng chung masked, phân trang danh mục lấy đủ các trang. Rời về trang chủ trước gửi có xác nhận bỏ nhập; sau gửi không hủy giao dịch. Inquiry không gửi amount, Balance chỉ available; Mini tối đa10 dòng theo Issuer, C/D và CREDIT/DEBIT, OVERFLOW không thay0, BLOCKED_EMPTY tách khỏi APPROVED.

History dùng đúng sáu bộ lọc và page/size, purpose=HISTORY cho thiết bị inactive đúng quyền, nhập ngày giờ Việt Nam chuyển UTC. URL giữ filter/page/size khi sang detail rồi quay lại; icon tải mới về page0 và giữ filter. WS cập nhật row hiện hữu, không chèn row từ sự kiện giao dịch mới. Khi row đổi trạng thái ra ngoài delivery filter, tải lại trang hiện tại để đúng bộ lọc theo UI-DESIGN. Reconnect/mất WS GET chi tiết các row đang hiện, không POST tự động. Detail cùng một GET gồm snapshot/ISO context/thời gian đến milliseconds ở giờ Việt Nam/kết quả/eligibility/gốc-child, Timeline/ISO/reviews thu gọn, bản tin che PAN4/DE35 và loại PIN/MAC nhạy cảm.

Cash chỉ creator, không mở khi đã timeout/late, không tự reversal khi không trả được; backend vẫn là quyết định cuối. Reversal lấy amount readonly từ gốc, chỉ POST reason + key. ADMIN thêm note/mark reviewed theo allowedActions, không sửa tài chính; mất response review yêu cầu đọc lại detail trước khi user gửi lại. Draft note/khối thu gọn được giữ khi WS tải lại, các action tạm khóa khi snapshot chưa sẵn sàng. ACK chỉ xác nhận bản tin, không khẳng định Issuer hoàn tiền; G1/Reversal peer gate backend giữ nguyên.

**Ruling Task12:** Dùng shared TransactionWorkflow/OperationHome và các page wrapper riêng POS/ATM, đăng ký route ngay App.jsx hiện hữu, không tạo thêm hai registry route trùng chức năng. PendingSubmissionStore scoped userId/key lưu command path/type/body đã whitelist trong sessionStorage, không PAN/Track2/credentials; storage bị hạn chế có fallback memory và cảnh báo không bền vững. Chưa rõ tiếp nhận chỉ tra cứu/retry nguyên key/body do người dùng chọn; 404 không đổi key. Một ý định tạo mới khác có thể tồn tại cùng yêu cầu cũ chưa rõ nhưng không thay/xóa yêu cầu cũ; Cash/Reversal cùng gốc phải giải quyết yêu cầu đang giữ trước. HTTP client có timeout15s, hủy fetch cục bộ không suy đã hủy tại ACQ, không auto mutation retry; preflight CSRF timeout không giữ promise treo cho lần thử thủ công sau.

**Đồng bộ Task12:** Một WS/session ở SessionContext, cache event mới nhất scoped user, so eventId bằng BigInt per transaction. Buffer WS trước POST202/GET; HTTP cũ không ghi đè kết quả mới. GET detail khi mở, đổi locale, có event, socket mất/reconnect hoặc manual refresh; không polling/tự phát lại tài chính. Các sự kiện NAPAS dành cho Task13, không suy TCP từ WS. NAPAS screen vẫn chưa khả dụng.

**Kiểm chứng Task12:** npm --prefix payment-simulator-v2/frontend test: 9 files, 44 passed (27 test bổ sung so với Task11); npm run build thành công,75 modules. Có kiểm thử network loss/404/retry cùng key/body/no auto POST, CSRF timeout và retry thủ công, WS-before-POST/stale GET/numeric eventId/duplicate/reconnect/giữ review draft, history filters UTC/inactive/back/refreshpage0/filter mismatch/no new row, payload Mini không amount/overflow/BLOCKED_EMPTY, Cash owner/late/no auto reversal, readonly reversal amount/reason-only, note uncertain và ISO redaction. Browser headless với mock HTTP/WS cục bộ ngoài repo đã kiểm tra POS confirm1440 light/VI, ATM Cash result390 dark/EN, history768 light/EN, detail1024 dark/VI; không gọi backend/DB thật, không xem đây là nghiệm thu peer/integration Task14. Mock/screenshot/profile tạm ngoài repo được dừng và dọn; không sinh evidence/log/report trong repository. Source Task12 được định dạng bằng Prettier3.8.3 từ cache offline, không thêm dependency.

**Bảo toàn Task12:** Checksum547 code/config cũ vẫn 640A8FAF8D3044477DDEFE3CBFCDDA00187729F495395A94DC8CF31BC24F978A. Không sửa backend/schema, không thao tác DB/Docker/deploy/seed hoặc stage/commit. dist/node_modules đều Git ignore; chỉ cập nhật frontend v2 và kế hoạch này. Tiếp theo Task13: màn hình NAPAS và điều khiển kết nối.

## Task 13: Frontend trạng thái NAPAS và commands

**Files:** routes/admin/pages/NapasConnectionPage.jsx, features/connection/useNapasConnection.js; cập nhật routes/admin/admin.routes.jsx, shared WSclient tạo ở Task12; test features/connection/NapasConnectionPage.test.jsx.

**Interfaces:** `useNapasConnection(): {state,loading,error,connect,disconnect,refresh}` dùng GET và WS snapshot/runtime/sequence Task7/9; không polling/secret cấu hình/script vào browser.

- [x] Tests GETinitial/WSupdate/GETreconnect, staleGETsauWS khôngrollback, runtimechange refetch, WSdownkhôngtựTCPdown. CONNECTEDchưa signedOn khácREADY.
- [x] Tests chỉ admin connect/disconnect, CSRF, commandacceptedkhôngdisplayready, disabledstates/noop/busy, confirmdisconnect cảnh báo pending; refreshicononlyGET và configreadonly.
- [x] Run `npm --prefix frontend test -- src/features/connection/NapasConnectionPage.test.jsx` red; implement/green. Kiểm tra hai theme/locale/keyboard, không tạo screen thứ10.

**Tiến độ Task13 (2026-12-10):** Đã triển khai NapasConnectionPage và useNapasConnection, cấu hình/timestamps/error readonly, TCP/sign-on/readiness tách riêng, connect/disconnect chỉ ADMIN qua API có CSRF và không body. Confirm ngắt cảnh báo ảnh hưởng pending, không hủy/tự gửi lại tài chính. Nút disabled theo status/loading/busy/error, chống double submit, hiển thị command receipt/no-change đúng code; HTTP accepted không suy ready. Refresh chỉ GET, không polling, lỗi giữ snapshot và yêu cầu tải lại trước thao tác.

**Đồng bộ:** SessionContext dùng WS chung, chỉ ADMIN nhận projection NAPAS_CONNECTION_UPDATED vào ConnectionEvents scoped user. So connectionSequence bằng BigInt cùng runtime, loại event/GET cũ và runtime đã thay; thay runtime refetch snapshot, reconnect WS GET lại. WS mất không set TCP disconnected. Không sửa cấu hình/restart/script/secret tại Web. Ruling: tiếp tục registry route App.jsx hiện hữu thay vì tạo admin.routes.jsx trùng, bỏ placeholder Area cuối cùng. Giữ bố cục ứng dụng đã chốt, không áp hero/marketing/evidence của taste-skill.

**Kiểm chứng:** npm test toàn frontend10 files/52 tests passed (8 tests Task13), production build78 modules thành công. Tests có admin guard, CSRF/no-body, accepted vs ready, readonly config, disconnect confirmation, stale GET/numeric sequence, runtimechange/refetch/retired WS, reconnect, GET error giữ snapshot, refresh không POST, config error, locale EN, busy/doubleclick/noop. Browser headless mock API tạm ngoài repo: desktop1440 light/VI với CONNECTED chưa sign-on, mobile390 dark/EN với ready; không kết nối NAPAS/DB thật. Mock, screenshot/profile được dừng/dọn sau kiểm tra, không evidence/log/report trong repo. Checksum547 file cũ vẫn640A8FAF8D3044477DDEFE3CBFCDDA00187729F495395A94DC8CF31BC24F978A. Không sửa backend/schema/DB/Docker, không deploy/seed/stage/commit. Tiếp theo Task14; nghiệm thu HTTP/WS thật và peer/deploy vẫn thuộc bước đó.

## Task 14: Wiring v2, seed có kiểm soát, deploy riêng và nghiệm thu

**Files:** tạo backend/src/main/java/vn/acq/simulator/AcqApplication.java mới, config/AcqRuntimeConfiguration.java (tạo), application.yml/application-v2.yml, backend/Dockerfile/pom.xml (bỏ đóng frontend trong JAR khi chuyển); frontend/Dockerfile và infra/web.conf (tạo), infra/compose.v2.yaml (tạo cấu hình triển khai bền vững), frontend/vite.config.js, scripts/start-app.ps1. Tạo user/service/DemoBootstrapService.java, config/DemoSeedConfiguration.java; cập nhật docs/api/openapi.yaml/README.md ở phạm vi hướng dẫn mới, không copy tài liệu. Test v2/V2ApplicationSmokeTest.java, DemoBootstrapTest.java và frontend/src/App.test.jsx.

**Interfaces:** một runtime v2 chỉ scan/import module service/controller/entity mới và adapter cần dùng. Legacy JDBC/JWT/initializer/SPA routes không cùng active hoặc tự mở socket/đọc bảng cũ. Giữ source không liên quan và dependencycompile cũ tới khi thay tham chiếu; retire codeobsolete theo danh sách được review, không xóa hàng loạt để pass build. Các tests hợp đồng cũ cần update rõ lý do, không skip suite để che mismatch.

- [x] Viết smoke test fullv2context, 13bảng, no legacy duplicate controller/security/auto-start unless flagtrue. Seed ADMIN/TESTER đúngpolicy/createdBy, snapshotcount không financialhistory; rerunseed không overwriteaccount/editedcatalog hoặc reset authversions.
- [x] Run `mvn -f backend/pom.xml -Dtest=V2ApplicationSmokeTest,DemoBootstrapTest test` red. Cài explicitruntimewiring/seedloader tham chiếu dữ liệu cũ được phép qua cấu hình riêng, ciphertext re-encrypt có kiểm soát, không copydump/secrets vào Git.
- [x] Tách frontend/backend images, remove build static React trong JAR; composeproject/DBname/volume mới, default ACQ_DB_NAME khác acq_simulator và fail fast nếu v2 vô tình trỏ DB cũ có schema legacy. Không attach/migrate/drop oldvolume; không auto reset/newtransactions khi startup.
- [x] Sameoriginproxy /api và /ws (Upgrade headers, idle dài phù hợp session), frontend SPAfallbackkhôngnuốtAPIerrors. Scriptport chỉ127.0.0.1 host và secret riêng, không proxy. Vite proxy WS; cookieSecureHTTPS triển khai, dev cấu hình phù hợp không falseclaim production.
- [x] `mvn -f backend/pom.xml verify`; `npm --prefix frontend test`; `npm --prefix frontend run build`; `node --test scripts/napas-connection.test.mjs`; `docker compose -f infra/compose.v2.yaml config --quiet`. Chỉ chạy khi môi trường cho phép; không xuất renderedcompose có secrets. Kỳ vọng không lỗi test/build; nếu Docker unavailable ghi rõ chưa kiểm chứng, không gọiPASS. Output không redirect file.
- [ ] Kiểm tra browser login/manage/9screens ở desktop/mobile, theme/VIEN, WS/cookies/session; script/Webconnect no-restart, defaultfalse/true, manual reconnect. Dữ liệu thử chỉ fake peer hoặc Issuer được cấp scope; không auto gửi giao dịch tài chính lúc startup.
- [ ] Nghiệm thu NAPAS thực tế từng luồng Retail/Cash/Balance/Mini/Reversal bằng vectors/seed được xác minh; happy/decline/timeout/late/duplicate/conflict, source ACK khácrefund. G1–G5 thiếu ghi BLOCKED/NOT_RUN đúng phần, không thay bằng localtestpass. Không tự reset DB để chạy lại khi chưa được yêu cầu cụ thể.
- [x] Kiểm tra git status/diff, link/doc/OpenAPI/codes contract, không thêm log/report/evidence/secret/unrelatedoutput. Tóm tắt lệnh/kết quả/rủi ro trong phản hồi; commit/deploy/merge không tự suy từ kế hoạch.

**Tiến độ Task14 (2026-12-10): tích hợp và triển khai local đã đạt; nghiệm thu toàn tuyến chưa hoàn tất.** Runtime Spring Boot độc lập hiện hữu được giữ, thêm healthz không tạo session (chờ ApplicationReady và SELECT1), seed opt-in qua DemoSeedConfiguration/DemoBootstrapService, service tài khoản/catalog chuẩn và advisory lock cùng transaction. Khởi tạo ADMIN/TESTER có createdBy/hash đúng policy, không overwrite password/authVersion/status/name khi chạy lại. Catalog bên ngoài Git được validate/mã hóa bằng khóa v2; import atomic một lần qua marker events, không thêm bảng hoặc fake seed Issuer. Không mở DB cũ để trích xuất vì runtime cũ đang dừng và quy định không attach volume cũ; G5 còn thiếu dữ liệu đã được cấp/xác minh.

**Triển khai thực tế:** project acq-v2, images payment-simulator-v2-backend:local và payment-simulator-v2-web:local, DB acq_simulator_v2/volume acq-v2_postgres_data mới. Web https://localhost:8443 chỉ loopback; management127.0.0.1:18082, backend/DB không publish host. Hai images chỉ nhận JAR target/cli và frontend dist qua .dockerignore allowlist, không nhận .env/TLS keys. Same-origin TLS proxy /api/v1 và /ws, API errors không SPA fallback, /internal không proxy, WS Upgrade/timeout1d. Cookie Secure/HttpOnly được kiểm tra qua HTTPS thật. Chứng chỉ tự ký local riêng, không cài trust toàn hệ điều hành hoặc coi là chứng chỉ production công khai. .env/.runtime tạo secret ngẫu nhiên và đã Git ignore; khởi tạo/cấu hình không overwrite, script test xác minh không in secret. Không reset/drop volume hoặc phát giao dịch tài chính.

**Kiểm chứng đã đạt:** Maven clean verify:148 tests,0 failures/errors/skipped, BUILD SUCCESS; frontend11 files/60 tests pass và production build78 modules; Node management3 tests + start-app1 test pass; compose config --quiet và build/up --wait đạt, ba container healthy. Test bootstrap bao gồm no overwrite, catalog encryption/once-only và rollback toàn bộ khi sai dữ liệu. Có warning/SQL connection closed ở teardown Testcontainers do scheduled worker/context còn đóng sau DB container; assertions đều0errors và runtime deployed health ổn định; không coi log teardown là lỗi nghiệm thu Issuer.

scripts/verify-app.mjs chạy qua Nginx HTTPS thật đạt health/SPA paths/API không lẫn HTML, login ADMIN/TESTER, Secure/HttpOnly cookie, CSRF, logout riêng một browser, quyền403, lịch sử, WebSocket101 với cookie/Origin đúng và403 Origin sai. Cấu hình chỉ tin đúng TLS certificate v2. Script status qua cổng management thật đạt, không cần restart và không thực hiện connect tới peer chưa cấp. Kiểm tra restart riêng acq-v2 backend bằng helper OS temp: cookie phiên cũ401, đăng nhập lại cùng ADMIN UUID, runtimeId mới, DB vẫn2users/1tester/0transactions, TESTER_CREATED chỉ1. Không phát financial/catalog mutation vào DB demo trong kiểm tra.

**Browser thực tế:** headless Chrome với đúng SPKI của chứng chỉ v2, thao tác form login thật, điều hướng POS/ATM/history/tester/terminal/card/NAPAS, WS connected; desktop1440 light/VI và mobile390 dark/EN. Không mock API cho lượt này, không bypass auth, không ghi password vào ảnh hoặc source. Các trang danh mục đang rỗng đúng G5; detail tài chính/happy path và Web/script connect tới NAPAS đã cấu hình chưa nghiệm thu live. Các phần này đã có kiểm thử synthetic HTTP/TCP/PostgreSQL/React từ task trước, không thay cho live acceptance. Không chạy autoConnectOnStartup=true với peer thật khi chưa có thông tin cấp. Screenshot/helper/profile tạm chỉ OS temp và được dọn sau dùng.

**Review:** Skill requesting-code-review yêu cầu một reviewer độc lập đọc source cuối nhánh (v2 chưa commit nên đọc trực tiếp, không giả định git range). Reviewer không sửa file/chạy Docker, không phát hiện Critical/Important trong isolation/seed/auth/WS/submission/recovery. Checksum547 file cũ vẫn640A8FAF8D3044477DDEFE3CBFCDDA00187729F495395A94DC8CF31BC24F978A, volume cũ không mount/start/mutate, chỉ container acq-v2 được quản lý. Không stage/commit/merge/push. Không log/evidence/report phụ trong repo; dist/target/node_modules và cấu hình secret đều ignore.

**Gate còn lại (không đánh dấu PASS):** G1 Reversal BLOCKED, G2 card edit window chưa được peer/policy xác minh nên giữ chặn payload, G3 Mini EMPTY BLOCKED_EMPTY, G4 RC extensions UNKNOWN nếu chưa applicability, G5 catalog matched Issuer NOT_RUN/chưa được cấp. Vì vậy Task14 và toàn bộ nghiệm thu Issuer chưa hoàn tất; cần host/port/acquirer/profile và danh mục/card/vector được xác minh trước khi chạy Retail/Cash/Balance/Mini/Reversal live. Không dùng fake peer để gỡ gate. Hướng dẫn chạy, cấu hình seed và script ở payment-simulator-v2/README.md; không nhân bản toàn bộ tài liệu legacy.

## Kiểm tra bao phủ trước kết thúc kế hoạch

| Phạm vi | Task |
|---|---|
| DB13/JPA/Flyway/cũbấtbiến | 1,14 |
| APIresponse/locale/OpenAPI | 2 và cập nhật3–10,14 |
| Login/session/userCRUD | 3,4,9,11 |
| Merchant/terminal/card/reveal/PANlock | 4,5,11 |
| Giao dịch/submission/claim/timeout/query | 6,9,12 |
| NAPASconfig/framing/control/script/manualreconnect | 0,7,13,14 |
| MTI/DE/RC61/reversal | 0,8,10,14 |
| Balance/Mini/quality/fingerprint | 8,12 |
| Cashowner/review/rights | 10,12 |
| WSdirectdata/auth/ordering/connectionstate | 9,12,13 |
| Light/dark/VIEN/9screens/retention | 11–14,1/6 khôngcleanup |

Đã tự rà lại coverage/signature/schema count/điểm gate khi lập kế hoạch; checklist implementation còn trống. Không tạo schema/source/API runtime hoặc seed trong lượt này. Sau khi duyệt kế hoạch, triển khai tuần tự trong chat bằng executing-plans; chỉ delegation nếu người dùng chọn rõ.


## Cập nhật triển khai HTTP LAN — 11/12/2026

- Đã bổ sung riêng `payment-simulator-v2/infra/compose.http.yaml` và `web.http.conf`; HTTP mặc định bind `0.0.0.0:8084`, thay port/TLS mount của frontend khi áp dụng override. HTTPS gốc vẫn giữ, chọn qua `scripts/start-app.ps1 -Protocol http|https`; dùng cùng project `acq-v2` và volume v2, không reset dữ liệu.
- HTTP dùng HttpOnly cookie `ACQV2HTTPSESSION`, không Secure; HTTPS giữ `ACQV2SESSION` Secure. Sửa helper refresh/logout lấy tên cookie theo cấu hình; kiểm thử mới đã chạy đỏ rồi xanh. Script nghiệm thu kiểm tra tên/cờ trên mọi Set-Cookie.
- Bổ sung tạo UUID bằng crypto.getRandomValues khi trình duyệt HTTP LAN không có crypto.randomUUID. Trình duyệt thực tại IP LAN đã kiểm chứng insecure context, UUID v4, đăng nhập, WebSocket và chọn POS/thẻ tới bước xác nhận; desktop sáng/VI, mobile tối/EN. Không bấm xác nhận hay gửi lệnh tài chính.
- Backend `clean verify`: 150 tests, 0 failures/errors; frontend: 63 tests đạt và production build đạt; script: 6 tests đạt. Đã chuyển HTTP → HTTPS → HTTP trên bản mới, nghiệm thu API/session/CSRF/quyền/WebSocket/Origin đều đạt; trạng thái cuối HTTP cổng 8084.
- Fingerprint dữ liệu danh mục/tài khoản/giao dịch v2 không đổi sau chuyển chế độ: 3 users, 5 merchants, 10 terminals, 2 cards, 0 transactions. Checksum 547 file source/config/script cũ giữ nguyên; không thao tác DB/volume cũ.
- Windows từ chối tạo firewall rule vì thiếu quyền Administrator. README hướng dẫn lệnh mở TCP 8084 giới hạn IP máy chủ, interface Wi-Fi và LocalSubnet; chưa kiểm chứng truy cập từ máy LAN khác. Các gate nghiệp vụ trước đó giữ nguyên, không nâng trạng thái nghiệm thu Issuer.
## Bổ sung ADMIN password — 11/12/2026

Theo yêu cầu triển khai ngay: giữ schema/users/auth_version, code và DB cũ. Thực hiện inline, không thêm báo cáo/ledger.
- [x] Backend: POST /api/v1/auth/password {currentPassword,newPassword}; ADMIN active, CSRF, khóa bản ghi, kiểm tra phiên/current password, policy ASCII 8–128, hash mới và auth_version+1; audit không secret; revoke sau commit.
- [x] Khôi phục: POST /internal/v1/admin-password/recover trên listener quản trị riêng có management key, cấm Origin/Cookie, payload tối đa 4096 bytes; script PowerShell 5.1 đọc V2_ADMIN_PASSWORD/V2_MANAGEMENT_SECRET từ .env, chỉ loopback, không redirect/proxy/in secret. Chỉ ADMIN khởi tạo active, không thay role/status hoặc tài khoản tester.
- [x] Web: menu ADMIN Đổi mật khẩu; form current/new/confirm, VI/EN, theo theme hiện có; validation và chống double submit, không lưu password, quay lại login khi thành công.
- [x] TDD backend/service/HTTP/session/script/frontend, rồi toàn bộ tests/build; cập nhật OpenAPI/README; triển khai v2 HTTP8084, không thực sự reset/đổi password demo để kiểm thử. Kiểm tra git diff/status và checksum source cũ trước kết thúc.

Xác minh hoàn tất: backend clean verify 158 tests (0 failures/errors), frontend 65 tests và build đạt, scripts 8 tests đạt (PowerShell 5.1). Rà soát phát hiện stale entity trước khi lock; đã tái hiện bằng test cạnh tranh expected3/actual2, sửa lockByUsername trực tiếp và test đạt. Đã triển khai v2 HTTP8084, kiểm tra API/session/CSRF/WebSocket và chặn recovery ở public proxy; trình duyệt desktop VI/light, mobile EN/dark không tràn, sai current password bị từ chối. Không đổi/reset password demo hoặc gửi tài chính. Fingerprint dữ liệu v2 và checksum547 file source cũ giữ nguyên. Không stage/commit hoặc tạo evidence trong repository.

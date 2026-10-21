# Hồ sơ thẻ, PIN và bộ dữ liệu thử dùng chung V1

Cập nhật: 19/10/2026. Phạm vi: **MOCK, VND**, danh mục dùng chung cho các nghiệp vụ; hiện runtime mới hỗ trợ Retail.

## 0. Dùng chung dữ liệu nhưng giữ đúng vai trò

| Dữ liệu | Cách dùng giữa các nghiệp vụ |
|---|---|
| Thẻ / tài khoản chủ thẻ | Có thể dùng cùng profile cho Retail, Cash và Balance nếu fixture và policy hỗ trợ |
| Terminal POS | Dùng Retail và các nghiệp vụ được capability cho phép; không đổi thành ATM chỉ bằng đổi tên |
| Terminal ATM | Dùng Cash và Balance theo profile; bộ V1 hiện chỉ bổ sung POS, ATM demo cũ vẫn còn |
| Merchant | Dùng cho nghiệp vụ có điểm chấp nhận thanh toán; không bắt buộc chọn Merchant cho Cash ATM |
| Tài khoản quyết toán Merchant | Nơi nhận quyết toán của Merchant, không phải tài khoản nguồn của chủ thẻ hoặc tài khoản đích chuyển khoản |
| Reversal | Kế thừa nguồn và tham chiếu của giao dịch gốc; không chọn thẻ/tài khoản khác để đảo |

V7 đổi tiền tố `RETAIL-V1-*` thành `PAYMENT-V1-*`, tên “Nguồn thử Retail” thành “Thẻ thử nghiệm”,
reference thành `mock-payment:v1:card-*` và datasetCode trong terminal defaults.
UUID, PAN, số tài khoản, Terminal/Merchant ID trên wire giữ nguyên.
Snapshot giao dịch cũ vẫn giữ tên/mã tại thời điểm tạo để bảo toàn lịch sử.
Tái sử dụng dữ liệu không đồng nghĩa Cash/Balance/Reversal đã được triển khai hoặc mọi profile đều được phép dùng cho mọi nghiệp vụ.

## 1. Quyết định đầu vào đã thống nhất

| Cách lấy PAN | Nguồn PAN | Thông tin kèm theo |
|---|---|---|
| `MANUAL_PAN` — nhập số thẻ bằng tay | Người dùng nhập PAN | Ngày hết hạn; chọn nhánh PIN phù hợp profile |
| `MAGSTRIPE_FIXTURE` — mô phỏng quẹt thẻ từ | Hồ sơ thử nghiệm | PAN và Track 2 của cùng fixture |
| `ICC_FIXTURE` — mô phỏng cắm thẻ chip | Hồ sơ thử nghiệm | PAN, card sequence và EMV TLV đã xác minh |

Không yêu cầu đầu đọc thẻ vật lý trong giai đoạn này. Chọn hồ sơ là cách mô phỏng việc đọc thẻ.
DE22 phải được backend suy ra từ **cách đọc + capability + profile**, không cho nhập tùy ý.

Giữ các nhánh `ONLINE_PIN`, `OFFLINE_PIN`, `NO_PIN`, `PIN_BYPASS`, `PIN_PAD_INOPERATIVE`.
Nhánh không PIN và bypass là hai lựa chọn riêng: không yêu cầu PIN theo profile khác với bỏ qua bước PIN của một luồng có PIN.
Offline PIN chỉ xét với chip. PIN pad lỗi là tình huống lỗi, không phải cách xác minh thành công.
Mọi lựa chọn đều phải kiểm tra tương thích với terminal và profile; không cho phép kết hợp tùy ý.

## 2. Phần đã xây dựng và phần chưa triển khai

| Hạng mục | Trạng thái |
|---|---|
| 5 Merchant, 10 POS, 5 hồ sơ nguồn thử | V6 tạo dữ liệu, V7 đổi tên dùng chung; API danh mục hiện tại sử dụng sau migration |
| 5 tài khoản nhận quyết toán giả lập | Có bảng `merchant_settlement_accounts` và seed; chưa có API/màn hình riêng hoặc hạch toán |
| PAN/expiry/Track 2 tổng hợp, reference fixture có phiên bản | Có lookup fixture thẻ từ và payload mã hóa; codec TCP lab chưa nhận PAN/track |
| Nhập PAN bằng tay trên giao diện | Đã có form/API chuẩn bị PAN tổng hợp, trả cardInputId; xem card-input-flow.md |
| Chọn chế độ quẹt/chip và PIN trên giao diện | Nhập tay/thẻ từ và NO_PIN mock đã chạy; chip/PIN khác disabled có lý do |
| Dữ liệu chip | Có chỗ cho sequence/EMV; EMV TLV để null, chờ fixture đã xác minh |
| PIN block, khóa thử, xác minh PIN | Chưa cấu hình; không dùng chuỗi toàn 0 hoặc PIN rõ để giả làm mã hóa |
| Chọn kịch bản mock theo từng giao dịch | Có danh mục kịch bản dự kiến; chưa nối vào mock runtime |

`sourceInputMethod=MANUAL` của API cũ vẫn giữ nguyên ý nghĩa và hoạt động hiện tại.
Nhánh legacy không đổi ý nghĩa; nhánh mới gửi cardInputId để xác định MANUAL_PAN/MAGSTRIPE_FIXTURE ở backend.
Có thể chọn fixture thẻ từ qua form mới; không xác minh PIN thật và chưa có codec Purchase đầy đủ.
TCP lab vẫn gửi tập DE giới hạn; codec chưa dùng PAN/Track 2 đã chuẩn bị để đóng frame.

## 3. Danh mục Merchant, POS và tài khoản nhận

Bộ V1 bổ sung các bản ghi sau, không sửa/xóa Merchant/POS/hồ sơ demo cũ hoặc binding đang active.
Vì còn dữ liệu cũ, tổng số bản ghi trong database có thể lớn hơn số lượng riêng của V1.

| Merchant | Tên | Merchant ID trên wire | POS / Terminal ID | Tài khoản nhận MOCK |
|---|---|---|---|---|
| `PAYMENT-V1-M01` | Cửa hàng An Bình | `SIMMER000000001` | P01: `00010001`, P02: `00010002` | `990000000001` |
| `PAYMENT-V1-M02` | Siêu thị Minh An | `SIMMER000000002` | P03: `00020001`, P04: `00020002` | `990000000002` |
| `PAYMENT-V1-M03` | Nhà sách Ánh Dương | `SIMMER000000003` | P05: `00030001`, P06: `00030002` | `990000000003` |
| `PAYMENT-V1-M04` | Cửa hàng Gia Hưng | `SIMMER000000004` | P07: `00040001`, P08: `00040002` | `990000000004` |
| `PAYMENT-V1-M05` | Dịch vụ Thành Công | `SIMMER000000005` | P09: `00050001`, P10: `00050002` | `990000000005` |

Mã đầy đủ của POS có tiền tố `PAYMENT-V1-`, ví dụ `PAYMENT-V1-P01`.
Tất cả tài khoản dùng bank code nội bộ `MOCKBANK` và currency `VND`; đây không phải ID ngân hàng NAPAS.
Merchant ID dài 15, Terminal ID dài 8. MCC để trống trong catalog, chờ đối chiếu Part V;
định danh đúng độ dài không có nghĩa bộ dữ liệu đã đủ cho Purchase chuẩn NAPAS.

**Tài khoản nhận trong Retail:** là tài khoản để mô phỏng nơi Merchant nhận quyết toán.
POS đã liên kết Merchant nên không yêu cầu người dùng nhập/chọn số tài khoản nhận cho từng Purchase.
Không tự đưa số tài khoản này vào DE102 hoặc DE103: DE102 của response Purchase là tài khoản chủ thẻ;
bảng Purchase không định nghĩa DE103 là tài khoản Merchant nhận tiền.
Chưa có chuyển tiền, tính số dư, cộng tiền Merchant hoặc mô phỏng file quyết toán Part III ở bước này.

Bảng tài khoản chỉ cho phép MOCK/VND, bảo đảm FK cùng môi trường với Merchant và tối đa một tài khoản
mặc định đang active cho mỗi Merchant. Khi triển khai quyết toán, phải snapshot tài khoản/phiên bản phù hợp,
không tra cứu cấu hình mới rồi sửa ý nghĩa của giao dịch cũ.

## 4. Hồ sơ thẻ thử

Catalog: `backend/src/main/resources/fixtures/payment-v1.json`.
Migration tạo dữ liệu: `backend/src/main/resources/db/migration/V6__retail_mock_dataset.sql`.
Migration đổi tên: `backend/src/main/resources/db/migration/V7__shared_payment_fixture_names.sql`.

- Có 5 profile `PAYMENT-V1-C01` đến `PAYMENT-V1-C05`.
- Mỗi profile có `credential_ref` dạng `mock-payment:v1:card-01` và PAN đã che trong database.
- PAN đầy đủ được tạo tổng hợp với tiền tố `999999`, qua kiểm tra Luhn, **không phải BIN/thẻ được ngân hàng cấp**.
- Chỉ dùng chúng trong mock cục bộ; Luhn đúng không chứng minh PAN có thể định tuyến hoặc thanh toán.
- Ngày hết hạn thử: `3012` (12/2030); loại tài khoản `00`; mỗi hồ sơ có tài khoản chủ thẻ giả riêng, khác tài khoản Merchant.
- Track 2 được tạo cùng PAN/expiry cho mock, không chứa dữ liệu đọc từ thẻ thật. Đây không phải track được tổ chức phát hành chứng nhận.
- Phần chip có `cardSequenceNumber=001` nhưng chưa có EMV TLV hợp lệ; không dựng TLV ngẫu nhiên để coi là hỗ trợ chip.
- Không chứa PIN rõ, khóa mã hóa hoặc PIN block giả. Provider PIN và fixture EMV là bước tiếp theo.

JSON nằm trong classpath backend, ngoài thư mục `static`; không tạo API trả nguyên catalog.
API danh mục chỉ trả ID, tên và số thẻ đã che. Dữ liệu tổng hợp này không được thay bằng dữ liệu thẻ thật trong Git.

## 5. Quy tắc form/API và phần mở rộng

1. Chọn VND, Merchant/POS và số tiền nguyên dương; không mở currency khác trong giai đoạn này.
2. Chọn cách lấy PAN. Nhập tay hiện trường PAN/expiry; quẹt/chip hiện danh sách hồ sơ phù hợp.
3. Chọn nhánh PIN trong các lựa chọn profile/terminal hỗ trợ; lựa chọn chưa hỗ trợ phải disabled có lý do.
4. Backend validate, lấy fixture hoặc tiếp nhận dữ liệu nhập tay, tạo reference xử lý được kiểm soát rồi snapshot đã lọc.
5. Tạo bản tin bằng profile đã chốt, hiển thị kết quả và dữ liệu thẻ đã che.

Không đưa PAN/PIN/Track 2 vào localStorage, pending request, log, URL hoặc snapshot trả về frontend.
Luồng pending hiện có lưu body trên máy nên phải sửa trước khi thêm trường PAN vào body đó.
Việc chống trùng phải tính đủ ngữ nghĩa nguồn thẻ/capture/PIN mode, nhưng không lưu PAN rõ trong request hash payload/debug log.
Mất kết nối tiếp tục resolve bằng khóa cũ; không tự phát lại tài chính hoặc tự bật Reversal.

## 6. Cách nạp và kiểm tra

Từ `D:\Cty\payment-simulator`, build lại backend để Flyway nhận V7:

```powershell
docker compose --env-file .env -f infra/compose.yaml up -d --build backend
docker compose --env-file .env -f infra/compose.yaml logs --tail 100 backend
```

Nếu chạy Java trực tiếp: dừng backend cũ, giữ service database, chạy `mvn spring-boot:run` trong `backend`
với các biến môi trường đã nêu ở [hướng dẫn chạy](run-commands.md).
Không chạy V6/V7 bằng tay, không sửa migration đã áp dụng, không xóa volume database.

Đăng nhập lại/refresh danh mục: chọn hồ sơ `Thẻ thử nghiệm 01` và POS thuộc Merchant mới,
nhập 150000 VND rồi tạo giao dịch theo luồng hiện tại. Thao tác này kiểm tra nguồn thẻ từ và lifecycle; xem [hướng dẫn form/API](card-input-flow.md) để thử PAN nhập tay. Chip/PIN thật và hạch toán tài khoản nhận chưa triển khai.

Trong psql, kiểm tra riêng bộ V1:

```sql
SELECT 'merchants' AS entity, count(*) FROM merchants WHERE code LIKE 'PAYMENT-V1-%'
UNION ALL
SELECT 'terminals', count(*) FROM terminals WHERE code LIKE 'PAYMENT-V1-%'
UNION ALL
SELECT 'profiles', count(*) FROM test_profiles WHERE code LIKE 'PAYMENT-V1-%'
UNION ALL
SELECT 'settlement_accounts', count(*) FROM merchant_settlement_accounts WHERE code LIKE 'PAYMENT-V1-%';
```

Kỳ vọng lần lượt: **5, 10, 5, 5**. Xem tài khoản nhận bằng SQL ở bước này vì chưa có màn hình/API.

Kiểm chứng ngày 19/10/2026: `mvn test` đạt **21 tests, 0 failures/errors**.
Testcontainers đã chạy V1–V6 trên PostgreSQL 17; kiểm tra liên kết Merchant/POS/tài khoản,
profile reference khớp catalog, API danh mục không lộ PAN, tạo execution bằng nguồn/POS mới,
chặn currency USD và chặn hai tài khoản mặc định cùng Merchant.
Catalog cũng đã kiểm tra số lượng, tính duy nhất, Luhn, Track 2 khớp PAN/expiry và độ dài wire ID.
Backend Docker local đã được build lại và V6 đã áp dụng thành công ngày 19/10/2026;
truy vấn database local xác nhận đúng 5 Merchant, 10 POS, 5 profile và 5 tài khoản nhận của bộ V1.

Đợt đổi tên dùng chung: `mvn test` đạt **22 tests, 0 failures/errors**, bao gồm test nâng V6→V7
trên PostgreSQL thật. Kiểm tra giữ nguyên UUID, liên kết FK và snapshot chứa tên Retail cũ;
profile hiện tại dùng tên/reference mới khớp catalog `payment-v1.json`.
V7 đã áp dụng trên database local; số lượng bộ V1 giữ nguyên 5 Merchant, 10 POS, 5 profile và 5 tài khoản nhận.
Đối chiếu trước/sau xác nhận 8 executions, 14 messages và dấu vân tay toàn bộ request_snapshot không thay đổi;
trang `/pos/retail` trả HTTP 200. Tải lại danh mục để thấy “Thẻ thử nghiệm 01–05”.

## 7. Checklist tiếp theo

- [x] Chốt nhập PAN tay / hồ sơ thẻ từ / hồ sơ chip, giữ các nhánh PIN và VND.
- [x] Tạo catalog dữ liệu tổng hợp có phiên bản.
- [x] Tạo migration V6 thêm 5 Merchant, 10 POS, 5 profile, 5 tài khoản nhận giả lập.
- [x] Tạo V7 đổi tên danh mục dùng chung, đồng bộ catalog và giữ nguyên ID/lịch sử.
- [x] Lookup fixture thẻ từ, kiểm soát quyền/terminal, mã hóa payload và snapshot đã che; chưa đưa dữ liệu vào frame TCP.
- [x] Form/API nhập PAN tổng hợp và chọn fixture; pending storage chỉ lưu allowlist, không lưu PAN rõ.
- [ ] Chốt profile/capability cho từng nhánh và điều kiện tương thích PIN.
- [ ] Đọc Part IV, xây provider PIN/khóa thử và bổ sung fixture EMV đã xác minh.
- [ ] Chốt MCC, DE22, bitmap và các điểm mở trong mapping; tạo golden vectors.
- [ ] Nâng codec/mock và thử từng nhánh thành công/lỗi; mở UI sau khi handler tương ứng chạy được.

Liên quan: [mapping Retail](retail-message-mapping.md), [roadmap](project-roadmap.md), [thiết kế database](database-design.md).

Form/API hiện tại: [card-input-flow.md](card-input-flow.md), migration V8. NO_PIN là policy mock; chip và các nhánh PIN khác vẫn khóa.

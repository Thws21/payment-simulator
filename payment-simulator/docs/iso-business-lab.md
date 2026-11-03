# Bốn nghiệp vụ qua ISO 8583/TCP lab

Profile `ACQ_ISO8583_LAB_V1` đưa Retail, Cash, Balance và Reversal qua cùng adapter ISO/TCP tới Go. API frontend vẫn JSON. `MOCK_JSON`, `ISO8583_TCP_LAB` và `NAPAS_RETAIL_V1` được giữ nguyên để hồi quy; migration V12 không chuyển binding đang hoạt động.

## Chạy môi trường nghiệm thu

Tại thư mục dự án, bật Docker rồi chạy:

```powershell
./scripts/start-iso-business-acceptance.ps1
```

Script kiểm tra cổng trước khi khởi động, dựng `infra/iso-business-acceptance.compose.yaml`, đợi HTTP rồi chuyển cả ba binding gốc trong một transaction và ghi audit. Web: http://127.0.0.1:18082; Go: 127.0.0.1:12347. Database độc lập, dùng tmpfs: dữ liệu thử mất khi container database bị tạo lại/khởi động lại. Tài khoản `tester`, mật khẩu thử `AcceptanceOnly123!`.

Nếu môi trường đã chạy:

```powershell
./scripts/set-iso-business-bindings.ps1 -Target ISO
./scripts/test-iso-business.ps1
```

Quay lại JSON mock trong **môi trường nghiệm thu này**:

```powershell
./scripts/set-iso-business-bindings.ps1 -Target MOCK_JSON
```

`-LocalConnection` chọn version 12 (host 127.0.0.1); mặc định version 13 (host mock trong Compose). Script không đổi cấu hình của execution cũ. Audit lưu binding trước chuyển; các execution cũ luôn dùng connection version/snapshot riêng.

## Wire đã công bố

ASCII, framing 4 chữ số đếm body, bitmap hex có bitmap phụ; VND trên wire `704`, số tiền VND nhân 100 để biểu diễn hai chữ số thập phân.

| Nghiệp vụ | MTI | DE3 | DE4 | Nguồn |
|---|---|---|---|---|
| Retail POS | 0200/0210 | 000000 | Số tiền × 100 | NAPAS Part II §7.2.2.2, tr.83–86 |
| Cash ATM | 0200/0210 | 010000 | Số tiền × 100 | §7.2.1.2, tr.67–70 |
| Balance POS/ATM | 0200/0210 | 300000 | 12 số zero; DB amount NULL | §7.2.1.1 tr.65–67, §7.2.2.1 tr.81–83 |
| Reversal | 0420/0430 | Giữ gốc | Giữ gốc | ATM tr.78–80, POS tr.87–88 |

Request gốc có DE2/3/4/7/11/12/13/14/18/22/25/32/35/37/41/42/43/49. Reversal thêm DE15 (ngày settlement fixture giữ từ DE13 gốc) và DE90 (42 chữ số): MTI gốc (4), STAN gốc (6), DE7 gốc (10), DE32 gốc zero-left (11), DE33 zero-fill (11), theo DE90 tr.60–61. STAN/DE7 mới, RRN gốc. Context gốc và nguồn thẻ mã hóa được đọc lại để dựng request; trace đã che không được dùng làm nguồn wire.

Go echo DE2/3/4/7/11/12/13/18/32/37/41/49; thêm DE5/9/15/39/50/63/102 và DE38 khi chấp thuận. DE15 là ngày fixture của lab. Go kiểm tra Cash dùng TID `LABATM..`. Cash phát DE54 fixture; Balance thêm DE54 khi có: hai khối 20 ký tự, account 00, available 02 trước ledger 01, currency 704, dấu C/D, 12 ký tự amount. Nguồn DE54: Part II tr.50–51. `E00000000000` là overflow; zero-fill khi từ chối không phải số dư zero hợp lệ.

`00` → APPROVED hoặc ACKNOWLEDGED; `05` → DECLINED hoặc REJECTED. `68`, `91` và mã khác → UNKNOWN/review. Đây là mapping thận trọng của lab, không khẳng định tương đương phân loại mã của mọi host. DE54 thiếu/hỏng/sai currency/overflow không hủy APPROVED tài chính; chỉ không lưu số dư và báo trạng thái chất lượng dữ liệu.

## Ngoại lệ và giới hạn

- Chỉ dải PAN fixture tổng hợp, thẻ từ DE22=022, NO_PIN, không MAC. Bỏ DE52 bắt buộc cho Cash/ATM Balance và DE128 bắt buộc cho Reversal là ngoại lệ **có chủ đích của lab**, không phải triển khai tương thích NAPAS. Không cung cấp provider bảo mật giả.
- Reversal bỏ DE38 tùy chọn trên request; DE15/đối chiếu settlement theo fixture lab. Go không có sổ cái, không chứng minh hoàn tiền.
- Reversal thủ công, toàn phần, đúng connection/profile gốc; gốc approved đúng hạn, không review, trong 24 giờ; Cash phải NOT_DISPENSED. Một gốc tối đa một child, kể cả child timeout/từ chối. ACK không thay đổi kết quả gốc.
- Timeout, late, mất socket và restart không phát lại hoặc tự đảo. Cash APPROVED vẫn NOT_ATTEMPTED tới khi người dùng xác nhận kết quả thiết bị; trạng thái không an toàn chặn trả tiền.
- Snapshot/trace/API chỉ chứa dữ liệu đã che. Correlation lưu echo công khai và HMAC nội bộ để kiểm tra PAN/digest; đây không phải MAC ISO DE128.
- Chỉ một instance ACQ trong MVP.

## Cấu hình kịch bản tại Go

Không truyền kịch bản bằng trường ISO riêng. UI TCP ẩn selector; POST TCP mới có `mockScenario` bị từ chối. Card-options trả `profile` và `scenarioControl=SIMULATOR_GO`.

```powershell
$env:ISO_SCENARIO='late'
$env:ISO_RESPONSE_CODE='00'
docker compose -f infra/iso-business-acceptance.compose.yaml up -d --force-recreate mock
```

Kịch bản mạng: normal, silent, late, disconnect, wrong-correlation, duplicate, conflict, malformed, reorder. Kịch bản Balance: balance-zero, balance-negative, balance-malformed, balance-overflow, balance-missing, balance-currency. Response-code hỗ trợ 00/05/68/91. Khởi động lại Go làm socket cũ mất; chờ reconnect trước khi tạo giao dịch mới, không gửi lại giao dịch đã chấp nhận.

## Kiểm chứng

- Golden fixtures chung: `test-vectors/acq-iso-lab-v1.json` (8 frame cố định, request/response bốn nghiệp vụ). Java kiểm tra builder/codec/correlation; Go kiểm tra codec và response builder độc lập.
- `mvn -f backend/pom.xml test`, `npm test -- --run` trong frontend; Go race qua `docker compose -f infra/iso-business-acceptance.compose.yaml run --rm go-tests`.
- `scripts/test-iso-business.ps1` chạy API/Go thực, kiểm tra send_attempt và Go RX theo STAN từng execution; xuất báo cáo JSON. Không tự retry POST tài chính, chỉ deliberate replay cùng khóa trong ca idempotency.
- Bằng chứng mới xem `iso-business-validation-2026-10-30.json` và báo cáo nghiệm thu giao diện kèm theo. Số liệu chỉ được chốt sau khi chạy thành công.

Chi tiết bộ trường lab: Cash có DE54 fixture; Reversal có DE15 giữ từ ngày fixture gốc (DE13 gốc), không có DE38 tùy chọn trên request. DE15 gốc được chốt theo quy ước fixture vì tham chiếu 0200 trong bảng Reversal không có trường này. NO_PIN/không MAC và settlement fixture thuộc profile lab riêng, không xác nhận đầy đủ khả năng tương thích NAPAS bên ngoài.

Báo cáo chốt: [nghiệm thu](iso-business-acceptance-2026-10-30.md), [tổng hợp checks](iso-business-checks-2026-10-30.json). Kiểm tra DB/trace bằng `scripts/verify-iso-business-evidence.ps1` sau bộ API/Go.

# Form chọn cách đọc thẻ và API chuẩn bị nguồn

Cập nhật 27/10/2026. Phạm vi triển khai: Retail/MOCK/VND, **PAN tổng hợp nhập tay hoặc fixture thẻ từ, NO_PIN mock**. Profile `NAPAS_RETAIL_V1` chỉ cho fixture thẻ từ; nhánh nhập tay bị khóa trên options và bị chặn khi tạo execution.
Chip, online/offline PIN, bypass và lỗi PIN pad vẫn hiển thị nhưng bị khóa kèm lý do.

## 1. Cách thử trên giao diện

1. Mở `/pos/retail` hoặc `/mobile/retail`, đăng nhập.
2. Chọn POS; Merchant được xác định từ POS.
3. Chọn “Mô phỏng quẹt thẻ từ”, sau đó chọn một trong 5 thẻ thử nghiệm PAYMENT-V1.
4. Giữ “Không nhập PIN (mock)”, nhập số tiền VND và ghi chú nếu cần.
5. Bấm “Xem lại và xác nhận”: backend chuẩn bị nguồn, chưa tạo giao dịch hoặc mở socket.
6. Modal hiển thị PAN đã che, cách đọc và thời hạn nguồn; bấm “Xác nhận gửi” để tạo execution.
7. Theo dõi kết quả, thử giao dịch thứ hai. Chi tiết hiển thị cách đọc và PIN mode đã chụp.

Để thử nhập tay, dùng PAN tổng hợp trong `backend/src/main/resources/fixtures/payment-v1.json` và expiry `3012`.
Chỉ nhận PAN 16 số bắt đầu `999999`, đúng Luhn, ngày hết hạn YYMM hợp lệ/chưa hết hạn.
Đây là giới hạn có chủ đích của mock; không tiếp nhận PAN ngân hàng thật.
Chọn cách đọc khác sẽ bỏ ô PAN tay; sau khi chuẩn bị nguồn, ô PAN/expiry được xóa ngay.

## 2. Luồng dữ liệu

```text
Chọn POS → GET card-options → chọn cách đọc/PIN
                                   |
             POST card-inputs (PAN tay hoặc ID fixture)
                                   |
                  cardInputId + PAN đã che + expiresAt
                                   |
                         Modal xác nhận
                                   |
        POST executions + Idempotency-Key + cardInputId
                                   |
                    Lifecycle/transport hiện có
```

Backend là nơi quyết định lựa chọn hợp lệ. Sửa HTML để mở chip/PIN không vượt được validator.
NO_PIN là policy mô phỏng hiện tại, không phải khẳng định mọi Purchase NAPAS được bỏ PIN.
Nguồn thẻ được xác thực và chụp snapshot. Codec `ISO8583_TCP_LAB` cũ chưa đóng DE2/14/22/35.
Profile [NAPAS Retail v1](napas-codec.md) mới lấy plaintext từ nguồn đã mã hóa qua `CardWireSource`, đóng DE2/14/22/35 và TID/MID; trace lưu database đã lọc. Lifecycle không dựng frame từ trace đã che.
MOCK_JSON vẫn mô phỏng kết quả, không hạch toán tài khoản hay xác minh PIN.

## 3. API đã triển khai

### Đọc các lựa chọn

`GET /api/v1/master-data/card-options?environment=MOCK&transactionType=RETAIL&terminalId=<UUID>`

Yêu cầu Bearer token và user active. Trả `captureModes`, `pinModes`, `profiles`, `notice`.
Mỗi lựa chọn có `code`, `label`, `allowed`, `reason`; profile chỉ chứa ID/tên/PAN đã che và cách đọc hỗ trợ.
Terminal phải là POS active, Merchant active. Hồ sơ thẻ từ phải active và reference khớp catalog.

### Chuẩn bị nguồn

`POST /api/v1/card-inputs` trả HTTP 201, `Cache-Control: no-store`.
Ví dụ thẻ từ:

```json
{
  "environment": "MOCK",
  "transactionType": "RETAIL",
  "terminalId": "40000000-0000-0000-0000-000000000101",
  "captureMode": "MAGSTRIPE_FIXTURE",
  "sourceProfileId": "20000000-0000-0000-0000-000000000101",
  "pinMode": "NO_PIN"
}
```

Nhánh nhập tay dùng `captureMode=MANUAL_PAN`, `pan`, `expiryYymm`; không gửi `sourceProfileId`.
Nhánh fixture chỉ nhận ID, không cho client đè PAN/expiry.
Backend không nhận PIN rõ hoặc PIN block từ form này; thuộc tính ngoài DTO bị từ chối.
Không có Idempotency-Key tài chính ở bước chuẩn bị: tạo nguồn không tạo execution, không trừ tiền, không gửi socket.
Chuẩn bị lại sau lỗi kết nối của bước này chỉ tạo thêm một nguồn chưa dùng.

Response chỉ có `cardInputId`, `maskedPan`, `captureMode`, `pinMode`, `expiresAt`.
Nguồn thuộc user đang đăng nhập + MOCK + RETAIL + POS, hết hạn sau 10 phút **trước khi được tiếp nhận**.
Một nguồn chỉ gắn tối đa một execution; hai khóa khác nhau dùng chung nguồn bị chặn 409.

### Tạo execution

`POST /api/v1/executions`, header `Idempotency-Key: <UUID>`:

```json
{
  "environment": "MOCK",
  "transactionType": "RETAIL",
  "terminalId": "40000000-0000-0000-0000-000000000101",
  "cardInputId": "<UUID từ API chuẩn bị nguồn>",
  "amountMinor": "150000",
  "currency": "VND",
  "note": null
}
```

Không gửi thêm `sourceProfileId`/`sourceInputMethod` ở nhánh mới. Backend lấy thông tin từ nguồn đã chuẩn bị.
Client legacy vẫn dùng sourceProfileId + MANUAL như trước; hash yêu cầu cũ không đổi.
Nguồn nhập tay không cần tạo profile giả: `source_profile_id` nullable khi execution có `card_input_id`.

Replay cùng khóa/body trả execution cũ trước khi kiểm tra thời hạn nguồn.
Sau khi tiếp nhận, nguồn hết hạn không hủy execution đang chờ xử lý.
Resolve vẫn chỉ đọc; 404 của resolve không chứng minh giao dịch chưa được tiếp nhận.

| HTTP / mã | Ý nghĩa |
|---|---|
| 400 `INVALID_TEST_PAN`, `INVALID_EXPIRY` | PAN tổng hợp hoặc expiry không hợp lệ |
| 400 `AMBIGUOUS_CARD_SOURCE` | Gửi cả hai nguồn hoặc thuộc tính không phù hợp nhánh |
| 422 `CAPTURE_MODE_UNSUPPORTED`, `PIN_MODE_UNSUPPORTED` | Nhánh chưa triển khai |
| 422 `CARD_FIXTURE_UNAVAILABLE` | Hồ sơ không hợp lệ hoặc đã vô hiệu hóa |
| 404 `CARD_INPUT_NOT_FOUND` | Không có nguồn thuộc user này; ADMIN cũng không dùng nguồn của user khác |
| 422 `CARD_INPUT_CONTEXT_MISMATCH` | POS không khớp |
| 422 `CARD_INPUT_EXPIRED` | Nguồn chưa dùng đã hết hạn |
| 409 `CARD_INPUT_ALREADY_USED` | Nguồn đã gắn execution khác; cần tra cứu giao dịch cũ |

## 4. Lưu dữ liệu và chống trùng

Migration V8 tạo `card_inputs` và `transaction_executions.card_input_id` với unique FK.
PAN/expiry/Track 2 được mã hóa AES-GCM với nonce ngẫu nhiên, gắn owner+ID bằng AAD.
Snapshot/API/timeline chỉ có PAN đã che, capture mode, PIN mode và reference.
Đây là mã hóa dữ liệu lưu trữ, **không phải mã hóa PIN hay MAC theo NAPAS Part IV**.

`ACQ_CARD_INPUT_SECRET` có thể cấu hình riêng, ít nhất 32 byte. Trong lab, nếu không đặt thì dùng secret gốc JWT
với HMAC context riêng để dẫn xuất khóa AES. Docker Compose truyền cấu hình tương ứng.
Giữ secret ổn định khi restart; thay secret làm nguồn cũ không còn giải mã được. Chưa triển khai quản lý phiên bản/rotation khóa.
10 phút là thời hạn chấp nhận nguồn, không phải cam kết tự xóa dữ liệu: chưa có tác vụ dọn nguồn hết hạn/retention tự động.

Trình duyệt chỉ lưu pending theo allowlist: khóa, reference/ID, amount/currency và cờ theo dõi.
Không lưu PAN/expiry/track/PIN hoặc ghi chú vào localStorage. Pending cũ được lọc nhưng giữ nguyên khóa để resolve.
Ghi chú vẫn được gửi từ bộ nhớ khi xác nhận, không cần lưu để tra cứu.
Không tự retry tài chính, đổi khóa sau 409 hoặc bật Reversal vì timeout.

## 5. Các file chính

- `frontend/src/features/card-input/CardInputFields.jsx`: cách đọc/PIN và tải capability theo POS.
- `frontend/src/features/retail/RetailWorkbench.jsx`: chuẩn bị nguồn, modal và gửi reference.
- `frontend/src/shared/services/pendingSubmission.js`: allowlist dữ liệu lưu trên máy.
- `backend/src/main/java/vn/acq/simulator/cardinput/`: API, fixture lookup và mã hóa.
- `backend/src/main/java/vn/acq/simulator/transaction/port/CardInputResolver.java`: ranh giới với lifecycle.
- `backend/src/main/resources/db/migration/V8__card_inputs.sql`: schema bổ sung.
- [OpenAPI](api/openapi.yaml): contract đã cập nhật cho API mới và nhánh tạo execution.

## 6. Bước tiếp theo

Kiểm chứng 19/10/2026: **27 tests backend**, **7 tests frontend** đạt; frontend production build và Docker build/up đạt.
Swagger Parser xác nhận OpenAPI 3.0.3 hợp lệ. Database local đã áp dụng V8 thành công.
Đã gọi API local bằng tester: trả 5 hồ sơ đã che, chuẩn bị được nguồn nhập tay và thẻ từ, chip bị khóa;
trang Retail và asset JavaScript mới trả HTTP 200. Kiểm tra local này không tạo execution tài chính mới.
Các ca tạo execution, replay sau expiry, sai owner/POS và hai khóa tranh cùng nguồn được kiểm tra với PostgreSQL/Testcontainers.

- [ ] Mapping/codec Purchase đầy đủ, đưa dữ liệu thẻ vào wire qua port phù hợp và redaction trước log.
- [ ] Fixture EMV đã xác minh, handler chip và nhánh PIN tương thích theo Part IV/profile.
- [ ] Retention nguồn mã hóa, quản lý/rotation secret và hạn mức chuẩn bị nguồn theo user.
- [ ] Kiểm thử protocol với golden vectors và mock ISS độc lập; mở thêm nghiệp vụ theo roadmap.

Xem [dữ liệu thử dùng chung](test-data.md), [mapping Retail](retail-message-mapping.md), [roadmap](project-roadmap.md).

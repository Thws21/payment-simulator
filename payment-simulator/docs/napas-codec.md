# Codec NAPAS ASCII v1 và Retail lab

Cập nhật 27/10/2026. Codec hỗ trợ cấu trúc **49 DE** của Part II V1.0 trong workspace, gồm DE26 và DE53. [Danh mục trường, nguồn trang và encoding](napas-field-catalog.md) là bảng truy xuất chi tiết.

Tích hợp hiện tại là Retail nội địa VND, thẻ từ fixture, `NO_PIN`, qua mock Go độc lập. Cash, Balance, Mini Statement và Reversal chưa có handler; hỗ trợ trường trên wire không mở các nghiệp vụ này trên API.

## 1. Cấu trúc

- `IsoMessage`: MTI, map DE text/binary bất biến và cờ bitmap phụ. Bitmap được sinh tự động; DE trên 64 tự bật bitmap phụ.
- `FieldDefinitions`, `NapasCodec`, `BerTlv`, `IsoFraming`: schema trường, đóng/gỡ phần thân, TLV và framing. API `encodeBody/decodeBody` không chứa header; `encodeFrame/decodeFrame` có header 4 byte. `IsoFraming.readBody` đọc đúng một frame từ stream.
- `CodecException`: chỉ mã lỗi, số DE và offset tính từ đầu body; lỗi framing tính từ đầu frame. Không giữ dữ liệu trường hoặc parser cause.
- `NapasRetailProfile`: builder và validator riêng theo hướng ACQ→SW / SW→ACQ.
- `CardWireSource`: adapter lấy dữ liệu rõ từ nguồn mã hóa đã gắn execution đúng owner/POS. Lifecycle chỉ truyền reference và snapshot công khai.
- `RetailTransportRouter` và `NapasTcpConnector`: dựng bản tin từ nguồn mã hóa, gửi/nhận, đối chiếu rồi trả kết quả đã lọc. Không dùng trace đã che để dựng lại PAN/track.
- `IsoRedactor`: che PAN, expiry, track, PIN/MAC, account và các trường có nội dung riêng. Không lưu raw frame vào message log.
- `MessageSecurityProvider`: interface dành cho triển khai bảo mật sau. Profile yêu cầu PIN hoặc MAC bị chặn khi chưa có provider.

`MOCK_JSON` và `ISO8583_TCP_LAB` cũ vẫn chạy qua adapter riêng. Migration V9 thêm profile/template và bộ cấp STAN; không tự chuyển binding đang active.

## 2. Profile Retail v1

| Tham số | Quy tắc lab |
|---|---|
| Connector | `NAPAS_RETAIL_V1` |
| Nghiệp vụ | `0200/0210`, DE3 `000000`, VND/DE49 `704` |
| Thẻ/PIN | Chỉ `MAGSTRIPE_FIXTURE` và `NO_PIN`; DE22 `022`, DE25 `00` |
| PAN/track | Bộ tổng hợp `PAYMENT-V1`; PAN đúng Luhn khi chuẩn bị nguồn; track lấy fixture, không ghép từ PAN nhập tay |
| TID/MID | Lấy từ snapshot communication code; đủ 8/15 byte. Chọn POS `PAYMENT-V1-*`, không chọn `MOCK-POS` legacy |
| MCC/ACQ/location | Connection version giữ `5999`, ID tổng hợp `999999`, location ASCII 22+1+13+1+3. Đây là cấu hình thử, không phải định danh ngân hàng thật |
| Amount | Database giữ số đồng; DE4 nhân 100, tối đa 9.999.999.999 VND |
| Thời gian | Một instant: DE7 UTC, DE12/13 GMT+7; RRN `YDDDHHNNNNNN` theo giờ UTC |
| STAN | Cấp tăng theo ACQ/ngày UTC, không wrap trong ngày; hết 999999 thì `FAILED_NOT_SENT` |
| Bitmap | Purchase luôn có bitmap phụ, kể cả request chưa có DE trên 64 |
| Settlement mock | DE5 bằng DE4, DE9 `00000001` (tỷ giá 1), DE50 `704`; DE15 bằng ngày local request, chưa mô phỏng cutoff NAPAS |
| Kết quả | `00` approved; `05` declined; mã khác unknown và cần review |
| Timeout | Lab 3000 ms cho connect và chờ response; không tự phát lại hoặc reversal |

Request gồm DE2/3/4/7/11/12/13/14/18/22/25/32/35/37/41/42/43/49. Response kiểm tra tập trường bắt buộc, echo, DE38 khi thành công, DE63 đủ 16 ký tự, DE102, điều kiện billing và DE54 nếu có. Response chứa trường ngoài nhánh được chọn bị từ chối thay vì tự hợp thức hóa.

## 3. Chạy thử

Từ `payment-simulator`, build/chạy backend như [hướng dẫn chung](run-commands.md) để Flyway áp dụng V9. Tại cửa sổ PowerShell riêng:

```powershell
Set-Location tools/retail-tcp-mock
go run . -profile napas-retail-v1 -addr 0.0.0.0:12346 -trace
```

Địa chỉ `0.0.0.0` dùng trong mạng lab để backend Docker truy cập host. Nếu Java chạy trực tiếp, dùng `-addr 127.0.0.1:12346`.

Từ thư mục gốc dự án:

```powershell
# Backend trong Docker:
.\scripts\set-retail-transport.ps1 -Mode DockerNapas
# Hoặc Java trực tiếp, database vẫn là service db của Compose:
.\scripts\set-retail-transport.ps1 -Mode LocalNapas
```

Mở `/pos/retail`, đăng nhập, chọn POS thuộc `PAYMENT-V1`, chọn thẻ từ fixture, giữ NO_PIN và gửi. Kết quả phải có connector `NAPAS_RETAIL_V1` và mã `00`. Thử tiếp giao dịch thứ hai với số tiền khác. Giao diện vẫn dùng API JSON hiện có; PAN/track chỉ được xử lý tại backend.

Thử từ chối hoặc không xác định bằng cách khởi động lại mock với `-response-code 05` hoặc `91`. Dùng `-delay 5s` để vượt timeout 3 giây. Không gửi lại giao dịch cũ khi chưa rõ kết quả. Trở về mock mặc định:

```powershell
.\scripts\set-retail-transport.ps1 -Mode MockJson
```

Script chỉ đổi binding giao dịch mới; execution đang có giữ nguyên connection/template version.

### Xem message ngay trên console TCP mock

`-trace` bật cho cả `lab` và `napas-retail-v1`, mặc định tắt. Dừng mock cũ bằng Ctrl+C trước khi chạy bản mới trên cùng cổng. Có thể build/chạy executable:

```powershell
cd D:\Cty\payment-simulator\tools\retail-tcp-mock
go build -o retail-tcp-mock.exe .
if ($LASTEXITCODE -eq 0) {
    .\retail-tcp-mock.exe -profile napas-retail-v1 -addr 0.0.0.0:12346 -trace
}
```

Mỗi bản tin in một khối gồm thời gian, profile, mã kết nối, RX/TX, MTI, STAN/RRN, số byte body/frame, bitmap chính/phụ thực tế và DE theo thứ tự số. Bitmap phụ rỗng vẫn được giữ trong log. Ví dụ rút gọn:

```text
[conn=1 profile=napas-retail-v1] RX MTI="0200" STAN="000006" RRN="629203000006"
Body bytes: 236
Frame bytes: 240
Primary bitmap: F23C448128E08000
Secondary bitmap: 0000000000000000
DE002 Primary Account Number (PAN)                     = [REDACTED]
DE003 Processing Code                                  = "000000"
DE004 Transaction Amount                               = "000015000000"
...
[conn=1] END RX
```

RX là bản tin decode được; lỗi validator sau đó được ghi `ERROR stage=VALIDATE_REQUEST` cùng mã kết nối. TX chỉ ghi sau khi toàn bộ response được ghi thành công vào socket, không xác nhận ACQ đã xử lý. Lỗi framing/decode/write chỉ ghi giai đoạn lỗi; không dump raw frame hoặc nội dung exception.

PAN, expiry, track, PIN/MAC, account, trường riêng và trường chưa biết là `[REDACTED]`. Danh sách trường công khai được đối chiếu với [danh mục backend](napas-field-catalog.md); giá trị hiển thị được quote/escape để giữ số 0 đầu và tránh chèn dòng log. Trace có mọi DE hiện diện nhưng không thể khôi phục giá trị đã che.

Muốn vừa chạy mock vừa lưu log để mở ở terminal khác, dùng terminal 1:

```powershell
cd D:\Cty\payment-simulator\tools\retail-tcp-mock
.\retail-tcp-mock.exe -profile napas-retail-v1 -addr 0.0.0.0:12346 -trace 2>&1 |
    Tee-Object -FilePath .\retail-trace.log
```

Sau khi file log được tạo, terminal 2:

```powershell
cd D:\Cty\payment-simulator\tools\retail-tcp-mock
Get-Content .\retail-trace.log -Tail 100 -Wait
```

Chỉ mở một tiến trình mock trên mỗi cổng. Log mock ở host không nằm trong `docker compose logs backend`.

## 4. Kiểm thử và nghiệm thu

```powershell
Set-Location tools/retail-tcp-mock
go test ./...
go build -o target/napas-mock.exe .
Set-Location ../../backend
mvn test '-DforkCount=0' '-Dacq.test.goMock=D:/Cty/payment-simulator/tools/retail-tcp-mock/target/napas-mock.exe'
Set-Location ../frontend
npm test
npm run build
```

Đường dẫn `acq.test.goMock` cần đổi theo máy. Khi không truyền property này, test tích hợp dùng TCP peer Java; khi có property, test khởi động mock Go thật, tạo hai execution, chuyển binding trước I/O và xác nhận cấu hình được chụp vẫn được dùng. Test cũng xác nhận một send attempt/execution, OUTBOUND/INBOUND đã lọc và không phát lại khi replay cùng khóa.

Kết quả 27/10/2026: **89 backend tests đạt**, gồm PostgreSQL 17, migration V9, golden vectors, công thức tỷ giá trong nguồn, lỗi codec/TCP và hai execution qua Go thật. **8 frontend tests đạt** ở lượt 26/10; production build frontend và Docker đạt. OpenAPI 3.0.3 được Swagger Parser xác nhận hợp lệ.

Kiểm tra HTTP trên Docker riêng ngày 27/10: hai giao dịch 150.000 và 230.000 VND thành công; mã `05` trả DECLINED, `91` giữ UNKNOWN/REQUIRED, mock trễ 5 giây trả TIMED_OUT/UNKNOWN/REQUIRED. Replay cùng khóa giữ một send attempt/execution. Bốn ca có response lưu 2 messages; timeout lưu 1 outbound. Truy vấn trace/context và log backend không thấy PAN rõ.

[Bằng chứng kiểm thử ngày 27/10/2026](napas-validation-2026-10-27.json) lưu ID các execution tổng hợp, kết quả HTTP, số send/message và kiểm tra dữ liệu đã lọc. Môi trường Docker/DB tạm đã được dọn sau khi lưu bằng chứng; dữ liệu demo không bị thay đổi.

Nghiệm thu thao tác trình duyệt còn mở: phiên làm việc không cung cấp browser hoặc native UI để điều khiển. Kiểm thử component và HTTP không thay thế phần nghiệm thu này; B07 giữ chưa hoàn tất.

Console trace 27/10/2026: 11 nhóm Go tests đạt, gồm golden vectors, redaction/escape, allowlist, đồng thời, lỗi decode/write và hai request TCP liên tiếp. Executable đã build và kiểm tra thực tế với trace bật/tắt: mỗi chế độ gửi hai request, response khớp golden bytes; trace bật có hai cặp RX/TX, bitmap phụ rỗng và không chứa PAN/track/account rõ. Không thay đổi backend/database hoặc profile giao dịch.

## 5. Giới hạn kết nối ngoài

Các quy ước cần xác nhận với bên nhận: bitmap phụ rỗng bắt buộc, encoding/đơn vị độ dài DE55, DE32/37/38/102, tập mã DE39, charset và nhánh thẻ/PIN. Bộ vector hiện tại chứng minh tương thích Java–Go trong lab. Chưa xác nhận kết nối NAPAS/WAY4 bên ngoài, chưa PIN/MAC/TPK/HSM, EMV cryptogram, connection pool/sign-on/echo hoặc tiếp nhận phản hồi sau khi socket đã đóng.

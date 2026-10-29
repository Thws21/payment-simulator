# Danh mục trường NAPAS ASCII v1

Nguồn: Part II V1.0 ngày 24/07/2017, §6.1 trang 22–27, §6.2 trang 27–63 và DE53 tại §7.7.1 trang 129. Có **49 DE**; MTI và bitmap do codec quản lý. Đây là bộ trường trong phiên bản đặc tả tại workspace.

| DE | Tên | Kiểu | Độ dài fixed/tối đa | Prefix | Encoding | Trace | Trang |
|---|---|---|---:|---|---|---|---:|
| 2 | PAN | an | 19 | LLVAR | ASCII | REDACTED | 27 |
| 3 | Processing Code | n | 6 | fixed | ASCII | plain | 28 |
| 4 | Transaction Amount | n | 12 | fixed | ASCII | plain | 31 |
| 5 | Settlement Amount | n | 12 | fixed | ASCII | plain | 31 |
| 6 | Cardholder Billing Amount | n | 12 | fixed | ASCII | plain | 32 |
| 7 | Transmission Date and Time | n | 10 | fixed | ASCII | plain | 32 |
| 9 | Settlement Conversion Rate | n | 8 | fixed | ASCII | plain | 33 |
| 10 | Cardholder Billing Conversion Rate | n | 8 | fixed | ASCII | plain | 33 |
| 11 | STAN | n | 6 | fixed | ASCII | plain | 33 |
| 12 | Local Transaction Time | n | 6 | fixed | ASCII | plain | 34 |
| 13 | Local Transaction Date | n | 4 | fixed | ASCII | plain | 34 |
| 14 | Expiration Date | n | 4 | fixed | ASCII | REDACTED | 34 |
| 15 | Settlement Date | n | 4 | fixed | ASCII | plain | 35 |
| 18 | MCC | n | 4 | fixed | ASCII | plain | 35 |
| 19 | Acquiring Institution Country | n | 3 | fixed | ASCII | plain | 35 |
| 22 | POS Entry Mode | n | 3 | fixed | ASCII | plain | 36 |
| 23 | Card Sequence Number | n | 3 | fixed | ASCII | plain | 37 |
| 25 | POS Condition Code | n | 2 | fixed | ASCII | plain | 38 |
| 26 | POS PIN Capture Code | n | 2 | fixed | ASCII | plain | 24 |
| 32 | Acquiring Institution ID | n | 11 | LLVAR | ASCII | plain | 38 |
| 35 | Track 2 | z | 37 | LLVAR | ASCII | REDACTED | 39 |
| 36 | Track 3 | z | 104 | LLLVAR | ASCII | REDACTED | 39 |
| 37 | RRN | an | 12 | fixed | ASCII | plain | 39 |
| 38 | Authorization ID | ans | 6 | fixed | ASCII | plain | 40 |
| 39 | Response Code | an | 2 | fixed | ASCII | plain | 40 |
| 41 | Terminal ID | ans | 8 | fixed | ASCII | plain | 41 |
| 42 | Merchant ID | ans | 15 | fixed | ASCII | plain | 41 |
| 43 | Acceptor Name/Location | ans | 40 | fixed | ASCII | plain | 41 |
| 45 | Track 1 | ans | 79 | LLVAR | ASCII | REDACTED | 42 |
| 48 | Additional Private Data | ans | 999 | LLLVAR | ASCII | REDACTED | 42 |
| 49 | Transaction Currency | n | 3 | fixed | ASCII | plain | 49 |
| 50 | Settlement Currency | n | 3 | fixed | ASCII | plain | 49 |
| 51 | Cardholder Billing Currency | n | 3 | fixed | ASCII | plain | 49 |
| 52 | PIN Data | an | 16 | fixed | ASCII | REDACTED | 50 |
| 53 | Security Information | n | 16 | fixed | ASCII | REDACTED | 129 |
| 54 | Additional Amounts | ans | 120 | LLLVAR | ASCII | REDACTED | 50 |
| 55 | Chip Data | b | 255 | LLLVAR | binary TLV | REDACTED | 51 |
| 60 | Self-Defined Field | ans | 60 | LLLVAR | ASCII | REDACTED | 57 |
| 62 | NAPAS Service Code | ans | 10 | LLVAR | ASCII | plain | 59 |
| 63 | Transaction Reference Number | ans | 16 | LLLVAR | ASCII | plain | 60 |
| 70 | Network Management Code | n | 3 | fixed | ASCII | plain | 60 |
| 90 | Original Data Elements | n | 42 | fixed | ASCII | plain | 60 |
| 100 | Receiving Institution ID | n | 11 | LLVAR | ASCII | plain | 61 |
| 102 | From Account | an | 28 | LLVAR | ASCII | REDACTED | 61 |
| 103 | To Account | an | 28 | LLVAR | ASCII | REDACTED | 62 |
| 104 | Content Transfer | ans | 210 | LLLVAR | ASCII | REDACTED | 62 |
| 105 | New PIN Block | ans | 999 | LLLVAR | ASCII | REDACTED | 62 |
| 120 | Beneficiary Information | ans | 70 | LLLVAR | ASCII | REDACTED | 62 |
| 128 | MAC | an | 16 | fixed | ASCII | REDACTED | 63 |

## Quy tắc và cách diễn giải của lab

- Header gồm 4 chữ số ASCII, đếm byte phần thân 20–9999. MTI gồm 4 chữ số; bitmap hex ASCII dài 16/32 ký tự. Bit 1 biểu thị bitmap phụ. DE64/65 chưa được định nghĩa nên bị từ chối; không có tertiary bitmap.
- Codec không pad hoặc cắt ngầm. Numeric chỉ nhận chữ số; AN nhận chữ/số ASCII và space để giữ padding; ANS nhận ASCII in được. Track nhận chữ số, `=` hoặc `D`; validator Retail thẻ từ chỉ nhận `=`.
- LLVAR/LLLVAR cho phép rỗng ở tầng codec theo §6.1 trang 22; validator nghiệp vụ xác định điều kiện không rỗng. Fixed phải đủ đúng số byte.
- DE54 dùng `ans` theo §6.2.36 để bảo toàn dấu/marker overflow, dù bảng tổng hợp ghi `an`. Codec giới hạn 120 byte; Purchase lab chỉ nhận 40 byte.
- DE55 dùng binary BER-TLV, LLL đếm byte TLV, không đếm ký tự hex. Hỗ trợ tag nhiều byte, definite-length ngắn/dài và constructed TLV tối đa 16 tầng. Từ chối indefinite-length, dữ liệu bị cắt, padding và length không tối giản. Chưa xác minh ý nghĩa tag hoặc cryptogram EMV.
- DE48/60 và payload dịch vụ được bảo toàn. Codec không tự diễn giải mọi dịch vụ, và không tạo/kiểm tra PIN/MAC cho DE52/53/105/128.
- Quy tắc charset, bitmap phụ bắt buộc cho Purchase, DE55 binary và chi tiết nhánh Retail là lựa chọn profile lab có phiên bản; cần vector của bên nhận để xác nhận kết nối ngoài.

## Bằng chứng

`NapasCodecTest.everyDefinedFieldHasBoundaries` kiểm tra từng DE: giới hạn, dữ liệu/kiểu sai, rỗng và frame decode bị sửa. `reviewedFieldCatalogMatchesIndependentGoDefinition` đối chiếu số DE, độ dài và prefix với cấu hình Go. Ba golden vectors cố định trong `test-vectors/napas-v1.json` kiểm chứng Java và igo8583/Go hai chiều, gồm Purchase request/response và DE55 binary + DE53/70/128.

Expected bytes được tạo độc lập rồi lưu cố định; test không tự sinh expected bằng codec đang kiểm tra. Các vector là dữ liệu tổng hợp của lab, chưa phải vector được NAPAS hoặc bên tích hợp chứng nhận.

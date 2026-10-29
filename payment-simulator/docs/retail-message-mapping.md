# Mapping bản tin Retail — NAPAS POS Purchase

Cập nhật mapping gốc: 19/10/2026. Trạng thái: **bảng đối chiếu đặc tả và phân tích khoảng thiếu**, chưa phải xác nhận đạt chuẩn NAPAS.

Cập nhật triển khai 27/10/2026: [codec 49 DE và profile Retail v1](napas-codec.md) đã bổ sung framing/bitmap phụ/LLVAR/LLLVAR/TLV và dữ liệu thẻ/TID/MID cho nhánh thẻ từ NO_PIN trong lab. Các bảng “hiện tại” bên dưới giữ lại mốc phân tích codec tối giản; xem hướng dẫn mới để biết phần đã thực hiện và giới hạn còn mở khi kết nối ngoài.

## 1. Mục tiêu và phạm vi

Tài liệu trả lời ba câu hỏi: giao dịch Retail phải gửi/nhận trường nào, dữ liệu lấy từ đâu trong ACQ Simulator,
và cần bổ sung gì trước khi mở rộng codec. Phạm vi là **POS Purchase**, ưu tiên giao dịch nội địa VND.
Bảng vẫn giữ các trường có điều kiện quốc tế/UPI để không làm mất nội dung nguồn; chưa triển khai các nhánh này.

- Luồng gốc: `0200 / 00xx00` → `0210 / 00xx00`.
- Không áp dụng bảng này cho Cash, Balance Inquiry, E-commerce, IBFT hoặc thanh toán VietQR.
- Void/Reversal có bản tin và điều kiện riêng. Part I §4.1.1.2.3, trang 20 mô tả Void Purchase trước quyết toán qua `0420/0430`; không lấy đó làm quyết định tự động Reversal của dự án.
- Part III mô tả file, không phải nguồn của ma trận bản tin POS Purchase này. Mapping file/đối soát được lập riêng ở giai đoạn H.

Các mục “theo đặc tả” ghi lại tài liệu nguồn. Các mục “đề xuất” là thiết kế tiếp theo cho dự án,
không chứng minh chức năng đó đã được triển khai. Những điểm nguồn chưa thống nhất được giữ trong danh sách cần xác minh.

## 2. Tài liệu nguồn và cách tra cứu

| Mã | Tài liệu | Phần sử dụng |
|---|---|---|
| S1 | [Part I — Transaction Processing, V1.0, 20/03/2017](<../../NAPAS SPECIFICATION/Tieng Anh/Techspec NAPAS-Part I-Transaction Processing_V1.0_20032017_English.pdf#page=19>) | §4.1.1.2.2, trang 19: POS Purchase; §8, trang 89–90: timeout; §9, trang 90–91: ngày quyết toán |
| S2 | [Part II — Message Format, V1.0, 24/07/2017](<../../NAPAS SPECIFICATION/Tieng Anh/Techspec NAPAS-Part II-Message Format_v1.0_24072017_english.pdf#page=83>) | §7.2.2.2, trang 83–86: bảng Purchase; §7.1, trang 64: ký hiệu; §6.2: định nghĩa DE; §4.1: cấu trúc bản tin |

Trang trong tài liệu này là số trang in trên PDF; các trang đã đối chiếu tương ứng vị trí trang PDF.
Đã xem trực tiếp bảng Purchase trang 83–86, bảng ký hiệu trang 64, DE22 trang 36–37 và sơ đồ Purchase Part I trang 19.
**Phần trên trang 83 vẫn là cuối bảng Balance Inquiry; bảng Purchase bắt đầu phía dưới.**

Phụ thuộc cần đọc tiếp: Part IV cho PIN/MAC và yêu cầu kết nối cụ thể; Part V cho danh mục Response Code/MCC.
Chưa coi nội dung hai phần này là đã được xác minh trong lần mapping này.

## 3. Hướng truyền, ký hiệu và cấu trúc frame

```text
Yêu cầu: POS → ACQ ──0200──> SW/NAPAS ──0200──> ISS
Phản hồi: POS ← ACQ <──0210── SW/NAPAS <──0210── ISS
```

ACQ là bên chấp nhận thanh toán, SW là chuyển mạch, ISS là bên phát hành.
Mock Go hiện tại gộp vai trò trả lời trong bài lab; khi nâng cấp phải mô phỏng cả các trường SW bổ sung và ISS trả về.

| Ký hiệu S2 §7.1, trang 64 | Ý nghĩa |
|---|---|
| M | Bắt buộc có |
| C | Có khi thỏa điều kiện nghiệp vụ |
| O | Tùy chọn |
| → | Chuyển tiếp giữ nguyên |
| - | Không có trên hướng này |
| ME / CE / OE | Bắt buộc / có điều kiện / tùy chọn, và bằng trường trong bản tin gốc tương ứng |
| + | Có thể thay đổi nội dung; ví dụ `C+` |

`→` không phải chỉ dẫn tự sinh giá trị. Chẳng hạn DE5 không có ở ACQ→SW nhưng SW tạo ra trước khi gửi ISS.
Không yêu cầu ACQ điền các trường mà ma trận đánh dấu `-` ở yêu cầu ACQ.

Theo S2 §4.1.1, trang 12; §4.1.3, trang 15–16; §6.2.1–6.2.2, trang 27:

| Thành phần | Quy tắc |
|---|---|
| Length header | 4 byte ASCII chứa độ dài phần bản tin, không tính chính 4 byte header |
| Ví dụ framing | Bản tin dài 128 byte: header ASCII `0128`, tổng frame 132 byte |
| MTI | 4 ký tự số ASCII, `0200` hoặc `0210` trong phạm vi này |
| Primary bitmap | 16 ký tự hex ASCII biểu diễn 64 bit, không phải 64 ký tự `0/1` trên wire |
| Secondary bitmap | Thêm 16 ký tự hex ASCII; bit 1 primary cho biết sự hiện diện |
| Thứ tự DE | Theo số DE tăng dần, dựa trên bitmap |
| LLVAR / LLLVAR | Tiền tố độ dài 2 / 3 chữ số; giới hạn trong bảng là độ dài dữ liệu, chưa tính tiền tố |

**Điểm cần xác minh:** bảng Purchase ghi secondary bitmap là `M` ở cả request và response,
trong khi mô tả bitmap chung giải thích sự hiện diện theo bit 1. Giữ nguyên yêu cầu `M` trong ma trận dưới đây;
không tự đổi thành tùy chọn vì request không có DE trên 64. Codec mới cần hỗ trợ secondary bitmap và
chốt quy tắc đóng gói với test vector của bên nhận. Response Purchase có DE102 bắt buộc nên thực tế cần secondary bitmap.

## 4. Ma trận đầy đủ theo bảng POS Purchase

Nguồn toàn bộ ma trận: **S2 §7.2.2.2, trang 83–86**. Cột trang chỉ vị trí dòng trong bảng nguồn.
Giữ ký hiệu định dạng của bảng: `n` số, `an` chữ/số, `ans` chữ/số/ký tự đặc biệt, `z` track data, `b` dữ liệu nhị phân.
Định dạng `b` chưa tự quyết định cách biểu diễn hex và cách tính độ dài của thư viện sử dụng.

| DE / thành phần | Tên | Định dạng trong bảng | ACQ→SW 0200 | SW→ISS 0200 | ISS→SW 0210 | SW→ACQ 0210 | Trang |
|---|---|---|---|---|---|---|---|
| MTI | Message Type | n4 | 0200 | 0200 | 0210 | 0210 | 83 |
| Primary bitmap | Bitmap chính | an16 | M | M | M | → | 83 |
| Secondary bitmap | Bitmap phụ | an16 | M | M | M | → | 83 |
| DE2 | PAN | an…19 LLVAR | M | → | ME | → | 83 |
| DE3 | Processing Code | n6 | M | → | ME | → | 84 |
| DE4 | Transaction Amount | n12 | M | → | ME | → | 84 |
| DE5 | Settlement Amount | n12 | - | M | ME | → | 84 |
| DE6 | Cardholder Billing Amount | n12 | - | - | O | → | 84 |
| DE7 | Transmission Date and Time | n10 MMDDhhmmss | M | → | ME | → | 84 |
| DE9 | Settlement Conversion Rate | n8 | - | M | ME | → | 84 |
| DE10 | Cardholder Billing Conversion Rate | n8 | - | - | O | → | 84 |
| DE11 | STAN | n6 | M | → | ME | → | 84 |
| DE12 | Local Transaction Time | n6 hhmmss | M | → | ME | → | 84 |
| DE13 | Local Transaction Date | n4 MMDD | M | → | ME | → | 84 |
| DE14 | Expiration Date | n4 YYMM | O | → | - | - | 84 |
| DE15 | Settlement Date | n4 MMDD | - | M | ME | → | 84 |
| DE18 | Merchant Type / MCC | n4 | M | → | ME | → | 84 |
| DE19 | Acquiring Institution Country Code | n3 | C | → | CE | → | 85 |
| DE22 | POS Entry Mode | n3 | M | → | - | - | 85 |
| DE23 | Card Sequence Number | n3 | C | → | CE | → | 85 |
| DE25 | POS Condition Code | n2 | M | → | - | - | 85 |
| DE32 | Acquiring Institution ID | n…11 LLVAR | M | → | ME | → | 85 |
| DE35 | Track 2 | z…37 LLVAR | C | → | - | - | 85 |
| DE36 | Track 3 | z…104 LLLVAR | O | → | - | - | 85 |
| DE37 | Retrieval Reference Number / RRN | an12 | M | → | ME | → | 85 |
| DE38 | Authorization ID Response | ans6 | - | - | C | → | 85 |
| DE39 | Response Code | an2 | - | - | M | → | 85 |
| DE41 | Terminal Identification | ans8 | M | → | ME | → | 85 |
| DE42 | Card Acceptor Identification | ans15 | M | → | - | - | 85 |
| DE43 | Card Acceptor Name/Location | ans40 | M | → | - | - | 86 |
| DE45 | Track 1 | ans…79 LLVAR | O | → | - | - | 86 |
| DE49 | Transaction Currency Code | n3 | M | → | ME | → | 86 |
| DE50 | Settlement Currency Code | n3 | - | M | ME | → | 86 |
| DE51 | Cardholder Billing Currency Code | n3 | - | - | O | → | 86 |
| DE52 | PIN Data | an16 | C | → | - | - | 86 |
| DE54 | Additional Amounts | an…040 LLLVAR | - | - | O | → | 86 |
| DE55 | ICC / Chip Data | b…255 LLLVAR | C | → | O | → | 86 |
| DE60 | Self-defined Field | ans…060 LLLVAR | C | C+ | CE | C+ | 86 |
| DE63 | Transaction Reference Number / TRN | ans…016 LLLVAR | - | M | ME | → | 86 |
| DE102 | From Account Identification | an…28 LLVAR | - | - | M | → | 86 |
| DE128 | Message Authentication Code | an16 | O | O | O | O | 86 |

Ma trận có **38 DE**, ngoài MTI và hai bitmap. Không thêm DE48, DE62, DE70, DE90, DE100 hoặc DE103
vào Purchase chỉ vì codec tổng quát hỗ trợ chúng. DE90 thuộc phân tích Reversal riêng.

## 5. Mapping dữ liệu yêu cầu ACQ → NAPAS

### 5.1. Các DE bắt buộc trong yêu cầu

Đường dẫn/cột dưới đây mô tả nguồn hiện có và **nguồn đề xuất** khi chưa đủ dữ liệu.
Backend tạo bản tin từ snapshot, không cho frontend tự gửi MTI/bitmap/DE để vượt validator nghiệp vụ.

| DE | Nguồn dữ liệu ACQ | Quy tắc / ví dụ | Hiện trạng và việc cần làm | Tham chiếu S2 |
|---|---|---|---|---|
| DE2 | `test_profiles.credential_ref` → provider dữ liệu thẻ thử (đề xuất) | PAN thật của fixture được phép sử dụng, tối đa 19; không dùng chuỗi đã che | Có reference và `masked_identifier`; chưa có provider cấp PAN cho codec | §6.2.3, 27–28 |
| DE3 | Loại `RETAIL` + loại tài khoản trong profile (đề xuất) | `00xx00`; `000000` default, `001000` savings, `002000` current | Lab cố định `000000`; cần kiểm tra nhánh tài khoản hỗ trợ | §6.2.4, 28–31; §4.2, 17 |
| DE4 | `transaction_executions.amount_minor`, currency VND | 150.000 VND → `000015000000` | Lab đã nhân 100; giữ DB là số đồng, kiểm tra tràn và giới hạn wire | §6.2.5, 31 |
| DE7 | Thời điểm truyền được chụp và giữ trong correlation/snapshot (đề xuất) | UTC `MMDDhhmmss`; 2026-10-19T03:33:17Z → `1019033317` | Lab dùng UTC; cần giữ chung instant cho DE12/13/RRN và bằng chứng lịch sử | §6.2.8, 32 |
| DE11 | Bộ cấp STAN phía backend | 6 số, ví dụ `000006`; giữ nguyên trong chu kỳ gốc | Lab sequence modulo 1.000.000; cần quy tắc không trùng trong ngày/phạm vi terminal–ACQ | §6.2.11, 33–34 |
| DE12 | Cùng instant với DE7, chuyển GMT+7 | `103317` trong ví dụ trên | Chưa có trong codec | §6.2.12, 34 |
| DE13 | Cùng instant với DE7, chuyển GMT+7 | `1019`; cần xử lý lệch ngày so với UTC | Chưa có trong codec | §6.2.13, 34 |
| DE18 | MCC của merchant, chụp vào snapshot (đề xuất) | 4 số thuộc danh mục MCC được phép; POS không dùng MCC ATM `6011` | Schema merchant hiện chưa có MCC; cần cấu hình và kiểm tra danh mục Part V | §6.2.16, 35; §4.2, 17 |
| DE22 | Cách đọc thẻ + khả năng PIN của terminal/profile (đề xuất) | Xem mục 7.3; không suy ra từ route POS/Mobile | Chưa có trong codec; `sourceInputMethod=MANUAL` chưa đủ để quyết định | §6.2.18, 36–37 |
| DE25 | Ngữ cảnh chấp nhận thẻ trong profile (đề xuất) | `00` cho giao dịch bình thường có thẻ và chủ thẻ hiện diện | Chưa có; không gắn cứng `00` cho mọi kịch bản | §6.2.20, 38 |
| DE32 | ID ACQ trong cấu hình kết nối/profile phiên bản (đề xuất) | Số dài tối đa 11, LLVAR; không lấy ID ISS từ PAN | Chưa có trong codec; ghi nhận mâu thuẫn chú thích bảng ở mục 10 | §6.2.21, 38–39 |
| DE37 | Sinh từ ngày/giờ UTC của DE7 + STAN + năm đầy đủ | `YDDDHHNNNNNN`; ví dụ `629203000006` | Lab dùng số sequence 12 chữ số; chưa đúng cấu trúc RRN được mô tả | §6.2.24, 39–40 |
| DE41 | Wire Terminal ID trong snapshot terminal (đề xuất) | Đúng 8 ký tự; 4 đầu branch, 4 sau terminal theo định nghĩa | Seed `MOCK-POS-01` dài 11, không dùng thẳng; không tự cắt ký tự | §6.2.27, 41 |
| DE42 | Wire Merchant ID trong snapshot merchant (đề xuất) | Đúng 15 ký tự; khác UUID hoặc mã nội bộ | Seed `MOCK-MERCHANT` dài 13; cần ID giao tiếp hợp lệ và quy tắc padding đã xác minh | §6.2.28, 41 |
| DE43 | Tên ngân hàng, vị trí terminal, country trong cấu hình snapshot (đề xuất) | 22 + 1 + 13 + 1 + 3 = 40 ký tự, xem mục 7.4 | Chưa có nguồn đủ trường; không lấy nguyên merchant.name | §6.2.29, 41–42 |
| DE49 | Currency nghiệp vụ → mã tiền tệ ISO numeric | VND → `704` | Lab đã có `704`; phạm vi hiện tại chỉ VND | §6.2.32, 49 |

### 5.2. Các DE có điều kiện hoặc tùy chọn trong yêu cầu

| DE | Điều kiện / nguồn dữ liệu | Quy tắc cần giữ | Tham chiếu S2 |
|---|---|---|---|
| DE14 | Ngày hết hạn `YYMM` của thẻ thử | Bảng ghi O; định nghĩa yêu cầu khi không thu track 1/2 hoặc voice authorization. Nhánh nhập PAN cần xét quy tắc này | §6.2.14, 34 |
| DE19 | Country numeric của ACQ | Bảng Purchase yêu cầu khi giao dịch CBFT; không tự thêm như trường bắt buộc cho nội địa | §6.2.17, 35–36; bảng 85 |
| DE23 | Card sequence từ fixture chip | Bắt buộc cho CHIP; tag 5F34 `01` → `001`, không có sequence → `000` theo định nghĩa | §6.2.19, 37 |
| DE35 | Track 2 hợp lệ của fixture thẻ từ/chip | Bảng ghi separator `=` cho thẻ từ, `D` cho chip; loại sentinels/LRC, bỏ F padding của tag 57. Không dựng track từ PAN đơn lẻ | §6.2.22, 39; bảng 85 |
| DE36 | Track 3 fixture, nếu profile sử dụng | Tùy chọn, tối đa 104 ký tự; không tạo dữ liệu giả cho đủ bitmap | §6.2.23, 39 |
| DE45 | Track 1 fixture, nếu profile sử dụng | Tùy chọn, tối đa 79; không ghi track vào trace công khai | §6.2.30, 42 |
| DE52 | Kết quả mã hóa PIN từ provider bảo mật (đề xuất) | PIN block đã mã hóa, 16 ký tự theo định dạng nguồn; không phải PIN rõ. Thuật toán/khóa theo Part IV và profile kết nối | §6.2.35, 50 |
| DE55 | EMV TLV của fixture chip | Bắt buộc trong request CHIP; response tùy chọn. Cần mapping tag và test vector riêng | §6.2.37, 51–57; bảng 86 |
| DE60 | Nhánh UPI CHIP | Có điều kiện trong Purchase; không lấy giá trị Mobile App của luồng khác để gắn vào Purchase | §6.2.38, 57–58; bảng 86 |
| DE128 | MAC provider theo security profile (đề xuất) | Ma trận Purchase ghi O cả bốn hướng. Yêu cầu thực tế còn phụ thuộc Part IV và kết nối; không dùng MAC toàn 0 thay cho triển khai thật | §6.2.49, 63; bảng 86 |

PAN, track, PIN block và khóa phải nằm trong vùng xử lý được kiểm soát. Snapshot/API/log chỉ chứa reference hoặc dữ liệu đã che phù hợp;
không sao chép toàn bộ bí mật vào snapshot để đạt tính bất biến. Reference cần trỏ đến phiên bản fixture để tái lập bài thử.

## 6. Mapping phản hồi SW → ACQ

Ngoài các DE được echo theo ma trận, ACQ phải đọc các trường sau. ACQ không tự tạo chúng để hợp thức hóa phản hồi thiếu.

| DE | Bên cung cấp | Ý nghĩa và xử lý tại ACQ | Tham chiếu S2 |
|---|---|---|---|
| DE5 | SW | Số tiền quyết toán; liên hệ DE4 và DE9, không gồm phí. Nội địa cùng tiền tệ có DE5 bằng DE4 theo định nghĩa | §6.2.6, 31–32 |
| DE6 | ISS, tùy chọn | Số tiền ghi nợ chủ thẻ; liên hệ DE5 và DE10, cần đọc cùng currency DE51 | §6.2.7, 32 |
| DE9 | SW | Tỷ giá quyết toán n8; chữ số đầu là vị trí thập phân, 7 chữ số sau là hệ số. Ví dụ `71212345` = 0,1212345 | §6.2.9, 33 |
| DE10 | ISS, tùy chọn | Tỷ giá ghi nợ; cùng cơ chế biểu diễn n8; không tính bằng số thực thiếu kiểm soát | §6.2.10, 33 |
| DE15 | SW | Ngày quyết toán theo cutoff NAPAS; không suy ra đơn giản từ ngày local của request | §6.2.15, 35; S1 §9, 90–91 |
| DE38 | ISS, có điều kiện | Authorization ID phải có khi thành công theo chú thích bảng; định dạng ans6 | §6.2.25, 40; bảng 85 |
| DE39 | ISS | Mã xử lý an2; đối chiếu Part V trước khi hoàn thiện phân loại kết quả | §6.2.26, 40–41 |
| DE50 | SW | Mã tiền quyết toán; đọc cùng DE5 | §6.2.33, 49 |
| DE51 | ISS, tùy chọn | Mã tiền ghi nợ chủ thẻ; hiện diện nếu DE6 hiện diện theo định nghĩa | §6.2.34, 49–50 |
| DE54 | ISS, tùy chọn | Số dư; bảng Purchase giới hạn 40, không dùng giới hạn 120 của Balance. Parse từng block có currency riêng | §6.2.36, 50–51; bảng 86 |
| DE55 | ISS, tùy chọn | Dữ liệu chip phản hồi; kiểm tra TLV theo profile, không chuyển nguyên dữ liệu nhạy cảm lên UI | §6.2.37, 51–57 |
| DE60 | SW/ISS theo nhánh UPI | SW có quyền thay đổi như `C+`; không kiểm tra bằng tuyệt đối với request ACQ ở mọi nhánh | §6.2.38, 57–58; bảng 86 |
| DE63 | SW | TRN do SW sinh, định nghĩa 16 ký tự; giữ để đối chiếu và dùng lại khi xử lý Reversal liên quan | §6.2.40, 60 |
| DE102 | ISS | Tài khoản chủ thẻ, bắt buộc trên response Purchase; khi thất bại điền 0 theo chú thích nguồn. Che trước khi lưu/hiển thị | §6.2.44, 61–62; bảng 86 |
| DE128 | Theo security profile | Kiểm tra MAC nếu kết nối yêu cầu; xác minh trước khi áp dụng kết quả nghiệp vụ | §6.2.49, 63 |

DE54 gồm tối đa hai block 20 ký tự trong Purchase:
`accountType(2) + amountType(2) + currency(3) + sign C/D(1) + amount(12)`.
Định nghĩa mô tả available balance trước, ledger balance sau; nếu chỉ có một loại thì lặp số dư đó cho loại còn lại.
Thất bại trả 40 số 0; overflow có marker `E00000000000` ở phần amount theo nguồn.
Không dùng một parser chỉ chấp nhận số rồi coi mọi DE54 là số dư VND hợp lệ.

Phản hồi phải đúng MTI, đủ DE theo profile/điều kiện, đúng định dạng và khớp các trường gốc cần echo.
STAN một mình không đủ nhận diện giao dịch. Đối chiếu tối thiểu các reference, số tiền, currency, thời điểm và định danh terminal/ACQ phù hợp;
đồng thời kiểm tra các trường `ME/CE` của profile, không so sánh cứng các trường được SW thay đổi.
Thiếu trường hoặc mâu thuẫn phải lưu bằng chứng đã lọc và đưa vào quy trình xác minh, không tự sửa response.

`0210` không tự nghĩa là APPROVED. DE39 `00` là nhánh thành công đang dùng trong lab;
không quy mọi mã khác `00` thành DECLINED. Lab hiện chỉ ánh xạ `00`/`05`, các mã chưa biết giữ UNKNOWN.
HTTP 200/202 cũng không phải kết quả tài chính. Timeout không chứng minh ISS đã từ chối và không cho phép tự gửi lại.

## 7. Các quy tắc dễ triển khai sai

### 7.1. Số tiền VND trong database và trên wire

S2 §6.2.5, trang 31 quy định DE4 có **hai chữ số thập phân ngầm**, cả ví dụ VND.
Ví dụ nguồn: 200.000 VND → `000020000000`, DE49 = `704`.

```text
Database hiện tại: amount_minor = 150000, currency = VND, minorUnits = 0
Giá trị DE4:        150000 × 100 = 15000000
Wire n12:          000015000000
```

Không đổi quy ước VND trong database sang hai số lẻ chỉ để khớp protocol.
Việc chuyển đổi thuộc profile codec; dùng phép toán nguyên/decimal và kiểm tra giới hạn.
Với phạm vi số đồng nguyên dương hiện tại, DE4 n12 cho phép tối đa 9.999.999.999 VND.

### 7.2. Thời gian, STAN và RRN

- DE7 theo UTC/GMT+0; DE12/13 theo GMT+7. Cùng một thời điểm có thể thuộc hai ngày khác nhau.
- Giữ năm và instant đầy đủ ở backend vì DE7 không mang năm.
- DE11 có 6 số; quy tắc duy nhất trong ngày/phạm vi ACQ–terminal không thay thế ID UUID của execution.
- S2 §6.2.24 quy định RRN `YDDDHHNNNNNN`: chữ số cuối của năm, ngày thứ bao nhiêu trong năm, giờ UTC và STAN.
- Giữ DE7/DE11/DE37 của chu kỳ gốc; không sinh mới khi chỉ đọc kết quả hoặc nhận response.

Ví dụ xác định:

| Dữ liệu | Giá trị |
|---|---|
| Instant | `2026-10-19T03:33:17Z` |
| DE7 | `1019033317` |
| DE12 / DE13 | `103317` / `1019` |
| STAN | `000006` |
| Ngày thứ trong năm | `292` |
| RRN | `6` + `292` + `03` + `000006` = `629203000006` |

### 7.3. DE22 không suy ra từ tên màn hình

Theo S2 §6.2.18, trang 36–37, hai số đầu là cách đọc PAN, số thứ ba là khả năng PIN của terminal.

| Hai số đầu | Ý nghĩa nguồn |
|---|---|
| 01 | Nhập PAN bằng tay |
| 02 | Thẻ từ |
| 03 | Barcode |
| 05 | IC chip |
| 07 | Contactless chip |
| 08 | Fallback từ chip |
| 81 | E-commerce, gồm cả chip theo bảng nguồn |
| 91 | Contactless magnetic stripe |

| Ví dụ | Ý nghĩa |
|---|---|
| `021` | Thẻ từ + terminal có khả năng nhập PIN; không phải chip |
| `051` | IC chip, online PIN theo ví dụ nguồn; không phải contactless |
| `052` | IC chip, PIN bypass theo ví dụ nguồn |
| `071` / `072` | Contactless M/Chip, online PIN / PIN bypass theo ví dụ nguồn |

`03` chỉ mô tả barcode, không đủ căn cứ chốt mọi VietQR là Purchase với DE22 `031`.
`sourceInputMethod=MANUAL` trong API hiện tại mô tả thao tác nhập/chọn nguồn thử, chưa thể hiện đủ cách đọc PAN và khả năng PIN.
Sơ đồ S1 trang 19 mô tả quẹt thẻ và nhập PIN; nếu muốn bắt đầu bằng một nhánh khác cần ghi rõ profile thử được chọn.

### 7.4. Độ dài và thành phần DE43

S2 §6.2.29 quy định:

```text
bankName(22) + space(1) + terminalLocation(13) + space(1) + country(3)
```

Ví dụ minh họa cấu trúc, không phải định danh ngân hàng thật:

```text
bankName         = "ACQ TEST BANK         "
terminalLocation = "HANOI        "
country          = "VNM"
```

Quy tắc padding/chuẩn hóa tên phải được xác định trong profile. Nguồn cho phép `VNM` hoặc `704` với Việt Nam.
Chỉ đo số ký tự JavaScript/Java là chưa đủ khi đóng gói byte: cần chốt charset, cách chuyển tiếng Việt có dấu và giới hạn byte.
Không cắt chuỗi tùy tiện làm mất định danh hoặc dùng `merchant.name` thay cho toàn cấu trúc.

### 7.5. Timeout của lab và của đặc tả

S1 §8, trang 89–90 nêu mặc định SW↔ISS/BNB 15 giây, ACQ↔SW 20 giây, kênh↔ACQ lớn hơn 20 giây;
cho phép điều chỉnh theo nhu cầu thực tế. Deadline khoảng 3 giây của lab không phải giá trị chuẩn NAPAS.
Khi mở rộng cần tách connect/write/read/overall deadline; hết thời gian không kích hoạt retry tài chính hoặc Reversal tự động.

## 8. Ví dụ dữ liệu đã lọc để đọc mapping

Ví dụ dưới đây chỉ minh họa ý nghĩa của một số trường. **Không phải frame đóng gói, không phải golden vector,
không đủ trường bắt buộc**, và chuỗi DE2 đã che không thể dùng làm PAN trên wire.

```json
{
  "mti": "0200",
  "redactedFields": {
    "2": "************1111",
    "3": "000000",
    "4": "000015000000",
    "7": "1019033317",
    "11": "000006",
    "12": "103317",
    "13": "1019",
    "37": "629203000006",
    "49": "704"
  }
}
```

Chỉ tạo golden vector đóng gói được sau khi chốt profile, dữ liệu fixture và các điểm mở ở mục 10.
Vector phải có expected bytes/bitmap/length và được kiểm tra bởi codec độc lập, không chỉ pack→unpack bằng cùng một implementation.

## 9. Khoảng thiếu so với mã nguồn hiện tại

| Thành phần hiện tại | Đã làm được | Cần bổ sung để đạt mapping này |
|---|---|---|
| `backend/src/main/java/vn/acq/simulator/iso8583/codec/RetailIsoCodec.java` | Request DE3/4/7/11/37/49, response thêm DE39; primary bitmap, framing ASCII | Secondary bitmap, LLVAR/LLLVAR, trường chữ/track/TLV, validator theo hướng và điều kiện, RRN theo nguồn |
| `backend/src/main/java/vn/acq/simulator/napas/connection/RetailTcpConnector.java` | Gửi/nhận qua TCP, đọc frame và timeout trong phạm vi lab | Ghép với codec đầy đủ; profile timeout/security/network management theo kết nối được chọn |
| `tools/retail-tcp-mock/main.go` | Dùng igo8583 độc lập, đọc tập DE lab và trả 0210/DE39 | Mô phỏng SW thêm DE5/9/15/50/63, ISS trả DE38/39/102 và các DE echo/điều kiện; không chỉ clone request |
| `test_profiles.credential_ref` | Có reference, không lưu PAN rõ trong danh mục hiện tại | Provider fixture có phiên bản, expiry/capture-mode/capabilities; PIN/track/chip khi nhánh cần |
| `merchants` / `terminals` | Danh mục active, code và communication_code, terminal defaults | MCC, wire ID đúng độ dài, dữ liệu DE43 và capability; kiểm tra tính tương thích với template |
| `connection_versions` / `message_template_versions` | Có cấu hình phiên bản và binding | Định nghĩa profile đúng tài liệu, ID ACQ, charset, security và điều kiện DE; tạo phiên bản mới |
| `transaction_executions` | amount/currency, snapshot, correlation_data, trạng thái | Chụp nguồn dữ liệu protocol/reference nhất quán; che nội dung nhạy cảm, không đổi snapshot cũ |
| `messages.redacted_fields` / `transaction_events` | Lưu bằng chứng đã lọc và timeline | Trace an toàn với DE mới, kiểm tra echo/MAC trước khi áp dụng kết quả, xử lý phản hồi muộn/conflict |

Codec hiện tại từ chối DE không được hỗ trợ; vì vậy một response Purchase đầy đủ có thể bị lỗi parse,
dù bài lab tối giản vẫn nhận được `0210/00`. Không quảng bá bài lab là tương thích NAPAS đầy đủ.

**Đề xuất dữ liệu bổ sung, chưa thay schema:** wireTerminalId, wireMerchantId, MCC, acquiringInstitutionId,
bankName/terminalLocation/country, captureMode/pinCapability và reference fixture có phiên bản.
Có thể chụp cấu hình hợp lệ từ danh mục/template phiên bản vào snapshot; quyết định cột hay cấu hình JSON sau khi chốt profile.
Nếu cần thay schema, thêm migration mới; không sửa V1–V5 hay sửa lịch sử để làm giao dịch cũ có vẻ đã đủ dữ liệu.
Frontend tiếp tục gửi JSON nghiệp vụ; các chi tiết ISO thuộc backend.

## 10. Điểm mở cần xác minh trước khi chốt profile triển khai

| Mã | Chỗ chưa thống nhất / chưa đủ căn cứ | Cách xử lý trong tài liệu và bước tiếp |
|---|---|---|
| Q01 | Secondary bitmap: bảng Purchase ghi M; mô tả bitmap chung theo bit 1. Bảng gọi an16, định nghĩa chung dùng ký hiệu b16 | Giữ M trong ma trận; xác minh request không có DE trên 64 có bắt buộc bitmap phụ rỗng không; xác nhận bằng bytes mẫu |
| Q02 | DE32: chú thích bảng trang 85 ghi ID ISS/International Card Switching Institution; tên và §6.2.21 định nghĩa Acquirer ID | Mapping đề xuất theo ID ACQ; phải xác nhận với profile/bên nhận trước khi khóa cấu hình |
| Q03 | DE14: bảng ghi O, định nghĩa trang 34 có trường hợp bắt buộc khi không thu track hoặc voice authorization | Validator phải xét nhánh đầu vào; xác minh profile nhập tay và expiry fixture |
| Q04 | DE37: bảng an12, định nghĩa n12; đoạn padding khoảng trắng chưa thống nhất với cấu trúc số | Giữ định dạng bảng, triển khai dự kiến theo cấu trúc số `YDDDHHNNNNNN`; xin vector xác nhận |
| Q05 | DE38: định nghĩa có câu padding khoảng trắng và câu không có khoảng trắng | Dùng fixture đúng 6 ký tự; không tự đoán padding mã ngắn |
| Q06 | DE54: định nghĩa tổng quát tối đa 120, bảng Purchase tối đa 40; bảng dùng an, định nghĩa có ký tự dấu/overflow | Validator theo giới hạn Purchase 40; kiểm tra parser với C/D, marker E và response thất bại, không lấy dòng Balance trang 83 |
| Q07 | DE55 b…255 LLLVAR: biểu diễn binary/hex và đơn vị tính độ dài với codec cụ thể cần xác minh | Cần fixture TLV cùng bytes mẫu; không lấy độ dài chuỗi hex mặc nhiên làm số byte TLV |
| Q08 | DE128 là O trong bảng, nhưng chưa đọc/chốt security profile của kết nối | Đối chiếu Part IV và yêu cầu môi trường; không kết luận MAC luôn bắt buộc hoặc luôn được bỏ |
| Q09 | Chưa chốt nhánh đọc thẻ/PIN đầu tiên | Chọn một nhánh được profile hỗ trợ: nhập PAN cần expiry phù hợp; thẻ từ cần track fixture; chip cần DE23/55 và nhánh PIN tương ứng |
| Q10 | DE39/MCC chưa đối chiếu toàn danh mục Part V | Lập danh mục có nguồn; không hoàn thiện outcome mapping bằng quy tắc “khác 00 đều declined” |
| Q11 | DE35: bảng phân biệt `=` thẻ từ / `D` chip, định nghĩa có câu giới hạn digits+D | Kiểm tra bằng vector cho từng nhánh thẻ, không thay separator một cách tổng quát |
| Q12 | DE102 thất bại điền 0 nhưng cần xác nhận độ dài cụ thể trong LLVAR | Lấy response mẫu, không tự đoán luôn là 28 số 0 |

Đây là các điểm cần thêm bằng chứng kỹ thuật; không phải yêu cầu dừng việc phân tích các bước độc lập.

## 11. Checklist thực hiện từng bước nhỏ

| Hoàn thành | Bước | Nội dung | Mục đích / bằng chứng cần có |
|---|---|---|---|
| [x] | R01 | Đối chiếu luồng POS Purchase Part I và bảng Part II | Có nguồn mục/trang, ma trận 38 DE và phân biệt bốn hướng truyền trong tài liệu này |
| [x] | R02 | Mapping nguồn dữ liệu và rà code lab | Nhìn rõ trường đã có, trường còn thiếu và điểm đặc tả cần xác minh |
| [ ] | R03 | Chốt một profile Retail nội địa đầu tiên | Cách đọc thẻ/PIN, account type, charset, ID và điều kiện DE rõ ràng; trả lời Q01–Q12 liên quan |
| [ ] | R04 | Chuẩn bị dữ liệu fixture/config phiên bản | Không dùng ID seed sai độ dài; không lộ PAN/track/PIN/keys; nguồn MCC có kiểm chứng |
| [ ] | R05 | Lập golden vectors 0200/0210 | Có bitmap, độ dài, echo và các trường SW/ISS; xác nhận expected bytes bằng công cụ độc lập |
| [ ] | R06 | Mở rộng codec từng nhóm | Framing/bitmap → fixed fields → LLVAR/LLLVAR → điều kiện/chip/security theo profile |
| [ ] | R07 | Nâng mock Go theo vai trò SW/ISS | Thành công và từ chối có đủ trường; sai định dạng/thiếu trường/echo sai/timeout đều có expected outcome |
| [ ] | R08 | Chạy tích hợp UI/API → ACQ → TCP mock → ACQ | Có OUTBOUND và INBOUND đã lọc, correlation đúng, timeline; tạo nhiều giao dịch liên tiếp |
| [ ] | R09 | Nghiệm thu lỗi và bảo mật trace | Duplicate, phản hồi muộn/conflict, mất kết nối; không tự phát lại, không lộ dữ liệu nhạy cảm |
| [ ] | R10 | Mapping Reversal rồi Balance/Cash theo roadmap | Giữ lifecycle chung, template và điều kiện riêng từng nghiệp vụ |

Đã chọn hướng nhập PAN tay hoặc chọn hồ sơ thẻ từ/chip và tạo [bộ dữ liệu dùng chung V1](test-data.md).
Bộ dữ liệu mới chưa hoàn tất profile PIN/chip/MCC, chưa thay codec và chưa đủ để đánh dấu R03–R05 hoàn thành.

**Bước tiếp theo đề xuất:** hoàn thiện R03 và R04, sau đó viết vector ở R05 trước khi sửa codec.
Việc đọc/ghi file Part III đi theo phạm vi đối soát riêng, không gộp vào codec Purchase.

Tài liệu liên quan: [roadmap](project-roadmap.md), [kiến trúc](architecture.md),
[cách chạy và cổng](run-commands.md), [TCP lab](retail-tcp-lab.md).

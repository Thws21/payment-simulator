# Đặc tả nghiệp vụ và hợp đồng giao tiếp ACQ

Phiên bản 0.1, 02/11/2026. Bản nháp đi cùng [thiết kế](2026-11-02-acq-demo-design.md). Mọi “đề xuất” là quyết định của người soạn chờ duyệt, không phải quy định NAPAS.

## 1. Nguồn đặc tả

Bộ gốc tại `D:/Cty/NAPAS SPECIFICATION/Tieng Anh`:

| Mã | Tài liệu | Phần áp dụng |
|---|---|---|
| S1 | Part I Transaction Processing, V1.0 20/03/2017 | Cash tr.12–13; Balance ATM tr.13–14; Mini tr.14–15; Balance POS tr.18; Purchase tr.19; Reversal tr.22–24; ngoại lệ tr.25–33 |
| S2 | Part II Message Format, V1.0 24/07/2017 | MTI/code tr.17–19; matching tr.19–20; DE3/4 tr.28–31; DE22 tr.36–37; DE48 Mini tr.44–45; DE54 tr.50–51; DE70 tr.60; DE90 tr.60–61; ATM Balance tr.65–67, Cash tr.67–70, Mini tr.71–73, Reversal tr.78–80; POS Balance/Purchase/Reversal tr.81–88 |
| S4 | Part IV Security & Communication, V1.0 22/05/2017 | PIN/key/MAC; TCP roles §6.1.1 tr.25–26; dữ liệu nhạy cảm tr.28–29 |
| S5 | Part V Annex, V1.0 20/03/2017 | Response code §4 tr.9–16, cần chọn đúng dịch vụ |

Số trang là số trang PDF; đã đọc lại các đoạn liên quan từ PDF gốc khi soạn. Tài liệu năm 2017 là baseline được người dùng chỉ định; tương thích WAY4 vẫn cần profile/dialect của môi trường được cấp. Không suy từ “ISO 8583” rằng hai hệ thống có cùng framing và bộ trường.

## 2. Quy tắc chung

| ID | Quy tắc |
|---|---|
| BR-01 | Chỉ dùng dữ liệu test; hiển thị môi trường mô phỏng |
| BR-02 | Không tự gửi khi chọn thẻ/terminal hoặc reload; yêu cầu xác nhận trước giao dịch gốc |
| BR-03 | Backend validation quyền, terminal/capability, thẻ test, amount/currency và profile |
| BR-04 | Cùng actor/key/body chuẩn hóa trả cùng execution; khác body trả conflict |
| BR-05 | Persist execution/snapshot/correlation/send intent trước I/O; claim chống hai worker |
| BR-06 | Không tự replay giao dịch gốc sau mất HTTP/TCP/restart; resolve chỉ đọc |
| BR-07 | Chỉ kết luận từ response hợp lệ, match đúng và mapping được chốt; RC không biết → UNKNOWN/review |
| BR-08 | Timeout local khác response từ NAPAS báo Issuer timeout; giữ cả delivery và business |
| BR-09 | Reversal có execution/trace riêng, dùng dữ liệu gốc, giữ kết quả gốc |
| BR-10 | Không lấy số dư từ lịch sử ACQ; không coi dữ liệu thiếu/hỏng là số dư 0 |
| BR-11 | Cash financial approval độc lập với dispense; không tự trả khi approved đến muộn |
| BR-12 | Duplicate không lặp tác dụng; conflict/unmatched giữ evidence và review |
| BR-13 | Phiên bản config/snapshot bất biến; config mới chỉ cho execution mới |
| BR-14 | Không lưu full track, PIN/PIN block/key trong log/DB/API công khai |
| BR-15 | Reversal tự động chỉ chạy theo policy đã xác minh trách nhiệm; chưa có policy thì yêu cầu UNKNOWN/review, chưa đạt nghiệm thu tình huống đó |

## 3. UC-01 Retail Purchase POS

Mục tiêu: thử mua hàng thẻ từ tại POS qua Issuer. Actor: người demo có quyền; terminal POS/merchant active, thẻ test được cấp và session sẵn sàng.

Đầu vào: terminalId, cardRef, amount, currency và request key; account type nếu profile hỗ trợ. MID/MCC suy từ cấu hình terminal/merchant, không để người dùng tự sửa DE. Track/expiry/PAN wire lấy từ nguồn test.

Luồng: chọn POS → chọn thẻ → nhập tiền → xem lại → xác nhận → ACQ validation/persist/encode → NAPAS routing → WAY4 xử lý → NAPAS chuyển response → ACQ match/validate/map → Web hiển thị. Lưu execution, config, timestamps, request/response đã lọc và result.

Ngoại lệ: amount sai/terminal sai → chặn trước gửi; connect/encode lỗi chắc chắn chưa gửi → FAILED_NOT_SENT; write không chắc/timeout → UNKNOWN; response từ chối → DECLINED theo RC profile; late/conflict theo BR-12. Không tự thay UNKNOWN bằng DECLINED.

Đầu ra: executionId, delivery/business, RC/ý nghĩa theo profile, authorization reference khi có, trace đã lọc. Nghiệm thu theo RT-01…RT-04 và bộ kiểm thử chung.

## 4. UC-02 Cash Withdrawal ATM

Tiền điều kiện giống Retail nhưng terminal ATM; PIN/security phải đáp ứng profile hoặc ngoại lệ lab được duyệt. Không gắn ATM vào merchant bán lẻ giả chỉ để đủ schema.

Đầu vào: ATM, cardRef, amount/currency, account type và thông tin xác thực theo quyết định Q-04. Luồng gửi/nhận chung như UC-01. Khi APPROVED đúng hạn, UI hiển thị “Được chấp thuận; chưa mô phỏng trả tiền”.

Bước thiết bị riêng: người demo chọn FULL_DISPENSED hoặc NOT_DISPENSED; ghi actor/time nguyên tử. Chỉ cho phép khi gốc được duyệt đúng hạn, chưa review/reversal và chưa ghi kết quả khác. Cùng kết quả lặp là idempotent; kết quả khác báo conflict. Partial dispense ngoài phạm vi đề xuất.

NOT_DISPENSED tạo điều kiện xử lý reversal theo policy; FULL_DISPENSED chặn lý do không trả tiền. Approved muộn không tự mở dispense. Nghiệm thu CW-01…CW-05.

## 5. UC-03 Balance Inquiry POS/ATM

Đầu vào: terminal có capability, cardRef/account type, currency theo profile; không có amount người dùng. DB amount NULL; DE4 wire zero theo S2. Quy tắc PIN khác nhau theo terminal/profile.

Luồng chung; nếu response thành công thì đọc DE54, xác thực từng block. Hiển thị available/ledger, dấu, currency, thời điểm response. Nếu approved nhưng dữ liệu không đọc được: giữ kết quả tài chính và báo chất lượng dữ liệu INVALID/NOT_PRESENT/OVERFLOW. Nếu response từ chối/unknown, không hiển thị zero-fill như số dư thật.

S2 tr.50–51 định nghĩa block gồm account type(2), amount type(2), currency(3), C/D(1), amount(12, hai số thập phân). Parser theo loại amount, kiểm tra số lượng/độ dài theo profile; trường hợp có hơn hai block cần thống nhất vì độ dài khai báo và mô tả chưa đồng nhất. Không tự đoán từ vị trí hoặc bỏ currency/sign. Nghiệm thu BI-01…BI-05.

## 6. UC-04 Mini Statement ATM

Đầu vào: ATM, cardRef/account type; không nhập amount. DB amount NULL; DE4 zero. Xác thực theo Q-04; không tự thêm POS Mini vì yêu cầu nguồn đang mô tả ATM.

Sau response thành công, parse DE48 và hiển thị tối đa 10 giao dịch gần nhất từ Issuer, không lấy từ bảng lịch sử ACQ. Mỗi mục: ngày, loại/description, debit-credit, amount, balance sau giao dịch hoặc overflow. Trailer có available balance riêng. Cho preview/in trình duyệt theo đề xuất UI.

Theo S2 tr.44–45, mỗi dòng giao dịch dài 38 byte: YYMMDD(6), space(1), description(3), C/D(1), space(1), amount(12), space(1), balance(12), CR(1). Trailer 37 byte: 20 space + available balance 16 + ký tự kết thúc; bảng ghi tên là CR nhưng giá trị là `;`, cần vector xác nhận Q-07. Không áp layout DE48 của ITFT/Ecom cho Mini.

Quy tắc đề xuất: DE48 sai cấu trúc/thiếu bắt buộc → data INVALID, giữ RC/business và không in bảng dữ liệu hợp lệ giả. Không tự cắt hơn 10 mục rồi báo bình thường. Balance overflow `E00000000000` giữ overflow, không ép thành số; điều kiện 0 dòng hợp lệ cần vector từ Issuer, phân biệt với DE48 vắng/hỏng. Nghiệm thu MS-01…MS-05.

## 7. UC-05 Reversal

Mục tiêu: khắc phục giao dịch gốc theo trách nhiệm được chốt. Reversal không phải refund tùy ý. Input thủ công: originalExecutionId, reason, key. Tự động: event/trigger được policy cho phép, có system actor. Amount/card/terminal/currency/môi trường lấy từ gốc.

Luồng: truy eligibility có lý do → xác nhận thủ công nếu áp dụng → khóa gốc → kiểm tra policy/child tồn tại → lưu child và link nguyên tử → dựng 0420 từ original context → NAPAS xử lý/ACK và chuyển Issuer → ACQ nhận 0430 → giữ kết quả child riêng. Response 0430/00 chỉ ACK theo cơ chế được xác nhận, không tự khẳng định đã cập nhật số dư tại Issuer.

| Tình huống | Nguồn/quyết định |
|---|---|
| Chắc chắn chưa gửi | Không gửi reversal; không có tác động cần đảo |
| Cash approved nhưng không trả tiền | Thiết kế reversal; trigger thủ công/tự động và policy cần thống nhất |
| Retail approved nhưng thiết bị không hoàn tất | Cần policy/reason cụ thể; không cho hoàn tùy ý |
| ACQ local timeout | S1 tr.31 mô tả ACQ khởi tạo reversal; cần thiết kế tự động theo profile đã xác minh |
| NAPAS trả Issuer timeout | S1 tr.30–32: NAPAS xử lý reversal, ACQ không phát thêm |
| Timeout trong write/restart không rõ đã gửi | Giữ UNKNOWN, xét policy; không tự suy thành chắc chắn chưa gửi |
| Reversal timeout | UNKNOWN; retry/repeat theo policy giao thức, không tạo child mới chỉ vì timeout |
| Late original trong khi đã đảo | Giữ cả hai bằng chứng; không tự hủy reversal hoặc ghi tiền đã trả |

Giới hạn toàn phần, không sửa gốc. Cửa sổ eligibility, loại gốc có thể reversal (gồm Balance/Mini hay không), RC và retransmission là Q-05/Q-08; chưa mặc định 24 giờ hoặc approved-only. Một policy phải ghi business type, trigger, evidence, deadline, max attempts/repeat MTI, ACK semantics và người chịu trách nhiệm.

DE90 n42: MTI gốc(4) + STAN gốc(6) + DE7 gốc(10) + DE32 gốc(11, zero-left) + DE33 gốc(11, quy tắc theo S2). DE7/11 của reversal là mới; RRN gốc giữ theo bảng. DE15 request không có ở cột ACQ trong bảng tr.79/87, không tự thêm ngày fixture; chú thích nguồn DE15/38 cần xác nhận. DE63 dùng TRN gốc khi có/theo profile. MAC DE128 là bắt buộc trong bảng reversal. Nghiệm thu RV-01…RV-07.

## 8. Bảng truy xuất profile bản tin

| Nghiệp vụ | MTI request/response | DE3 tổng quát | DE4 | DE nhận quan trọng | Nguồn |
|---|---|---|---|---|---|
| Retail POS | 0200/0210 | 00xx00 | Amount | DE39,38 khi có,63 | S1 tr.19; S2 tr.83–86 |
| Cash ATM | 0200/0210 | 01xx00 | Amount | DE39,38,54 theo bảng,63 | S2 tr.67–70 |
| Balance ATM/POS | 0200/0210 | 30xx00 | Zero | DE39/54/63 | S2 tr.65–67,81–83 |
| Mini ATM | 0200/0210 | S1:35xx00; S2 tr.17:35xxxx | Zero | DE39/48/63;54 tùy chọn | S1 tr.14–15; S2 tr.71–73 |
| Reversal | 0420/0430 | Theo gốc | Theo gốc | DE39/63 theo profile | S2 tr.78–80,87–88 |
| Sign-on/off, echo | 0800/0810 | Không dùng như giao dịch tài chính | Theo bảng network | DE70=001/002/301 | S2 tr.18–19,60 |

`xx` là account type theo S2; không mặc định mọi giao dịch đều tài khoản 00. Mini cần chốt sáu chữ số cuối cùng từ vector để giải quyết cách viết 35xxxx/35xx00. Không đặt DE22=022 cho mọi thẻ từ: hai số đầu mô tả entry mode, số cuối capability PIN; đối chiếu S2 tr.36–37 và terminal thực tế mô phỏng.

Đầu vào thông thường cần xét DE2/3/4/7/11/12/13/14/18/22/25/32/35/37/41/42/43/49; không phải tất cả đều bắt buộc cho mọi chiều. ATM Cash/Balance/Mini có DE52 bắt buộc theo bảng; Reversal có DE128 bắt buộc. Bitmap phụ do trường >64 quyết định theo profile, không dựng một bitmap cố định dùng chung.

### Hợp đồng profile phải hoàn thành trước encode production-target

Mỗi profile có version và bảng một dòng cho từng DE: hướng ACQ→NAPAS hoặc NAPAS→ACQ; MTI; M/C/O/E; type; byte length/max; length-prefix; padding; source; condition; echo; masking; validation; mục/trang nguồn; ngoại lệ đã duyệt. Phải có đủ năm bộ request/response và network message nếu dùng.

Bảng trong bản 0.1 là truy xuất nguồn, chưa thay thế bảng wire chi tiết đã ký nhận. Cổng Q-03/04/06/07 chặn chốt bảng cuối, không cho builder tự chọn framing hoặc bỏ DE bắt buộc. Khi WAY4 dialect khác, NAPAS ghi riêng mapping NAPAS↔WAY4; không bắt ACQ encode trực tiếp dialect WAY4 nếu hợp đồng ACQ không yêu cầu.

## 9. RC, bảo mật và dữ liệu test

RC00 thường là successful/ACK theo message; RC05 decline khi mapping dịch vụ xác nhận. RC68/91 cần phân loại theo S5 và policy: không gọi 91 là local timeout; không gộp response nhận được với deadline không có response. Mã chưa chốt giữ UNKNOWN, không dùng “khác 00 đều decline”.

Danh mục test phải có alias, BIN/IIN routing, account type/currency, terminal acceptor details, capabilities và expected outcome được Issuer xác nhận; PAN/track/PIN/keys trao đổi bằng kênh được cấp. Chỉ lưu masked refs trong tài liệu. Không tự phát minh thẻ để gọi WAY4 rồi coi routing thất bại là lỗi nghiệp vụ ACQ.

PIN trên UI nếu cần chỉ giữ trong bộ nhớ ngắn hạn, không log/persist; phải chốt cơ chế tạo PIN block đúng format/key domain. TPK/ZPK/HSM không được thay bằng chuỗi zero hoặc thuật toán tự chọn. Nếu ngoại lệ NO_PIN/NO_MAC được người quản lý chấp thuận, profile phải đặt tên lab riêng và chỉ các test được phép mới chạy; test tương thích bảo mật ghi BLOCKED.

## 10. Phản hồi, timeout và lỗi chung

Matching dùng S2 §5 làm baseline, bổ sung expected MTI/profile/echo; kiểm tra an toàn trước cập nhật. Không gửi lại 0200 để “tra trạng thái”. NAPAS phải ghi rõ nơi sinh RC/ACK (NAPAS hay Issuer), tránh ACQ diễn giải ACK của switch thành kết quả Issuer.

HTTP timeout không kết luận TCP chưa gửi. TCP write thành công không chứng minh Issuer đã xử lý. DB lỗi sau gửi không được đổi thành FAILED_NOT_SENT. Reconnect khôi phục phiên/network management; recovery tra execution/correlation đã lưu, không tự replay gốc. Late/unmatched/conflict có message evidence và dấu mốc nhận, không bị xóa để làm báo cáo đẹp.

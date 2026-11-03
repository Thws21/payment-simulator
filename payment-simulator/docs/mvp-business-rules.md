# Quy tắc bốn nghiệp vụ MVP

Cập nhật: 30/10/2026. Phân biệt **quy định trong đặc tả NAPAS**, **quyết định của lab** và **điều kiện tích hợp còn thiếu**.
Đây là hợp đồng nghiệp vụ. Cập nhật triển khai: Cash/Balance/Reversal đã có [profile JSON mock riêng](mvp-mock-business-flows.md), API/UI và kiểm thử; profile wire NAPAS của ba nghiệp vụ vẫn chưa triển khai.

## 1. Nguồn và phạm vi đã chốt

| Mã | Nguồn gốc | Mục/trang sử dụng |
|---|---|---|
| S1 | [NAPAS Part I V1.0, 20/03/2017](<../../NAPAS SPECIFICATION/Tieng Anh/Techspec NAPAS-Part I-Transaction Processing_V1.0_20032017_English.pdf>) | §4.1.1.1.1–2, tr.12–14; §4.1.1.2.1–2, tr.18–19; §4.1.2, tr.22–24; §4.1.3.7–8, tr.30–32; §8–9, tr.89–90 |
| S2 | [NAPAS Part II V1.0, 24/07/2017](<../../NAPAS SPECIFICATION/Tieng Anh/Techspec NAPAS-Part II-Message Format_v1.0_24072017_english.pdf>) | §6.2.4–5, tr.28–31; §6.2.18, tr.36–37; §6.2.36, tr.50–51; §6.2.42, tr.60–61; §7.2.1.1–2, tr.65–70; §7.2.1.6, tr.78–80; §7.2.2.1–3, tr.81–88 |
| S5 | [NAPAS Part V V1.0, 20/03/2017](<../../NAPAS SPECIFICATION/Tieng Anh/Techspec NAPAS-Part V-Annex_V1.0_20032017_English.pdf>) | §4, tr.9–16: mã phản hồi và bảng theo dịch vụ |

Đã đọc lại các trang liên quan từ PDF gốc, gồm bảng ATM Balance (tr.65–67) và POS Reversal (tr.87–88), không dùng bảng ATM Reversal thay thế một cách ngầm định. Số trang là số trang PDF/in trên tài liệu.

Quyết định MVP: một instance ACQ, VND, dữ liệu giả; Retail trước, rồi Reversal thủ công, Balance, Cash. POS/Mobile là kênh dùng chung API. Cash dùng ATM; Balance phân biệt POS/ATM. Không gồm Void/Refund riêng, partial reversal, QR/IBFT/NFC, file đối soát hoặc mobile native.

## 2. Hợp đồng nghiệp vụ và quyền

| Nghiệp vụ | Đầu vào/điều kiện | Kết quả và giới hạn |
|---|---|---|
| Retail | Nguồn thẻ thử hợp lệ; POS và merchant active; số tiền VND nguyên, dương; người dùng xác nhận | APPROVED / DECLINED / UNKNOWN; không tự trừ số dư tại ACQ |
| Balance | Nguồn thử, terminal có capability phù hợp; không có ô nhập số tiền; loại tài khoản nếu profile hỗ trợ | Kết quả nghiệp vụ tách chất lượng dữ liệu số dư; lưu loại số dư, currency, dấu, thời điểm nhận |
| Cash | ATM active; nguồn và số tiền hợp lệ; không bắt ATM thuộc merchant bán lẻ | APPROVED chỉ xác nhận tài chính; kết quả thiết bị là NOT_ATTEMPTED / FULL_DISPENSED / NOT_DISPENSED |
| Reversal | originalExecutionId + reason + Idempotency-Key; lấy nguồn, số tiền và môi trường từ giao dịch gốc | Execution riêng; ACKNOWLEDGED / REJECTED / UNKNOWN; không ghi đè kết quả gốc, không tuyên bố đã hoàn tiền |

- TESTER chỉ xem/thao tác giao dịch của mình; ADMIN đọc theo quyền backend. Quyền cấu hình và review dành cho ADMIN khi được triển khai.
- Mỗi ý định gửi có một khóa theo user. Cùng khóa/cùng dữ liệu trả execution cũ; khác dữ liệu trả 409. Kiểm tra lần cũ trước trạng thái danh mục hiện tại.
- Lưu execution, snapshot và sự kiện ACCEPTED nguyên tử trước I/O; kiểm tra lại dữ liệu active trước gửi.
- Snapshot và phiên bản cấu hình bất biến; thay binding chỉ tác động lần mới. Che PAN/account, không đưa PIN/track/keys vào API/log/storage công khai.
- Resolve chỉ đọc; 404 không chứng minh chưa tiếp nhận. Close-submission khép khóa chưa dùng hoặc trả execution đã có, không hủy giao dịch.

## 3. Mapping bản tin theo NAPAS

### MTI, processing code và entry mode

| Nghiệp vụ | Request → response | DE3 | Căn cứ |
|---|---|---|---|
| Retail POS | 0200 → 0210 | 00xx00 | S1 tr.19; S2 §7.2.2.2 tr.83–86 |
| Cash ATM | 0200 → 0210 | 01xx00 | S1 tr.12–13; S2 §7.2.1.2 tr.67–70 |
| Balance ATM | 0200 → 0210 | 30xx00 | S1 tr.13–14; S2 §7.2.1.1 tr.65–67 |
| Balance POS | 0200 → 0210 | 30xx00 | S1 tr.18; S2 §7.2.2.1 tr.81–83 |
| Reversal | 0420 → 0430 | Giữ DE3 bản tin gốc | S1 tr.22–24; S2 tr.78–80 (ATM), 87–88 (POS) |

`xx` là loại tài khoản nguồn: 00 mặc định, 10 savings, 20 current (S2 tr.30). Retail lab hiện chỉ 000000; không tự mở các nhánh tài khoản khác. Bảng reversal in 420/430 nhưng MTI n4 trên wire là 0420/0430.

DE22 theo S2 tr.36–37: hai số đầu mô tả cách thu PAN, số cuối mô tả khả năng nhập PIN của terminal. Lab hiện dùng 022 (thẻ từ, terminal không có khả năng nhập PIN). Không suy DE22 từ route POS/Mobile hoặc từ lựa chọn NO_PIN. Cash/ATM cần profile có PIN phù hợp, không tái sử dụng 022 mặc định của Retail lab.

### Các DE bắt buộc, tùy chọn và có điều kiện

Bảng sau chỉ có hai hướng **ACQ→SW request / SW→ACQ response**; không lẫn các trường do SW tạo khi gửi ISS.
`M`: bắt buộc; `E`: bắt buộc, bằng giá trị request (được ISS echo và SW chuyển tiếp); `C`: có điều kiện; `O`: tùy chọn; `-`: không có. Các trường C/O trong response do SW chuyển tiếp từ ISS. Điều kiện chi tiết và định dạng Retail xem [ma trận Retail](retail-message-mapping.md).

| DE | Retail POS | Cash ATM | Balance ATM | Balance POS | Nguồn S2 |
|---|---|---|---|---|---|
| Bitmap chính/phụ | M / M | M / M | M / M | M / M | 65,67,81,83 |
| 2 PAN | M / E | M / E | M / E | M / E | 65,67,81,83 |
| 3 Processing code | M / E | M / E | M / E | M / E | 65,68,81,84 |
| 4 Amount | M / E | M / E | M / E (zero) | M / E (zero) | 65,68,81,84 |
| 5 Settlement amount | - / M | - / M | - / - | - / - | 68,84 |
| 6 Billing amount | - / O | - / O | - / - | - / - | 68,84 |
| 7 Transmission time | M / E | M / E | M / E | M / E | 65,68,81,84 |
| 9 Settlement rate | - / M | - / M | - / - | - / - | 68,84 |
| 10 Billing rate | - / O | - / O | - / - | - / - | 68,84 |
| 11 STAN | M / E | M / E | M / E | M / E | 65,68,81,84 |
| 12 Local time | M / E | M / E | M / E | M / E | 65,68,81,84 |
| 13 Local date | M / E | M / E | M / E | M / E | 65,68,81,84 |
| 14 Expiry | O / - | O / - | O / - | O / - | 65,68,81,84 |
| 15 Settlement date | - / M | - / M | - / M | - / M | 65,68,81,84 |
| 18 MCC | M / E | M / E | M / E | M / E | 65,68,81,84 |
| 19 ACQ country | C / C | C / C | C / C | C / C | 65,69,81,85 |
| 22 Entry mode | M / - | M / - | M / - | M / - | 65,69,81,85 |
| 23 Card sequence | C / C | C / C | C / C | C / C | 65,69,81,85 |
| 25 POS condition | M / - | M / - | M / - | M / - | 66,69,82,85 |
| 32 ACQ ID | M / E | M / E | M / E | M / E | 66,69,82,85 |
| 35 Track 2 | C / - | M / - | M / - | C / - | 66,69,82,85 |
| 36 Track 3 | O / - | O / - | O / - | O / - | 66,69,82,85 |
| 37 RRN | M / E | M / E | M / E | M / E | 66,69,82,85 |
| 38 Authorization | - / C | - / C | - / C | - / C | 66,69,82,85 |
| 39 Response code | - / M | - / M | - / M | - / M | 66,69,82,85 |
| 41 TID | M / E | M / E | M / E | M / E | 66,69,82,85 |
| 42 MID | M / - | M / - | M / - | M / - | 66,69,82,85 |
| 43 Name/location | M / - | M / - | M / - | M / - | 66,69,82,86 |
| 45 Track 1 | O / - | O / - | O / - | O / - | 66,70,82,86 |
| 49 Currency | M / E | M / E | M / E | M / E | 66,70,82,86 |
| 50 Settlement currency | - / M | - / M | - / - | - / - | 70,86 |
| 51 Billing currency | - / O | - / O | - / - | - / - | 70,86 |
| 52 PIN data | C / - | M / - | M / - | C / - | 66,70,82,86 |
| 54 Additional amounts | - / O | - / M | - / M | - / M | 67,70,83,86 |
| 55 Chip | C / O | C / O | C / O | C / O | 67,70,83,86 |
| 60 Private | C / C+ | C / C+ | C / C+ | C / C+ | 67,70,83,86 |
| 63 TRN | - / M | - / M | - / M | - / M | 67,70,83,86 |
| 102 Account | - / M | - / O | - / O | - / M | 67,70,83,86 |
| 128 MAC | O / O | O / O | O / O | O / O | 67,70,83,86 |

DE19 có khi CBFT; DE23/55 khi chip; DE38 khi thành công; DE60 theo UPI chip. Hướng response của DE19/23 phải bằng giá trị gốc nếu có. Không tự thêm trường settlement vào Balance vì Retail có các trường đó.

### Nguồn dữ liệu và quy tắc đóng gói

- DE2/14/35 từ nguồn thẻ thử đã chuẩn bị; clear PAN/track chỉ cấp cho adapter protocol. Không lấy PAN đã che làm dữ liệu wire.
- DE4: Retail/Cash VND nguyên trong DB, lên wire nhân 100, n12; Balance là 12 số 0, không phải người dùng yêu cầu giao dịch 0 đồng (S2 tr.31,65,81).
- DE7/11/12/13/37 do backend sinh: DE7 UTC, DE12/13 GMT+7, STAN không trùng theo phạm vi profile; RRN theo ngày/giờ/STAN. Giữ cùng instant và lưu correlation bền vững.
- DE18/22/25/32/43 từ profile có phiên bản; DE41/42 từ định danh wire của terminal/merchant đã chụp. ATM cần cấu hình acceptor riêng, không giả lập quan hệ merchant bán lẻ.
- DE5/9/15/50/63 và dữ liệu DE54/102 do phía trả lời cung cấp theo ma trận; ACQ không tự sinh số dư. DE6/10/51 có quan hệ khi có billing khác currency.
- DE52/128 phải do provider bảo mật tạo/kiểm tra nếu profile yêu cầu. Không điền zero để giả vờ có PIN/MAC hợp lệ.
- Dùng framing/bitmap/LLVAR/LLLVAR của codec hiện có; chốt vector cụ thể trước khi bật từng profile. Không suy tương thích ngoài từ khả năng encode 49 DE.

### Reversal: nguồn dữ liệu riêng

Nguồn: S2 tr.78–80 và 87–88. Hai bảng cùng cấu trúc chính; giữ profile ATM/POS riêng vì chú thích nguồn DE38 không thống nhất.

| Nhóm DE | 0420 ACQ→SW | 0430 SW→ACQ | Nguồn giá trị |
|---|---|---|---|
| 2,3,4,12,13,18,32,37,41,49 | ME | ME | Request gốc 0200 |
| 42,43 | ME | - | Request gốc 0200 |
| 7,11 | M | ME | Thời điểm truyền và STAN mới của reversal; RRN vẫn của gốc |
| 19,23 | CE | CE | Gốc, nếu có điều kiện tương ứng |
| 5,6,9,10,38,50,51,63 | O | O | Response gốc nếu đã có và profile cho phép |
| 15 | - | ME | SW cung cấp theo quy tắc settlement; chú thích nguồn trong bảng cần xác nhận |
| 39 | - | M | Mã trả lời reversal |
| 55 | C | Chuyển tiếp nếu có | Profile chip |
| 60 | C | C+ | Profile riêng |
| 90 | M | - | Tham chiếu gốc |
| 128 | M | M | MAC, bắt buộc theo cả hai bảng |

DE90 n42 = MTI gốc(4) + STAN gốc(6) + DE7 gốc(10) + DE32 gốc(11, thêm zero bên trái) + DE33 gốc(11, điền zero theo S2 §6.2.42 tr.60–61). Không lấy STAN mới của reversal thay STAN gốc trong DE90.

DE38: bảng ATM ghi nguồn 0210 (tr.79), bảng POS ghi 0200 (tr.88) dù Purchase không có DE38 ở request. **Không tự sửa nguồn thành chuẩn mới**: profile tích hợp phải xác nhận; lab có thể bỏ DE38 vì O. Tương tự DE15 được ghi lấy từ 0200 trong bảng reversal trong khi ma trận gốc không cho ACQ gửi DE15; cần xác nhận nguồn settlement response/binding trước tích hợp.

## 4. Kết quả, timeout, số dư và trả tiền

| Tình huống | Quy tắc MVP/lab |
|---|---|
| Retail RC 00 / 05 | APPROVED / DECLINED khi phản hồi hợp lệ và ghép đúng; đây là hai mã hiện đã ánh xạ |
| RC 91 | Hiện lab giữ UNKNOWN + review; S5 tr.13 mô tả ISS chưa sẵn sàng, action Decline. Không gọi RC91 là mã timeout và không âm thầm thay mapping hiện có trong đợt này |
| RC 68 | S5 tr.12: timeout phía ISS. Khi triển khai profile mới, giữ bằng chứng response đã nhận, UNKNOWN + review theo chính sách thận trọng của MVP; không gộp với timeout local |
| Mã khác/chưa có mapping | UNKNOWN + review, không tự coi mọi mã khác 00 là từ chối trong code lab |
| Mất phản hồi tại ACQ | TIMED_OUT/UNKNOWN; không phát lại request gốc |
| Phản hồi đến muộn | Kiểm tra correlation và echo trước khi áp dụng; giữ timedOutAt và thời điểm nhận muộn |
| Duplicate/conflict | Lưu bằng chứng append-only; trùng không lặp tác dụng; mâu thuẫn giữ kết quả trước và yêu cầu review |
| RC00 của 0430 | ACKNOWLEDGED, không phải xác nhận đã hoàn tiền (S1 tr.22–24) |
| Cash trả tiền | Chỉ cho ghi khi APPROVED đúng hạn, chưa có timeout/review/reversal; ghi một kết quả nguyên tử. Lặp cùng kết quả trả lần cũ, khác kết quả trả 409 |

**Balance:** DE54 gồm hai block 20 byte: accountType(2), amountType(2), currency(3), C/D(1), amount(12, hai số thập phân). Block đầu available (02), block sau ledger (01); phải kiểm tra currency/sign và độ dài. S2 tr.50–51 mô tả tối đa hai balance, trong khi bảng nghiệp vụ cho độ dài tối đa 120: MVP chỉ nhận hai block theo định nghĩa, không suy hỗ trợ sáu block. `E00000000000` là overflow, không đổi thành một số dư cụ thể. DE54 zero-fill khi lỗi không phải số dư bằng 0. RC00 nhưng thiếu/hỏng DE54: giữ kết quả tài chính và hiển thị “Không đọc được số dư”. Số dư thật bằng 0 chỉ hợp lệ khi block đủ cấu trúc và kết quả thành công.

**Trách nhiệm reversal:** S1 tr.31 yêu cầu ACQ phát reversal khi ACQ timeout; tr.32 quy định khi đã nhận response timeout từ NAPAS thì ACQ không phát thêm reversal vì NAPAS xử lý. Lab hiện chưa thực hiện nghĩa vụ này: không bật auto reversal. Trước tích hợp phải xác nhận ai phát reversal tại giao diện ACQ–WAY4 và ánh xạ chính xác loại timeout.

**Eligibility thủ công cho MVP:** quyền trên giao dịch gốc; cùng môi trường/connector; đủ tham chiếu gốc và policy version; chưa có reversal hoạt động/đã ACK; chỉ toàn phần và trong cửa sổ policy. FAILED_NOT_SENT bị chặn. SENT_UNKNOWN/TIMED_OUT cần review và policy cho phép rõ. Cash FULL_DISPENSED chặn lý do “không trả tiền”; Balance không mặc định loại khỏi reversal vì S1 tr.22 liệt kê cả ATM/POS Balance. Reversal chưa rõ kết quả không tự cho thử lại. Quyết định tạo reversal và liên kết gốc phải có khóa/ràng buộc nguyên tử độc lập với idempotency key.

## 5. Những điều đã chốt và cổng chặn triển khai

| Phạm vi | Quyết định |
|---|---|
| Retail lab hiện tại | Giữ VND/thẻ từ fixture/NO_PIN, DE22=022, RC00/05 và fallback UNKNOWN; không đổi API hoặc profile trong đợt tài liệu/refactor |
| Profile Balance/Cash/Reversal mới | Chỉ bật sau khi có handler, validation, quyền, mock/vector, thành công/lỗi và UI tương ứng |
| PIN/MAC | Cash/ATM Balance có DE52=M; Reversal có DE128=M. Chưa có provider nên chưa được công bố hỗ trợ profile NAPAS tương ứng |
| Thử nghiệp vụ bằng MOCK_JSON | Được phát triển theo chính sách mock được ghi tên/version riêng; không gọi là profile NAPAS NO_PIN của Cash/Reversal |
| Tích hợp ngoài | Chặn đến khi có endpoint/framing, ID/capability, vector, bảo mật, mapping RC và policy reversal được môi trường đích xác nhận |

Điểm cần xác nhận ngoài dự án: chú thích DE32 (“ID of ISS” ở một số bảng trái tên trường ACQ); nguồn DE15/38 của reversal; khả năng/PIN thực tế của terminal; giá trị tài khoản nguồn DE54 có lỗi trình bày trong PDF (trường n2 nhưng dòng Savings in “0”); ngày settlement, cửa sổ reversal, timeout và nghĩa của ACK tại WAY4. Không dùng các điểm chưa xác nhận để dựng bản tin tài chính ngoài lab.

## 6. Ma trận nghiệm thu cho các bước triển khai sau

- Bốn nghiệp vụ: dữ liệu sai/terminal khóa không phát bản tin; cùng khóa đồng thời chỉ một execution; sai echo/correlation không áp dụng response.
- Retail: 00/05/91, timeout, late, duplicate/conflict, reconnect/restart không gửi lại.
- Balance: ATM/POS đúng ma trận; không nhập amount; DE4 zero; hai loại số dư, C/D, zero hợp lệ, zero-fill lỗi, thiếu/hỏng currency/DE54 và overflow.
- Cash: đúng ATM; PIN provider thiếu thì chặn profile NAPAS; approved không tự coi là đã trả; hai thao tác trả tiền đồng thời không tạo hai kết quả; late approved không tự mở trả tiền.
- Reversal: đúng dữ liệu gốc/DE90, STAN mới/RRN gốc; MAC thiếu thì chặn; hai khóa khác nhau cùng gốc chỉ một reversal; ACK không đổi kết quả gốc; response gốc muộn không xóa reversal; timeout không tự phát lại.

Liên quan: [use case](use-cases.md), [trạng thái](transaction-states.md), [roadmap](project-roadmap.md). Kết quả triển khai/test JSON mock ở [báo cáo nghiệp vụ](mvp-mock-business-flows.md); yêu cầu wire/PIN/MAC/tích hợp vẫn còn mở.

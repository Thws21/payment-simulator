# Đặc tả use case — Công cụ giả lập giao dịch ACQ
Phiên bản: 0.1 — 07/10/2026
Trạng thái: Hợp đồng MVP/lab đã rà soát ngày 30/10/2026 theo [quy tắc bốn nghiệp vụ](mvp-business-rules.md); [Cash/Balance/Reversal đã triển khai qua JSON mock](mvp-mock-business-flows.md). Chưa phải hợp đồng giao tiếp ACQ–WAY4.

## 1. Phạm vi và cách đọc
MVP gồm Retail (mua hàng POS), Cash (rút tiền ATM mô phỏng), Balance Inquiry (vấn tin ATM/POS), Reversal toàn phần liên kết giao dịch gốc. Nhập tay, quản lý hồ sơ/terminal, lịch sử, truy vết và chạy từng ca kiểm thử.
Ngoài MVP: chuyển khoản, NFC, VietQR, batch, reversal một phần, sổ cái, trả tiền ATM một phần, xử lý thẻ thật, import/export đối soát.

- Yêu cầu đã chốt: môi trường mô phỏng; xác nhận trước khi gửi; chống trùng tại backend; timeout không tự coi là từ chối; không tự phát lại giao dịch tài chính.
- Thiết kế MVP: mã trạng thái và quy tắc ứng dụng dùng cùng [hợp đồng ngày 30/10](mvp-business-rules.md); thiết kế không đồng nghĩa đã có implementation.
- Chờ xác nhận: quy tắc cụ thể ACQ–WAY4, quyền phát sinh reversal, mã phản hồi, điều kiện/giới hạn reversal, PIN/MAC và ghép phản hồi.
- Retail = Purchase POS; Cash = Cash Withdrawal ATM là cách hiểu làm việc, cần đối chiếu tên transaction type WAY4.
- Bản tin NAPAS không mặc định là bản tin ACQ–WAY4.
- Mobile/web dùng chung API nghiệp vụ; không chứa bộ đóng gói ISO 8583.

## 2. Tác nhân
| Tác nhân | Trách nhiệm |
|---|---|
| Người kiểm thử | Chọn dữ liệu, xác nhận giao dịch, mô phỏng kết quả trả tiền, yêu cầu reversal, xem và đánh giá kết quả |
| Quản trị viên | Quản lý hồ sơ, merchant, terminal, cấu hình và quyền truy cập |
| Backend ACQ | Kiểm tra, chống trùng, lưu bền vững, gửi/nhận, ghép phản hồi, timeout, truy vết |
| WAY4 đào tạo | Hệ thống đích cần kiểm thử, kết nối giả lập NAPAS của thành viên khác |
| Bộ kết nối mock | Sinh kết quả phục vụ phát triển; không chứng minh tích hợp WAY4 |
Backend và mock là thành phần hệ thống, không phải người dùng độc lập.

## 3. Quy tắc dùng chung
BR-01: Luôn hiển thị “Môi trường mô phỏng — không chuyển tiền thật”.
BR-02: Không gửi khi mới chọn hồ sơ, nhập dữ liệu, mở lại app hoặc tải lại trang. Gửi giao dịch gốc chỉ sau xác nhận.
BR-03: Một ý định gửi có một khóa chống trùng. Backend ràng buộc duy nhất theo người yêu cầu và khóa; lưu dấu vân tay dữ liệu chuẩn hóa.
BR-04: Cùng khóa/cùng dữ liệu trả cùng executionId; cùng khóa/khác dữ liệu báo xung đột, không gửi. Kiểm tra trùng trước khi kiểm tra trạng thái cấu hình hiện tại để vẫn đọc lại được lần cũ.
BR-05: Kiểm tra quyền truy cập ở backend. Chỉ dùng hồ sơ, cấu hình và terminal trong môi trường được phép.
BR-06: Retail yêu cầu POS thuộc merchant đang hoạt động; Cash yêu cầu ATM đang hoạt động; Balance hỗ trợ loại terminal đã được cấu hình. Kiểm tra lại trước khi bắt đầu gửi. Vô hiệu hóa sau khi gửi không hủy lần đang chạy.
BR-07: Số tiền Retail/Cash lớn hơn 0, đúng độ chính xác tiền tệ và giới hạn cấu hình. Không dùng floating point. Balance không cho nhập số tiền.
BR-08: Lưu snapshot dữ liệu nghiệp vụ/cấu hình có phiên bản; không snapshot khóa bí mật, PIN hoặc PIN block vào lịch sử/log. Che dữ liệu thẻ và loại bỏ dữ liệu xác thực nhạy cảm khỏi bản tin lưu.
BR-09: ACQ không tự cộng/trừ số dư. Số dư nhận được là dữ liệu của lần phản hồi, không phải số dư cập nhật liên tục.
BR-10: Phân biệt không nhận phản hồi tại ACQ với nhận phản hồi báo timeout từ phía đối tác. Cả hai có thể chưa xác định kết quả, nhưng cách xử lý reversal có thể khác.
BR-11: Không tự gửi lại giao dịch gốc sau timeout hoặc khi không rõ đã gửi chưa. Khôi phục tiến trình không được tự phát lại.
BR-12: Reversal là lần thực thi riêng; giữ kết quả gốc, sự kiện timeout và mọi phản hồi. Không diễn giải xác nhận reversal thành bằng chứng hoàn tiền.
BR-13: Reversal dùng dữ liệu gốc; không cho sửa nguồn/số tiền/tiền tệ. MVP chỉ toàn phần. Điều kiện gửi được backend kiểm tra bằng chính sách có phiên bản.
BR-14: Khóa nghiệp vụ/điều kiện cập nhật nguyên tử ngăn nhiều reversal hoạt động đồng thời cho cùng giao dịch gốc, kể cả dùng khóa chống trùng khác. Chưa cho thử lại reversal chưa rõ kết quả; retry giao thức chỉ được bật sau khi xác nhận.
BR-15: Khóa terminal không mặc định chặn reversal của giao dịch đã gửi. Phải kiểm tra quyền, môi trường và chính sách khắc phục.
BR-16: MOCK/WAY4 được cố định trên execution và hiển thị rõ; không được đảo giao dịch MOCK qua WAY4 hoặc ngược lại.
BR-17: Khi chưa có quy tắc đủ tin cậy, hiển thị “Cần xác minh”, không tự suy đoán mã phản hồi hoặc ghép giao dịch bằng số tiền.
BR-18: Tạo lần thực thi bền vững trước khi gửi. Giao dịch dữ liệu và ràng buộc duy nhất chống trùng trong ACQ không bảo đảm “gửi đúng một lần” trên mạng.
BR-19: Phản hồi trùng không gây tác dụng lặp; phản hồi mâu thuẫn được lưu và đưa vào xem xét, không dùng quy tắc “bản đến cuối thắng”.
BR-20: Đề xuất MVP thao tác reversal thủ công có xác nhận. Tự động reversal chỉ bật khi ma trận trách nhiệm và điều kiện tích hợp đã được xác nhận; yêu cầu “người dùng xác nhận” không thay thế nghĩa vụ giao thức thực tế.

## 4. Danh sách use case
| ID | Tên | Tác nhân chính |
|---|---|---|
| UC-01 | Thực hiện Retail | Người kiểm thử |
| UC-02 | Thực hiện Cash | Người kiểm thử |
| UC-03 | Thực hiện Balance Inquiry | Người kiểm thử |
| UC-04 | Mô phỏng kết quả trả tiền Cash | Người kiểm thử |
| UC-05 | Yêu cầu Reversal | Người kiểm thử |
| UC-06 | Xem lịch sử và truy vết | Người kiểm thử/quản trị |
| UC-07 | Quản lý hồ sơ, merchant, terminal | Quản trị |
| UC-08 | Chạy và đánh giá ca kiểm thử đơn | Người kiểm thử |
| UC-09 | Quản lý cấu hình kết nối/mẫu bản tin | Quản trị |

## 5. Luồng xử lý chung sau xác nhận
1. App giữ khóa chống trùng của ý định gửi cho đến khi lấy được executionId hoặc xác định yêu cầu chưa được chấp nhận.
2. Backend xác thực quyền và tìm yêu cầu trùng. Trả lần cũ nếu trùng hợp lệ.
3. Kiểm tra dữ liệu, cấu hình, hồ sơ và terminal; dữ liệu sai bị từ chối cục bộ, chưa có gửi ra ngoài.
4. Backend ghi execution, snapshot, khóa chống trùng và sự kiện trong một giao dịch database.
5. Bộ gửi nhận quyền xử lý độc quyền, kiểm tra lại điều kiện và đóng gói bản tin.
6. Đánh dấu bắt đầu gửi trước khi thao tác mạng; theo dõi deadline và nhận phản hồi bất đồng bộ.
7. Ghép phản hồi theo quy tắc giao diện được xác nhận; cập nhật kết quả và sự kiện nguyên tử.
8. App đọc kết quả bằng executionId. Đóng app không hủy hoặc gửi lại execution.
Nếu API mất phản hồi sau bước 4, app truy vấn hoặc gửi lại đúng khóa/dữ liệu để lấy cùng execution; không tạo khóa mới.

## 6. UC-01 — Retail
Mục tiêu: kiểm thử mua hàng POS.
Tiền điều kiện: có quyền chạy; hồ sơ nguồn hợp lệ; merchant/POS hoạt động và đúng quan hệ; cấu hình kết nối dùng được.
Đầu vào: profileId, posId, amount, currency; merchant suy ra/kiểm tra từ POS; ghi chú tùy chọn chỉ lưu nội bộ nếu chưa có mapping.
Kích hoạt: người dùng xác nhận màn hình tóm tắt.
Luồng:
1. Chọn nguồn, merchant/POS; nhập số tiền.
2. App hiển thị nguồn đã che dữ liệu, merchant/POS, số tiền, tiền tệ, môi trường.
3. Người dùng xác nhận; thực hiện luồng chung.
4. Hiển thị chấp nhận/từ chối/chưa xác định và mã lần thực thi.
Ngoại lệ:
- Dữ liệu sai hoặc POS không hợp lệ: báo lỗi trường, không gửi.
- Lỗi đóng gói hoặc chắc chắn chưa gửi: ghi FAILED_NOT_SENT.
- Không rõ đã gửi hoặc hết hạn chờ: chưa xác định, không tự gửi lại.
- Người dùng hủy trước xác nhận: không tạo giao dịch gửi.
Hậu điều kiện: có lịch sử bền vững nếu backend đã chấp nhận execution; không sửa số dư ACQ.
Nghiệm thu: gửi lặp cùng khóa chỉ một execution; merchant bị khóa trước gửi không phát bản tin; phản hồi được gắn đúng execution.

## 7. UC-02 — Cash
Mục tiêu: kiểm thử yêu cầu rút tiền ATM; tách chấp nhận tài chính khỏi trả tiền mô phỏng.
Tiền điều kiện: tương tự UC-01, terminal là ATM.
Đầu vào: profileId, atmId, amount, currency.
Luồng:
1. Chọn nguồn/ATM, nhập số tiền và xác nhận.
2. Thực hiện luồng chung.
3. Nếu nhận chấp nhận đúng hạn, không có reversal/review và không có sự kiện hết hạn trước đó: cho phép UC-04.
4. Nếu từ chối: không trả tiền; nếu chưa xác định: chặn trả tiền, chờ xác minh.
Ngoại lệ: chấp nhận đến muộn sau timeout không tự mở thao tác trả tiền. Trường hợp này cần xem xét xử lý khắc phục.
Hậu điều kiện: kết quả yêu cầu rút tiền được lưu riêng với kết quả thiết bị.
Nghiệm thu: không có trả tiền khi từ chối/chưa rõ; chấp nhận không tự đồng nghĩa đã trả tiền.

## 8. UC-03 — Balance Inquiry
Mục tiêu: lấy số dư từ phản hồi của mock/WAY4.
Đầu vào: profileId, terminalId, accountType nếu giao diện hỗ trợ/yêu cầu.
Luồng:
1. Chọn nguồn và terminal; không nhập số tiền.
2. Xác nhận và chạy luồng chung.
3. Nếu chấp nhận và dữ liệu số dư hợp lệ: hiển thị loại số dư, tiền tệ, giá trị và thời điểm.
4. Nếu chấp nhận nhưng không có dữ liệu số dư đọc được: hiển thị “Không đọc được số dư”, lưu lỗi dữ liệu.
Ngoại lệ: phản hồi từ chối/timeout không được hiển thị giá trị zero-fill như số dư 0; phản hồi muộn phải ghi rõ thời điểm.
Hậu điều kiện: không cập nhật sổ cái; số dư cũ không bị trình bày như dữ liệu mới.
Nghiệm thu: không hiển thị số dư giả khi lỗi; hỗ trợ kiểm tra riêng kết quả nghiệp vụ và chất lượng dữ liệu phản hồi.

## 9. UC-04 — Mô phỏng kết quả trả tiền
Mục tiêu: tạo kết quả thiết bị cho Cash đã được chấp nhận đúng điều kiện.
Tiền điều kiện: Cash APPROVED đúng hạn; delivery RESPONSE_RECEIVED; cash NOT_ATTEMPTED; không timeout trước đó, không reversal đang chạy/đã xác nhận, không review.
Đầu vào: executionId và FULL_DISPENSED hoặc NOT_DISPENSED.
Luồng:
1. Hiển thị số tiền gốc và nhãn mô phỏng.
2. Người kiểm thử xác nhận một trong hai kết quả.
3. Backend cập nhật có điều kiện nguyên tử để chỉ một kết quả được ghi.
4. FULL_DISPENSED: hoàn tất kịch bản thiết bị.
5. NOT_DISPENSED: đánh dấu cần xem xét reversal; không tự reversal khi chính sách chưa bật.
Ngoại lệ: thao tác lặp cùng kết quả trả kết quả cũ; kết quả khác báo xung đột; đã có reversal thì chặn.
Hậu điều kiện: không có tiền thật; sự kiện đã xác nhận không chỉnh sửa trực tiếp.
Nghiệm thu: hai thao tác đồng thời không tạo hai kết quả; không đổi NOT_DISPENSED sang FULL_DISPENSED bằng cập nhật thông thường.

## 10. UC-05 — Reversal
Mục tiêu: gửi reversal toàn phần cho giao dịch gốc đủ điều kiện.
Tiền điều kiện:
- Giao dịch gốc tồn tại và người dùng có quyền.
- Cùng môi trường và bộ kết nối; snapshot/tham chiếu gốc đủ.
- Không có reversal hoạt động hoặc đã được xác nhận cho cùng mục đích.
- Chính sách cho phép nghiệp vụ, lý do, thời gian/ngày settlement và trạng thái gốc.
Đầu vào: originalExecutionId, reason, idempotencyKey. Số tiền/nguồn do backend lấy.
Luồng:
1. Mở chi tiết gốc, chọn “Yêu cầu Reversal”.
2. Backend trả khả năng thực hiện cùng lý do cho phép/chặn/cần xác minh.
3. Hiển thị thông tin gốc, số tiền, lý do và lưu ý “Phản hồi reversal không xác nhận hoàn tiền”.
4. Người dùng xác nhận.
5. Backend khóa/kiểm tra lại điều kiện, tạo execution REVERSAL và liên kết gốc nguyên tử.
6. Gửi qua bộ kết nối; theo dõi như một execution riêng.
7. Hiển thị ACKNOWLEDGED, REJECTED hoặc UNKNOWN theo mapping đã xác nhận.
Ngoại lệ:
- Không tìm thấy gốc, thiếu tham chiếu, sai môi trường: chặn, không gửi.
- Gốc chắc chắn chưa gửi: chặn reversal.
- Gốc SENT_UNKNOWN/TIMED_OUT hoặc nhận timeout mạng: NEEDS_REVIEW trừ khi chính sách cụ thể cho phép.
- Balance Inquiry: không mặc định bật/tắt; căn cứ giao diện. Có thể chạy mock theo chính sách thử đã ghi rõ.
- Cash FULL_DISPENSED: chặn lý do “không trả tiền”; lý do khác phải được chính sách hỗ trợ.
- Reversal timeout: giữ UNKNOWN; không tự tạo reversal mới.
- Phản hồi gốc đến muộn: lưu riêng, không tự hủy reversal.
- Reversal nhận phản hồi từ chối: không tự cho lần thử lại; cần chính sách xác nhận nguyên nhân.
Hậu điều kiện: giữ kết quả gốc; reversal có executionId và lịch sử riêng.
Nghiệm thu: hai người thao tác đồng thời chỉ một reversal được nhận; phản hồi reversal không ghi APPROVED đè lên giao dịch gốc.
Chưa làm trong MVP: Void/Refund như nghiệp vụ độc lập; Reversal không phải nút hoàn tiền tùy ý.

## 11. UC-06 — Lịch sử và truy vết
Tiền điều kiện: có quyền xem dữ liệu.
Luồng: tìm theo executionId, loại nghiệp vụ, thời gian, terminal, môi trường/trạng thái; mở chi tiết để xem snapshot đã che dữ liệu, timeline, gốc/reversal, phản hồi và kết quả kiểm thử.
Ngoại lệ: phản hồi không ghép được hoặc mâu thuẫn được đưa vào hàng chờ xem xét, không gắn tùy ý.
Hậu điều kiện: chỉ đọc; mở lịch sử không phát giao dịch.
Nghiệm thu: timeout và phản hồi muộn cùng hiện diện; thông tin nhạy cảm không lộ.

## 12. UC-07 — Quản lý dữ liệu thử
Quản trị tạo/sửa/tìm/vô hiệu hóa hồ sơ, merchant, terminal.
POS có merchant sở hữu; ATM có cấu hình đơn vị quản lý phù hợp, không bắt ATM thuộc merchant bán lẻ.
Kiểm tra mã nội bộ/mã giao tiếp theo phạm vi duy nhất được thiết kế; không xóa lịch sử.
Tạo terminal trong công cụ không đăng ký terminal trên WAY4.
Nghiệm thu: thay đổi cấu hình không sửa snapshot cũ; vô hiệu hóa chặn yêu cầu mới, không mặc định ngăn reversal khắc phục.

## 13. UC-08 — Chạy ca kiểm thử đơn
Đầu vào: nghiệp vụ, bộ dữ liệu, môi trường, kết quả mong đợi, tiêu chí và thời điểm đánh giá.
Luồng: chọn ca → xem dữ liệu → xác nhận → chạy qua cùng dịch vụ nghiệp vụ → thu bằng chứng → đánh giá.
Kết quả mong đợi từ chối có thể PASS. “Mong đợi timeout” chỉ PASS sau khi hết cửa sổ quan sát và đúng tiêu chí; vẫn lưu phản hồi muộn.
Reversal test tham chiếu một execution gốc xác định; không tự chọn giao dịch gần nhất.
Đánh giá lại tạo bản ghi mới có phiên bản, giữ kết quả cũ.
Nghiệm thu: PASS/FAIL không làm thay đổi kết quả nghiệp vụ; MOCK PASS không được ghi là tích hợp WAY4 PASS.

## 14. UC-09 — Cấu hình kết nối/mẫu bản tin
Quản trị chọn MOCK/WAY4, cấu hình địa chỉ/các tham số được cấp và phiên bản mẫu.
Kiểm tra cấu hình trước khi kích hoạt; không tự gửi giao dịch tài chính khi bấm lưu.
Mẫu WAY4 phải có căn cứ tài liệu; secret dùng tham chiếu kho cấu hình, không lộ qua API/log.
MVP dùng mẫu có kiểm soát, chưa xây trình chỉnh sửa ISO tự do.
Nghiệm thu: lần chạy giữ đúng phiên bản đã chọn; không đổi bộ kết nối của execution đang xử lý.

## 15. Ma trận nghiệm thu tối thiểu
| Ca | Kết quả mong đợi |
|---|---|
| Retail chấp nhận/từ chối | Ghép đúng; lưu đúng kết quả |
| Cash chấp nhận + trả đủ | APPROVED và FULL_DISPENSED |
| Cash chấp nhận + không trả | APPROVED và NOT_DISPENSED; xem xét reversal |
| Balance chấp nhận có số dư | Hiển thị đúng loại/tiền tệ/thời điểm |
| Balance lỗi có trường zero-fill | Không hiển thị như số dư thật |
| Đầu vào sai/terminal bị khóa | Không gửi |
| Cùng khóa đồng thời | Một execution, không tạo gửi lặp |
| Khóa cũ với dữ liệu khác | Xung đột |
| Timeout cục bộ | UNKNOWN, không phát lại gốc |
| Nhận phản hồi timeout mạng | Lưu đã nhận phản hồi; kết quả có thể UNKNOWN |
| Chấp nhận gốc đến muộn | Lưu đúng gốc, giữ timeout; Cash không tự trả |
| Phản hồi trùng/mâu thuẫn | Không lặp tác dụng; mâu thuẫn chuyển review |
| Reversal hợp lệ | Execution riêng và liên kết gốc |
| Hai yêu cầu reversal đồng thời | Một yêu cầu được chấp nhận |
| Reversal timeout/ACK đến muộn | UNKNOWN → ACKNOWLEDGED nếu hợp lệ; giữ timeout |
| Restart trong khi gửi | Không tự phát lại; phục hồi trạng thái bảo thủ |
| Đóng/mở app | Đọc lại execution, không tạo giao dịch |
| Mock và WAY4 | Dữ liệu/bằng chứng phân biệt rõ |

## 16. Căn cứ và câu hỏi tích hợp
Tài liệu NAPAS trong D:/Cty/NAPAS SPECIFICATION/Tieng Anh:
- Part I: 4.1.1.1.1–4.1.1.1.2, tr.12–14 (Cash/Balance); 4.1.1.2.1–4.1.1.2.2, tr.18–19 (Balance/Purchase); 4.1.2, tr.22–24 (reversal/ACK); 4.1.3.7–4.1.3.8, tr.30–32 (timeout/late response).
- Part II: 7.2.1.2, tr.67–70 (Cash); 7.2.1.6, bắt đầu tr.78 (reversal); 7.2.2.1, tr.81–83 (Balance POS); 7.2.2.2, tr.83–86 (Purchase).
- Part III: 4.1, tr.11–12 và 4.3, tr.14 (đối soát, ngoài MVP).
Căn cứ trên hỗ trợ phân tích NAPAS, không xác nhận giao diện ACQ–WAY4.

Cần xác nhận trước khi bật WAY4:
Q1. Retail/Cash/Balance và terminal được cấp tương ứng cấu hình nào?
Q2. Giao thức, encoding, framing, mapping và khóa ghép phản hồi?
Q3. PIN/MAC và cách cấp dữ liệu thử?
Q4. Ai phát reversal theo từng tình huống: ACQ, WAY4 hay phía sau?
Q5. ACK reversal có ý nghĩa gì ở đúng giao diện này?
Q6. Điều kiện settlement, thời hạn, loại giao dịch, retry/duplicate reversal?
Q7. Xử lý phản hồi muộn và mã timeout mạng; không suy từ timeout local?
Q8. Có cơ chế tra cứu trạng thái sau restart/SENT_UNKNOWN không?

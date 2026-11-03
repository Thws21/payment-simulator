# Đặc tả kiểm thử và nghiệm thu Web/ACQ

Phiên bản 0.1, 02/11/2026. Đặc tả để phát triển mới, CHƯA THỰC THI. Đi cùng [thiết kế](2026-11-02-acq-demo-design.md) và [nghiệp vụ](2026-11-02-acq-business-spec.md).

## 1. Mục tiêu và tầng kiểm thử

| Tầng | Mục tiêu | Bằng chứng được phép kết luận |
|---|---|---|
| L1: unit/codec/UI | Validation, bytes, parse, trạng thái, màn hình | Thành phần đúng với fixture đã duyệt |
| L2: ACQ–peer test | TCP thực, framing, timeout, matching, DB/restart | ACQ hoạt động với peer test, chưa chứng minh NAPAS/WAY4 |
| L3: ACQ–NAPAS Simulator | Hợp đồng hai sinh viên, routing/echo/transform | Tương thích ACQ–NAPAS theo version đã chốt |
| L4: ACQ–NAPAS–WAY4 | Năm nghiệp vụ qua TS/Issuer thực | Demo tích hợp môi trường được cấp |

Chạy L1/L2 khi chưa có WAY4. L3/L4 ghi BLOCKED nếu thiếu phụ thuộc; không dùng stub để đánh PASS L4. Ca lỗi hiếm có thể chèn ở L2/L3 để kiểm chứng ACQ nhưng báo cáo phải ghi đúng tầng.

## 2. Điều kiện vào và dữ liệu

L1/L2: profile thử có byte fixtures được peer độc lập kiểm chứng; DB riêng; thẻ tổng hợp; công cụ fault injection. L3: hai nhóm chốt roles/endpoints/framing/correlation/security/version. L4: có TS adapter, WAY4 test cards/accounts, routing, terminal IDs, quyền log và cửa sổ test được cấp.

| Data ID | Mục đích | Nội dung cần có |
|---|---|---|
| TD-POS | Retail/Balance POS | POS active + merchant/MID/MCC + profile |
| TD-ATM | Cash/Balance/Mini | ATM active + acceptor/capability/PIN policy |
| TD-OK | Thành công | Thẻ/tài khoản được cấp, routing đúng, đủ số dư |
| TD-DECLINE | Từ chối | Kịch bản Issuer và RC mong đợi xác nhận trước |
| TD-BAL | Số dư | Available/ledger known values, zero, âm/overflow theo khả năng profile |
| TD-MINI | Sao kê | 1/10/0 dòng hợp lệ theo vector, trailer, các mẫu hỏng |
| TD-REV | Reversal | Gốc riêng cho từng ca, đúng reason/policy, original context |
| TD-NET | Lỗi mạng | Peer tạo silent/late/duplicate/conflict/out-of-order/disconnect/partial-frame |

Không ghi PAN/PIN/track/keys thật trong bảng test. Mỗi lần chạy có runId, môi trường, config/profile/hash fixture, build version, người chạy và thời gian. Ca sửa số dư/reversal tại WAY4 cần dữ liệu riêng hoặc reset được Issuer xác nhận; không tái sử dụng gốc đã đảo cho ca khác.

Quy ước ca: tiền điều kiện lấy từ cột Data/điều kiện và điều kiện vào tầng; thao tác thực hiện từ trái sang phải; expected là oracle bắt buộc. Các mã F/BR/UC tham chiếu hai tài liệu đi kèm. Mọi ca dưới đây mặc định NOT_RUN; chỉ cập nhật kết quả bằng evidence thực.

## 3. Ca nghiệp vụ

| ID | Data/điều kiện | Thao tác | Kết quả mong đợi | Truy xuất / tầng |
|---|---|---|---|---|
| RT-01 | TD-POS, TD-OK | Chọn thẻ, nhập tiền hợp lệ, xác nhận; nhận 0210 thành công | Đúng 1 execution/request; match đúng, APPROVED, DB và UI cùng amount/currency | F-04, UC-01; L2–L4 |
| RT-02 | TD-DECLINE | Gửi Retail, nhận RC đã chốt từ chối | DECLINED + RC, không APPROVED, không tự retry | F-04, BR-07; L2–L4 |
| RT-03 | Amount 0/âm/sai exponent/quá giới hạn | Lần lượt xác nhận | Lỗi trường/API; không outbound ISO | F-04, BR-03; L1/L2 |
| RT-04 | ATM hoặc POS/MID inactive | Gọi API Retail trực tiếp | Bị chặn; không thể vượt validation bằng bỏ UI | F-01/04; L1/L2 |
| CW-01 | TD-ATM, TD-OK | Gửi Cash thành công | APPROVED + NOT_ATTEMPTED; chưa ghi trả tiền | F-05, UC-02; L2–L4 |
| CW-02 | Gốc CW-01 riêng | Ghi FULL_DISPENSED hai lần; sau đó ghi NOT_DISPENSED | Lặp cùng kết quả idempotent; khác kết quả conflict; giữ audit | F-05, BR-11; L2/L3 |
| CW-03 | Gốc Cash approved riêng | Ghi NOT_DISPENSED rồi yêu cầu reversal đúng policy | Gốc giữ APPROVED/NOT_DISPENSED; child và link riêng | F-05/08; L2–L4 |
| CW-04 | Cash decline/timeout/approved muộn/review | Thử ghi trả tiền | Tất cả trạng thái không an toàn bị chặn, không tự dispense | BR-11; L2/L3 |
| CW-05 | POS hoặc amount sai; profile thiếu PIN bắt buộc | Gọi API Cash | Validation/profile error trước gửi; không fake PIN block | F-05/10; L1–L3 |
| BI-01 | TD-BAL, TD-POS/ATM | Vấn tin trên từng capability | DB amount NULL; DE4 zero; đúng available/ledger/currency/time | F-06, UC-03; L2–L4 |
| BI-02 | TD-BAL zero hợp lệ | Nhận thành công + DE54 đủ cấu trúc zero | Hiển thị số dư 0 hợp lệ, quality VALID | F-06, BR-10; L1–L4 |
| BI-03 | Decline + zero-fill | Nhận response | Không hiển thị zero-fill như số dư thật | BR-10; L1–L3 |
| BI-04 | Approved + DE54 thiếu/hỏng/currency sai/overflow | Chạy từng biến thể | Business giữ theo response; data thiếu/INVALID/OVERFLOW; không fabricate balance | F-06; L1–L3 |
| BI-05 | Client có amount | Gửi Balance với amount khác NULL | API từ chối; không tạo giao dịch tiền ngoài ý muốn | BR-03; L1/L2 |
| MS-01 | TD-MINI 1 và 10 dòng | Gửi Mini ATM, nhận DE48 chuẩn | Hiển thị đúng thứ tự/date/C-D/amount/balance; tối đa 10 dòng, trailer đúng | F-07, UC-04; L1–L4 |
| MS-02 | Vector 0 dòng đã được Issuer chốt | Nhận response | Hiển thị “không có giao dịch”, không nhầm DE48 thiếu; BLOCKED nếu chưa có vector | F-07; L1–L4 |
| MS-03 | DE48 thiếu/truncated/sai C-D/date/ký tự kết thúc/quá 10 dòng | Nhận từng biến thể | Data INVALID, không in dữ liệu giả; giữ response evidence và business độc lập | F-07; L1–L3 |
| MS-04 | Balance field E00000000000 | Nhận DE48 chuẩn còn lại | Hiển thị overflow, không ép thành tiền cụ thể | UC-04; L1/L2 |
| MS-05 | Mini hợp lệ | Preview/in, mở lại lịch sử | Đúng dữ liệu đã nhận; không gửi lại ISO; không dùng giao dịch ACQ thay sao kê Issuer | F-07/13; L1/L3 |
| RV-01 | TD-REV Retail/Cash eligible | Gửi reversal hợp lệ từng loại gốc | 0420/0430, DE90 đúng; amount/card/profile theo gốc; ACK riêng, không ghi đè gốc | F-08, UC-05; L2–L4 |
| RV-02 | Hai actor/key được phép cùng gốc | Yêu cầu đồng thời | Một logical child/obligation; không gửi hai reversal độc lập | BR-09; L2/L3 |
| RV-03 | Gốc chưa gửi/sai owner/sai environment/không eligible | Gọi API trực tiếp | Bị chặn có lý do; không outbound reversal | F-08; L1–L3 |
| RV-04 | ACQ local timeout sau có khả năng gửi | Chờ deadline với policy đã chốt | UNKNOWN gốc; reversal theo trách nhiệm S1/Q-05 đúng một nghĩa vụ; nếu chưa policy ghi BLOCKED | BR-08/15; L2–L4 |
| RV-05 | NAPAS trả RC timeout Issuer | Nhận 0210 đúng hạn | RESPONSE_RECEIVED, phân loại đúng; ACQ không sinh reversal trùng với NAPAS | UC-05; L2–L4 |
| RV-06 | Child timeout; original đến muộn | Chèn race, restart | Giữ evidence cả hai; child UNKNOWN nếu chưa ACK; không replay gốc/dispense | BR-09/12; L2/L3 |
| RV-07 | ACK NAPAS trước Issuer; hoặc child reject | Quan sát hai chặng/kết quả | UI chỉ nói đúng ACK/reject; không tuyên bố Issuer hoàn tiền khi chưa có bằng chứng | UC-05; L3/L4 |

## 4. TCP, codec, matching và network management

| ID | Điều kiện và thao tác | Kết quả mong đợi | Truy xuất / tầng |
|---|---|---|---|
| CN-01 | Mở listener NAPAS, ACQ connect; kiểm tra LISTEN/ESTABLISHED | Đúng roles/endpoints; một socket phục vụ nhiều request | F-11; L2/L3 |
| CN-02 | Kiểm tra TS role được cấp, mở kết nối NAPAS–WAY4 | TS adapter/transport/dialect khớp; NAPAS gửi request trên phiên đã mở đúng chiều | UR-07; L4 |
| CN-03 | Server chưa mở/cổng sai/từ chối connect | Không báo READY; lỗi connect có thời điểm, retry có backoff; gốc không bị tự replay | F-11/12; L2/L3 |
| CN-04 | Cắt socket lúc đang idle và lúc pending | Detect disconnect; pending giữ certainty đúng; reconnect không gửi lại 0200 | BR-06; L2/L3 |
| CN-05 | Cho sign-on/echo thành công, từ chối, silent theo profile | READY chỉ sau đủ điều kiện; echo fail đóng/reconnect có event; không nhầm RC giao dịch | F-11; L2–L4 |
| CN-06 | Kết nối ESTABLISHED nhưng session chưa ready | Thử gửi nghiệp vụ | Không thông báo “sẵn sàng” sai; chặn/giữ hàng theo policy rõ và có deadline | F-11; L2/L3 |
| IS-01 | Encode/decode golden request/response năm nghiệp vụ | So byte độc lập, MTI/bitmap/DE/length đúng; decode roundtrip không phải oracle duy nhất | F-10; L1/L3 |
| IS-02 | Chia frame từng byte; gộp 2–3 frame trong một read | Nhận đúng số frame, không mất/lẫn byte | F-10/11; L2/L3 |
| IS-03 | Prefix invalid/oversize/truncated, LLVAR lỗi, DE thiếu | Lỗi bounded buffer; không apply result; evidence đã lọc; reconnect theo policy | F-10/12; L1–L3 |
| IS-04 | Amount nhiều mức, UTC/local qua nửa đêm, STAN wrap/ngày đổi | Scaling đúng một lần, thời gian đúng, không trùng correlation active | F-10/12; L1/L2 |
| IS-05 | DE52/128 bắt buộc nhưng thiếu/sai security | Chặn hoặc từ chối đúng profile; không PASS tương thích bằng zero block | Q-04; L1–L4 |
| MT-01 | 5 pending, trả response đảo thứ tự | Mỗi response vào đúng execution; không ghép theo thứ tự gửi | F-12; L2/L3 |
| MT-02 | STAN trùng nhưng TID/RRN/date/peer khác; MTI/DE3/amount/currency/PAN echo sai | Không match sai; unmatched/conflict có evidence | F-12; L1–L3 |
| MT-03 | Duplicate response giống hệt; sau đó response mâu thuẫn | Không lặp tác dụng; conflict giữ trước, review và audit | BR-12; L2/L3 |
| MT-04 | Response muộn sau deadline/reconnect/restart | Matching từ dữ liệu bền vững; giữ timeout; không ghép vào giao dịch mới | F-12; L2/L3 |
| MT-05 | NAPAS transform STAN/RRN giữa hai chặng | Map issuer response về đúng ACQ context, khôi phục echo, trace liên kết | UR-05/07; L3/L4 |
| MT-06 | Issuer response tới lúc ACQ socket đứt | NAPAS ghi trạng thái undelivered/late và thực hiện policy; không gửi sang ACQ khác | UR-07; L3/L4 |

## 5. API, UI, DB, phục hồi và bảo vệ dữ liệu

| ID | Điều kiện và thao tác | Kết quả mong đợi | Truy xuất / tầng |
|---|---|---|---|
| AP-01 | Double click và hai POST đồng thời cùng actor/key/body | Cùng execution; một original send intent/attempt thực gửi theo policy | F-09, BR-04; L2/L3 |
| AP-02 | Cùng key khác amount/terminal/type | 409; không sửa gốc, không gửi mới | BR-04; L1/L2 |
| AP-03 | HTTP response mất sau DB commit; reload/resolve | Lấy lại execution theo key; không tạo key/gửi ISO mới; 404 không bị suy là chưa gửi | F-09; L2/L3 |
| AP-04 | Bỏ xác thực/đổi executionId actor khác | API chặn theo quyền, không lộ snapshot; UI guard không phải kiểm soát duy nhất | F-02/13; L2 |
| UI-01 | Chọn POS/ATM/nghiệp vụ/thẻ nhưng chưa xác nhận | Hiện field/capability đúng, chưa có request giao dịch; amount chỉ Retail/Cash | F-03…08; L1/L3 |
| UI-02 | Rời màn hình/reload khi đang chờ; mở lịch sử | Cùng execution/result; nút gửi không tái kích hoạt yêu cầu cũ | F-09/13; L1/L3 |
| UI-03 | Decline/UNKNOWN/late/invalid data/reversal ACK | Nhãn rõ, không chỉ dùng màu, không báo hoàn tiền/zero balance sai | F-05…08; L1/L3 |
| DB-01 | Gây rollback trong persist execution/snapshot/event | Không có execution/event rời nhau; không outbound trước commit | F-09, BR-05; L2 |
| DB-02 | DB lỗi sau khi socket write có thể đã hoàn tất | Không ghi FAILED_NOT_SENT sai; recovery giữ UNKNOWN và evidence khả dụng, không replay | F-12; L2 |
| DB-03 | Đổi endpoint/profile/catalog giữa pending | Execution cũ giữ snapshot/version; execution mới dùng mới; có audit | F-14, BR-13; L2/L3 |
| DB-04 | Kill/restart trước claim, lúc write, lúc response commit | ACCEPTED chưa attempt có thể được claim lần đầu; đã attempt uncertain không tự replay; matching sống qua restart | F-12; L2/L3 |
| DB-05 | Cash result và reversal chạy đồng thời | Khóa gốc giữ quyết định nhất quán; không vừa FULL_DISPENSED vừa cho đảo vì không trả tiền | F-05/08; L2 |
| SC-01 | Tìm PAN/track/PIN/key trong API/log/DB snapshot/storage | Không có full track/PIN/key/PAN rõ; lỗi parse cũng được lọc; evidence chỉ masked | BR-14; L1–L3 |
| SC-02 | Sai format fixture/PAN BIN routing/card không được cấp | Chặn input hoặc routing error đúng tầng; không báo Issuer decline giả | F-01/03; L2–L4 |
| DP-01 | Khởi chạy từ source/package và config mẫu trên DB sạch | Schema/catalog đúng, Web/API truy cập được, thiếu config báo rõ, không phụ thuộc tmp/local secret | F-16; L2/L3 |
| DP-02 | Health sống nhưng NAPAS hoặc session lỗi | Health/readiness phân biệt; trang trạng thái báo đúng peer; không lộ secrets | F-11/16; L2/L3 |

## 6. Ma trận bao phủ chức năng

| Chức năng | Ca chính |
|---|---|
| F-01 | RT-04, CW-05, SC-02, DP-01 |
| F-02 | AP-04, SC-01 |
| F-03 | UI-01, SC-01/02 |
| F-04 | RT-01…04 |
| F-05 | CW-01…05, DB-05 |
| F-06 | BI-01…05 |
| F-07 | MS-01…05 |
| F-08 | RV-01…07, DB-05 |
| F-09 | AP-01…03, DB-01 |
| F-10 | IS-01…05 |
| F-11 | CN-01…06, IS-02 |
| F-12 | MT-01…06, DB-02/04 |
| F-13 | UI-02/03, AP-04, MS-05 |
| F-14 | DB-03, DP-02 |
| F-15 | MT-03, SC-01, RV-07; mọi report phải có evidence |
| F-16 | DP-01/02 |

## 7. Cách ghi kết quả và tiêu chí nghiệm thu

Mẫu một test run:

| Trường | Nội dung |
|---|---|
| Case / biến thể / tầng | Ví dụ BI-04 / wrong-currency / L3 |
| Run / build / profile | ID và version/hash cố định |
| Điều kiện và input | Data alias, pre-state, peer mode; không lưu bí mật |
| Expected | RC/business/data quality/send count đã định trước |
| Actual | ExecutionId, STAN/RRN, thời điểm, trạng thái DB/UI, send/RX count |
| Evidence | Link log đã lọc, frame fixture, query result, ảnh khi cần |
| Kết quả | PASS / FAIL / BLOCKED / NOT_RUN; lý do và defect ID |

Một ca nhiều biến thể chỉ PASS khi tất cả biến thể trong tầng đã chọn đều có bằng chứng. Test expected decline có thể PASS; APPROVED không tự có nghĩa test PASS. Evidence network đếm cả ACQ attempt và NAPAS RX; ghi rõ retransmission reversal được phép nếu có, không áp “mọi message chỉ một send” cho mọi policy.

Tiêu chí nghiệm thu đề xuất:
1. Năm nghiệp vụ có happy path L4 và RC từ chối thích hợp; eligibility reversal có bằng chứng gốc và ngữ nghĩa ACK.
2. Bộ lỗi chung L1–L3 đạt; lỗi tương thích tại L4 hoặc nguyên nhân BLOCKED được công bố, không ẩn.
3. Không còn lỗi nghiêm trọng: match nhầm, gửi gốc lặp, sai amount, lộ dữ liệu nhạy cảm, fake success/refund hoặc mất lịch sử quan trọng.
4. Cài mới chạy lại được; dữ liệu/cấu hình test có version; người hướng dẫn có thể theo execution từ Web tới NAPAS/WAY4.
5. Báo cáo có tổng PASS/FAIL/BLOCKED/NOT_RUN và giới hạn. Tất cả L4 đang BLOCKED bởi Q-01…08 ở thời điểm soạn, chưa có test đã chạy.

## 8. Kịch bản demo cuối đề xuất

Kiểm tra phiên READY → Retail thành công và từ chối → Balance số dư được cấp → Cash thành công và mô phỏng kết quả trả tiền → Cash không trả tiền và Reversal riêng → Mini Statement → lịch sử/timeline của từng execution. Nếu cần trình bày lỗi mạng, dùng peer fault test riêng, ghi rõ tầng; không làm hỏng dữ liệu WAY4 tùy ý. Chuẩn bị bộ thẻ/gốc riêng, hướng dẫn reset và thời gian demo trước ngày báo cáo.

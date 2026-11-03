# Nghiệm thu ISO/TCP bốn nghiệp vụ — 30/10/2026

Phạm vi: `ACQ_ISO8583_LAB_V1`, một instance ACQ, dữ liệu fixture VND, NO_PIN, không MAC. Môi trường độc lập: web 18082, Go 12347. Đây là bằng chứng mô phỏng lab, không phải chứng nhận NAPAS/WAY4.

## Giao diện trực tiếp

| Luồng | Execution | Kết quả quan sát |
|---|---|---|
| Cash 321.000 VND | cf690bfe-6f04-4b3b-a89c-32d78d018911 | APPROVED; thiết bị ban đầu NOT_ATTEMPTED; Reversal bị khóa tới khi xác nhận NOT_DISPENSED |
| Reversal của Cash | 89c3f617-ed00-475a-ad6c-d6289ea8603a | ACKNOWLEDGED, liên kết gốc, cảnh báo ACK không xác nhận hoàn tiền; không có selector kịch bản |
| Balance ATM | 176b4f51-36b2-478d-96d9-29dce25b25b9 | APPROVED; khả dụng 2.500.000 VND, sổ cái 3.000.000 VND; không nhập số tiền |
| Retail 654.000 VND | bc81e112-c07c-4858-80fc-48b64f513275 | APPROVED; reload/đăng nhập lại khôi phục đúng execution và khóa, không gửi thêm |

Trace [Go đã lọc](evidence/2026-10-30-iso/go-ui-trace.log) ghi bốn cặp RX/TX trên **cùng conn=2**: STAN 000039 (Cash), 000040 (Reversal), 000041 (Balance), 000042 (Retail). Reversal nhận `0430`, các giao dịch gốc nhận `0210`. STAN Reversal mới và RRN Cash gốc được giữ.

Ảnh: [Cash/Reversal ACK](evidence/2026-10-30-iso/reversal-ack.png), [Balance ATM](evidence/2026-10-30-iso/balance-atm.png), [Retail](evidence/2026-10-30-iso/retail-approved.png).

## Bộ kiểm tra tái lập

- Java: golden bytes/builder/correlation cho 8 frame; nguồn thẻ đúng user/nghiệp vụ/terminal; chống tiêu thụ nguồn trùng; schema V12; toàn bộ lifecycle và hồi quy Retail.
- Frontend: 14 bài qua; Cash TCP/Balance TCP không gửi mockScenario, Reversal TCP không có selector; xác nhận trước khi gửi; không lưu PAN/track vào pending.
- Go: race tests qua, gồm golden response builder và bốn nghiệp vụ pending/đảo thứ tự trên cùng socket.
- OpenAPI: YAML parse thành công, 10 tham chiếu nội bộ hợp lệ.
- API/Go thực: [báo cáo từng ca](iso-business-validation-2026-10-30.json), sinh bởi `scripts/test-iso-business.ps1`; mỗi ca đối chiếu đúng một send_attempt và một RX Go. Các ca setup tạo gốc riêng cho Reversal để không tái sử dụng một gốc đã đảo.
- Database/UI wire: [báo cáo bất biến](iso-business-db-validation-2026-10-30.json), sinh bởi `scripts/verify-iso-business-evidence.ps1`, đối chiếu DE90, kết nối/số tiền/nguồn gốc, số dư và trace UI.
- Retail cũ: [báo cáo hồi quy](retail-persistent-iso-regression-2026-10-30.json) qua profile NAPAS_RETAIL_V1 trong môi trường web 18081, database riêng.

Kết quả cuối của các bộ chạy được chốt trong phần dưới sau khi hoàn tất. Các lần chạy phát hiện lỗi đã được sửa; báo cáo JSON là lần nghiệm thu cuối, không lấy kết quả từ mock Java cho profile TCP.

## Kết quả nghiệm thu cuối

- API/Go: **68 bản ghi kiểm tra đều qua**, gồm cả bốn nghiệp vụ trong các ca mạng; 12 bản ghi là giao dịch gốc chuẩn bị riêng cho ca Reversal.
- Database: **72 execution** đối chiếu (68 ca API và 4 ca UI), attemptMismatch/balanceAmountMismatch/reversalOriginalMismatch/de90Mismatch/balancesOnUnapproved/duplicateBalanceTypes/clearPanInSnapshot đều **0**; bốn ca UI cùng Go connection **2**.
- Retail cũ: **12 kịch bản, 14 execution**, đều qua, gồm restart không phát lại.

Deadline bắt đầu và thời điểm nhận cùng dùng đồng hồ ACQ để tránh lệch DB/host. DE54 rõ chỉ dùng tạm để đọc số dư; journal/API giữ trace đã che; lịch sử append-only không bị sửa. JSON mock vẫn giữ fingerprint để phát hiện phản hồi số dư mâu thuẫn sau khi lọc.

Bản kiểm tra cuối: **127 backend tests**, không lỗi/bỏ qua; **14 frontend tests**; Go race qua. Sau image cuối, kiểm tra lại **4 ca API/Go** tại [final smoke](iso-business-final-smoke-2026-10-30.json). Balance POS trực tiếp trên image cuối: `0d4f0b57-ca23-4287-9292-1b7321d1def6`, VALID với hai số dư; ảnh [Balance POS](evidence/2026-10-30-iso/balance-pos-final.png). API hiện tại và lịch sử đều lọc dữ liệu wire DE54; dữ liệu DB cũ không bị sửa.

Chuyển ISO → MOCK_JSON → ISO đã thử thành công, ba binding cùng đổi và có audit. Tổng hợp kiểm tra: [iso-business-checks-2026-10-30.json](iso-business-checks-2026-10-30.json).

Tập trường đã chốt sau cùng: Cash có DE54 fixture; Reversal có DE15 giữ ngày fixture gốc cùng DE90. Golden vectors Java/Go, toàn bộ 127 backend tests và Go race đều qua sau cập nhật. Bốn ca smoke sau image cuối xác minh trực tiếp `cashHasRedactedDE54=true` và `reversalDE15MatchesOriginalFixture=true` trong báo cáo checks. Bộ 68 ca kiểm tra hành vi/lỗi mạng và bộ 4 ca smoke cuối được lưu riêng để đọc đúng phạm vi bằng chứng.

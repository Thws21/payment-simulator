# Reversal, Balance và Cash trong MVP

Tài liệu nhánh **MOCK_JSON (V11)** để hồi quy, không chuyển tiền thật. Cập nhật V12: cả bốn nghiệp vụ đã có profile ISO/TCP riêng; xem [iso-business-lab.md](iso-business-lab.md). Cấu hình JSON dưới đây tiếp tục được giữ.

## 1. Chạy và thao tác

Khởi động Compose theo README; Flyway tự nâng lên **V11**. Không chạy lại migration bằng tay.

| Màn hình | Địa chỉ nghiệm thu | Thao tác |
|---|---|---|
| Cash | http://127.0.0.1:18081/pos/cash | Chọn ATM, hồ sơ, số tiền/kịch bản, xem lại và xác nhận gửi |
| Balance | http://127.0.0.1:18081/pos/balance | Chọn POS/ATM, hồ sơ/kịch bản; không nhập số tiền |
| Mobile web | `/mobile/cash`, `/mobile/balance` | Dùng cùng nghiệp vụ, phiên đăng nhập và pending với POS trên cùng origin |
| Reversal | Trong chi tiết giao dịch gốc | Ghi kết quả Cash nếu cần, xem lý do cho phép/chặn, xác nhận đảo toàn phần |
| Admin | `/admin` | Tra cứu tất cả loại execution; đọc dữ liệu của người khác không cấp quyền thay họ ghi Cash/Reversal |

Tài khoản nghiệm thu trong README. Không lưu mật khẩu/token/PAN/PIN trong pending. Mỗi ý định gửi lưu một khóa theo user; đổi route/reload/đóng mở trang chỉ phục hồi/đọc, không tự gửi lại. Pending dùng chung với Retail để tránh bỏ quên yêu cầu chưa xác định.

## 2. Quy tắc đã triển khai

**Reversal thủ công:** policy `MVP-MANUAL-JSON` version 1, cửa sổ 24 giờ tính từ tiếp nhận gốc. Chỉ chủ giao dịch thao tác. Gốc phải APPROVED đúng hạn, RESPONSE_RECEIVED, không timeout/late/review; chỉ MOCK_JSON có binding policy tương thích. Cash cần NOT_DISPENSED; Retail/Balance dùng lý do USER_REQUEST. Mỗi giao dịch gốc có tối đa một Reversal, kể cả lần cũ bị từ chối hoặc chưa rõ kết quả. Không tự retry/auto Reversal.

Reversal giữ môi trường, nguồn, terminal, số tiền/currency và connection version gốc; lấy template/policy theo connection version đó và chụp vào snapshot. Khóa terminal sau giao dịch gốc không mặc định chặn xử lý khắc phục. Nguồn cardInput dùng một lần được tham chiếu qua execution gốc, không tiêu thụ lại. ACKNOWLEDGED/REJECTED/UNKNOWN là kết quả riêng; gốc giữ nguyên kết quả tài chính và dấu vết thiết bị. ACK không xác nhận hoàn tiền.

**Balance:** lưu amount_minor=NULL trong DB. Mock ISS cung cấp dữ liệu hai block: available trước, ledger sau; backend kiểm tra currency VND, dấu C/D, loại số dư, cấu trúc và số tiền nguyên chính xác. Lưu quan sát cùng message và thời điểm nhận trong transaction áp dụng response. Đọc lại không tự tính/cập nhật số dư. Zero hợp lệ khác zero-fill của response thất bại. Thiếu/hỏng dữ liệu → INVALID; vượt dải → OVERFLOW, không dựng một số dư giả; kết quả APPROVED vẫn được giữ riêng. Phản hồi muộn giữ cả timedOutAt và lateResponseReceivedAt.

**Cash:** chỉ ATM active, không cần merchant bán lẻ; số tiền nguyên 1–9.999.999.999 VND. APPROVED không tự trả tiền. Chỉ khi thành công đúng hạn, chưa timeout/review/Reversal mới ghi FULL_DISPENSED hoặc NOT_DISPENSED. Hai thao tác đồng thời khóa cùng hàng gốc; lặp cùng giá trị trả kết quả cũ, khác giá trị trả 409. Ghi NOT_DISPENSED chỉ mở khả năng yêu cầu Reversal thủ công, không tự đảo. FULL_DISPENSED không đủ điều kiện đảo theo policy mock V1.

## 3. API và dữ liệu

| API | Nội dung |
|---|---|
| `POST /api/v1/executions` | Cash/Balance dùng sourceProfileId, terminalId, environment=MOCK, transactionType, currency=VND, mockScenario tùy chọn; Cash bắt buộc amountMinor, Balance bỏ trống/null |
| `POST /api/v1/executions/{id}/cash-outcome` | `{ "cashOutcome": "FULL_DISPENSED" hoặc "NOT_DISPENSED" }`; cùng kết quả idempotent, khác kết quả 409 |
| `POST /api/v1/executions/{id}/reversals` | Idempotency-Key bắt buộc; reversalReason=USER_REQUEST hoặc CASH_NOT_DISPENSED, mockScenario tùy chọn; 202 mới/200 replay |
| `GET /api/v1/executions/{id}` | Thêm balanceDataStatus, balanceObservations, cashOutcome, reversalOutcome, originalExecutionId/reversalExecutionId và actions có lý do |
| Resolve/close-submission | Dùng chung cho cả yêu cầu gốc và Reversal thiếu executionId; resolve chỉ đọc, 404 vẫn giữ khóa |

Kịch bản chung: APPROVED (mặc định), DECLINED, UNKNOWN, TIMEOUT, LATE. Balance thêm ZERO_BALANCE, MALFORMED_BALANCE, OVERFLOW_BALANCE. Kịch bản được đưa vào hash và snapshot. Đây là mã JSON mock như MOCK_APPROVED/MOCK_DECLINED/MOCK_UNKNOWN, không giả làm RC ISO 00/05/91.

V11 chỉ thêm phiên bản cấu hình, template, policy và mở nguồn tham chiếu của Reversal. Không sửa V1–V10. `ExecutionWorker` xử lý chung qua port transport, cập nhật kết quả tài chính/Reversal vào đúng cột, giữ attempt duy nhất và journal append-only. `BalanceResponseReader` chỉ trả dữ liệu đã kiểm tra cho lifecycle ghi bền vững; handler không sửa trạng thái của nghiệp vụ khác.

## 4. Kiểm thử và nghiệm thu

```powershell
# Trong backend, Docker Desktop đang chạy:
mvn test '-DforkCount=0'
# Trong frontend:
npm test
npm run build
# Tại thư mục dự án, chỉ tác động môi trường nghiệm thu 18081:
.\scripts\test-mvp-business.ps1 -ReportPath docs/mvp-business-validation-2026-10-30.json
.\scripts\test-persistent-retail.ps1 -ReportPath docs/retail-persistent-mvp-validation-2026-10-30.json
```

Bộ backend có test PostgreSQL thật: hai Reversal khác khóa cùng gốc chỉ một thắng; hai kết quả Cash trái nhau chỉ một thắng; ownership/API; nguồn cardInput không tái sử dụng; close key; binding đổi không sửa snapshot; conflict gốc độc lập với timeout/ACK muộn của reversal; không nhân đôi số dư khi duplicate. Có test parser số âm, zero-fill, sai currency/sign/type, số lẻ không biểu diễn bằng đơn vị VND và overflow.

Frontend kiểm tra xác nhận Cash trước thao tác thiết bị, Reversal có xác nhận riêng và giữ liên kết gốc; Balance không có ô số tiền và không hiện số dư giả khi dữ liệu lỗi. Cùng bộ hồi quy Retail/pending trước đó.

Nghiệm thu UI trực tiếp đã thực hiện: Cash 321.000 VND approved → NOT_DISPENSED → Reversal ACK; mở gốc giữ APPROVED/NOT_DISPENSED và nút đảo tiếp bị khóa. Balance mặc định hiển thị 2.500.000 VND khả dụng, 3.000.000 VND sổ cái và thời điểm nhận; kịch bản malformed giữ APPROVED nhưng báo không đọc được số dư. [Báo cáo API](mvp-business-validation-2026-10-30.json) lưu 20 kết quả kiểm tra (25 execution mới, gồm các gốc chuẩn bị cho Reversal).

Ảnh: [Reversal ACK](evidence/2026-10-30-mvp/reversal-ack.png), [Balance hợp lệ](evidence/2026-10-30-mvp/balance-valid.png).

Kết quả kiểm tra ngày 30/10: **120 backend tests**, **12 frontend tests**, frontend/Docker build đạt; OpenAPI YAML và tham chiếu nội bộ hợp lệ.
[20 ca API nghiệp vụ](mvp-business-validation-2026-10-30.json) và [12 kịch bản Retail TCP/14 executions](retail-persistent-mvp-validation-2026-10-30.json) đều đạt.
[Đối chiếu database](mvp-business-db-validation-2026-10-30.json) kiểm tra mỗi execution một attempt, dữ liệu reversal giữ đúng gốc, không trả Cash khi timeout/late và không lưu số dư trên kết quả chưa approved.
Trên build cuối đã kiểm tra reload khôi phục Balance, Cash timeout UNKNOWN/REQUIRED khóa trả tiền và đảo, và tạo Balance hợp lệ mới; [ảnh timeout](evidence/2026-10-30-mvp/cash-timeout.png).

## 5. Phần còn mở

Chưa có profile NAPAS cho Cash/Balance/Reversal qua TCP, provider PIN/MAC, golden vectors nghiệp vụ mới hoặc xác nhận tương thích WAY4. Retail NAPAS/TCP không được đảo qua JSON mock vì khác giao thức/policy. Review chỉ hiển thị yêu cầu kiểm tra và chặn thao tác; chưa có màn hình quyết định review hoặc CRUD cấu hình Admin. Mock synchronous phù hợp một instance và kiểm thử chức năng, chưa là mô hình tải lớn hoặc sổ cái ISS.

Căn cứ và phân biệt với quy định NAPAS: [hợp đồng bốn nghiệp vụ](mvp-business-rules.md). Không đánh dấu các hạng mục wire protocol/bảo mật/tích hợp ngoài là hoàn tất từ kết quả JSON mock.

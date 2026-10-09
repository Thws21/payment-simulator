# Bảng chuyển trạng thái — ACQ Simulator
Phiên bản 0.1 — 07/10/2026. Đề xuất thiết kế nội bộ, dùng cùng use-cases.md.
Các tên enum dưới đây không phải mã trạng thái WAY4/NAPAS.

## 1. Mô hình tách trạng thái
Một execution lưu riêng:
- deliveryStatus: quá trình gửi/nhận.
- businessOutcome: chỉ dùng giao dịch gốc Retail/Cash/Balance.
- reversalOutcome: chỉ dùng execution REVERSAL.
- cashOutcome: chỉ dùng Cash.
- reviewStatus: yêu cầu người vận hành xem xét.
- testVerdict: kết quả đánh giá một lần chạy kiểm thử.
Ngoài ra lưu sự kiện và mốc thời gian: acceptedAt, sendStartedAt, responseDeadlineAt, timedOutAt, receivedAt, processedAt, lateResponseReceivedAt, cấu hình/mapping version.
Không dùng một enum tổng hợp để ghi đè mất thông tin.

## 2. Trạng thái màn hình trước khi gửi
| Hiện tại | Sự kiện | Tiếp theo | Hành động |
|---|---|---|---|
| EDITING | Dữ liệu hợp lệ, xem xác nhận | CONFIRMING | Hiển thị tóm tắt; chưa gửi |
| CONFIRMING | Quay lại | EDITING | Cho chỉnh dữ liệu |
| EDITING/CONFIRMING | Hủy | CANCELLED_LOCAL | Không tạo execution gửi |
| CONFIRMING | Xác nhận | SUBMITTING | Gửi cùng khóa của ý định này |
| SUBMITTING | Backend trả executionId | TRACKING | Đọc trạng thái execution |
| SUBMITTING | Mất kết nối/API hết hạn | RESOLVING_SUBMISSION | Không tạo khóa mới; tìm/lấy lại cùng yêu cầu |
| RESOLVING_SUBMISSION | Tìm thấy lần cũ | TRACKING | Dùng executionId cũ |
| SUBMITTING | Lỗi dữ liệu trước khi nhận execution | EDITING | Hiện lỗi; sửa là ý định mới |
Đóng/mở app phục hồi theo khóa hoặc executionId. CANCELLED_LOCAL không phải hủy execution đã gửi.
MVP không hỗ trợ nút hủy giao dịch sau khi backend đã tiếp nhận.

## 3. deliveryStatus
| Mã | Ý nghĩa |
|---|---|
| ACCEPTED | Đã lưu bền vững, chưa bắt đầu gửi |
| SENDING | Đã ghi ý định bắt đầu thao tác mạng; kết quả gửi có thể chưa rõ |
| WAITING_RESPONSE | Đã ghi nhận gửi ở tầng kết nối, đang chờ; không chứng minh phía kia xử lý |
| FAILED_NOT_SENT | Có bằng chứng chưa gửi; lỗi kiểm tra lại/đóng gói/kết nối trước ghi dữ liệu |
| SENT_UNKNOWN | Có khả năng gửi một phần/toàn bộ nhưng không xác định được |
| TIMED_OUT | Không có phản hồi hợp lệ khi hết hạn; không suy ra từ chối |
| RESPONSE_RECEIVED | Đã nhận, xác thực và ghép được phản hồi |

| Từ | Sự kiện/điều kiện | Sang | Tác dụng |
|---|---|---|---|
| ACCEPTED | Bộ gửi nhận quyền độc quyền, kiểm tra lại hợp lệ | SENDING | Ghi sendStartedAt, deadline |
| ACCEPTED | Kiểm tra lại/đóng gói thất bại, chưa ghi mạng | FAILED_NOT_SENT | Lưu lý do; không reversal |
| SENDING | Ghi gửi thành công, chưa có phản hồi | WAITING_RESPONSE | Lưu sự kiện gửi |
| SENDING | Chắc chắn chưa ghi dữ liệu mạng | FAILED_NOT_SENT | Lưu bằng chứng không gửi |
| SENDING | Lỗi ghi mạng/tiến trình chết, không rõ đã gửi | SENT_UNKNOWN | Đánh dấu review, không phát lại |
| SENDING/WAITING_RESPONSE/SENT_UNKNOWN | Phản hồi hợp lệ ghép đúng | RESPONSE_RECEIVED | Áp dụng mapping; lưu phản hồi |
| SENDING/WAITING_RESPONSE/SENT_UNKNOWN | Hết deadline, chưa có phản hồi | TIMED_OUT | Ghi timedOutAt; UNKNOWN |
| TIMED_OUT | Phản hồi hợp lệ đến muộn | RESPONSE_RECEIVED | Giữ timedOutAt, ghi lateResponseReceivedAt |
| RESPONSE_RECEIVED | Phản hồi lặp tương đương | RESPONSE_RECEIVED | Lưu dấu vết trùng, không lặp tác dụng |
| RESPONSE_RECEIVED | Phản hồi hợp lệ nhưng mâu thuẫn | RESPONSE_RECEIVED | Giữ kết quả trước, review REQUIRED |
| Bất kỳ | Phản hồi không xác thực/không ghép được | Không đổi | Lưu ở vùng kiểm tra, không gắn tùy ý |
| ACCEPTED/FAILED_NOT_SENT | Có phản hồi bất ngờ | Không đổi | Review; kiểm tra bất nhất, không áp dụng trực tiếp |

Quy tắc:
- Nếu phản hồi đến ngay khi SENDING, cho phép nhận; callback “đã gửi” đến sau không được kéo về WAITING_RESPONSE.
- Timer chỉ cập nhật nếu chưa có phản hồi; xử lý timer/response bằng khóa hoặc version để tránh đè nhau.
- Phản hồi được phân loại muộn theo receivedAt so với deadline, không theo thời điểm worker xử lý.
- Nếu phản hồi được xử lý trước timer nhưng receivedAt sau deadline, vẫn ghi sự kiện hết hạn và phản hồi muộn.
- TCP connect thành công không chứng minh chưa/đã xử lý nghiệp vụ. Lỗi sau khi ghi bất kỳ byte nào không mặc định FAILED_NOT_SENT.
- Raw frame hỏng không kết thúc chờ của execution; lưu lỗi, tiếp tục theo deadline.
- Không tự suy deadline WAY4 từ thời gian trong đặc tả NAPAS.

## 4. businessOutcome (giao dịch gốc)
| Mã | Ý nghĩa |
|---|---|
| NOT_EVALUATED | Chưa bắt đầu gửi hoặc chắc chắn chưa gửi |
| UNKNOWN | Chưa xác định kết quả từ phía đích |
| APPROVED | Có phản hồi chấp nhận theo mapping được xác nhận |
| DECLINED | Có phản hồi từ chối theo mapping được xác nhận |

| Từ | Điều kiện | Sang |
|---|---|---|
| NOT_EVALUATED | Bắt đầu gửi | UNKNOWN |
| UNKNOWN | Có bằng chứng hoàn toàn chưa gửi, delivery FAILED_NOT_SENT | NOT_EVALUATED |
| UNKNOWN | Phản hồi chấp nhận hợp lệ | APPROVED |
| UNKNOWN | Phản hồi từ chối hợp lệ | DECLINED |
| UNKNOWN | Timeout local/mạng, mã chưa hiểu hoặc kết quả chưa rõ | UNKNOWN |
| APPROVED/DECLINED | Reversal được tạo hoặc nhận ACK | Không đổi |
| APPROVED/DECLINED | Phản hồi trùng cùng ý nghĩa | Không đổi |
| APPROVED/DECLINED | Phản hồi mâu thuẫn | Không đổi; review REQUIRED |

Phản hồi có mã lỗi kỹ thuật không mặc định DECLINED; mapping phải phân loại rõ.
Nếu chấp nhận nhưng không giải mã được số dư, có thể APPROVED và review REQUIRED; UI không hiển thị số dư tự tạo.
Kết quả gốc đến muộn sau reversal vẫn được lưu; trạng thái reversal độc lập, không tự đóng toàn bộ luồng.

## 5. cashOutcome
| Từ | Sự kiện/điều kiện | Sang | Hành động |
|---|---|---|---|
| NOT_ATTEMPTED | APPROVED đúng hạn, không review/reversal; xác nhận trả đủ | FULL_DISPENSED | Ghi sự kiện mô phỏng |
| NOT_ATTEMPTED | Cùng điều kiện; xác nhận không trả | NOT_DISPENSED | Ghi sự kiện, xem xét reversal |
| NOT_ATTEMPTED | DECLINED/UNKNOWN hoặc chấp nhận muộn | NOT_ATTEMPTED | Chặn thao tác trả tiền |
| FULL_DISPENSED/NOT_DISPENSED | Lặp cùng kết quả | Không đổi | Trả kết quả đã lưu |
| FULL_DISPENSED/NOT_DISPENSED | Yêu cầu đổi kết quả | Không đổi | Báo xung đột |
Cash khác NOT_ATTEMPTED không tự thay đổi businessOutcome. Nghiệp vụ khác dùng NOT_APPLICABLE.
NOT_DISPENSED là kết quả thiết bị xác nhận, không phải giá trị tự suy khi yêu cầu bị từ chối.
Cập nhật Cash và tạo reversal cùng khóa/version trên gốc để tránh vừa trả tiền vừa reversal.

## 6. Reversal: tách điều kiện được phép và kết quả
### 6.1 reversalEligibility (tính toán, không coi là kết quả giao dịch)
| Giá trị | Ý nghĩa |
|---|---|
| ALLOWED | Đủ quyền, dữ liệu và chính sách có phiên bản cho phép |
| BLOCKED | Vi phạm điều kiện xác định |
| NEEDS_REVIEW | Chưa đủ thông tin/chính sách |

Ví dụ:
- FAILED_NOT_SENT, thiếu gốc, sai môi trường, đã có reversal đang chạy/ACK: BLOCKED.
- TIMED_OUT, SENT_UNKNOWN, nhận timeout mạng, ngày settlement chưa rõ: NEEDS_REVIEW nếu chưa có quy tắc được xác nhận.
- Cash APPROVED + NOT_DISPENSED: ứng viên reversal; chỉ ALLOWED khi chính sách tích hợp cho phép.
- Balance: theo chính sách, không loại bỏ chỉ vì không chuyển tiền.
- Không dùng APPROVED đơn lẻ làm điều kiện đủ để reversal mọi giao dịch.
Eligibility được kiểm tra lại nguyên tử lúc tạo reversal; UI hiển thị ALLOWED trước đó không đảm bảo vẫn được gửi.

### 6.2 reversalOutcome (chỉ trên execution REVERSAL)
| Mã | Ý nghĩa |
|---|---|
| NOT_EVALUATED | Chưa gửi/chắc chắn chưa gửi |
| UNKNOWN | Đã bắt đầu gửi nhưng chưa xác định kết quả reversal |
| ACKNOWLEDGED | Nhận xác nhận theo giao diện; không chứng minh hoàn tiền |
| REJECTED | Nhận từ chối rõ theo mapping đã xác nhận |

| Từ | Sự kiện | Sang | Hành động |
|---|---|---|---|
| Chưa có execution | Người dùng xác nhận, eligibility ALLOWED | NOT_EVALUATED | Tạo execution riêng delivery ACCEPTED; liên kết gốc |
| NOT_EVALUATED | Bắt đầu gửi | UNKNOWN | Gửi theo snapshot gốc và mapping |
| UNKNOWN | Chắc chắn chưa gửi | NOT_EVALUATED | delivery FAILED_NOT_SENT |
| UNKNOWN | Nhận xác nhận hợp lệ | ACKNOWLEDGED | Giữ kết quả gốc |
| UNKNOWN | Nhận từ chối hợp lệ | REJECTED | Giữ kết quả gốc |
| UNKNOWN | Timeout hoặc gửi chưa rõ | UNKNOWN | Không tự tạo lần mới |
| UNKNOWN | Nhận ACK hợp lệ muộn | ACKNOWLEDGED | Giữ dấu vết timeout |
| ACKNOWLEDGED/REJECTED | Phản hồi trùng | Không đổi | Không lặp tác dụng |
| ACKNOWLEDGED/REJECTED | Phản hồi mâu thuẫn | Không đổi | review REQUIRED |

Trạng thái delivery áp dụng giống mục 3. Giao dịch gốc hiển thị danh sách/liên kết reversal, không thay APPROVED bằng REVERSED.
MVP không có trạng thái “đã hoàn tiền” hoặc SETTLED vì chưa có bằng chứng/sổ cái xác minh.
Các lần retry giao thức (nếu sau này cho phép) là send attempt có truy vết theo chính sách, không tự tạo giao dịch gốc mới.

## 7. reviewStatus
NONE → REQUIRED khi mâu thuẫn, thiếu mapping, tham chiếu không rõ hoặc tình huống cần quyết định.
REQUIRED → RESOLVED khi người có quyền ghi quyết định và bằng chứng.
RESOLVED → REQUIRED nếu có bằng chứng mới.
Resolve review không được biến UNKNOWN thành APPROVED/DECLINED bằng thao tác sửa tay không có bằng chứng.
Sự kiện xử lý review là bất biến; không xóa lý do cũ.

## 8. testVerdict
| Từ | Điều kiện | Sang |
|---|---|---|
| NOT_EVALUATED | Đủ bằng chứng và đúng mọi tiêu chí | PASS |
| NOT_EVALUATED | Có bằng chứng vi phạm tiêu chí | FAIL |
| NOT_EVALUATED | Hết cửa sổ đánh giá nhưng thiếu bằng chứng | INCONCLUSIVE |
| PASS/FAIL/INCONCLUSIVE | Đánh giá lại sau phản hồi mới | Tạo phiên bản đánh giá mới |
Một ca mong đợi timeout có thể PASS dù businessOutcome UNKNOWN. Một ca mong đợi chấp nhận không tự FAIL ngay chỉ vì app đóng.
Test verdict gắn expectationVersion, environment, evidence và evaluatedAt.
Không dùng PASS của mock để khẳng định kết nối WAY4.

## 9. Các tổ hợp và nhãn giao diện
| Tổ hợp | Nhãn đề xuất |
|---|---|
| ACCEPTED | Đã tiếp nhận |
| SENDING/WAITING_RESPONSE | Đang xử lý |
| FAILED_NOT_SENT | Không gửi được — chưa gửi tới hệ thống đích |
| SENT_UNKNOWN | Chưa xác định tình trạng gửi |
| TIMED_OUT + UNKNOWN | Hết thời gian chờ — chưa xác định kết quả |
| RESPONSE_RECEIVED + UNKNOWN | Đã nhận phản hồi — kết quả cần xác minh |
| APPROVED, không reversal | Được chấp nhận |
| DECLINED, không reversal | Bị từ chối |
| Cash APPROVED + NOT_ATTEMPTED | Được chấp nhận — chưa mô phỏng trả tiền |
| Cash APPROVED + FULL_DISPENSED | Mô phỏng trả tiền thành công |
| Cash APPROVED + NOT_DISPENSED | Được chấp nhận — mô phỏng không trả tiền |
| Có reversal UNKNOWN | Giữ nhãn gốc + Reversal chưa xác định |
| Có reversal ACKNOWLEDGED | Giữ nhãn gốc + Đã nhận xác nhận Reversal |
| Có review REQUIRED | Thêm nhãn Cần xác minh |
Luôn hiển thị môi trường và mã lần thực thi. Nhãn tổng hợp không thay thế các trạng thái độc lập trong database.

## 10. Khôi phục, đồng thời và bất biến
1. Restart: ACCEPTED chưa từng nhận quyền gửi có thể tiếp tục sau kiểm tra. SENDING còn treo phải SENT_UNKNOWN; không phát lại. WAITING_RESPONSE giữ deadline và tiến tới timeout nếu hết hạn.
2. Ghi trạng thái + sự kiện trong cùng giao dịch database. Không giữ transaction database suốt thời gian chờ mạng.
3. Mọi cập nhật dùng version/khóa; phản hồi, timer, thao tác Cash và reversal không ghi đè nhau.
4. Ghép phản hồi dùng cấu hình theo giao diện và môi trường, không chỉ dùng số tiền hoặc một STAN đơn lẻ.
5. Bản tin trùng được nhận diện theo danh tính giao thức và nội dung có ý nghĩa; trường hợp khác biệt/mâu thuẫn phải review.
6. Giữ thời điểm nhận và thời điểm xử lý riêng; không xóa lịch sử khi có sự kiện muộn.
7. Thay đổi terminal/mẫu không đổi snapshot; không lưu bí mật trong snapshot/bản tin trace.
8. Không có bước database nào đảm bảo nguyên tử với thao tác gửi TCP. Khoảng trống này phải thể hiện bằng SENT_UNKNOWN, không che bằng auto-retry.

## 11. Ví dụ timeline
### A. Retail timeout rồi chấp nhận muộn
ACCEPTED/NOT_EVALUATED → SENDING/UNKNOWN → WAITING_RESPONSE/UNKNOWN → TIMED_OUT/UNKNOWN → RESPONSE_RECEIVED/APPROVED.
timedOutAt vẫn giữ; phản hồi đánh dấu muộn. Nếu có reversal, hiển thị cả hai.

### B. Cash không trả tiền, reversal được xác nhận
Gốc: RESPONSE_RECEIVED/APPROVED; cash NOT_ATTEMPTED → NOT_DISPENSED.
Sau kiểm tra chính sách và xác nhận:
Reversal: ACCEPTED/NOT_EVALUATED → SENDING/UNKNOWN → WAITING_RESPONSE/UNKNOWN → RESPONSE_RECEIVED/ACKNOWLEDGED.
Gốc vẫn APPROVED, cash vẫn NOT_DISPENSED. Không tuyên bố hoàn tiền.

### C. Nhận timeout từ đối tác
delivery RESPONSE_RECEIVED; business UNKNOWN theo mapping. Không dùng TIMED_OUT local nếu ACQ đã nhận phản hồi đúng hạn.
Reversal phụ thuộc quy tắc loại timeout và bên chịu trách nhiệm.

### D. Restart trong khi ghi mạng
SENDING → SENT_UNKNOWN → TIMED_OUT nếu hết hạn không có phản hồi.
Không tự phát lại. Nếu phản hồi hợp lệ đến, chuyển RESPONSE_RECEIVED và lưu bằng chứng.

## 12. Kiểm tra trước khi triển khai
- Xác nhận mapping mã phản hồi cho cả giao dịch gốc và reversal.
- Xác nhận deadline, khóa ghép phản hồi, retry và nghĩa của ACK.
- Xác nhận ma trận quyền reversal theo nghiệp vụ, lý do, trạng thái, settlement.
- Kiểm thử race: timer/response, gửi hoàn tất/response, Cash/reversal, hai reversal, restart giữa gửi.
- Dùng mock kiểm tra trạng thái trước; tích hợp WAY4 được nghiệm thu riêng.

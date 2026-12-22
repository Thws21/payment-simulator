export const transactionWords = {
  assignCard: ['Phân công thẻ', 'Assign card'],
  assignedTester: ['Người phụ trách', 'Assigned to'],
  assignedTesterUsername: ['Người phụ trách', 'Assigned to'],
  unassignedCard: ['Admin', 'Admin'],
  testCardId: ['UUID thẻ thử', 'Test card UUID'],
  terminalId: ['UUID thiết bị', 'Terminal UUID'],
  requestedById: ['UUID người tạo', 'Creator UUID'],
  resultMessageId: ['UUID bản tin kết quả', 'Result message UUID'],
  lastEventId: ['Mốc sự kiện mới nhất', 'Latest event ID'],
  profile: ['Profile ISO', 'ISO profile'],
  acquirerId: ['Mã tổ chức thanh toán', 'Acquirer ID'],
  responseTimeoutMs: ['Thời gian chờ phản hồi (ms)', 'Response timeout (ms)'],
  stan: ['STAN', 'STAN'],
  rrn: ['RRN', 'RRN'],
  mti: ['MTI', 'MTI'],
  processingCode: ['Processing code', 'Processing code'],
  transmissionDateTime: ['Thời gian truyền ISO', 'ISO transmission time'],
  localTime: ['Giờ giao dịch ISO', 'ISO local time'],
  localDate: ['Ngày giao dịch ISO', 'ISO local date'],
  TRANSACTION_ACCEPTED: ['ACQ tiếp nhận giao dịch', 'ACQ accepted transaction'],
  DISPATCH_CLAIMED: ['Worker nhận xử lý', 'Worker claimed transaction'],
  SEND_INTENT_RECORDED: ['Ghi nhận ý định gửi', 'Send intent recorded'],
  WRITE_COMPLETED: ['Đã ghi bản tin lên kết nối', 'Message written to connection'],
  SEND_FAILED: ['Gửi thất bại', 'Send failed'],
  RESPONSE_TIMED_OUT: ['Hết thời gian chờ phản hồi', 'Response deadline passed'],
  DISPATCH_RELEASED: ['Kết thúc lượt xử lý', 'Dispatch released'],
  PREPARATION_FAILED: ['Không chuẩn bị được bản tin', 'Message preparation failed'],
  RESPONSE_DUPLICATE: ['Nhận phản hồi trùng', 'Duplicate response received'],
  RESPONSE_CONFLICT: ['Phản hồi có xung đột', 'Conflicting response received'],
  RESPONSE_UNEXPECTED: ['Phản hồi ngoài trạng thái chờ', 'Unexpected response'],
  RESPONSE_APPLIED: ['Áp dụng kết quả phản hồi', 'Response applied'],
  RESPONSE_LATE: ['Phản hồi đến muộn', 'Late response'],
  CASH_RESULT_RECORDED: ['Ghi nhận kết quả trả tiền', 'Cash delivery recorded'],
  REVIEW_NOTE_ADDED: ['Thêm ghi chú kiểm tra', 'Review note added'],
  TRANSACTION_REVIEWED: ['Đã đánh dấu kiểm tra', 'Marked reviewed'],
  REQUEST_TIMEOUT: [
    'Không nhận được phản hồi HTTP đúng hạn. Hãy tra cứu yêu cầu trước khi thử lại.',
    'The HTTP response timed out. Look up the request before retrying.'
  ],
  REQUEST_UNRESOLVED: [
    'Còn yêu cầu chưa rõ tiếp nhận. Hãy tra cứu hoặc thử lại đúng yêu cầu đang giữ.',
    'An unresolved request remains. Look up or retry the saved request.'
  ],
  RETAIL: ['Thanh toán', 'Retail'],
  CASH: ['Rút tiền', 'Cash Withdrawal'],
  BALANCE_INQUIRY: ['Vấn tin số dư', 'Balance Inquiry'],
  MINI_STATEMENT: ['Sao kê gần đây', 'Mini Statement'],
  REVERSAL: ['Reversal', 'Reversal'],
  chooseOperation: ['Chọn nghiệp vụ để bắt đầu.', 'Choose an operation to get started.'],
  retailHint: ['Thanh toán bằng thẻ tại POS.', 'Make a card payment at a POS.'],
  balanceHint: ['Tra cứu số dư khả dụng từ Issuer.', 'Check the available balance from the Issuer.'],
  cashHint: [
    'Mô phỏng rút tiền và xác nhận kết quả trả tiền.',
    'Simulate a withdrawal and confirm cash delivery.'
  ],
  miniHint: ['Xem tối đa 10 giao dịch gần đây từ Issuer.', 'View up to 10 recent entries from the Issuer.'],
  posHome: ['Trang chủ POS', 'POS home'],
  atmHome: ['Trang chủ ATM', 'ATM home'],
  device: ['Thiết bị', 'Terminal'],
  testCard: ['Thẻ thử', 'Test card'],
  chooseDevice: ['Chọn thiết bị', 'Select terminal'],
  chooseCard: ['Chọn thẻ thử', 'Select test card'],
  amountVnd: ['Số tiền (VND)', 'Amount (VND)'],
  amount: ['Số tiền', 'Amount'],
  continue: ['Tiếp tục', 'Continue'],
  confirmTransaction: ['Xác nhận giao dịch', 'Confirm transaction'],
  editInput: ['Sửa thông tin', 'Edit details'],
  cancelTransaction: ['Hủy giao dịch', 'Cancel transaction'],
  sending: ['Đang gửi yêu cầu…', 'Submitting request…'],
  newTransaction: ['Giao dịch mới', 'New transaction'],
  openDetail: ['Mở chi tiết', 'Open details'],
  inputStep: ['Nhập thông tin', 'Enter details'],
  confirmStep: ['Kiểm tra và xác nhận', 'Review and confirm'],
  resultStep: ['Tiến độ và kết quả', 'Progress and result'],
  beforeSend: [
    'Kiểm tra thiết bị, thẻ và số tiền trước khi xác nhận.',
    'Check the terminal, card and amount before confirming.'
  ],
  inputHint: [
    'Chọn thiết bị và thẻ dùng cho nghiệp vụ này.',
    'Select a terminal and card for this operation.'
  ],
  leavingReceived: [
    'Rời màn hình không hủy giao dịch đã tiếp nhận.',
    'Leaving this screen does not cancel an accepted transaction.'
  ],
  noDevices: [
    'Chưa có thiết bị khả dụng cho nghiệp vụ này.',
    'No terminals are available for this operation.'
  ],
  noCards: ['Chưa có thẻ thử hoạt động.', 'No active test cards are available.'],
  invalidAmount: ['Nhập số nguyên VND từ 1 đến 9.999.999.999.', 'Enter whole VND from 1 to 9,999,999,999.'],
  numericKeypad: ['Bàn phím số', 'Numeric keypad'],
  backspace: ['Xóa số cuối', 'Backspace'],
  clearAmount: ['Xóa số tiền', 'Clear amount'],
  pendingCommands: ['Yêu cầu chưa rõ tiếp nhận', 'Unresolved requests'],
  unresolvedHint: [
    'Chưa xác định ACQ đã tiếp nhận hay chưa. Tra cứu hoặc thử lại cùng yêu cầu; không tự tạo yêu cầu thay thế.',
    'ACQ acceptance is uncertain. Look up or retry the same request; do not create a replacement automatically.'
  ],
  resolveSubmission: ['Tra cứu yêu cầu', 'Look up request'],
  retrySubmission: ['Thử lại cùng yêu cầu', 'Retry same request'],
  notFoundYet: [
    'Chưa tìm thấy yêu cầu. Giữ nguyên key; bạn có thể tra cứu hoặc thử lại cùng nội dung.',
    'Request not found yet. Keep the key and look up or retry the same content.'
  ],
  storageUnavailable: [
    'Trình duyệt không lưu được yêu cầu. Giữ trang này mở cho đến khi xác định kết quả.',
    'The browser cannot save this request. Keep this page open until its outcome is known.'
  ],
  pendingKey: ['Mã yêu cầu', 'Request key'],
  recoveryAction: ['Khôi phục yêu cầu', 'Recover request'],
  transactionId: ['Mã giao dịch', 'Transaction ID'],
  performedAt: ['Thời gian thực hiện', 'Transaction time'],
  historyDetail: ['Chi tiết', 'Details'],
  historyResult: ['Kết quả', 'Result'],
  historySuccess: ['Thành công', 'Successful'],
  historyDeclined: ['Từ chối', 'Declined'],
  transactionType: ['Nghiệp vụ', 'Operation'],
  requestedBy: ['Người tạo', 'Created by'],
  deliveryStatus: ['Tiến độ truyền', 'Delivery status'],
  businessOutcome: ['Kết quả nghiệp vụ', 'Business outcome'],
  cashOutcome: ['Kết quả trả tiền', 'Cash delivery'],
  reversalOutcome: ['Kết quả Reversal', 'Reversal outcome'],
  reviewStatus: ['Kiểm tra', 'Review'],
  responseCode: ['Mã phản hồi (RC)', 'Response code (RC)'],
  resultTitle: ['Kết quả giao dịch', 'Transaction result'],
  ACCEPTED: ['Đã tiếp nhận', 'Accepted'],
  SENDING: ['Đang gửi', 'Sending'],
  WAITING_RESPONSE: ['Chờ phản hồi', 'Waiting for response'],
  FAILED_NOT_SENT: ['Chưa gửi được', 'Not sent'],
  SENT_UNKNOWN: ['Chưa rõ kết quả gửi', 'Send outcome unknown'],
  TIMED_OUT: ['Quá thời gian chờ', 'Timed out'],
  RESPONSE_RECEIVED: ['Đã nhận phản hồi', 'Response received'],
  NOT_EVALUATED: ['Chưa có kết quả', 'Not evaluated'],
  APPROVED: ['Được duyệt', 'Approved'],
  DECLINED: ['Bị từ chối', 'Declined'],
  UNKNOWN: ['Chưa rõ kết quả', 'Unknown'],
  NOT_ATTEMPTED: ['Chưa xác nhận trả tiền', 'Cash delivery not confirmed'],
  FULL_DISPENSED: ['Đã trả đủ tiền', 'Cash fully dispensed'],
  NOT_DISPENSED: ['Không trả được tiền', 'Cash not dispensed'],
  NONE: ['Không yêu cầu', 'Not required'],
  REQUIRED: ['Cần kiểm tra', 'Review required'],
  REVIEWED: ['Đã kiểm tra', 'Reviewed'],
  ACKNOWLEDGED: ['Đã nhận ACK', 'Acknowledged'],
  REJECTED: ['Bị từ chối', 'Rejected'],
  availableBalance: ['Số dư khả dụng', 'Available balance'],
  VALID: ['Dữ liệu hợp lệ', 'Valid data'],
  INVALID: ['Dữ liệu kết quả không hợp lệ', 'Invalid result data'],
  NOT_AVAILABLE: ['Không có dữ liệu kết quả', 'Result data unavailable'],
  OVERFLOW: ['Vượt giới hạn', 'Over limit'],
  BLOCKED_EMPTY: ['Chưa xác minh được sao kê rỗng', 'Empty statement not verified'],
  EMPTY: ['Không có giao dịch', 'No entries'],
  statementDate: ['Ngày', 'Date'],
  description: ['Nội dung', 'Description'],
  direction: ['Thu / Chi', 'Credit / Debit'],
  CREDIT: ['Thu', 'Credit'],
  DEBIT: ['Chi', 'Debit'],
  C: ['Thu', 'Credit'],
  D: ['Chi', 'Debit'],
  balanceAfter: ['Số dư sau giao dịch', 'Balance after entry'],
  resultQuality: ['Chất lượng dữ liệu', 'Data quality'],
  reversalAckHint: [
    'ACK chỉ xác nhận bản tin; không chứng minh Issuer đã hoàn tiền.',
    'An ACK confirms the message, not an Issuer refund.'
  ],
  historyIntro: [
    'Tra cứu giao dịch đã tiếp nhận và kết quả xử lý.',
    'Find accepted transactions and their outcomes.'
  ],
  fromDate: ['Từ ngày', 'From date'],
  chooseDate: ['Chọn ngày', 'Choose date'],
  invalidCalendarDate: ['Nhập ngày hợp lệ theo dd/mm/yyyy.', 'Enter a valid date as dd/mm/yyyy.'],
  toDate: ['Đến ngày', 'To date'],
  historyKeyword: ['UUID / STAN / RRN', 'UUID / STAN / RRN'],
  invalidHistoryKeyword: [
    'Nhập UUID đầy đủ, STAN 6 số hoặc RRN 12 số.',
    'Enter a full UUID, 6-digit STAN or 12-digit RRN.'
  ],
  invalidDateRange: [
    'Từ ngày phải trước hoặc bằng Đến ngày.',
    'From date must be on or before To date.'
  ],
  emptyHistory: ['Chưa có giao dịch phù hợp', 'No matching transactions'],
  refreshHistory: ['Tải giao dịch mới nhất', 'Load latest transactions'],
  historyRefreshHint: ['Nhấn tải lại để lấy giao dịch mới nhất.', 'Refresh to load the latest transactions.'],
  transactionDetail: ['Chi tiết giao dịch', 'Transaction details'],
  backHistory: ['Về lịch sử', 'Back to history'],
  snapshot: ['Thông tin tại thời điểm giao dịch', 'Transaction snapshot'],
  isoContext: ['Thông tin ISO', 'ISO context'],
  processingTimes: ['Các mốc xử lý', 'Processing times'],
  acceptedAt: ['Tiếp nhận', 'Accepted at'],
  sendStartedAt: ['Bắt đầu gửi', 'Send started'],
  responseDeadlineAt: ['Hạn phản hồi', 'Response deadline'],
  timedOutAt: ['Ghi nhận quá hạn', 'Timed out at'],
  responseReceivedAt: ['Nhận phản hồi', 'Response received'],
  originalTransaction: ['Giao dịch gốc', 'Original transaction'],
  reversalTransaction: ['Giao dịch Reversal', 'Reversal transaction'],
  timeline: ['Timeline xử lý', 'Processing timeline'],
  isoMessages: ['Bản tin ISO gửi / nhận', 'Outbound / inbound ISO messages'],
  reviewNotes: ['Ghi chú kiểm tra', 'Review notes'],
  sendAttempts: ['Các lần gửi', 'Send attempts'],
  noEntries: ['Chưa có dữ liệu.', 'No data yet.'],
  observedAt: ['Thời điểm quan sát', 'Observed at'],
  recordedAt: ['Thời điểm ghi nhận', 'Recorded at'],
  OUTBOUND: ['Gửi đi', 'Outbound'],
  INBOUND: ['Nhận về', 'Inbound'],
  OUT: ['Gửi đi', 'Outbound'],
  IN: ['Nhận về', 'Inbound'],
  confirmCash: ['Xác nhận kết quả trả tiền', 'Confirm cash delivery'],
  cashConfirmHint: [
    'Xác nhận đúng kết quả mô phỏng. Kết quả đã ghi không được đổi; không trả được tiền không tự tạo Reversal.',
    'Confirm the simulated delivery. A recorded outcome cannot be changed; non-delivery does not create a reversal automatically.'
  ],
  requestReversal: ['Yêu cầu Reversal', 'Request reversal'],
  reversalReason: ['Lý do Reversal', 'Reversal reason'],
  reversalConfirmHint: [
    'ACQ lấy thẻ, thiết bị và số tiền từ giao dịch gốc; kiểm tra lại điều kiện khi tiếp nhận.',
    'ACQ uses the original card, terminal and amount and rechecks eligibility on acceptance.'
  ],
  addReviewNote: ['Thêm ghi chú', 'Add note'],
  markReviewed: ['Đánh dấu đã kiểm tra', 'Mark reviewed'],
  reviewNote: ['Nội dung ghi chú', 'Review note'],
  reviewHint: [
    'Ghi chú không thay đổi kết quả tài chính của giao dịch.',
    'Notes do not change the financial outcome.'
  ],
  reviewUncertain: [
    'Chưa rõ ghi chú đã được lưu. Tải lại chi tiết và kiểm tra ghi chú trước khi gửi lại.',
    'Note acceptance is uncertain. Reload details and check notes before submitting again.'
  ],
  NOTE_ADDED: ['Thêm ghi chú', 'Note added'],
  MARKED_REVIEWED: ['Đánh dấu đã kiểm tra', 'Marked reviewed'],
  actionSaved: ['Đã ghi nhận thao tác.', 'Action recorded.'],
  staleDetails: [
    'Không tải được chi tiết mới nhất. Kết quả đang hiển thị có thể chưa đầy đủ; hãy tải lại trước khi thao tác.',
    'Latest details could not be loaded. Displayed information may be incomplete; refresh before taking action.'
  ],
  ACQ_NOT_READY: [
    'ACQ chưa sẵn sàng gửi giao dịch tới NAPAS.',
    'ACQ is not ready to send transactions to NAPAS.'
  ],
  AMOUNT_OUT_OF_RANGE: ['Số tiền ngoài phạm vi cho phép.', 'Amount is outside the allowed range.'],
  TERMINAL_UNAVAILABLE: ['Thiết bị không còn khả dụng.', 'Terminal is no longer available.'],
  TEST_CARD_UNAVAILABLE: ['Thẻ thử không còn khả dụng.', 'Test card is no longer available.'],
  TRANSACTION_TYPE_NOT_SUPPORTED: [
    'Thiết bị không hỗ trợ nghiệp vụ này.',
    'This terminal does not support this operation.'
  ],
  IDEMPOTENCY_CONFLICT: [
    'Key đã được dùng cho nội dung khác. Hãy tra cứu yêu cầu trước khi tiếp tục.',
    'This key was used with different content. Look up the request before continuing.'
  ],
  TRANSACTION_NOT_FOUND: [
    'Không tìm thấy giao dịch trong phạm vi được phép.',
    'Transaction not found within your access.'
  ],
  SUBMISSION_NOT_FOUND_YET: [
    'Chưa tìm thấy yêu cầu; chưa thể kết luận ACQ chưa tiếp nhận.',
    'Request not found yet; acceptance remains uncertain.'
  ],
  REVERSAL_POLICY_UNAVAILABLE: [
    'Chưa đủ điều kiện xác minh để gửi Reversal theo profile này.',
    'Reversal is unavailable until this profile is verified.'
  ],
  REVERSAL_NOT_ALLOWED: [
    'Giao dịch hiện không đủ điều kiện Reversal.',
    'This transaction is not currently eligible for reversal.'
  ],
  REVERSAL_ALREADY_EXISTS: [
    'Giao dịch đã có yêu cầu Reversal. Hãy tải lại chi tiết.',
    'A reversal already exists. Refresh the transaction details.'
  ],
  CASH_RESULT_NOT_ALLOWED: [
    'Hiện không được xác nhận trả tiền cho giao dịch này.',
    'Cash delivery cannot currently be confirmed.'
  ],
  CASH_RESULT_CONFLICT: [
    'Kết quả trả tiền đã được ghi khác với lựa chọn này.',
    'A different cash delivery outcome was already recorded.'
  ],
  TRANSACTION_REVIEW_NOT_REQUIRED: [
    'Giao dịch hiện không yêu cầu kiểm tra lại.',
    'This transaction no longer requires review.'
  ]
};

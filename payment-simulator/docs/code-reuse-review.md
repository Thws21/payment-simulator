# Rà soát và tái sử dụng code theo đặc tả mới

Giữ nền tảng hiện có, chuyển đổi theo từng task của kế hoạch mới. Đây là rà soát cấu trúc, luồng chính, tham chiếu và regression test; không phải chứng nhận mọi nhánh code đã đạt đặc tả mới.

| Thành phần | Quyết định | Căn cứ và việc tiếp theo |
| --- | --- | --- |
| auth, common, terminal, profile | Giữ và mở rộng | Có xác thực, lỗi API và catalog; bổ sung quyền dữ liệu số dư và capabilities |
| transaction và ports | Giữ và chỉnh | Lifecycle, repository, journal, snapshot và idempotency có kiểm thử; Worker hiện giả định một instance, cần claim bền vững khi mở rộng |
| iso8583 | Giữ và chỉnh | Tái sử dụng codec/framing/redactor; đối chiếu đủ 9 profile với các DE M/C/O và golden vectors độc lập |
| napas/connection | Giữ và chỉnh | Persistent reader/writer, reconnect, watchdog đã có; bổ sung sign-on/off/echo/key exchange và session READY, không đồng nhất TCP keepalive với echo |
| NapasRetailProfile, AcqIsoLabProfile, RetailIsoCodec | Giữ làm baseline lab | Không tính là NAPAS/WAY4 đã nghiệm thu; cần profile chính thức, security provider và hợp đồng framing |
| MockWay4Connector, MockBalanceReader, ManualMockReversalRules | Giữ cho mock | Thêm implementation tích hợp riêng, không dùng mock chứng minh số dư hoặc hoàn tiền Issuer |
| frontend/shared và session | Giữ | API client, pending submission, guard và formatter có thể tái sử dụng |
| useRetail.js | Chỉnh | Catch polling hiện chỉ báo lỗi và ngừng đọc; thêm backoff/retry chỉ đọc, revision guard chống response cũ, rà storage chỉ giữ tham chiếu |
| App.jsx, routes/mobile, workbenches | Thay từng phần | Hiện POS/Mobile/Admin, cần Thu ngân+POS cạnh nhau và ATM riêng. Chuyển luồng/capability trước khi gỡ route Mobile |
| CardInputFields và CardInputService | Chỉnh hợp đồng | Còn MANUAL_PAN và payload mã hóa của lab; đặc tả mới ưu tiên card reference/provider. Chưa xóa vì validator/transport/test đang phụ thuộc |
| API execution | Chỉnh đồng bộ | Resolve hiện POST /executions/resolve; đặc tả mới GET submissions/{key}. cash-outcome cần đối chiếu cash-result; giữ resolve chỉ đọc |
| History, Detail, Actions | Giữ và chỉnh | Thêm timeline đúng nguồn, phân quyền số dư, revision và liên kết reversal |
| Mini Statement | Xây mới | Chưa thấy parser/route/module Mini tương ứng trong cây source; cần DE48, empty/invalid/overflow và preview/in |
| SQL V1 đến V12 | Giữ | Không xóa/sửa migration đã áp dụng; bổ sung migration khi thay mô hình |
| Backend static demo | Giữ tạm | pom đóng gói fallback; SecurityConfig và RetailIntegrationTest còn tham chiếu demo.js/demo.css. Chỉ gỡ khi React bundle và smoke test thay thế được xác minh |
| Go peer, fault proxy, scripts, infra, vectors, tests | Giữ | Dùng regression và fault injection, không thay NAPAS Simulator bên phối hợp |
| Tài liệu cũ, evidence và nguồn NAPAS | Giữ | Lịch sử tham chiếu; chuẩn yêu cầu là bản Word đầy đủ DE và UI/UX mới |

## Đã xóa

94 file, khoảng 29,17 MB: ảnh/PDF preview dưới tmp/acq-design-word, tmp/acq-document và tmp/acq-ui-ux-render; ảnh trích trang nguồn có thể tạo lại; ba package-info.java rỗng của merchant, messaging, transfer. Không có class runtime trong ba file này; mô tả messaging còn chỉ đến vị trí SQL cũ.

Manifest từng file và SHA256 trước xóa: evidence/cleanup-manifest.json. Giữ script tạo tài liệu, DOCX đầu ra, nguồn PDF, tmp/igo8583-analysis, dữ liệu thử chưa xác định nguồn và dependency cache. Thay đổi chưa commit được xét theo giá trị và phụ thuộc, không tự động giữ chỉ vì chưa commit. Không xóa volume DB hoặc process đang chạy.

Sau khi xét diff chưa commit: giữ các thay đổi Cash/Balance/Reversal, tách repository/journal, matching MTI reversal và kiểm thử liên quan vì chúng đang được gọi. Bỏ reversalReason và mockScenario khỏi allowlist lưu pendingSubmission trong localStorage: không có consumer khôi phục đọc hai trường này; payload API trực tiếp vẫn giữ. loadPending làm sạch dữ liệu cũ nhưng giữ request key/execution ID, không tạo hoặc gửi lại giao dịch.

## Ánh xạ kế hoạch vào code giữ lại

Theo yêu cầu tái sử dụng mới, dùng backend thay acq, frontend thay web và vn.acq.simulator thay com.openway.acq trong đường dẫn dự kiến của plan. Không tạo source thứ hai hoặc đổi package hàng loạt. Các task vẫn cần evidence mới, không đánh dấu hoàn thành chỉ vì đã có file.

## Kiểm chứng

Frontend: 14 test PASS. Go mock: go test ./... PASS sau khi chạy ngoài giới hạn socket sandbox. Backend: xem evidence/reuse-test-results.json. Lỗi quyền Docker/socket của lượt chạy sandbox đầu không được coi là lỗi nghiệp vụ. Rà soát này chưa chứng minh tương thích NAPAS/WAY4 thật.

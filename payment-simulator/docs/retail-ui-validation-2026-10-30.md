# Nghiệm thu Retail UI và nền tảng dùng chung

Ngày 30/10/2026, môi trường `infra/retail-acceptance.compose.yaml`, ACQ một instance, Go persistent, thẻ từ fixture/VND/NO_PIN. Thao tác trực tiếp qua in-app browser với backend thật, không dùng mock fetch cho bằng chứng UI.

## 1. Kết quả ba công việc

| Công việc | Kết quả |
|---|---|
| 1. Nghiệm thu UI Retail | Đạt các ca B07 bên dưới; sửa lỗi giữ kết quả APPROVED cũ khi giao dịch mới mất HTTP response |
| 2. Chốt quy tắc bốn nghiệp vụ | Có [hợp đồng và ma trận theo PDF gốc](mvp-business-rules.md), phân biệt quyết định lab và điều kiện chặn tích hợp |
| 3. Tách nền tảng lưu dữ liệu | Repository giữ SQL execution/danh mục/attempt; Journal giữ nhật ký append-only/audit; SnapshotBuilder dựng snapshot; lifecycle giữ transaction và quyết định trạng thái |

Không đổi schema/migration hoặc API. Cash/Balance/Reversal vẫn chưa triển khai; PIN/MAC và policy tích hợp ngoài vẫn cần xác nhận.

## 2. Nghiệm thu trực tiếp trên trình duyệt

| Ca | Thao tác và quan sát | Kết quả |
|---|---|---|
| UI01 | Đăng nhập TESTER; danh mục POS/fixture/NO_PIN tải được; lựa chọn chưa hỗ trợ bị khóa | Đạt |
| UI02 | Nhập 234.567 VND, mở xác nhận, Quay lại rồi xác nhận lại; hiện terminal, masked PAN, môi trường | Đạt |
| UI03 | Hai giao dịch liên tiếp 123.456 và 234.567 VND có execution/key riêng; lịch sử hiện cả hai | Đạt |
| UI04 | POS → Mobile → Retail giữ execution `665de760-6f2b-4ac6-833f-519d13e7e67e` | Đạt |
| UI05 | Reload route sâu, đăng nhập lại: đọc đúng execution cũ | Đạt |
| UI06 | Gateway không chuyển request, trả 503: giữ khóa `dec9de9b-10f0-4e63-a63d-c30f401b66e6`, thiếu ID, form gửi bị khóa | Đạt |
| UI07 | Resolve 404 giữ khóa; đổi route, reload, đăng nhập lại vẫn giữ khóa và không tự tạo execution | Đạt |
| UI08 | Bấm Khép yêu cầu và mở form: backend khép khóa; gửi lần mới 567.891 VND được APPROVED | Đạt |
| UI09 | Backend nhận 678.901 VND nhưng gateway giữ response, trả 504: pending thiếu ID; vùng chi tiết không còn APPROVED của lần trước | Đạt sau sửa |
| UI10 | Mobile → POS khi pending thiếu ID: resolve tìm đúng `ac944203-ae85-41c8-9734-824b25fb5558`, giữ khóa `cc20ab29-240d-4bde-8723-eb013e9b5fa4` | Đạt |
| UI11 | Đóng tab, mở lại, đăng nhập: khôi phục cùng execution 678.901 VND | Đạt |
| UI12 | TESTER vào Admin thấy Không đủ quyền; ADMIN xem lịch sử, chi tiết và snapshot đã lọc | Đạt |

Mỗi ca phục hồi dùng cùng origin; 18081/18082/18083 có localStorage riêng. Reload/đóng tab yêu cầu đăng nhập lại vì JWT chỉ giữ trong bộ nhớ.

### Đối chiếu database sau thao tác

| Số tiền | Execution | Send attempts | Outbound |
|---|---|---|---|
| 123456 | 06f79ee7-074b-4514-b983-6bd56c9d5794 | 1 | 1 |
| 234567 | 665de760-6f2b-4ac6-833f-519d13e7e67e | 1 | 1 |
| 345678 | 2a30a1bd-83d4-47dc-8268-37cb601a23cf | 1 | 1 |
| 456789 | f0205840-7494-4365-9fcf-05b37afcd465 | 1 | 1 |
| 567891 | 1a2793f3-8311-4919-a1cf-19e307b6520d | 1 | 1 |
| 678901 | ac944203-ae85-41c8-9734-824b25fb5558 | 1 | 1 |

Sáu execution đều RESPONSE_RECEIVED/APPROVED. Hai dòng 345678/456789 là lượt kiểm tra proxy trước build UI cuối; bằng chứng sửa lỗi trên build cuối là 567891 → 678901. Khóa `dec9de9b-10f0-4e63-a63d-c30f401b66e6` có trong closed_submission_keys, không có execution và không có giao dịch 567890 VND.

Ảnh đã kiểm tra: [404 giữ pending](evidence/2026-10-30/pending-404.png), [mất response mới không hiện kết quả cũ](evidence/2026-10-30/pending-response-lost.png), [mở lại khôi phục execution](evidence/2026-10-30/retail-recovered.png).

## 3. Kiểm thử tự động và build

| Kiểm tra | Kết quả |
|---|---|
| `mvn test '-DforkCount=0'` | 98 tests đạt, 0 lỗi/thất bại/bỏ qua; PostgreSQL 17 Testcontainers, Flyway V1–V10 |
| Rollback mới | Execution/attempt/message/processing event/timeline rollback cùng nhau; close key/audit rollback cùng nhau |
| Bảo vệ journal | Ghi ngoài transaction bị từ chối bằng MANDATORY, không mở transaction riêng |
| `npm test` | 10 tests đạt, có hồi quy mất HTTP response của giao dịch thứ hai |
| Docker build | React production và JAR thành công; UI cuối có bản sửa stale detail |
| API–ACQ–Go | [12 kịch bản/14 executions](retail-persistent-validation-2026-10-30.json) đạt, gồm restart không phát lại |

ACQ–Go chạy sau refactor backend, trước thay đổi ba dòng frontend xóa chi tiết cũ; backend không đổi sau lượt đó. UI cuối được build lại và nghiệm thu riêng.

## 4. Chạy lại lỗi HTTP

Chạy Compose nghiệm thu và script tích hợp theo README để cấu hình binding Go. Tại thư mục dự án, mở từng terminal riêng:

```powershell
node tools/retail-ui-fault-proxy.mjs lost-response 18082
```

Mở `http://127.0.0.1:18082/pos/retail`. POST execution đầu tới backend nhưng response bị giữ; proxy trả 504. UI giữ pending thiếu ID. Tra cứu/đổi route phải khôi phục cùng execution.

```powershell
node tools/retail-ui-fault-proxy.mjs missing-request 18083
```

Mở `http://127.0.0.1:18083/pos/retail`. POST đầu không tới backend, proxy trả 503. Resolve 404 vẫn giữ khóa và khóa form; chỉ close-submission xác nhận tại backend mới mở form.

Mỗi proxy tiêm lỗi một lần. Dừng bằng Ctrl+C rồi chạy lại để reset. Kiểm tra stale detail: tạo một lần thành công, giữ trang mở, khởi động lại proxy cùng cổng ở lost-response rồi gửi giao dịch kế tiếp. Dùng tài khoản nghiệm thu trong README. Proxy chỉ bind loopback, upstream cố định 18081, không log header/body/token; không dùng với môi trường thật. Kết thúc phải dừng proxy.

Giới hạn: nghiệm thu desktop/in-app browser, chưa phải mọi browser hoặc thiết bị mobile vật lý; không xác nhận WAY4/NAPAS ngoài, tải nhiều instance hoặc nghiệp vụ chưa triển khai.

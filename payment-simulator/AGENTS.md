# Hướng dẫn phát triển ACQ Simulator

- Đọc docs/architecture.md và chọn bước nhỏ trong docs/project-roadmap.md trước khi mở rộng.
- Backend là một Spring Boot modular monolith; chưa tách microservices hoặc Maven module.
- Chia theo nghiệp vụ và trách nhiệm. POS/Mobile là kênh; Retail/Cash/Balance/Reversal là nghiệp vụ.
- Mọi cập nhật trạng thái execution chung đi qua transaction lifecycle. Handler không sửa trạng thái của nhau.
- transaction chỉ gọi port; không import adapter socket hay codec concrete.
- Nghiệp vụ mới chỉ được quảng bá trên UI/API khi có implementation, kiểm tra lỗi và quyền.
- Frontend là một React app. Route đặt trong routes; nghiệp vụ dùng chung đặt trong features; shared không chứa protocol rule.
- Frontend chỉ gọi API JSON và hiển thị dữ liệu đã lọc; ISO encode/decode thuộc backend.
- Resolve phải chỉ đọc. Không coi 404 là bằng chứng yêu cầu chưa tới backend.
- Không tự phát lại giao dịch tài chính hoặc bật auto Reversal vì timeout. Chỉ thực hiện khi policy đã được xác minh và scope cho phép.
- Giữ immutable snapshot, versioned config, lịch sử append-only và idempotency theo user+key.
- Không xuất raw PAN/PIN/track data/keys lên UI hoặc log. Inspector chỉ nhận trace đã lọc.
- Mã MTI/DE3/DE22/DE bắt buộc phải có nguồn đặc tả đúng profile; không dùng ví dụ đề xuất làm tiêu chuẩn.
- Comment code bằng tiếng Việt, giải thích mục đích và các điểm dễ nhầm.
- Kiểm tra tương ứng với thay đổi, đọc kết quả trực tiếp từ terminal và tóm tắt trong phản hồi; chưa xác minh để checklist trống. Tuân thủ quy định ở AGENTS.md tại root: không tự tạo log, ảnh minh chứng, file evidence hoặc báo cáo phụ.
- Không sửa migration đã áp dụng; thêm migration mới khi thay schema.
- Giữ tmp/igo8583-analysis và tmp/test.zip ngoài phạm vi sửa trừ khi người dùng yêu cầu.

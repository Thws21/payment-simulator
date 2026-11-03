# Quy định làm việc trên nhánh codex/acq-clean-baseline

Áp dụng cho toàn bộ repository và các công việc tiếp theo trên nhánh này.

- Chỉ tạo file phục vụ trực tiếp source code, kiểm thử, cấu hình hoặc tài liệu được người dùng yêu cầu. Ưu tiên cập nhật file hiện có thay vì tạo file phụ trùng nội dung.
- Không tự tạo file log, ảnh chụp màn hình, ảnh minh chứng, video, bản render, báo cáo kiểm thử, manifest, bản sao dự phòng hoặc tài liệu tổng kết trong repository. Chỉ tạo khi người dùng yêu cầu rõ loại đầu ra đó.
- Kết quả lệnh và kiểm thử được đọc trực tiếp từ terminal và tóm tắt trong phản hồi; không redirect sang file hoặc tạo thư mục evidence để lưu lại.
- Nếu công cụ bắt buộc sinh file tạm để hoạt động, sử dụng thư mục tạm của hệ điều hành ngoài repository và dọn sau khi dùng. Output tiêu chuẩn của build/test như target, dist, node_modules và coverage chỉ nằm trong thư mục đã được Git ignore; không tạo thêm bản sao và không commit chúng.
- Không tự tạo script dùng một lần trong repository. Ưu tiên chạy lệnh trực tiếp hoặc đặt script tạm ngoài repository.
- Trước khi kết thúc, kiểm tra git status và diff; chỉ giữ file liên quan trực tiếp đến yêu cầu, không stage hoặc commit output phát sinh không cần thiết.
- Không xóa source, tài liệu hoặc dữ liệu có sẵn chỉ vì quy định này; việc dọn file hiện hữu cần có phạm vi và căn cứ cụ thể.
- Nếu hướng dẫn con hoặc kế hoạch cũ yêu cầu tạo file evidence/log/ảnh tự động, áp dụng quy định này trước: xác minh qua terminal và báo kết quả trong phản hồi. Tài liệu người dùng yêu cầu vẫn được tạo theo yêu cầu đó.

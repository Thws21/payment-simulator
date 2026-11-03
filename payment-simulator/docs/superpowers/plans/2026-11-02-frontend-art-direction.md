# ACQ frontend art direction implementation plan

> **For agentic workers:** Use superpowers:executing-plans to implement task by task.

**Goal:** Thiết kế lại frontend theo đặc tả UI/UX, giữ route và hành vi nghiệp vụ hiện có.
**Architecture:** React/Vite hiện tại; thay shell, bố cục và CSS, giữ hook API/lifecycle. Framed sheet với nền xanh xám ACQ và bề mặt trắng; POS là phần tử nhận diện riêng.
**Tech Stack:** React 19, React Router, CSS, Vitest, Chrome CDP.
**Spec:** ../specs/dac-ta-ui-ux-pos-atm.md

## Global constraints
- Nội dung 16px, control cảm ứng tối thiểu 44px; breakpoint thu ngân/POS 1024px.
- Không đổi endpoint, route, idempotency hoặc tự gửi giao dịch.
- Không quảng bá capability chưa triển khai; không tạo PIN, số dư hay trạng thái kết nối giả.
- Giữ các thay đổi có sẵn của người dùng; không commit trong phiên này.

## Review focus
- Desktop/hẹp: không tràn trang, form và kết quả có nhãn rõ.
- Chọn thẻ và điều hướng không tạo execution.
- Xác nhận cuối vẫn là điểm gửi duy nhất; recovery/UNKNOWN giữ nguyên.
- Cash và Balance giữ khác biệt amount và kết quả thiết bị.
- Không coi mock/browser fixture là bằng chứng tích hợp backend.

## Tasks
- [x] Chụp baseline đăng nhập và workbench với fixture trình duyệt được gắn nhãn trong báo cáo.
- [x] Thiết kế shell và trang chọn nghiệp vụ: AppShell.jsx, app.css, PosHomeScreen.jsx, MobileHomeScreen.jsx.
- [x] Tách bố cục Retail thành Thu ngân/Thiết bị POS, giữ một form và modal xác nhận; kết quả/lịch sử bên dưới. Cải thiện hình thức Cash/Balance và chi tiết.
- [x] Chạy bộ test hiện có và build; chụp production ở 1440/1024/768/390, kiểm tra tràn và inspector.
- [x] Ghi bằng chứng, phạm vi chưa đáp ứng đặc tả vào báo cáo và roadmap.

## Ruling
Người dùng yêu cầu triển khai dựa trên đặc tả đã có sau đề xuất framed workspace; tiếp tục trực tiếp trong checkout hiện tại. Đây là thay đổi trình bày, không triển khai các API còn thiếu (connections, mini statement, capability catalog mới), swipe/PIN hay phiên khách mới. Không gọi vùng kết quả chung là màn hình thu ngân có phân quyền riêng.


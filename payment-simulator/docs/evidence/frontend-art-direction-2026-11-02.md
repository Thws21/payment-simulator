# Đánh giá và thiết kế lại frontend ACQ — 02/11/2026

Tham chiếu: `docs/superpowers/specs/dac-ta-ui-ux-pos-atm.md`. Phạm vi: trình bày frontend hiện có, giữ route/API và hành vi giao dịch. Không phải nghiệm thu đầy đủ đặc tả UI/UX hoặc kết nối NAPAS/WAY4.

## Định hướng

Design-taste-frontend: **framed-sheet**, seed **936854884**, không redraw. Nền xanh xám lấy từ nhận diện ACQ, sheet trắng, tương phản chữ rõ, viền nhẹ và không shadow trên panel. Giữ font hệ thống Segoe UI để có đầy đủ tiếng Việt và không phụ thuộc tải font bên ngoài. Điểm nhận diện là cặp Thu ngân / Thiết bị POS: thao tác nhập tiền và nguồn thẻ trở thành hai vùng riêng, thay vì một form dài bên cạnh một cột kết quả trống.

| Vấn đề trước | Thay đổi |
|---|---|
| Header xanh đậm chiếm nhiều chú ý, tiêu đề 40px | Header gọn, thương hiệu xanh, tiêu đề 28px/24px |
| Các khối bo lớn, bóng nhẹ và khoảng trắng thiếu mục đích | Khung làm việc trắng, radius nhất quán, viền nhẹ |
| Nhập tiền và dữ liệu thẻ trộn cùng form dài | Thu ngân 55% / POS 45% từ 1024px; dưới đó xếp đúng thứ tự |
| Kết quả rỗng kéo dài theo cột nhập liệu | Retail: kết quả thành vùng riêng bên dưới, trạng thái rỗng có nhãn |
| Link nghiệp vụ đều là nút xanh | Danh sách nghiệp vụ có mô tả và liên kết rõ |
| Footer tương phản 3:1 | Chữ phụ đậm hơn, inspector không còn cảnh báo tương phản |

Câu hỏi chính từng màn: Retail — chuẩn bị và xác nhận thanh toán ở đâu? Cash — tạo yêu cầu rút tiền và xem kết quả thiết bị ở đâu? Home — chọn nghiệp vụ nào? Admin — tra cứu giao dịch nào? Đăng nhập — vào môi trường kiểm thử bằng tài khoản nào?

## Bằng chứng

- `npm test`: **14/14 PASS** sau thay đổi, gồm pending/recovery, đổi route, Cash/Balance/Reversal và card input.
- `npm run build`: **PASS**, 64 modules.
- Chrome production preview: Retail, Cash, Home và Admin × 1440/1024/768/390px: **16 lượt, không tràn ngang, không Runtime exception**.
- Inspector production `/pos` (trước đăng nhập): **0 FAIL, 1 WARN**. Cảnh báo panel-void là khoảng trống dưới form đăng nhập trên sheet cao bằng viewport, chấp nhận để giữ form hữu hạn và shell ổn định. Trước đó có 4 cảnh báo (contrast, dev-server, hero-void, app-title-size).
- `git diff --check -- frontend`: không lỗi khoảng trắng; Git thông báo chuyển LF/CRLF theo cấu hình hiện tại.
- Ảnh xác thực sử dụng fetch fixture trong Chrome cô lập: tài khoản `tester`, thẻ che `************0014`, quầy thử, lịch sử rỗng. Không có dữ liệu fixture trong mã sản phẩm; không tạo giao dịch backend. Fixture không chứng minh tính đúng đắn tích hợp.
- Screenshot trước/sau: `.taste-skill/before/`, `.taste-skill/after/`; kiểm tra đăng nhập: `.taste-skill/after-inspect/`. Script tái lập: `.taste-skill/capture-workbench.mjs`.

## So sánh trực quan

| Desktop trước | Desktop sau |
|---|---|
| ![Retail trước](../../.taste-skill/before/retail-1440.jpg) | ![Retail sau](../../.taste-skill/after/retail-1440.jpg) |

| Mobile trước | Mobile sau |
|---|---|
| ![Mobile trước](../../.taste-skill/before/retail-390.jpg) | ![Mobile sau](../../.taste-skill/after/retail-390.jpg) |

Tự đánh giá theo rubric của skill: design 7, usability 7, creativity 7, content 8 → 7,1/10. Cải thiện rõ về phân cấp và nhận diện nghiệp vụ; còn dài khi cuộn trên mobile do giữ đầy đủ form/capability hiện có. Không dùng ảnh quảng cáo hoặc chart giả trong công cụ vận hành.

## Yêu cầu chưa triển khai trong lần thiết kế này

Không đánh dấu toàn bộ UXT đạt. Các bước bàn giao cục bộ/quẹt thẻ thành state machine, preview amount trên POS, mô hình ATM có bàn phím/khe tiền, phiên khách, biên lai/in lại, Mini Statement, trang connections, capability/catalog mới, polling revision, focus trap cho modal và kiểm tra phân quyền số dư thu ngân/khách cần triển khai riêng cùng hợp đồng API và kiểm thử tương ứng. Hiện kết quả là vùng tra cứu của người kiểm thử đã đăng nhập, không phải vùng thu ngân có phân quyền dữ liệu riêng. Nút “Chuyển đến thiết bị POS” chỉ cuộn tới vùng thẻ, không tạo execution.

Không đổi quy tắc gửi, recovery hay eligibility. Các thay đổi chưa commit. Những thay đổi backend và frontend có sẵn trước phiên được giữ nguyên.

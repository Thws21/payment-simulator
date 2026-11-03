# Đặc tả UI UX mô phỏng thanh toán thẻ từ tại POS và ATM

Tài liệu xác định giao diện và hành vi tương tác để phát triển Web mô phỏng giao dịch thẻ từ. Màn hình cửa hàng bố trí quầy thu ngân và thiết bị POS cạnh nhau; ATM sử dụng màn hình riêng. Các luồng bao phủ Retail Purchase, Cash Withdrawal, Balance Inquiry tại POS và ATM, Mini Statement và Reversal. Người thiết kế, lập trình và kiểm thử sử dụng các mã màn hình, yêu cầu và ca kiểm thử trong tài liệu để thống nhất cách triển khai.

Căn cứ nghiệp vụ là tài liệu Đặc tả kỹ thuật và kiểm thử Web POS ATM và ACQ Server, tệp dac-ta-ky-thuat-va-kiem-thu-acq-pos-atm-day-du-de.docx cùng thư mục. Các quy tắc ISO và trường M/C/O/ME/CE/OE giữ nguyên trong tài liệu đó. Tài liệu UI UX không thay thế bảng DE và không loại bỏ trường tùy chọn hoặc có điều kiện. Trường không nhập trên Web vẫn có thể được backend lấy từ catalog, profile, dữ liệu gốc hoặc response.

## 1 Mục tiêu và các quyết định thiết kế

Người sử dụng cần cảm nhận được thao tác thanh toán ở cửa hàng: thu ngân nhập tiền, khách xem số tiền, quẹt thẻ từ trên POS, xác nhận giao dịch và xem kết quả. Tại ATM, người dùng đưa thẻ vào đầu đọc, xác thực theo profile, chọn nghiệp vụ, xác nhận và nhận kết quả. Không yêu cầu mô phỏng bán hàng theo sản phẩm, tồn kho hay vận hành tiền thật.

Những quyết định đã thống nhất gồm bố trí thu ngân và POS cạnh nhau; ATM riêng; POS hỗ trợ cả thanh toán và vấn tin số dư. Vấn tin không nhập số tiền. Số dư chỉ hiện ở thiết bị dành cho khách và không hiện tại quầy thu ngân. Các giá trị, kích thước, cách chia bước và cơ chế quan sát đề xuất dưới đây là quyết định thiết kế của tài liệu, có thể điều chỉnh mà không đổi quy tắc nghiệp vụ.

| Phương án đã xem xét | Đặc điểm | Quyết định |
| --- | --- | --- |
| Thu ngân và POS cạnh nhau cùng một trang, ATM riêng | Theo dõi hai vai trò trên một máy; giữ được hình ảnh thiết bị | Được chọn cho giao diện chính |
| Mỗi thiết bị một trang hoặc cửa sổ | Tách biệt vai trò rõ hơn nhưng khó theo dõi liên tục khi demo | Không chọn làm bố cục mặc định |
| Một biểu mẫu đi qua từng bước | Dễ nhập liệu nhưng giảm cảm giác thao tác thiết bị | Chỉ dùng cách chia bước bên trong từng thiết bị |

Thành công của giao diện được đánh giá qua việc người dùng hoàn tất luồng mà không cần hiểu ISO 8583; phân biệt được từ chối với chưa xác định kết quả; không vô tình gửi trùng; và tra cứu được giao dịch sau khi mất kết nối hoặc tải lại trang. Không dùng nhãn thành công để che lỗi dữ liệu hoặc lỗi tích hợp.

## 2 Vai trò và tổ chức điều hướng

Các vai trò dưới đây mô tả góc nhìn tương tác. Việc chuyển vai trên một trang phục vụ demo không tạo ra ranh giới bảo mật giữa hai người dùng cùng trình duyệt. Nếu cần tách thu ngân và khách thành hai phiên có quyền riêng phải thiết kế bổ sung; trong phạm vi này số dư được ẩn khỏi vùng thu ngân, không cam kết riêng tư giữa hai người cùng nhìn một màn hình.

| Vai trò | Mục tiêu | Quyền hiển thị và thao tác |
| --- | --- | --- |
| Thu ngân | Tạo thanh toán hoặc yêu cầu vấn tin POS | Nhập tiền khi mua hàng; xem trạng thái và tham chiếu; không xem số dư, PIN hoặc track |
| Khách mô phỏng | Dùng POS hoặc ATM | Chọn thẻ test, quẹt hoặc đưa thẻ, xác nhận, xem kết quả phù hợp thiết bị |
| Người kiểm tra được cấp quyền | Quan sát luồng và xử lý sự cố | Xem lịch sử, trace đã lọc, trạng thái kết nối và eligibility reversal trong phạm vi quyền |

| Mã màn hình | Tên | Nội dung chính |
| --- | --- | --- |
| SCR 01 | Cửa hàng và POS | Vùng thu ngân bên trái, POS của khách bên phải; chọn nghiệp vụ và terminal |
| SCR 02 | ATM | Màn hình máy, đầu đọc thẻ, bàn phím, khe tiền, thẻ và biên lai mô phỏng |
| SCR 03 | Lịch sử giao dịch | Bộ lọc, phân trang, trạng thái xử lý và liên kết chi tiết |
| SCR 04 | Chi tiết giao dịch | Kết quả, thời gian, timeline, dữ liệu được phép xem, kết quả trả tiền và reversal |
| SCR 05 | Trạng thái kết nối | Khả năng sẵn sàng nghiệp vụ của ACQ và peer theo dữ liệu API |
| SCR 06 | Xác nhận reversal | Giao dịch gốc, lý do, điều kiện, xác nhận và kết quả child |

Thanh điều hướng gồm Cửa hàng, ATM, Lịch sử và Trạng thái. Tên môi trường test luôn nhìn thấy. Điều hướng giữa Cửa hàng và ATM không được đổi terminal hoặc dữ liệu của execution đã được tiếp nhận. Không tự gửi API giao dịch khi mở trang, chọn nghiệp vụ hoặc chọn thẻ. Chỉ hiển thị thao tác nghiệp vụ khi capability, quyền và trạng thái hệ thống cho phép; nếu không khả dụng phải giải thích lý do.

## 3 Bố cục và quy tắc hiển thị chung

| Mã yêu cầu | Thành phần | Đặc tả có thể kiểm tra |
| --- | --- | --- |
| UX 01 | Bố cục cửa hàng | Hai vùng có nhãn Thu ngân và Thiết bị POS; desktop từ 1024 px hiển thị cạnh nhau, vùng thu ngân khoảng 55 phần trăm, POS khoảng 45 phần trăm |
| UX 02 | Bố cục hẹp | Dưới 1024 px xếp thu ngân rồi POS; có nút chuyển đến thiết bị khi bàn giao yêu cầu; không tự gửi khi cuộn hoặc đổi bố cục |
| UX 03 | ATM | Ưu tiên màn hình hướng dẫn và hành động hiện tại; đầu đọc và khe tiền có nhãn; dưới 768 px xếp các vùng theo luồng; không ép mô hình máy thành chữ nhỏ |
| UX 04 | Độ rõ | Chữ nội dung tối thiểu 16 px; tương phản văn bản thường mục tiêu 4,5 trên 1; hành động có chữ và biểu tượng, không dùng riêng màu |
| UX 05 | Bàn phím và focus | Điều hướng được bằng Tab, Enter và Space theo loại control; focus rõ; hộp xác nhận giữ focus và trả focus khi đóng; thông báo trạng thái qua vùng live phù hợp |
| UX 06 | Vùng bấm | Control cảm ứng mục tiêu tối thiểu 44 x 44 px; bàn phím thiết bị không dùng phím nhỏ hơn chỉ để giữ hình dáng máy |
| UX 07 | Tiền và thời gian | Hiện số tiền cùng currency; định dạng theo locale tiếng Việt; ngày giờ có múi giờ trong chi tiết; không dùng giá trị hiển thị đã làm tròn làm đầu vào API |
| UX 08 | Đang tải và lỗi | Mỗi vùng có loading, rỗng, lỗi và tải lại chỉ đọc; không hiện dữ liệu cũ như dữ liệu hiện hành; không hiện lỗi kỹ thuật thô |
| UX 09 | Hoạt ảnh | Quẹt thẻ/đưa thẻ có chuyển động ngắn tùy chọn; luôn có nút tương đương; hỗ trợ giảm chuyển động; hoạt ảnh không quyết định thời điểm backend xử lý |
| UX 10 | Chờ xử lý | Phản hồi tương tác ngay sau bấm; có mã tham chiếu sau khi ACQ tiếp nhận; không dùng thanh tiến độ phần trăm giả và không suy kết quả từ hết đồng hồ |
| UX 11 | Phiên thao tác | Một yêu cầu chưa kết thúc trên mỗi thiết bị đang thao tác; người dùng có thể sang lịch sử; khóa gửi chỉ bổ trợ idempotency backend, không là cơ chế chống trùng duy nhất |

Không gán IP, port, thời hạn chờ, giới hạn tiền, số chữ số PIN hoặc mệnh giá ATM giả làm cấu hình thực tế. Giá trị minh họa chỉ xuất hiện trong chế độ phác thảo có nhãn. Giao diện tích hợp nhận capability và ràng buộc từ catalog/profile; thiếu cấu hình bắt buộc thì chặn có lý do.

## 4 Đặc tả màn hình cửa hàng và POS

### 4 1 Thành phần và dữ liệu

| Mã control | Vùng | Dữ liệu và hành vi |
| --- | --- | --- |
| POS 01 | Thu ngân | Chọn Retail Purchase hoặc Balance Inquiry theo capability; đổi nghiệp vụ chỉ khi chưa gửi |
| POS 02 | Thu ngân | Terminal TID và merchant MID từ catalog; hiển thị tên quầy dễ hiểu; khóa chọn sau khi tiếp nhận |
| POS 03 | Thu ngân | Amount chỉ hiện và bắt buộc với Retail; currency từ cấu hình; Balance ẩn control và không gửi amount; ACQ tạo DE4 theo profile |
| POS 04 | Thu ngân | Nút Chuyển sang POS chỉ bàn giao yêu cầu cục bộ; chưa tạo execution hoặc gửi ISO; cho sửa/hủy trước xác nhận cuối |
| POS 05 | Thiết bị khách | Hiện tên cửa hàng, nghiệp vụ và amount/currency nếu Retail; khi Balance ghi Vấn tin số dư, không hiện 0 đồng như số tiền mua hàng |
| POS 06 | Khu vực thẻ test | Chọn thẻ theo alias và PAN đã che; trình duyệt nhận card ID/token test, không nhận full PAN hoặc track; chọn thẻ không tự gửi |
| POS 07 | Khe quẹt | Kéo thẻ qua khe hoặc bấm Quẹt thẻ; hai thao tác cùng một chuyển trạng thái; quẹt lặp không tạo yêu cầu mới |
| POS 08 | PIN | Chỉ xuất hiện nếu profile yêu cầu; số ký tự, security mode và validation theo cấu hình; hiển thị dấu che và nút Xóa/Hủy/Xác nhận |
| POS 09 | Xác nhận khách | Hiện nghiệp vụ, thẻ che, terminal, số tiền/currency khi áp dụng và môi trường; nút Xác nhận gửi là điểm tạo yêu cầu API; chưa bấm thì chưa phát sinh giao dịch |
| POS 10 | Kết quả | Thành công, từ chối, chưa xác định và lỗi chưa gửi có câu chữ riêng; RC nếu được phép; nút chi tiết hoặc lịch sử |
| POS 11 | Biên lai | Mua hàng có số tiền, currency, thẻ che, TID, tham chiếu, thời điểm và kết quả; preview/in dùng dữ liệu execution đã lưu, không gửi lại ISO |
| POS 12 | Số dư | Balance thành công có dữ liệu hợp lệ mới hiện loại số dư, số tiền có dấu, currency và thời điểm nhận tại POS khách; quầy chỉ hiện trạng thái, không có số dư trong biên nhận thu ngân |

Số dư không nằm trong notification, tiêu đề trình duyệt hoặc thông báo đọc tự động toàn trang; vùng POS khách trình bày có chủ đích. Sau khi kết thúc phiên khách, xóa số dư khỏi vùng thiết bị. Xem lại dữ liệu số dư trong chi tiết chỉ dành cho actor có quyền; API phải lọc theo quyền tương ứng, không chỉ ẩn bằng CSS.

### 4 2 UC UX 01 Thanh toán mua hàng tại POS

| Thuộc tính | Đặc tả |
| --- | --- |
| Mục tiêu | Thu ngân nhập tiền và khách thanh toán bằng thẻ từ qua POS |
| Tiền điều kiện | Catalog hợp lệ, POS/MID và thẻ test khả dụng; quyền và security profile đáp ứng; kết nối đủ điều kiện gửi |
| Trình tự trước gửi | Chọn Retail và terminal → nhập tiền → Chuyển sang POS → chọn/quẹt thẻ → PIN khi áp dụng → màn hình xác nhận → Xác nhận gửi |
| Khi gửi | Tạo request key cho lần xác nhận; khóa sửa tiền/thẻ/terminal; ACQ tiếp nhận thì chuyển sang chờ theo execution ID |
| Kết quả | Retail APPROVED hiển thị thanh toán thành công và biên lai; DECLINED hiển thị từ chối và lý do đã map; UNKNOWN hướng dẫn tra cứu trước giao dịch tiếp |
| Hủy | Trước gửi: hủy yêu cầu cục bộ, cho sửa lại; sau gửi: chỉ rời màn hình, không gọi hành động hủy tài chính hoặc reversal ngầm |
| Ngoại lệ | Amount không hợp lệ báo tại trường; thiếu profile/khóa bắt buộc chặn; HTTP mất phản hồi resolve cùng key; không tự gửi lại giao dịch gốc |
| Truy xuất | UC 01, RT 01 đến RT 04, AP 01 đến AP 03 của đặc tả nghiệp vụ |

Amount dùng chuỗi số thập phân theo currency và exponent trong catalog, tránh chuyển đổi tiền bằng số thực nhị phân. Với VND không nhận phần lẻ khi profile quy định exponent bằng 0. Nhập 0, số âm, ký tự không hợp lệ hoặc vượt giới hạn cấu hình phải báo rõ; không tự cắt, sửa hoặc làm tròn mà không thông báo.

### 4 3 UC UX 02 Vấn tin số dư tại POS

| Thuộc tính | Đặc tả |
| --- | --- |
| Mục tiêu | Khách xem số dư trên POS mà không nhập số tiền |
| Tiền điều kiện | Terminal có Balance capability, thẻ/account và security profile hợp lệ |
| Trình tự | Chọn Balance → Chuyển yêu cầu sang POS → chọn/quẹt thẻ → PIN khi áp dụng → xác nhận vấn tin → gửi → chờ → hiển thị kết quả |
| Dữ liệu yêu cầu | Amount không hiện và không truyền giá trị tiền từ Retail trước đó; card/account selection theo catalog nếu profile cần |
| Dữ liệu response | Phân biệt số dư khả dụng và sổ cái theo dữ liệu trả về; không tự lấy số dư từ lịch sử ACQ hoặc tính từ giao dịch mua hàng |
| Thành công | Hiện từng loại số dư hợp lệ với currency, dấu C/D đã chuẩn hóa và thời điểm; 0 hợp lệ chỉ khi parser xác nhận dữ liệu đúng |
| Dữ liệu lỗi | APPROVED nhưng thiếu/hỏng/overflow dữ liệu số dư: giữ kết quả nghiệp vụ, thông báo không thể hiển thị số dư; không thay bằng 0, không dùng dữ liệu lần trước |
| Riêng tư | Thu ngân chỉ thấy Đang vấn tin, Vấn tin hoàn tất hoặc trạng thái lỗi; số dư và biên lai chứa số dư chỉ thuộc vùng khách có quyền |
| Truy xuất | UC 03 POS, BI 01 đến BI 05, BR 10 |

## 5 Đặc tả màn hình ATM

### 5 1 Thành phần và dữ liệu

| Mã control | Thành phần | Đặc tả |
| --- | --- | --- |
| ATM 01 | Màn hình chờ | Hướng dẫn Đưa thẻ từ vào đầu đọc; hiển thị môi trường test và trạng thái khả dụng; chọn terminal trước khi có yêu cầu |
| ATM 02 | Đầu đọc thẻ | Bấm Đưa thẻ test vào hoặc kéo thẻ vào khe; thẻ từ được đọc bằng thao tác đưa thẻ, không gọi là quét mã; thẻ chuyển trạng thái trong máy |
| ATM 03 | Bàn phím | Phím số, Xóa, Hủy và Xác nhận; mỗi bước chỉ bật control có nghĩa; Enter không bỏ qua bước xác nhận; PIN không hiển thị rõ |
| ATM 04 | Menu nghiệp vụ | Cash Withdrawal, Balance Inquiry, Mini Statement theo capability; kết thúc và trả thẻ luôn có trước gửi |
| ATM 05 | Chọn tài khoản | Chỉ hiện nếu catalog/profile có nhiều lựa chọn được phép; giá trị là ID/alias che; không tự gán account type khác profile |
| ATM 06 | Rút tiền | Mức tiền nhanh và nhập số khác theo hạn mức/mệnh giá cấu hình; không bịa giới hạn hoặc tồn quỹ; money validation tại Web và backend |
| ATM 07 | Xác nhận | Nghiệp vụ, terminal, thẻ che, tài khoản nếu áp dụng và amount/currency khi Cash; Xác nhận gửi mới tạo yêu cầu ACQ |
| ATM 08 | Khe nhận tiền | Trạng thái độc lập với kết quả tài chính; chỉ mở thao tác mô phỏng trả tiền khi backend cho phép; có lựa chọn Đã trả đủ và Không trả tiền cho người demo |
| ATM 09 | Biên lai | Preview hoặc in từ kết quả đã lưu; số dư/sao kê chỉ khi hợp lệ và đúng quyền; in không khởi tạo ISO mới |
| ATM 10 | Trả thẻ | Trước gửi kết thúc cục bộ; sau gửi kết thúc phiên giao diện nhưng giữ execution; việc trả thẻ không đổi kết quả tài chính; không cho thu hồi thẻ/nuốt thẻ giả khi chưa có policy |

### 5 2 UC UX 03 Rút tiền tại ATM

| Thuộc tính | Đặc tả |
| --- | --- |
| Tiền điều kiện | ATM/thẻ/account hợp lệ; profile bảo mật và kết nối sẵn sàng |
| Trình tự | Đưa thẻ → bước PIN theo profile → chọn Rút tiền → tài khoản nếu cần → nhập/chọn tiền → xác nhận cuối → gửi → chờ kết quả |
| Được chấp thuận | Hiện Được chấp thuận, chưa trả tiền; trạng thái thiết bị NOT_ATTEMPTED; chưa hiện Rút tiền hoàn tất |
| Trả đủ tiền | Người demo ghi FULL_DISPENSED qua thao tác thiết bị được backend cho phép; sau khi API xác nhận mới hiện đã trả đủ; bấm lặp giữ cùng kết quả |
| Không trả tiền | Ghi NOT_DISPENSED; hiện lỗi trả tiền, giữ kết quả tài chính; liên kết xử lý/reversal theo eligibility; không tự báo hoàn tiền |
| Mất phản hồi thiết bị | Đọc lại trạng thái cash-result; không ghi kết quả đối lập để thử lại; conflict phải tải trạng thái đã lưu và đưa thông báo |
| Không được trả tiền | DECLINED, UNKNOWN, approval muộn, review hoặc đang reversal: khóa thao tác dispense theo kết quả backend; không tự phát tiền khi response muộn đến |
| Kết thúc | Hiện kết quả thiết bị, biên lai thích hợp, nhận lại thẻ; không tự tạo giao dịch kế tiếp |
| Truy xuất | UC 02, CW 01 đến CW 05, DB 05, BR 11 |

Mô phỏng thu hồi thẻ khi quá giờ, trả tiền một phần, kẹt tiền và quản lý cassette chưa thuộc giao diện thiết bị này. Trường hợp kết quả ngoài FULL_DISPENSED/NOT_DISPENSED không được ép sang một trong hai; giữ trạng thái cần xử lý theo hợp đồng backend nếu phát sinh.

### 5 3 UC UX 04 Vấn tin số dư tại ATM

| Thuộc tính | Đặc tả |
| --- | --- |
| Trình tự | Đưa thẻ → PIN theo profile → Balance → tài khoản nếu cần → xác nhận → gửi → hiển thị kết quả |
| Đầu vào | Không nhập amount; không tái sử dụng amount từ Cash; terminal là ATM và profile Balance ATM |
| Kết quả | Dùng cùng quy tắc loại số dư, currency, dữ liệu thiếu, số 0 hợp lệ và overflow như POS; không dùng profile POS thay ATM |
| Kết thúc | Có thể về menu để chuẩn bị yêu cầu mới sau khi hoàn tất hoặc kết thúc và nhận thẻ; quay về menu không tự gửi |
| Truy xuất | UC 03 ATM, BI 01 đến BI 05 |

### 5 4 UC UX 05 Sao kê gần nhất tại ATM

| Thuộc tính | Đặc tả |
| --- | --- |
| Trình tự | Đưa thẻ → PIN theo profile → Mini Statement → tài khoản nếu cần → xác nhận → gửi → xem/in dữ liệu trả về |
| Nội dung | Giữ thứ tự do Issuer trả về; ngày, mô tả, ghi có/ghi nợ, amount và balance nếu hợp lệ; hiển thị tối đa theo profile, không tự lấy lịch sử ACQ làm sao kê |
| Dữ liệu rỗng | Chỉ hiện Không có giao dịch khi response rỗng hợp lệ đã được profile/vector xác nhận; thiếu dữ liệu không được suy là sao kê rỗng |
| Dữ liệu lỗi | Báo không thể hiển thị sao kê khi parse lỗi; không hiện dòng cắt dở như dữ liệu chuẩn; overflow hiển thị không xác định giá trị thay vì ép thành tiền |
| Preview và in | Dùng snapshot dữ liệu response đã được lọc; in lại không tạo execution; không in bản lỗi như biên lai thành công |
| Truy xuất | UC 04, MS 01 đến MS 05 |

## 6 Trạng thái và ngôn ngữ phản hồi

Giao diện không gom delivery, kết quả nghiệp vụ, chất lượng dữ liệu và kết quả thiết bị vào một nhãn duy nhất. Chi tiết trình bày riêng các khía cạnh này; nhãn dễ hiểu trên thiết bị được suy từ trạng thái backend đã chuẩn hóa. Không để Web tự diễn giải MTI hoặc DE39 để kết luận tài chính.

| Dữ kiện từ backend | Nhãn người dùng | Hành động và ràng buộc |
| --- | --- | --- |
| Chưa xác nhận gửi | Chưa gửi giao dịch | Được sửa/hủy cục bộ |
| Validation lỗi hoặc chứng minh chưa gửi | Chưa gửi được giao dịch | Chỉ ra trường/lý do; cho sửa; không gắn lỗi này cho trường hợp write chưa rõ |
| ACCEPTED | Đã tiếp nhận | Hiện tham chiếu, khóa xác nhận lại; chưa báo thanh toán thành công |
| Đang chờ response | Đang xử lý | Cho sang lịch sử, không có nút Gửi lại giao dịch gốc |
| APPROVED Retail | Thanh toán thành công | Hiện biên lai đúng dữ liệu và currency |
| APPROVED Balance hoặc Mini | Vấn tin hoàn tất hoặc Sao kê hoàn tất | Hiển thị nội dung chỉ khi quality hợp lệ; lỗi nội dung là thông báo riêng |
| APPROVED Cash | Được chấp thuận, chưa trả tiền | Chờ kết quả thiết bị; không đổi thành đã nhận tiền |
| DECLINED đã map | Giao dịch bị từ chối | Hiện lý do an toàn và RC nếu có; không tự retry |
| UNKNOWN hoặc mất phản hồi chưa resolve | Chưa xác định kết quả | Hướng dẫn tra cứu; không hiện Thất bại hoặc Thử thanh toán lại |
| Response muộn | Có cập nhật kết quả sau thời gian chờ | Cập nhật kết quả từ server, giữ dấu vết timeout và thời điểm; không kích hoạt lại dispense |
| Dữ liệu thiếu hoặc INVALID | Không thể hiển thị dữ liệu trả về | Giữ kết quả nghiệp vụ riêng; không thay số dư bằng 0 hay lấy cache cũ |
| Review hoặc conflict | Cần kiểm tra giao dịch | Giữ dữ liệu đã xác minh, khóa thao tác không an toàn; cung cấp tham chiếu |
| Reversal ACKNOWLEDGED | Đã nhận xác nhận bản tin đảo | Không hiển thị Đã hoàn tiền nếu chưa có bằng chứng Issuer tương ứng |

Thông báo lỗi có ba phần khi phù hợp: việc gì đang xảy ra, việc người dùng có thể làm và mã tham chiếu. Ví dụ timeout: “Chưa nhận được kết quả. Hãy tra cứu giao dịch TX… trước khi thực hiện lại.” Lỗi kết nối ban đầu: “POS chưa sẵn sàng gửi giao dịch. Kiểm tra kết nối hoặc liên hệ người vận hành.” Không hiển thị stack trace, raw message hoặc key material.

## 7 Lịch sử chi tiết và reversal

### 7 1 Lịch sử và chi tiết

| Mã yêu cầu | Thành phần | Đặc tả |
| --- | --- | --- |
| HIS 01 | Bộ lọc | Khoảng thời gian, thiết bị/terminal, nghiệp vụ, kết quả, tham chiếu; server phân trang; rỗng và lỗi tải là hai trạng thái riêng |
| HIS 02 | Danh sách | Thời điểm, execution ID, loại giao dịch, terminal, thẻ che, amount/currency khi có, trạng thái; Balance/Mini amount hiển thị dấu gạch, không 0 đồng |
| HIS 03 | Chi tiết | Request snapshot đã lọc, kết quả delivery/business/data/cash, RC/mapping, thời gian tiếp nhận/phản hồi/timeout và liên kết gốc/child |
| HIS 04 | Timeline | Các sự kiện tiếp nhận, gửi, phản hồi, timeout, cập nhật muộn, dispense và reversal theo server; không bịa mốc NAPAS/WAY4 khi không có evidence |
| HIS 05 | Trace kỹ thuật | Chỉ người có quyền xem; STAN/RRN/TRN, MTI, DE đã lọc và nguồn bằng chứng; giữ trường O/C có trong trace; không đưa editor ISO tự do vào luồng khách |
| HIS 06 | Phân quyền dữ liệu | Số dư/sao kê chỉ cho actor được phép; thu ngân không nhận chúng qua API/list/export/notification; không dùng ẩn control thay kiểm soát backend |
| HIS 07 | In lại | Chỉ dữ liệu đã lưu và được cấp quyền; có nhãn kết quả hiện tại, không gửi API tạo giao dịch; không xuất PIN, track hoặc keys |

### 7 2 UC UX 06 Yêu cầu reversal

| Thuộc tính | Đặc tả |
| --- | --- |
| Điểm vào | Chi tiết giao dịch gốc, ngoài thao tác thanh toán của khách; không có nút Hoàn tiền chung trên POS |
| Điều kiện | GET eligibility trả cho phép/chặn/cần review cùng lý do; actor có quyền; thông tin gốc và policy hợp lệ |
| Xác nhận | Hiện gốc, loại, amount/currency, thẻ che, trạng thái hiện tại, lý do đảo và cảnh báo ACK không chứng minh hoàn tiền; không cho sửa tiền/thẻ thành giao dịch khác |
| Khi gửi | Tạo child có key, khóa bấm lặp; backend kiểm tra lại eligibility và cạnh tranh với cash-result; nếu trạng thái thay đổi hiển thị lý do chặn mới |
| Kết quả | Hiện ACKNOWLEDGED, REJECTED hoặc UNKNOWN của child riêng; giữ nguyên kết quả và timeline gốc; liên kết hai chiều |
| Timeout | Không sinh reversal tự động tại Web; automation chỉ do backend theo policy đã xác minh; chưa có policy thì chặn hoặc đưa review |
| Truy xuất | UC 05, RV 01 đến RV 07, BR 09 và BR 15 |

## 8 Hợp đồng tương tác với ACQ và khôi phục phiên

| API | Điểm sử dụng UI | Quy tắc |
| --- | --- | --- |
| GET /api/catalog | Khởi tạo POS/ATM và lựa chọn | Chỉ nhận danh mục đã lọc, capabilities, amount/currency rules và security mode; lỗi thì không dùng mặc định giả |
| POST /api/executions | Xác nhận cuối Retail/Cash/Balance/Mini | Idempotency Key bắt buộc; body từ snapshot người dùng đã xác nhận; response tiếp nhận chưa phải kết quả nghiệp vụ |
| GET /api/submissions/{key} | Mất HTTP response hoặc khôi phục trang | Chỉ đọc, đúng actor; cùng key; 404 không chứng minh chưa gửi; không tự tạo key hoặc POST lại để dò |
| GET /api/executions và /{id} | Lịch sử, chi tiết, cập nhật kết quả | Chỉ đọc; phân quyền dữ liệu; client không hạ trạng thái mới xuống trạng thái cũ khi response đọc tới đảo thứ tự |
| POST /api/executions/{id}/cash-result | Kết quả trả tiền | Gửi đúng enum và key/idempotency theo hợp đồng; đọc lại khi uncertain; backend là nơi quyết định được thao tác hay không |
| GET /api/executions/{id}/reversal-eligibility | Chi tiết và xác nhận reversal | Hiện nguyên nhân dễ hiểu; eligibility cũ không đảm bảo POST được chấp nhận |
| POST /api/executions/{id}/reversals | Xác nhận reversal | Gốc cố định, key và policy; không tự phát từ trình duyệt khi đếm giờ hết |
| GET /api/connections | Chỉ báo và trang trạng thái | Phân biệt peer socket, session READY và nguồn quan sát; không suy Issuer sẵn sàng từ socket ACQ đã nối |

Đề xuất kỹ thuật cho giao diện là polling chỉ đọc khi đang mở execution: chu kỳ khoảng 2 giây, backoff tối đa 10 giây khi đọc lỗi, dừng khi không còn theo dõi hoặc đã có kết quả ổn định; mở lại trang luôn đọc mới. Chu kỳ này không là deadline nghiệp vụ; deadline lấy từ server. Chi tiết response có revision hoặc server sequence tăng đơn điệu để loại bản đọc cũ. Nếu hợp đồng hiện chưa có thì bổ sung trường quan sát này trước khi triển khai polling.

Trình duyệt chỉ giữ request key, execution ID và ngữ cảnh điều hướng không nhạy cảm theo actor để khôi phục sau reload; không lưu PIN, PIN block, full PAN, track, số dư hoặc sao kê trong storage. Sau đăng xuất xóa tham chiếu client; backend vẫn bảo toàn journal. Khi token hết hạn, yêu cầu đăng nhập lại và tiếp tục đọc theo quyền, không gửi lại nghiệp vụ.

Nếu HTTP response mất sau bấm xác nhận, UI giữ trạng thái chưa xác định tiếp nhận và resolve bằng key đã dùng. Đọc không thấy ngay thì tiếp tục hướng dẫn tra cứu theo policy, không bật lại nút xác nhận cũ như chưa gửi. Tại trang thiết bị, chuyển terminal, tạo phiên khách mới hoặc rời trang sau gửi không có tác dụng hủy giao dịch. UNKNOWN chưa được giải quyết phải có cảnh báo và tham chiếu; mọi giao dịch mới đều là ý định mới có xác nhận riêng.

## 9 Trạng thái kết nối và bảo mật giao diện

| Mã yêu cầu | Nội dung | Hành vi |
| --- | --- | --- |
| CON 01 | Socket và session | Hiện Đã kết nối TCP riêng với Sẵn sàng nghiệp vụ; ESTABLISHED không tự biến thành READY |
| CON 02 | Chặng NAPAS WAY4 | Chỉ hiển thị khi có dữ liệu quan sát từ NAPAS hoặc nguồn được cấp; nếu không có ghi Chưa có thông tin, không tô xanh suy diễn |
| CON 03 | Mất kết nối khi pending | Giữ tham chiếu và trạng thái server; không kết luận mọi giao dịch pending đều thất bại hoặc tự gửi lại |
| CON 04 | Trang vận hành | Peer alias, trạng thái, lần cập nhật và lỗi đã lọc; endpoint cụ thể chỉ khi quyền cho phép; không có key/secret |
| SEC 01 | Dữ liệu test | Nhãn môi trường test luôn hiện; thẻ được chọn bằng ID có dữ liệu nhạy cảm tại backend; không gửi full track xuống Web để làm animation |
| SEC 02 | PIN | Không ghi log, analytics, URL, storage hoặc trace; xóa sau chuyển bước/hủy; không đưa PIN block ra UI |
| SEC 03 | Chế độ bảo mật | Bàn phím nhập số bất kỳ chỉ thuộc prototype có nhãn; bản tích hợp phải có provider/profile được cấp hoặc ngoại lệ lab được duyệt; thiếu thì chặn nghiệp vụ yêu cầu PIN/MAC |
| SEC 04 | Phạm vi PIN Web | Hợp đồng hiện tại không tự cho phép truyền PIN rõ tới ACQ; cơ chế nhập PIN test, tạo block và cấp khóa cần thiết kế riêng theo provider trước khi bật nhập PIN tích hợp |
| SEC 05 | Demo kịch bản | Bộ chọn approved/declined/timeout và nút ghi trả tiền chỉ ở công cụ mô phỏng được phân quyền; không can thiệp kết quả Issuer hoặc xuất hiện như tùy chọn thanh toán của khách |

## 10 Đặc tả kiểm thử UI UX

Các ca dưới đây kiểm thử giao diện và liên kết với yêu cầu nghiệp vụ. Kiểm thử bằng mock chứng minh cách hiển thị với fixture; chỉ kiểm thử tích hợp mới chứng minh luồng ACQ NAPAS WAY4. Các fixture phải có cả trường optional/conditional khi áp dụng; không xóa trường để test UI dễ hơn.

| Mã ca | Điều kiện và thao tác | Kết quả mong đợi |
| --- | --- | --- |
| UXT 01 | Mở Cửa hàng tại 1440, 1024, 768 và 390 px | Hai vùng cạnh nhau ở desktop; màn hẹp xếp đúng thứ tự, control không chồng, không mất nội dung |
| UXT 02 | Chọn thẻ/nghiệp vụ/terminal, chuyển yêu cầu sang POS nhưng chưa xác nhận cuối | Không có POST tạo execution hoặc ISO; chỉ thay đổi trạng thái giao diện |
| UXT 03 | Retail nhập tiền hợp lệ, quẹt thẻ và xác nhận | Số tiền/currency nhất quán thu ngân, POS, body và kết quả; đúng một ý định gửi |
| UXT 04 | Nhập 0, âm, phần lẻ không hỗ trợ, ký tự và vượt giới hạn | Báo lỗi tại trường; không im lặng làm tròn/cắt; không gửi yêu cầu |
| UXT 05 | Quẹt lặp, double click xác nhận, Enter liên tiếp | Một execution theo key; trạng thái chờ rõ; không đổi snapshot |
| UXT 06 | POS Balance sau một Retail có amount | Amount bị ẩn và không gửi; dùng profile POS Balance, không còn tiền mua hàng |
| UXT 07 | Balance POS hợp lệ, số dư dương/âm/0 và nhiều loại số dư | Đúng loại, dấu, currency, thời điểm; chỉ vùng khách hiển thị; thu ngân/API theo quyền không lộ số dư |
| UXT 08 | Balance decline, thiếu DE54, malformed hoặc overflow | Không hiển thị số dư giả/0/cache cũ; kết quả nghiệp vụ và quality riêng |
| UXT 09 | PIN bắt buộc, tùy chọn và provider chưa cấu hình | Hiện bước đúng profile; không dùng số bất kỳ giả xác thực trong tích hợp; thiếu provider chặn có lý do |
| UXT 10 | ATM đưa thẻ, chọn Cash, nhập tiền và xác nhận | Đúng thứ tự; amount đúng; không gửi trước xác nhận; đúng terminal ATM |
| UXT 11 | Cash approved đúng hạn | Hiện chấp thuận nhưng chưa trả tiền; NOT_ATTEMPTED; chưa hiện hoàn tất rút tiền |
| UXT 12 | Ghi trả đủ hai lần rồi ghi không trả | Lặp cùng kết quả không lặp tác dụng; ghi trái ngược conflict; UI giữ kết quả server |
| UXT 13 | Không trả tiền sau approval | Hiện NOT_DISPENSED, hướng dẫn xử lý; không báo đã nhận tiền hoặc đã hoàn tiền; reversal theo eligibility |
| UXT 14 | Cash decline/timeout/late approval/review/reversal | Không có thao tác phát tiền; late response không tự phát tiền |
| UXT 15 | Balance ATM và POS cùng thẻ | Cùng quy tắc dữ liệu nhưng đúng capability/profile của từng thiết bị |
| UXT 16 | Mini hợp lệ, 0 dòng hợp lệ, thiếu/hỏng và overflow | Giữ thứ tự Issuer; phân biệt rỗng với lỗi; không thay bằng lịch sử ACQ hoặc ép tiền overflow |
| UXT 17 | In/preview/in lại kết quả từ POS hoặc ATM | Dữ liệu đúng quyền, thẻ che, trạng thái chính xác; không POST nghiệp vụ mới |
| UXT 18 | Hủy trước gửi và rời trang sau gửi | Trước gửi hủy cục bộ; sau gửi không hủy tài chính; vẫn tra được execution |
| UXT 19 | Mất HTTP sau commit, reload hoặc token hết hạn | Resolve cùng actor/key, không tự replay; đăng nhập lại đọc được theo quyền; 404 không bật gửi lại |
| UXT 20 | Local timeout và NAPAS trả response timeout Issuer | UI theo kết quả backend đã phân loại; không gộp hai trường hợp hoặc tự tạo reversal |
| UXT 21 | Response muộn hoặc hai lần polling trả đảo thứ tự | Kết quả mới không bị ghi đè bởi bản cũ; còn dấu vết timeout và thời điểm cập nhật |
| UXT 22 | Reversal eligible, blocked, đổi trạng thái lúc xác nhận | Hiện lý do, kiểm tra lại ở backend; chặn đúng race với cash-result; gốc/child riêng |
| UXT 23 | Child reversal ACK/reject/timeout | Câu chữ đúng ý nghĩa; ACK không hiển thị Đã hoàn tiền; child UNKNOWN không sửa gốc thành thất bại |
| UXT 24 | TCP nối nhưng session chưa READY; thiếu dữ liệu chặng Issuer | Không báo sẵn sàng sai; không suy WAY4 online; chặn gửi hoặc giải thích theo backend policy |
| UXT 25 | Actor khác mở execution hoặc thu ngân tra số dư/export | Backend từ chối/lọc đúng quyền; không chỉ ẩn UI; không rò số dư qua biên lai/notification |
| UXT 26 | Kiểm tra request/response, DOM, console, storage, trace và bản in | Không có full PAN/track/PIN/keys; request key/execution ID là tham chiếu không nhạy cảm; PIN xóa khỏi state sau dùng |
| UXT 27 | Dùng bàn phím, focus, screen reader và giảm chuyển động | Hoàn tất được thao tác; lỗi có nhãn; trạng thái được thông báo phù hợp; không đọc số dư toàn trang; animation có nút thay thế |
| UXT 28 | API đọc lỗi, catalog rỗng, timeout tải và dữ liệu cũ | Loading/rỗng/lỗi riêng; retry chỉ đọc; không dùng mặc định giả hoặc dữ liệu cũ như mới |

## 11 Truy xuất yêu cầu và điều kiện triển khai

| Nghiệp vụ hoặc nhóm | Màn hình và yêu cầu | Ca UI UX | Liên kết đặc tả nghiệp vụ |
| --- | --- | --- | --- |
| Retail POS | SCR 01, UC UX 01, POS 01 đến 11 | UXT 02 đến 05, 17 đến 21 | UC 01, RT, AP |
| Balance POS | SCR 01, UC UX 02, POS 12 | UXT 06 đến 09, 15, 25 | UC 03 POS, BI |
| Cash ATM | SCR 02 và 04, UC UX 03 | UXT 10 đến 14 | UC 02, CW, DB 05 |
| Balance ATM | SCR 02, UC UX 04 | UXT 08, 09, 15 | UC 03 ATM, BI |
| Mini Statement | SCR 02 và 04, UC UX 05 | UXT 16, 17 | UC 04, MS |
| Reversal | SCR 04 và 06, UC UX 06 | UXT 13, 20, 22, 23 | UC 05, RV |
| Theo dõi và recovery | SCR 03 đến 05, HIS, CON | UXT 18 đến 25, 28 | UC 06, CN, MT, AP |
| Khả dụng và bảo mật | UX, SEC | UXT 01, 09, 25 đến 28 | UI, SC, BR 14 |

Có thể thiết kế và kiểm thử giao diện bằng fixture đã gắn nhãn trước khi đủ điều kiện tích hợp. Tuy nhiên không quảng bá capability chưa được triển khai/kiểm thử như chức năng sẵn sàng. Bản phác thảo chỉ giúp thống nhất bố cục; những chỗ đơn giản hóa như gửi ngay sau quẹt, PIN bấm số bất kỳ hoặc số dư mẫu không thay thế các bước xác nhận, security profile và kiểm tra dữ liệu trong tài liệu này.

Những đầu vào cần từ hợp đồng tích hợp gồm catalog terminal/thẻ/account và currency; cấu trúc kết quả chuẩn hóa với data quality, cash eligibility, response revision; quyền truy cập và lọc số dư; policy timeout/reversal; cùng cơ chế PIN/MAC đã được duyệt. Khi đầu vào còn thiếu, giao diện thể hiện chưa khả dụng hoặc cần cấu hình. Không tự điền giá trị minh họa thành điều kiện nghiệp vụ đã được xác nhận.

Chi tiết mỹ thuật như font hệ thống, icon, tỉ lệ mô hình máy và hoạt ảnh ngắn được để cho người thiết kế quyết định trong các ràng buộc khả dụng của tài liệu. Không yêu cầu CRUD quản trị đầy đủ, editor ISO tùy ý, mô phỏng HSM thật, quản lý tiền thật hoặc chức năng bán hàng ngoài tạo yêu cầu thanh toán.

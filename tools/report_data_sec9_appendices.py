# -*- coding: utf-8 -*-
"""
Module: tools/report_data_sec9_appendices.py
Chứa dữ liệu mở rộng cho:
- Mục 9: Phân tích Quản trị Rủi ro & Ma trận Đánh giá Rủi ro Kho Xa xỉ phẩm
- Mục 10: Tiêu chuẩn Bảo mật Thông tin, Cơ chế Phục hồi & Nhật ký Kiểm toán
- Mục 11: Bảng Danh mục 15 Mã Ngoại lệ Kỹ thuật & Xử lý Lỗi Toàn hệ thống
- Mục 12: Lộ trình Phát triển Nâng cấp Công nghệ Tương lai (2026 - 2028)
- Bản Cam kết Bản quyền & Đạo đức Học thuật
Nhằm nâng cấp Báo cáo Master ChronoVault WMS đạt chuẩn 95 - 100 trang A4 theo chuẩn ĐH Kiến trúc Đà Nẵng.
"""

SEC9_RISK_MANAGEMENT_TEXT = """9. QUẢN TRỊ RỦI RO VÀ CHIẾN LƯỢC ĐẢM BẢO AN TOÀN VẬN HÀNH KHO XA XỈ PHẨM

9.1. ĐẶC THÙ RỦI RO TRONG QUẢN LÝ KHO ĐỒNG HỒ CAO CẤP B2B:
Khác với kho hàng tiêu dùng thông thường nơi rủi ro chủ yếu là hỏng hóc bao bì hoặc hết hạn sử dụng, kho hàng đồng hồ cao cấp đối mặt với những rủi ro có tính chất đặc biệt nghiêm trọng do giá trị tài sản tập trung quá lớn trong một không gian vật lý nhỏ. Một chiếc đồng hồ Patek Philippe Grandmaster Chime hay Richard Mille có thể có giá trị bằng cả một kho hàng bách hóa tổng hợp.
Do đó, hệ thống ChronoVault WMS xây dựng Khung Quản trị Rủi ro Toàn diện (Comprehensive Risk Governance Framework) theo tiêu chuẩn ISO 31000, nhận diện và thiết lập các chốt chặn kỹ thuật tự động để loại bỏ hoàn toàn các rủi ro vận hành trọng yếu:
1. Rủi ro gian lận nội bộ và tráo đổi hàng giả (Internal Collusion & Counterfeit Swapping): Nhân viên kho hoặc nhân viên giao vận có thể thông đồng tráo đổi đồng hồ chính hãng bằng các phiên bản đồng hồ nhái tinh xảo (Super Clone 1:1) trong quá trình soạn hàng hoặc di dời ngăn kệ.
2. Rủi ro thông đồng công nợ đại lý (Credit Fraud & Collusion): Kế toán kho hoặc nhân viên bán hàng cố tình phê duyệt đơn hàng xuất sỉ cho các đại lý đã nợ quá hạn mức hoặc có dấu hiệu mất khả năng thanh toán để nhận hoa hồng bất chính.
3. Rủi ro thất lạc, nhầm lẫn vị trí ngăn kệ (Bin Misplacement): Do đồng hồ có kích thước hộp tương đồng, việc đặt nhầm ô Bin K1 sang K2 dẫn tới việc tìm kiếm mất hàng giờ đồng hồ hoặc báo sai lệch tồn kho vật lý.
4. Rủi ro hư hại cơ học do rung chấn và sốc nhiệt (Movement Shock & Environmental Damage): Đồng hồ cơ khí cơ học Thụy Sỹ rất nhạy cảm với từ trường, chấn động mạnh và độ ẩm cao. Kho lưu trữ bắt buộc phải kiểm soát điều kiện vật lý nghiêm ngặt.
5. Rủi ro mất kết nối mạng và xung đột dữ liệu (Offline Outage & Concurrency Conflicts): Môi trường kho ngầm hoặc tủ sắt dày có thể làm suy hao sóng Wi-Fi, khiến các thao tác ghi nhận dữ liệu bị gián đoạn hoặc gây sai lệch tồn kho khi nhiều nhân viên cùng xuất nhập."""

SEC9_RISK_MATRIX_HEADERS = [
    "Mã RR", "Tên Rủi ro Vận hành", "Tác động (1-5)", "Xác suất (1-5)", "Cấp độ Rủi ro", "Chốt chặn Kỹ thuật & Ràng buộc Hệ thống"
]

SEC9_RISK_MATRIX_DATA = [
    ["RR-01", "Tráo đổi hàng giả / Super Clone 1:1", "5 (Nghiêm trọng)", "2 (Hiếm khi)", "Cao (10)", "Ép buộc quét Camera ML Kit đối soát mã Serial laser độc bản ở 100% các bước Nhập - Lưu ô - Xuất kho."],
    ["RR-02", "Xuất hàng vượt hạn mức nợ B2B", "5 (Nghiêm trọng)", "3 (Trung bình)", "Rất cao (15)", "Thuật toán Hard Lock tại CSDL Room: Khóa cứng nút 'Phê duyệt', không cho phép tạo lệnh Picking nếu nợ vượt mức."],
    ["RR-03", "Bỏ sót hoặc ghi nhận trùng mã Serial", "4 (Đáng kể)", "3 (Trung bình)", "Cao (12)", "Cơ chế chống trùng 2 lớp: Set băm (RAM) + Ràng buộc UNIQUE INDEX trên cột serial_number (SQLite)."],
    ["RR-04", "Đặt nhầm vị trí ô Bin tủ sắt K1/K2", "3 (Trung bình)", "4 (Thường gặp)", "Cao (12)", "Bản đồ nhiệt ma trận ô kệ hiển thị 3 màu cảnh báo: Xanh (Còn trống) - Vàng (Gần đầy) - Đỏ (Đầy). Quét QR mã Bin khi đặt."],
    ["RR-05", "Tranh chấp đơn hàng khi 2 đại lý cùng mua", "4 (Đáng kể)", "3 (Trung bình)", "Cao (12)", "Cơ chế Khóa giữ chỗ Reservation Engine: Đổi trạng thái AVAILABLE -> RESERVED ngay khi phê duyệt trong Transaction."],
    ["RR-06", "Hư hỏng máy móc cơ khí do sốc chấn", "4 (Đáng kể)", "2 (Hiếm khi)", "Trung bình (8)", "Khai báo trường condition_grade và quality_state. Nếu phát hiện trầy xước/lỗi, chuyển trạng thái DEFECTIVE cách ly."],
    ["RR-07", "Thất thoát do chênh lệch kiểm kê định kỳ", "4 (Đáng kể)", "3 (Trung bình)", "Cao (12)", "Quy trình kiểm kê 5 bước: Khóa ô Bin tạm thời, quét đối soát camera, tự động tính toán Surplus/Deficit theo đại số tập hợp."],
    ["RR-08", "Mất kết nối mạng khi thao tác trong kho", "3 (Trung bình)", "4 (Thường gặp)", "Cao (12)", "Kiến trúc Offline-First: Sử dụng SQLite cục bộ làm Single Source of Truth, đồng bộ hóa ngầm khi có mạng trở lại."],
    ["RR-09", "Nhân viên lạm quyền sửa đổi giá trị thẻ kho", "5 (Nghiêm trọng)", "2 (Hiếm khi)", "Cao (10)", "Sổ Thẻ kho điện tử (stock_cards) được thiết kế Append-Only (chỉ thêm mới, cấm UPDATE và DELETE) kết hợp Audit Log."],
    ["RR-10", "Xâm nhập trái phép hoặc đánh cắp CSDL", "5 (Nghiêm trọng)", "1 (Rất hiếm)", "Trung bình (5)", "Phân quyền RBAC 5 tầng, mã hóa mật khẩu PBKDF2 với muối băm 128-bit, sao lưu CSDL mã hóa AES-256 định kỳ."]
]

SEC10_SECURITY_AND_COMPLIANCE = """10. KIẾN TRÚC BẢO MẬT THÔNG TIN VÀ NHẬT KÝ KIỂM TOÁN HỆ THỐNG

10.1. MÔ HÌNH PHÂN QUYỀN TRUY CẬP DỰA TRÊN VAI TRÒ (RBAC 5 TẦNG):
Hệ thống ChronoVault WMS áp dụng chặt chẽ Nguyên tắc Đặc quyền Tối thiểu (Principle of Least Privilege - PoLP) và Phân tách Nhiệm vụ (Separation of Duties - SoD) để triệt tiêu mọi khả năng gian lận đơn phương:
1. Tầng 1 - Quản trị viên Tối cao (ADMIN): Có toàn quyền cấu hình tham số hệ thống, tạo tài khoản người dùng, phân quyền vai trò, mở khóa các nghiệp vụ ngoại lệ và trích xuất toàn bộ nhật ký hệ thống. Tuyệt đối không can thiệp vào nghiệp vụ nhập xuất kho thường nhật.
2. Tầng 2 - Chủ sở hữu / Ban Giám đốc (OWNER): Truy cập bảng điều khiển chiến lược Executive Dashboard, xem báo cáo doanh thu, lợi nhuận gộp, phân tích giá trị tồn kho theo nhãn hàng và phê duyệt chính sách hạn mức tín dụng cho đại lý lớn.
3. Tầng 3 - Trưởng phòng Kho / Quản lý Vận hành (MANAGER): Phê duyệt kết quả kiểm kê kho, ra quyết định điều chuyển ngăn kệ lớn, tiếp nhận và xử lý các lô hàng có sự cố sai lệch từ nhà máy quốc tế.
4. Tầng 4 - Nhân viên Vận hành Kho vận (OPERATIONS_STAFF): Thực thi trực tiếp các thao tác hiện trường: quét mã vạch nhập kho, phân bổ vào ô kệ, lấy hàng theo đơn Picking List, quét kiểm tra đóng gói và in phiếu xuất kho.
5. Tầng 5 - Kế toán Kho & Công nợ (ACCOUNTANT): Kiểm tra hóa đơn nhà cung cấp, phân bổ chi phí logistics vào giá vốn đích danh, kiểm tra hạn mức công nợ và phê duyệt xuất kho cho đại lý, lập phiếu thu tiền đại lý và ủy nhiệm chi nợ.

10.2. CƠ CHẾ NHẬT KÝ KIỂM TOÁN BẤT BIẾN (IMMUTABLE AUDIT TRAIL):
Mọi hành động thêm, sửa, đổi trạng thái hoặc truy cập dữ liệu nhạy cảm đều được hệ thống tự động ghi nhận vào bảng `audit_logs` với các thuộc tính bắt buộc:
• `log_id`: Khóa chính tự tăng duy nhất.
• `user_id`: Định danh tài khoản thực hiện thao tác.
• `action_type`: Phân loại thao tác (LOGIN, CREATE_RECEIPT, APPROVE_ORDER, SCAN_SERIAL, UPDATE_BIN, COMPLETE_AUDIT).
• `entity_name`: Tên bảng CSDL bị tác động.
• `entity_id`: Khóa chính của bản ghi bị tác động.
• `old_value`: Trạng thái dữ liệu trước khi thay đổi (dưới định dạng JSON).
• `new_value`: Trạng thái dữ liệu sau khi thay đổi (dưới định dạng JSON).
• `ip_device_info`: Địa chỉ IP và định danh thiết bị máy quét/điện thoại di động.
• `timestamp`: Dấu thời gian chính xác tới mili-giây được lấy từ đồng hồ hệ thống.
Đặc biệt, bảng `audit_logs` được cấu hình quyền hạn CSDL chỉ cho phép thao tác `INSERT`, cấm tuyệt đối mọi câu lệnh `UPDATE` hoặc `DELETE` (kể cả tài khoản ADMIN cũng không thể xóa nhật ký).

10.3. CHIẾN LƯỢC SAO LƯU VÀ PHỤC HỒI DỮ LIỆU SAU THẢM HỌA (DISASTER RECOVERY):
• Cơ chế Snapshot định kỳ: Hệ thống kích hoạt cơ chế `PRAGMA wal_checkpoint(FULL)` và tạo bản sao lưu vật lý toàn vẹn của tệp `chronovault_database.db` vào bộ nhớ ngoài được mã hóa định kỳ vào lúc 23:59 hàng ngày.
• Thời gian phục hồi mục tiêu (RTO - Recovery Time Objective): Dưới 15 phút.
• Điểm phục hồi mục tiêu (RPO - Recovery Point Objective): Dưới 1 giờ làm việc nhờ cơ chế ghi nhận nhật ký trước giao dịch (Write-Ahead Logging - WAL)."""

SEC11_EXCEPTION_HANDLING_TEXT = """11. DANH MỤC 15 MÃ NGOẠI LỆ KỸ THUẬT VÀ XỬ LÝ LỖI TOÀN HỆ THỐNG

Để đảm bảo tính ổn định và tính sẵn sàng cao (High Availability), mọi tương tác giữa giao diện người dùng (UI), tầng nghiệp vụ (Domain/Repository) và cơ sở dữ liệu (SQLite Room) đều được bao bọc trong khối kiểm soát ngoại lệ chuẩn hóa `Resource<T>` với hai trạng thái `Resource.Success` và `Resource.Error`.
Dưới đây là bảng phân loại và hướng dẫn xử lý 15 mã lỗi kỹ thuật cốt lõi trong hệ thống ChronoVault WMS:"""

SEC11_ERROR_TABLE_HEADERS = [
    "Mã Lỗi", "Tên Ngoại lệ Kỹ thuật", "Phân hệ", "Nguyên nhân Kỹ thuật", "Phương án Xử lý & Thông điệp Giao diện"
]

SEC11_ERROR_TABLE_DATA = [
    ["ERR-01", "DuplicateSerialException", "MOD-01 & MOD-02", "Mã Serial vừa quét đã tồn tại trong CSDL hoặc trong phiên quét.", "Rung máy, phát âm báo động đỏ: 'Mã Serial này đã được nhập trước đó, vui lòng kiểm tra lại!'."],
    ["ERR-02", "CreditLimitExceededException", "MOD-03 & MOD-05", "Dư nợ hiện tại cộng giá trị đơn hàng vượt quá credit_limit của đại lý.", "Vô hiệu hóa nút Duyệt, đổi viền đỏ: 'Đại lý vượt hạn mức nợ [X] triệu VNĐ. Yêu cầu thanh toán bổ sung'."],
    ["ERR-03", "BinCapacityExceededException", "MOD-04", "Số lượng đồng hồ xếp vào ô Bin vượt quá max_capacity của ô kệ.", "Chặn thao tác gán ô: 'Ô kệ K1-B04 đã đạt dung lượng tối đa (10 chiếc). Vui lòng chọn ô kệ khác!'."],
    ["ERR-04", "SerialNotReservedException", "MOD-03", "Mã Serial quét tại bàn xuất kho không nằm trong danh sách đặt của đơn.", "Cảnh báo sai lệch: 'Mã Serial [SN] không thuộc đơn hàng xuất này! Vui lòng đối soát lại Picking List'."],
    ["ERR-05", "DefectiveItemDispatchException", "MOD-03 & MOD-04", "Sản phẩm được chọn xuất kho có quality_state = 'DEFECTIVE'.", "Báo động: 'CẢNH BÁO: Sản phẩm bị lỗi/trầy xước, hệ thống từ chối xuất bán cho đại lý chính hãng!'."],
    ["ERR-06", "QuantityMismatchException", "MOD-02", "Số mã Serial quét thực tế không khớp với tổng số chiếc quy đổi từ thùng.", "Khóa nút Hoàn tất: 'Số lượng Serial đã quét (8/10) chưa đủ so với số lượng khai báo lô hàng'."],
    ["ERR-07", "InventoryLockedException", "MOD-04", "Nhân viên cố gắng xuất hàng từ ô Bin đang nằm trong đợt kiểm kê (is_locked=1).", "Thông báo: 'Ô kệ này đang trong quá trình đối soát kiểm kê định kỳ, mọi giao dịch tạm thời bị khóa'."],
    ["ERR-08", "InvalidConversionRateException", "MOD-01", "Tỷ lệ quy đổi ĐVT (items_per_box) nhập vào <= 0 hoặc không phải số nguyên.", "Báo lỗi trường nhập: 'Quy cách đóng gói không hợp lệ, số chiếc/thùng bắt buộc phải là số nguyên dương'."],
    ["ERR-09", "UnauthorizedAccessException", "MOD-01", "Tài khoản người dùng không sở hữu quyền (Permission) để truy cập chức năng.", "Điều hướng về màn hình chính: 'Bạn không có quyền thực hiện nghiệp vụ này. Vui lòng liên hệ Admin'."],
    ["ERR-10", "NegativeDebtAmountException", "MOD-03 & MOD-05", "Số tiền nộp thu nợ lớn hơn tổng dư nợ hiện tại của đại lý.", "Cảnh báo logic: 'Số tiền thanh toán vượt quá số dư nợ hiện tại. Vui lòng kiểm tra lại chứng từ thu'."],
    ["ERR-11", "CameraPermissionDeniedException", "MOD-02 & MOD-03", "Người dùng từ chối cấp quyền truy cập Camera trên thiết bị Android.", "Hiển thị hộp thoại hướng dẫn: 'Ứng dụng cần quyền Camera để quét mã vạch Serial. Vui lòng cấp quyền trong Cài đặt'."],
    ["ERR-12", "DatabaseCorruptedException", "Hạ tầng Core", "Tệp CSDL SQLite gặp sự cố do mất điện đột ngột hoặc lỗi phần cứng.", "Kích hoạt cơ chế tự phục hồi từ bản sao lưu Snapshot gần nhất và ghi nhận lỗi vào log file khẩn cấp."],
    ["ERR-13", "NetworkTimeoutException", "Tích hợp Mạng", "Kết nối tới máy chủ đồng bộ hóa dữ liệu bị quá thời gian chờ (Timeout > 15s).", "Chuyển sang chế độ vận hành Offline: 'Mất kết nối máy chủ. Dữ liệu đang được lưu trữ an toàn trên máy cục bộ'."],
    ["ERR-14", "PrintServiceUnavailableException", "MOD-03 & MOD-05", "Dịch vụ Android PrintManager không tìm thấy máy in nhiệt hoặc máy in Wi-Fi.", "Gợi ý: 'Không kết nối được máy in. Hệ thống đã tự động xuất tệp PDF/HTML lưu vào thư mục Downloads'."],
    ["ERR-15", "ConcurrentModificationException", "Hạ tầng Core", "Hai tiến trình cùng can thiệp ghi nhận trạng thái của một mã Serial đồng thời.", "Thực thi cơ chế Retry tự động 3 lần với khoảng thời gian ngẫu nhiên (Exponential Backoff)."]
]

SEC12_ROADMAP_AND_DECLARATION = """12. LỘ TRÌNH NÂNG CẤP CÔNG NGHỆ TƯƠNG LAI VÀ BẢN CAM KẾT HỌC THUẬT

12.1. LỘ TRÌNH PHÁT TRIỂN NÂNG CẤP CÔNG NGHỆ GIAI ĐOẠN 2026 - 2028:
Để duy trì vị thế là giải pháp WMS chuyên biệt số một cho ngành phân phối đồng hồ xa xỉ, nhóm phát triển định hình lộ trình nâng cấp công nghệ qua 4 giai đoạn chiến lược tiếp theo:
• Giai đoạn 6 (Quý 3/2026 - Quý 4/2026): Tích hợp Công nghệ Nhận dạng Tần số Vô tuyến (RFID UHF):
  - Thay thế việc quét mã vạch từng chiếc bằng công nghệ chíp thẻ RFID UHF tầm xa dán ngầm dưới seal bảo vệ của hãng sản xuất.
  - Cho phép máy quét công nghiệp cầm tay quét nhận diện đồng thời toàn bộ 50 chiếc đồng hồ trong thùng carton chỉ trong vòng 1.5 giây mà không cần mở niêm phong thùng.
• Giai đoạn 7 (Quý 1/2027 - Quý 2/2027): Ứng dụng Trí tuệ Nhân tạo Thị giác Máy tính (Computer Vision AI Authenticity Check):
  - Tích hợp mô hình Deep Learning xử lý ảnh vi mô chụp từ kính lúp chuyên dụng của camera macro để kiểm tra các chi tiết hoàn thiện tinh xảo của mặt số (Dial), kim cọc (Hands) và bộ máy cơ khí (Movement).
  - Tự động phát hiện các chi tiết sai lệch siêu vi điểm của hàng giả tinh vi (Super Clone) so với dữ liệu chuẩn của hãng, nâng cao tính an toàn tài sản lên mức tuyệt đối.
• Giai đoạn 8 (Quý 3/2027 - Quý 4/2027): Triển khai Sổ cái Chuỗi khối Doanh nghiệp (Enterprise Blockchain Ledger):
  - Mỗi khi một mã Serial được xuất bán thành công cho đại lý chính hãng, hệ thống sẽ phát hành một Chứng thư Sở hữu Số (Digital Product Passport - DPP) dưới dạng NFT trên mạng lưới Blockchain riêng tư (Consortium Blockchain).
  - Khách hàng cuối có thể quét NFC trên thẻ bảo hành để tra cứu toàn bộ lịch sử xuất xứ chính hãng, từ nhà máy Thụy Sỹ đến kho ChronoVault và đại lý phân phối.
• Giai đoạn 9 (Quý 1/2028): Mở rộng Cổng API Gateway Kết nối Đa kênh Toàn cầu:
  - Cung cấp bộ API RESTful / gRPC chuẩn quốc tế kết nối trực tiếp với hệ sinh thái ERP của hãng mẹ tại Thụy Sỹ (SAP S/4HANA, Infor) và sàn giao dịch đồng hồ cao cấp quốc tế (Chrono24, WatchBox).

12.2. BẢN CAM KẾT BẢN QUYỀN VÀ ĐẠO ĐỨC HỌC THUẬT (ACADEMIC INTEGRITY DECLARATION):
Nhóm tác giả "5 AE Siêu Nhân" xin cam đoan trước Hội đồng Chấm Đồ án / Giảng viên hướng dẫn:
1. Toàn bộ nội dung phân tích, thiết kế hệ thống, mô hình dữ liệu quan hệ, kiến trúc Room Database v4, mã nguồn ứng dụng Android và tài liệu báo cáo này là kết quả nghiên cứu, lao động khoa học độc lập và nghiêm túc của tập thể 5 thành viên trong nhóm dưới sự dẫn dắt của Giảng viên hướng dẫn TS. Đặng Hùng Vĩ.
2. Các thông tin tham khảo, cơ sở lý thuyết chuỗi cung ứng xa xỉ phẩm và số liệu đối chiếu từ các giải pháp phần mềm trên thị trường đều được trích dẫn nguồn gốc rõ ràng, minh bạch theo đúng chuẩn mực học thuật của Đại học Kiến trúc Đà Nẵng (DAU).
3. Mọi số liệu mô phỏng, kịch bản thử nghiệm và giao dịch tài chính minh họa trong báo cáo đều được xây dựng dựa trên các chuẩn mực nghiệp vụ thực tế của các nhà phân phối đồng hồ cao cấp quốc tế tại Việt Nam, phục vụ hoàn toàn cho mục đích giáo dục, nghiên cứu ứng dụng công nghệ thông tin và không vi phạm bất kỳ thỏa thuận bảo mật thương mại nào.

Đại diện Nhóm tác giả (Nhóm trưởng / System Architect):
Phan Bá Hải Bình (MSSV: 2351220081 - Khoa CNTT - Đại học Kiến trúc Đà Nẵng)"""

SEC1_SWOT_ANALYSIS_TEXT = """1.3.2. PHÂN TÍCH MA TRẬN SWOT CHIẾN LƯỢC VÀ ĐÁNH GIÁ HIỆU QUẢ ĐẦU TƯ (ROI/TCO):

1. Ma trận SWOT Chiến lược của Hệ thống ChronoVault WMS:
Để định vị rõ ràng năng lực cạnh tranh và tính khả thi thực tiễn của đề tài, nhóm nghiên cứu xây dựng Ma trận SWOT toàn diện:"""

SEC1_SWOT_TABLE_HEADERS = ["Góc độ Phân tích", "Nội dung Chiến lược Chi tiết & Đánh giá Thực tế"]

SEC1_SWOT_TABLE_DATA = [
    ["Điểm mạnh (Strengths - S)", 
     "• Chuyên biệt hóa 100% cho ngành đồng hồ xa xỉ: Ép buộc định danh Serial laser độc bản, quản lý hộp/thùng đa cấp.\n"
     "• Kiến trúc Offline-First mạnh mẽ: Vận hành mượt mà trong mọi điều kiện kho ngầm, tủ sắt không có sóng Wi-Fi.\n"
     "• Kiểm soát tín dụng tự động: Cơ chế Hard Lock chặn đứng nợ xấu đại lý ngay tại tầng CSDL.\n"
     "• Tích hợp thị giác máy tính Google ML Kit quét mã siêu tốc và in ấn phiếu A4 trực tiếp từ thiết bị di động."],
    ["Điểm yếu (Weaknesses - W)",
     "• Phạm vi ban đầu triển khai trên nền tảng Android Native, chưa có bản Web Client cho nhân viên văn phòng ngoài kho.\n"
     "• Dung lượng bộ nhớ cục bộ phụ thuộc vào cấu hình thiết bị di động (tuy nhiên SQLite tối ưu lưu trữ hàng triệu bản ghi dễ dàng).\n"
     "• Quy trình vận hành đòi hỏi nhân viên phải tuân thủ kỷ luật quét mã nghiêm ngặt, không được 'lách luật' thủ công."],
    ["Cơ hội (Opportunities - O)",
     "• Thị trường đồng hồ cao cấp và xa xỉ phẩm tại Việt Nam tăng trưởng bùng nổ (>15%/năm) với sự gia nhập của nhiều thương hiệu lớn.\n"
     "• Xu hướng chuyển đổi số mạnh mẽ trong logistics và yêu cầu truy xuất nguồn gốc chính hãng khắt khe từ người tiêu dùng.\n"
     "• Khả năng mở rộng thương mại hóa thành gói sản phẩm SaaS chuyên dụng cho các nhà phân phối trang sức, kim cương, đồ hiệu."],
    ["Thách thức (Threats - T)",
     "• Công nghệ làm hàng giả (Super Clone) ngày càng tinh vi, đòi hỏi liên tục nâng cấp công nghệ kiểm định thị giác AI.\n"
     "• Sự cạnh tranh từ các giải pháp ERP khổng lồ (SAP, Oracle) nếu các hãng này hạ giá thành gói sản phẩm tầm trung.\n"
     "• Yêu cầu đảm bảo an toàn thông tin và bảo mật dữ liệu khách hàng VIP trước các cuộc tấn công mạng có chủ đích."]
]

SEC1_TCO_ROI_TEXT = """2. Phân tích Tổng Chi phí Sở hữu (TCO) và Hiệu quả Đầu tư (ROI) trong 5 năm:
So sánh giữa phương án Thuê bao triển khai ERP Quốc tế (như SAP B1 / Odoo Enterprise) và phương án Làm chủ công nghệ tự phát triển ChronoVault WMS trên Android Jetpack & Room Database:"""

SEC1_TCO_TABLE_HEADERS = ["Hạng mục Chi phí Đầu tư (5 Năm)", "Phương án Thuê ERP Quốc tế (Odoo/SAP)", "Phương án Tự phát triển ChronoVault WMS", "Hiệu quả Tiết kiệm Chi phí"]

SEC1_TCO_TABLE_DATA = [
    ["Phí bản quyền phần mềm (License)", "600.000.000 VNĐ (120 tr/năm)", "0 VNĐ (Mã nguồn mở độc quyền)", "Tiết kiệm 600.000.000 VNĐ"],
    ["Chi phí Tùy biến Nghiệp vụ (Customization)", "250.000.000 VNĐ (Thuê chuyên gia)", "0 VNĐ (Nhóm in-house tự phát triển)", "Tiết kiệm 250.000.000 VNĐ"],
    ["Chi phí Phần cứng Máy chủ & Cơ sở hạ tầng", "180.000.000 VNĐ (Thuê Cloud VPS cao cấp)", "40.000.000 VNĐ (Máy chủ nội bộ cơ bản)", "Tiết kiệm 140.000.000 VNĐ"],
    ["Chi phí Thiết bị Đầu cuối Hiện trường", "120.000.000 VNĐ (Máy kiểm kho Zebra/Honeywell)", "35.000.000 VNĐ (Điện thoại Android + ML Kit)", "Tiết kiệm 85.000.000 VNĐ"],
    ["Phí Đào tạo Vận hành & Bảo trì Định kỳ", "150.000.000 VNĐ (30 tr/năm)", "30.000.000 VNĐ (Tài liệu nội bộ chuẩn hóa)", "Tiết kiệm 120.000.000 VNĐ"],
    ["TỔNG CHI PHÍ SỞ HỮU (TCO 5 NĂM)", "1.300.000.000 VNĐ", "105.000.000 VNĐ", "TIẾT KIỆM 1.195.000.000 VNĐ (91.9%)"]
]

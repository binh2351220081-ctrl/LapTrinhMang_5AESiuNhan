# -*- coding: utf-8 -*-
"""
Module: tools/report_data_sec4_ipo.py
Chứa dữ liệu chuyên sâu cho Mục 4 của Báo cáo Master ChronoVault WMS:
- Cây phân rã chức năng 3 cấp (Decomposition Tree)
- 15 Bảng IPO chi tiết (3 bảng cho mỗi thành viên)
- 5 Bảng Đặc tả Ca sử dụng chi tiết (Use Case Specifications)
- Bộ Test Cases kiểm nghiệm của các phân hệ
"""

SEC4_DECOMPOSITION_TREE = """HỆ THỐNG PHÂN RÃ CHỨC NĂNG TÍCH HỢP TOÀN DIỆN 5 PHÂN HỆ (FUNCTIONAL DECOMPOSITION TREE):

MOD-01: Phân hệ Quản trị Hệ thống & Danh mục Luxury Horology (Phan Bá Hải Bình phụ trách)
├── F1.1: Quản trị Xác thực, Phiên làm việc & Kiểm soát Phân quyền (RBAC 5 Roles)
│    ├── F1.1.1: Đăng nhập bảo mật, giải mã băm mật khẩu & Khởi tạo phiên làm việc SessionManager
│    ├── F1.1.2: Ma trận phân quyền 5 vai trò (SYSTEM_ADMIN, STORE_OWNER, WAREHOUSE_MANAGER, OPERATIONS_STAFF, ACCOUNTANT)
│    ├── F1.1.3: Quản lý danh sách tài khoản người dùng, đổi mật khẩu và cấp phát vai trò công tác
│    └── F1.1.4: Khóa tức thời / Mở khóa tài khoản nhân viên vi phạm quy chế an ninh thông tin
├── F1.2: Quản trị Master Data Danh mục Đồng hồ Cao cấp (Luxury Horology Master Data)
│    ├── F1.2.1: Quản lý thông số kỹ thuật chuyên ngành (SKU, Brand, Collection, Loại máy, Mặt kính, Vỏ, Kháng nước)
│    ├── F1.2.2: Thiết lập Đơn vị tính Đa cấp (Thùng - Chiếc) & Tỷ lệ Quy đổi conversionRate
│    └── F1.2.3: Thiết lập Đơn giá niêm yết bán buôn B2B và biên độ chiết khấu thương mại
└── F1.3: Cấu hình Giám sát Tồn kho An toàn & Nhật ký Kiểm toán (Audit Trail)
     ├── F1.3.1: Thiết lập Ngưỡng cảnh báo Tồn kho An toàn (Min / Max Stock Alert) cho từng mã SKU
     ├── F1.3.2: Hiển thị huy hiệu cảnh báo đỏ (Red Badge) trên giao diện khi tồn khả dụng <= Ngưỡng an toàn
     └── F1.3.3: Ghi nhận tự động nhật ký kiểm toán hệ thống (Audit Log Engine) bất biến

MOD-02: Phân hệ Quản lý Đối tác NCC & Nhập kho Quy đổi ĐVT (Nguyễn Đắc Quân phụ trách)
├── F2.1: Quản lý Hồ sơ Nhà Cung Cấp Quốc Tế & Theo dõi Công nợ Phải trả
│    ├── F2.1.1: Khai báo danh bạ đối tác NCC xa xỉ (Rolex Geneva, Patek Salons, Omega Biel), kiểm tra trùng MST
│    ├── F2.1.2: Cập nhật biến động công nợ phải trả theo thời gian thực (Accounts Payable Ledger)
│    └── F2.1.3: Lập ủy nhiệm chi thanh toán nợ cho Nhà cung cấp và cấn trừ số dư nợ
├── F2.2: Tiếp nhận Hóa đơn Lô hàng & Tự động Quy đổi ĐVT Đa cấp
│    ├── F2.2.1: Tiếp nhận chứng từ lô hàng nhập khẩu theo Thùng/Kiện hoặc Chiếc lẻ
│    ├── F2.2.2: Tự động tính toán tổng số chiếc lẻ quy đổi: Tổng = Số thùng × conversionRate + Chiếc lẻ
│    └── F2.2.3: Kiểm tra tính hợp lệ của hóa đơn gốc và chứng thư bảo hiểm vận chuyển hàng không
├── F2.3: Quét Mã vạch Serial 100% bằng Camera Google ML Kit & Chặn Trùng lặp
│    ├── F2.3.1: Sử dụng Camera điện thoại thông minh quét mã vạch trên vỏ hộp từng chiếc đồng hồ
│    ├── F2.3.2: Kiểm tra trùng lặp mã Serial 2 cấp (trên danh sách tạm và trong CSDL Room Database)
│    └── F2.3.3: Bắt buộc quét đủ 100% số lượng quy đổi mới mở khóa nút 'Hoàn tất nhập kho'
├── F2.4: Thuật toán Phân bổ Chi phí Logistics & Hạch toán Giá vốn Đích danh
│    ├── F2.4.1: Khai báo chi phí vận chuyển quốc tế, thuế tiêu thụ đặc biệt, thuế nhập khẩu và bảo hiểm
│    ├── F2.4.2: Thuật toán phân bổ chi phí bình quân cho từng chiếc: Chi phí/chiếc = Tổng chi phí / Tổng số chiếc
│    └── F2.4.3: Hạch toán giá vốn đích danh (Specific Cost) lưu trực tiếp vào từng bản ghi SerialEntity
└── F2.5: Quy trình Cách ly & Xuất trả Hàng Lỗi Kỹ thuật cho Nhà Cung Cấp
     ├── F2.5.1: Phát hiện lỗi kỹ thuật sản xuất (lỗi bộ máy cơ, hấp hơi mặt kính, trầy xước niêm phong)
     ├── F2.5.2: Lập phiếu xuất trả hàng từ Kho Hàng Lỗi, dẫn chiếu chứng từ nhập gốc và quét mã Serial lỗi
     └── F2.5.3: Phê duyệt xuất trả: Giảm trừ tồn kho lỗi và giảm trừ công nợ phải trả NCC tương ứng

MOD-03: Phân hệ Đối tác Đại lý & Quản lý Xuất kho B2B (Tô Đức Thảo phụ trách)
├── F3.1: Quản lý Đại lý B2B & Kiểm soát Hạn mức Tín dụng (Credit Limit Enforcement)
│    ├── F3.1.1: Khai báo danh bạ đại lý pháp nhân (Galle Watch, Donghochinhhang), phân cấp VIP (Gold/Platinum)
│    ├── F3.1.2: Thiết lập hạn mức tín dụng công nợ (Credit Limit) và tỷ lệ chiết khấu theo hợp đồng
│    └── F3.1.3: Thuật toán tự động khóa nút duyệt đơn khi: Dư nợ hiện tại + Đơn mới > Hạn mức tín dụng
├── F3.2: Khởi tạo Đơn Xuất kho B2B & Cơ chế Khóa Giữ Chỗ Tồn kho (Reservation Engine)
│    ├── F3.2.1: Tiếp nhận yêu cầu mua buôn, kiểm tra ràng buộc số lượng đặt tối thiểu (MOQ)
│    ├── F3.2.2: Kiểm tra tồn kho khả dụng: Tồn khả dụng = Tồn vật lý - Số lượng đang giữ chỗ
│    └── F3.2.3: Kích hoạt cơ chế Reservation: Khóa các mã Serial khả dụng sang trạng thái RESERVED
├── F3.3: Quy trình Xuất kho 2 Bước (Picking List Soạn hàng & Dispatch Đóng kiện)
│    ├── F3.3.1: Bước 1 - Xuất danh sách soạn hàng (Picking List) chỉ định vị trí ngăn kệ tủ sắt cần lấy
│    └── F3.3.2: Bước 2 - Điều phối hàng hóa về khu vực kiểm âm và đóng gói niêm phong xuất bến
├── F3.4: Quét Camera ML Kit Đối soát Serial Thực xuất & Chặn Hàng Lỗi DEFECTIVE
│    ├── F3.4.1: Nhân viên đóng gói quét camera mã Serial từng chiếc đồng hồ khi đưa vào kiện xuất
│    ├── F3.4.2: Hệ thống so khớp 100% với danh sách Serial đã được duyệt giữ chỗ trong đơn hàng
│    └── F3.4.3: Tự động rung chuông cảnh báo và chặn đưa vào kiện nếu quét phải Serial có trạng thái DEFECTIVE
└── F3.5: Kết xuất Chứng từ Giao hàng A4, Cập nhật Công nợ & Thu hồi Nợ Đại lý
     ├── F3.5.1: Hoàn tất xuất kho: Chuyển đơn sang COMPLETED, Serial sang SOLD, giải phóng giữ chỗ
     ├── F3.5.2: Tự động tăng dư nợ đại lý và in Phiếu xuất kho kiêm Biên bản giao nhận khổ A4
     └── F3.5.3: Lập phiếu thu tiền đại lý (chuyển khoản/tiền mặt), giảm trừ công nợ và khôi phục hạn mức

MOD-04: Phân hệ Quản lý Tồn kho Nội bộ, Sơ đồ Kệ & Kiểm kê (Võ Công Tâm phụ trách)
├── F4.1: Phân luồng Tồn kho theo 3 Trạng thái Chất lượng Nghiêm ngặt (Inventory Segregation)
│    ├── F4.1.1: Quản lý chi tiết 3 kho chất lượng: HANG_MOI (Mới nguyên seal), TRUNG_BAY (Boutique), HANG_LOI
│    ├── F4.1.2: Chức năng chuyển đổi trạng thái chất lượng bắt buộc nhập lý do kỹ thuật chi tiết
│    └── F4.1.3: Tự động cập nhật số liệu tồn kho theo từng trạng thái và ghi nhận Audit Log
├── F4.2: Quản trị Trực quan Sơ đồ Ma trận Ô kệ Tủ sắt Chống trộm K1/K2 (Bin Location Matrix)
│    ├── F4.2.1: Phân khu tủ an toàn: Kệ K1 (Dòng Thể thao Rolex, AP) & Kệ K2 (Dòng Classic Patek, ô lỗi K2-B01)
│    ├── F4.2.2: Trực quan hóa màu sắc ma trận ô Bin: Xanh (Trống = 0), Vàng (Đang chứa = 1-4), Đỏ (Đầy = 5)
│    └── F4.2.3: Điều chuyển ngăn kệ nội bộ bằng quét mã vạch 2 bước: Quét Serial sản phẩm và quét Barcode ô Bin
├── F4.3: Quy trình Kiểm kê Thực tế 5 Bước & Thuật toán Đối soát Tự động
│    ├── F4.3.1: Bước 1: Khởi tạo đợt kiểm kê theo phạm vi ô kệ tủ sắt được chỉ định
│    ├── F4.3.2: Bước 2: Kích hoạt cơ chế Khóa sổ tạm thời (Temporary Locking) ngăn biến động xuất nhập
│    ├── F4.3.3: Bước 3: Nhân viên kiểm kê dùng Camera quét toàn bộ mã Serial thực tế tại hiện trường
│    ├── F4.3.4: Bước 4: Thuật toán tự động đối soát tập hợp phân loại: Khớp đúng, Thừa kho, Thiếu kho
│    └── F4.3.5: Bước 5: Lập Biên bản xử lý chênh lệch kiểm kê có giải trình và phê duyệt của Thủ kho
└── F4.4: Sổ Thẻ kho Điện tử (Stock Card Ledger) Truy vết 100% Vòng đời
     ├── F4.4.1: Ghi nhận biến động luân chuyển (+/-) theo trục thời gian kèm mã chứng từ gốc
     └── F4.4.2: Tra cứu lịch sử đường đi 100% vòng đời của từng SKU hoặc từng mã Serial độc bản

MOD-05: Phân hệ Executive BI Dashboard & Hệ thống 9 Báo cáo (Trần Công Tú phụ trách)
├── F5.1: Executive BI Dashboard Đo lường 5 Chỉ số KPI Điều hành Thời gian thực
│    ├── F5.1.1: Thẻ KPI 1 - Tổng giá trị tài sản kho theo giá vốn đích danh (VNĐ)
│    ├── F5.1.2: Thẻ KPI 2 - Tổng doanh thu xuất kho phân phối đại lý B2B thuần trong kỳ
│    ├── F5.1.3: Thẻ KPI 3 - Số lượng đơn đặt hàng xuất kho mới cần xử lý
│    ├── F5.1.4: Thẻ KPI 4 - Số lượng sản phẩm tồn kho khả dụng an toàn
│    └── F5.1.5: Thẻ KPI 5 - Tỷ lệ đổi trả hàng lỗi kỹ thuật kèm cảnh báo nguy hiểm nếu vượt 2%
├── F5.2: Biểu đồ Tương tác MPAndroidChart Xu hướng Doanh thu 6 Tháng Liên tiếp
│    ├── F5.2.1: Truy vấn tổng hợp doanh thu theo từng tháng trong nửa năm gần nhất
│    ├── F5.2.2: Vẽ biểu đồ đường/cột MPAndroidChart với giao diện chuẩn Luxury Horology
│    └── F5.2.3: Hỗ trợ cảm ứng cử chỉ phóng to/thu nhỏ (Zoom/Pinch) và tooltip xem chi tiết điểm số liệu
└── F5.3: Trung tâm Quản trị 9 Mẫu Báo cáo Chuyên sâu, Xuất CSV & In ấn A4
     ├── F5.3.1: Danh mục 9 báo cáo chuyên sâu: BC01 Nhập hàng, BC02 Doanh thu đại lý, BC03 Cơ cấu xuất, BC04 Đổi trả, BC05 Chậm luân chuyển, BC06 Lợi nhuận gộp, BC07 Công nợ, BC08 Dòng tiền, BC09 Audit
     ├── F5.3.2: Bộ lọc thời gian linh hoạt đa chiều (Hôm nay, 7 ngày qua, Tháng này, Tùy chọn khoảng ngày)
     ├── F5.3.3: Lớp ReportExportManager kết xuất dữ liệu dạng tệp tin CSV lưu thư mục Downloads
     └── F5.3.4: Lớp ReportPrintManager kết xuất mã in ấn và gửi tới dịch vụ Android PrintManager khổ giấy A4"""

SEC4_15_IPOS = [
    # -------------------------------------------------------------
    # TV1: PHAN BÁ HẢI BÌNH (MOD-01) - 3 BẢNG IPO
    # -------------------------------------------------------------
    {
        "title": "Bảng 4.2.1: Bảng IPO Phân quyền RBAC 5 Vai trò & Quản trị Phiên làm việc (MOD-01-01 - Phan Bá Hải Bình)",
        "module_code": "MOD-01-01",
        "name": "Xác thực Đăng nhập & Kiểm soát Ma trận Phân quyền RBAC 5 Vai trò",
        "actor": "Quản trị viên hệ thống (SYSTEM_ADMIN) và Tất cả người dùng",
        "priority": "Cao (Bắt buộc hoàn thành)",
        "preconditions": "Ứng dụng được cài đặt trên thiết bị Android, CSDL Room Database đã nạp sẵn tài khoản Admin.",
        "input": "• Tên đăng nhập (username - chuỗi ký tự không rỗng).\n• Mật khẩu đăng nhập (password - chuỗi ký tự bí mật).\n• Thao tác chọn 1-Click Fast Login (chế độ demo kiểm thử nghiệm thu đồ án).",
        "process": "• Bước 1: Tiếp nhận thông tin từ form đăng nhập hoặc nút chọn vai trò demo.\n• Bước 2: Truy vấn CSDL Room Database bảng `users` tìm bản ghi khớp username.\n• Bước 3: Kiểm tra trạng thái kích hoạt tài khoản (`is_active == 1`). Nếu bị khóa (`is_active == 0`), từ chối đăng nhập và báo lỗi: 'Tài khoản đã bị vô hiệu hóa'.\n• Bước 4: Kiểm tra tính khớp đúng của mật khẩu (sử dụng thuật toán so khớp chuỗi băm bảo mật).\n• Bước 5: Khởi tạo phiên làm việc thông qua lớp `SessionManager`, lưu trữ `userId`, `username`, `roleCode` vào SharedPreferences mã hóa (EncryptedSharedPreferences).\n• Bước 6: Điều hướng người dùng tới màn hình chính (MainActivity) và kích hoạt bộ lọc hiển thị menu dựa trên vai trò RBAC.\n• Bước 7: Ghi nhận sự kiện đăng nhập thành công vào bảng `system_audit_logs`.",
        "output": "• Phiên làm việc bảo mật được thiết lập trong SessionManager.\n• Điều hướng thành công vào giao diện làm việc tương ứng với quyền hạn của vai trò.\n• Bản ghi nhật ký kiểm toán mới được lưu vào CSDL Room Database.",
        "postconditions": "Người dùng đăng nhập thành công, các API tác nghiệp được cấp quyền phù hợp với vai trò.",
        "rules": "• Mật khẩu sai quá 5 lần liên tiếp sẽ tự động tạm khóa đăng nhập trong 15 phút.\n• Khi đăng xuất, SessionManager bắt buộc phải xóa sạch token và thông tin phiên làm việc trong bộ nhớ."
    },
    {
        "title": "Bảng 4.2.2: Bảng IPO Quản lý Master Data Đồng hồ & Thiết lập Tỷ lệ Quy đổi ĐVT (MOD-01-02 - Phan Bá Hải Bình)",
        "module_code": "MOD-01-02",
        "name": "Khai báo Danh mục Sản phẩm Đồng hồ Cao cấp & Thiết lập Tỷ lệ Quy đổi ĐVT",
        "actor": "Chủ cửa hàng (STORE_OWNER) và Quản trị viên (SYSTEM_ADMIN)",
        "priority": "Cao (Bắt buộc hoàn thành)",
        "preconditions": "Đăng nhập thành công với vai trò có thẩm quyền quản trị danh mục (Admin hoặc Owner).",
        "input": "• Mã SKU đồng hồ (chuỗi viết hoa duy nhất, ví dụ: 'RLX-SUB-01', 'OMG-SPD-01').\n• Tên mẫu mã sản phẩm, Thương hiệu (Brand), Bộ sưu tập (Collection).\n• Thông số kỹ thuật xa xỉ: Loại máy, Mặt kính Sapphire, Chất liệu vỏ, Độ kháng nước.\n• Đơn vị tính cơ sở ('Chiếc'), Đơn vị tính đóng gói ('Thùng'), Hệ số quy đổi (conversionRate >= 1).\n• Đơn giá niêm yết bán buôn B2B (wholesalePrice > 0 VNĐ).\n• Ngưỡng cảnh báo tồn an toàn tối thiểu (minStockAlert) và tối đa (maxStockAlert).",
        "process": "• Bước 1: Kiểm tra tính hợp lệ dữ liệu nhập (SKU không rỗng, không chứa ký tự đặc biệt, đơn giá > 0, hệ số quy đổi là số nguyên dương >= 1).\n• Bước 2: Truy vấn bảng `products` kiểm tra tính duy nhất của Mã SKU (chặn trùng 100%).\n• Bước 3: Tải ảnh đại diện mẫu đồng hồ, nén kích thước và lưu đường dẫn ảnh cục bộ.\n• Bước 4: Tạo đối tượng ProductEntity và gọi hàm `productDao.insertProduct(product)`.\n• Bước 5: Ghi nhật ký kiểm toán hệ thống (Audit Log): 'Thêm mới mẫu đồng hồ [SKU]' kèm timestamp.",
        "output": "• Bản ghi sản phẩm mới được lưu thành công vào bảng `products` của CSDL Room.\n• Hiển thị SnackBar thông báo: 'Đã lưu mẫu đồng hồ [SKU] thành công'.\n• Danh mục sản phẩm tại ProductListFragment tự động cập nhật hiển thị mẫu đồng hồ mới qua Flow.",
        "postconditions": "Mẫu đồng hồ sẵn sàng được sử dụng trong các quy trình nhập kho và tạo đơn xuất kho B2B.",
        "rules": "• Mã SKU bắt buộc viết hoa; khi đã phát sinh phiếu nhập/xuất thì không được phép thay đổi tỷ lệ quy đổi ĐVT."
    },
    {
        "title": "Bảng 4.2.3: Bảng IPO Cấu hình Ngưỡng Tồn kho An toàn & Cảnh báo Tự động (MOD-01-03 - Phan Bá Hải Bình)",
        "module_code": "MOD-01-03",
        "name": "Cấu hình Ngưỡng Tồn kho An toàn & Cơ chế Cảnh báo Tự động Min/Max",
        "actor": "Chủ cửa hàng (STORE_OWNER) và Quản trị viên (SYSTEM_ADMIN)",
        "priority": "Trung bình",
        "preconditions": "Mẫu sản phẩm đồng hồ đã tồn tại trong danh mục Master Data.",
        "input": "• Mã SKU sản phẩm cần cấu hình ngưỡng an toàn.\n• Ngưỡng tồn kho tối thiểu (Min Stock - số nguyên dương >= 1).\n• Ngưỡng tồn kho tối đa (Max Stock - số nguyên dương > Min Stock).",
        "process": "• Bước 1: Tiếp nhận thông số ngưỡng an toàn từ màn hình cấu hình sản phẩm.\n• Bước 2: Kiểm tra logic nghiệp vụ: Đảm bảo Min Stock < Max Stock và Min Stock >= 1.\n• Bước 3: Cập nhật 2 trường `min_stock_alert` và `max_stock_alert` trong bảng `products`.\n• Bước 4: Tự động chạy thuật toán quét tồn kho khả dụng hiện tại: Tồn khả dụng = Số lượng Serial AVAILABLE.\n• Bước 5: Nếu Tồn khả dụng <= Min Stock, kích hoạt cờ cảnh báo `isLowStockWarning = true`, gắn huy hiệu viền đỏ trên giao diện ProductListFragment.\n• Bước 6: Đẩy thông báo khẩn cấp lên Dashboard điều hành (TV5) để đề xuất kế hoạch nhập hàng.",
        "output": "• Thông số ngưỡng an toàn được cập nhật vào CSDL Room Database.\n• Giao diện danh mục hiển thị huy hiệu cảnh báo đỏ 'SẮP HẾT HÀNG' đối với các SKU chạm ngưỡng an toàn.",
        "postconditions": "Hệ thống tự động giám sát tồn kho thời gian thực dựa trên cấu hình ngưỡng mới.",
        "rules": "• Không cho phép đặt ngưỡng tối thiểu = 0 đối với các mẫu đồng hồ chiến lược (Top Sales)."
    },

    # -------------------------------------------------------------
    # TV2: NGUYỄN ĐẮC QUÂN (MOD-02) - 3 BẢNG IPO
    # -------------------------------------------------------------
    {
        "title": "Bảng 4.2.4: Bảng IPO Quản lý Hồ sơ Nhà Cung Cấp & Sổ Theo dõi Công nợ (MOD-02-01 - Nguyễn Đắc Quân)",
        "module_code": "MOD-02-01",
        "name": "Quản lý Hồ sơ Đối tác Nhà Cung Cấp Quốc Tế & Sổ Chi tiết Công nợ Phải trả",
        "actor": "Nhân viên nhập kho (OPERATIONS_STAFF), Kế toán kho (ACCOUNTANT)",
        "priority": "Cao (Bắt buộc hoàn thành)",
        "preconditions": "Đăng nhập thành công với vai trò nhân viên vận hành hoặc kế toán kho.",
        "input": "• Mã nhà cung cấp (chuỗi viết hoa, ví dụ: 'NCC-RLX-CH', 'NCC-OMG-CH').\n• Tên công ty pháp nhân, Quốc gia xuất xứ (Thụy Sỹ, Nhật Bản, Đức).\n• Mã số thuế doanh nghiệp, Số tài khoản ngân hàng quốc tế (IBAN/SWIFT).\n• Hạn mức nợ tối đa được thỏa thuận, Số điện thoại và Email đại diện thương mại.",
        "process": "• Bước 1: Kiểm tra tính hợp lệ dữ liệu đối tác, kiểm tra trùng lặp Mã NCC và Mã số thuế trong bảng `suppliers`.\n• Bước 2: Lưu hồ sơ đối tác mới vào CSDL với số dư nợ ban đầu `current_debt = 0 VNĐ`.\n• Bước 3: Khi có giao dịch nhập hàng mới, tự động tăng số dư nợ: `current_debt += total_amount`.\n• Bước 4: Khi kế toán lập ủy nhiệm chi thanh toán (PaymentVoucher), tự động giảm trừ nợ: `current_debt -= payment_amount`.\n• Bước 5: Khi lập phiếu xuất trả hàng lỗi (DefectiveReturn), giảm trừ nợ tương ứng giá trị hàng trả.",
        "output": "• Hồ sơ Nhà cung cấp được lưu trữ hoàn chỉnh trong CSDL Room Database.\n• Sổ chi tiết công nợ phải trả Nhà cung cấp được cập nhật liên tục theo thời gian thực.",
        "postconditions": "Nhà cung cấp sẵn sàng được liên kết vào các chứng từ lô hàng nhập khẩu.",
        "rules": "• Không cho phép xóa Nhà cung cấp khi đang có số dư nợ > 0 hoặc đang có chứng từ nhập kho liên kết."
    },
    {
        "title": "Bảng 4.2.5: Bảng IPO Tiếp nhận Lô hàng Nhập & Quét Camera Serial ML Kit (MOD-02-02 - Nguyễn Đắc Quân)",
        "module_code": "MOD-02-02",
        "name": "Tiếp nhận Lô hàng Nhập khẩu, Quy đổi ĐVT Đa cấp & Quét Camera Serial ML Kit",
        "actor": "Nhân viên nhập kho (OPERATIONS_STAFF) và Thủ kho (WAREHOUSE_MANAGER)",
        "priority": "Cao (Bắt buộc hoàn thành)",
        "preconditions": "Nhà cung cấp và mẫu đồng hồ đã tồn tại trên hệ thống; kiện hàng thực tế đã được tiếp nhận tại cửa kho.",
        "input": "• Nhà cung cấp giao hàng, Số hóa đơn vận đơn hàng không (Air Waybill).\n• Mã SKU sản phẩm nhập khẩu, Đơn vị tính lựa chọn ('Thùng' hoặc 'Chiếc lẻ').\n• Số lượng thùng nhập, Số lượng chiếc lẻ nhập, Đơn giá mua hóa đơn (VNĐ).\n• Luồng hình ảnh camera quét mã vạch Serial 100% trên vỏ hộp từng chiếc đồng hồ.",
        "process": "• Bước 1: Hệ thống tự động tính tổng số chiếc quy đổi = Số thùng × conversionRate + Chiếc lẻ.\n• Bước 2: Khởi tạo danh sách Serial tạm thời, mở giao diện Camera quét mã vạch tích hợp Google ML Kit.\n• Bước 3: Nhân viên quét mã Serial trên từng hộp: Thuật toán kiểm tra trùng lặp mã Serial 2 cấp:\n  + Cấp 1: Kiểm tra trùng ngay trong danh sách tạm đang quét.\n  + Cấp 2: Truy vấn CSDL Room bảng `serials` kiểm tra tính duy nhất trên toàn hệ thống.\n• Bước 4: Nếu trùng mã, rung cảnh báo và hiển thị viền đỏ từ chối; nếu hợp lệ, phát tiếng bip thành công và tăng bộ đếm.\n• Bước 5: Nút 'Hoàn tất nhập kho' chỉ được kích hoạt khi số mã quét được BẰNG CHÍNH XÁC 100% số lượng quy đổi.\n• Bước 6: Thực thi Transaction `@Transaction`: Tạo bản ghi InboundReceipt, thêm N bản ghi SerialEntity với trạng thái AVAILABLE, cập nhật tăng công nợ NCC và ghi nhận Thẻ kho.",
        "output": "• Lô hàng nhập được lưu thành công vào CSDL với đầy đủ danh sách Serial định danh độc bản.\n• Cập nhật tăng số lượng tồn kho vật lý và công nợ phải trả Nhà cung cấp.",
        "postconditions": "Toàn bộ đồng hồ nhập khẩu được số hóa 100% và sẵn sàng cho việc cất trữ vào ngăn kệ tủ sắt.",
        "rules": "• Tuyệt đối không cho phép nhập kho khi chưa quét đủ 100% mã Serial độc bản."
    },
    {
        "title": "Bảng 4.2.6: Bảng IPO Phân bổ Chi phí Logistics & Giá vốn Đích danh (MOD-02-03 - Nguyễn Đắc Quân)",
        "module_code": "MOD-02-03",
        "name": "Thuật toán Phân bổ Chi phí Logistics Hải quan & Hạch toán Giá vốn Đích danh",
        "actor": "Kế toán kho (ACCOUNTANT) và Nhân viên nhập kho (OPERATIONS_STAFF)",
        "priority": "Cao (Bắt buộc hoàn thành)",
        "preconditions": "Phiếu nhập kho đã được tạo và quét đủ danh sách mã Serial thực nhận.",
        "input": "• Chi phí vận chuyển quốc tế đường hàng không (Shipping Fee VNĐ).\n• Thuế nhập khẩu và thuế tiêu thụ đặc biệt hải quan (Customs & Luxury Tax VNĐ).\n• Phí bảo hiểm hàng hóa giá trị cao (Insurance Fee VNĐ).\n• Phí bốc xếp kiểm định kỹ thuật (Handling Fee VNĐ).",
        "process": "• Bước 1: Hệ thống tính tổng chi phí logistics phát sinh = Vận chuyển + Thuế + Bảo hiểm + Bốc xếp.\n• Bước 2: Tính hệ số chi phí phân bổ cho mỗi chiếc đồng hồ: Chi_phí_mỗi_chiếc = Tổng chi phí / Tổng số chiếc quy đổi.\n• Bước 3: Duyệt qua từng mã Serial trong lô hàng và hạch toán giá vốn đích danh:\n  specificCost = Đơn giá mua hóa đơn + Chi_phí_mỗi_chiếc.\n• Bước 4: Cập nhật trường `specific_cost` vào từng bản ghi SerialEntity tương ứng trong bảng `serials`.\n• Bước 5: Cập nhật tổng giá trị phiếu nhập = Tổng tiền hàng + Tổng chi phí logistics.",
        "output": "• Giá vốn đích danh chuẩn xác đến từng đồng được lưu trực tiếp vào từng mã Serial cụ thể.\n• Cung cấp cơ sở dữ liệu tài chính chính xác tuyệt đối để tính toán lợi nhuận gộp khi xuất bán.",
        "postconditions": "Sản phẩm mang giá vốn đích danh độc lập, không bị ảnh hưởng bởi biến động giá của các lô hàng khác.",
        "rules": "• Chi phí logistics phải lớn hơn hoặc bằng 0; không được để trống trường giá vốn đích danh."
    },

    # -------------------------------------------------------------
    # TV3: TÔ ĐỨC THẢO (MOD-03) - 3 BẢNG IPO
    # -------------------------------------------------------------
    {
        "title": "Bảng 4.2.7: Bảng IPO Quản lý Đại lý B2B & Kiểm soát Hạn mức Tín dụng (MOD-03-01 - Tô Đức Thảo)",
        "module_code": "MOD-03-01",
        "name": "Quản trị Đại lý Phân phối B2B, Phân cấp VIP & Kiểm soát Hạn mức Tín dụng Công nợ",
        "actor": "Kế toán kho (ACCOUNTANT) và Chủ cửa hàng (STORE_OWNER)",
        "priority": "Cao (Bắt buộc hoàn thành)",
        "preconditions": "Đăng nhập thành công với vai trò Kế toán kho hoặc Chủ cửa hàng.",
        "input": "• Mã đại lý (chuỗi viết hoa, ví dụ: 'DL-GALLE-01', 'DL-DONGHO-02').\n• Tên doanh nghiệp đại lý, Địa chỉ trụ sở, Mã số thuế pháp nhân.\n• Hạng đại lý VIP: Gold (Chiết khấu 10%), Platinum (Chiết khấu 15%), Diamond (Chiết khấu 20%).\n• Hạn mức tín dụng công nợ tối đa được cấp phép (creditLimit, ví dụ: 3.000.000.000 VNĐ).",
        "process": "• Bước 1: Lưu hồ sơ đại lý B2B vào bảng `dealers` với số dư nợ ban đầu `current_debt = 0 VNĐ`.\n• Bước 2: Khi phát sinh đơn hàng xuất kho mới, tính toán dự báo nợ: Dư_nợ_mới = current_debt + Giá_trị_đơn_hàng.\n• Bước 3: So sánh với hạn mức tín dụng: Nếu Dư_nợ_mới > creditLimit, hệ thống thực thi lệnh khóa tự động: Vô hiệu hóa nút 'Phê duyệt đơn', đổi màu viền cảnh báo đỏ rực và thông báo số tiền vượt hạn mức.\n• Bước 4: Khi đại lý nộp tiền qua Phiếu thu tiền đại lý (DealerReceipt), giảm trừ dư nợ: `current_debt -= amountPaid`.\n• Bước 5: Khi dư nợ giảm, hệ thống tự động tính lại hạn mức khả dụng và mở khóa quyền duyệt đơn hàng.",
        "output": "• Hồ sơ đại lý và hạn mức tín dụng được kiểm soát chặt chẽ bằng thuật toán tự động.\n• Loại bỏ hoàn toàn rủi ro xuất hàng cho các đại lý có nguy cơ nợ xấu khó đòi.",
        "postconditions": "Đại lý có đủ điều kiện tài chính mới được phép tiếp nhận đơn hàng xuất kho B2B.",
        "rules": "• Ngoại lệ vượt hạn mức chỉ được kích hoạt khi có chữ ký số phê duyệt của Chủ cửa hàng (STORE_OWNER)."
    },
    {
        "title": "Bảng 4.2.8: Bảng IPO Đơn Xuất Kho B2B & Cơ chế Khóa Giữ Chỗ Reservation (MOD-03-02 - Tô Đức Thảo)",
        "module_code": "MOD-03-02",
        "name": "Khởi tạo Đơn Xuất Kho B2B & Kích hoạt Cơ chế Khóa Giữ Chỗ Tồn kho (Reservation)",
        "actor": "Nhân viên xuất kho (OPERATIONS_STAFF) và Kế toán kho (ACCOUNTANT)",
        "priority": "Cao (Bắt buộc hoàn thành)",
        "preconditions": "Đại lý còn hạn mức tín dụng khả dụng; sản phẩm có số lượng tồn khả dụng đủ đáp ứng.",
        "input": "• Mã đại lý tiếp nhận xuất hàng, Danh sách mã SKU đặt hàng.\n• Đơn vị tính lựa chọn ('Thùng' hoặc 'Chiếc lẻ'), Số lượng đặt theo từng SKU.\n• Kiểm tra ràng buộc số lượng đặt hàng tối thiểu MOQ cho từng sản phẩm.",
        "process": "• Bước 1: Quy đổi số lượng đặt ra số chiếc lẻ; kiểm tra điều kiện: Số lượng đặt >= MOQ. Nếu vi phạm, từ chối tạo đơn.\n• Bước 2: Kiểm tra tồn khả dụng: Tồn khả dụng = Số Serial AVAILABLE - Số Serial RESERVED. Nếu thiếu hàng, báo lỗi thiếu tồn.\n• Bước 3: Kế toán bấm 'Phê duyệt đơn hàng': Kích hoạt động cơ Khóa giữ chỗ (Reservation Engine):\n  + Truy vấn CSDL chọn N mã Serial có trạng thái AVAILABLE theo thứ tự ngăn kệ thuận tiện nhất.\n  + Chuyển trạng thái N mã Serial này sang RESERVED, gắn `order_id` liên kết.\n  + Cập nhật trạng thái đơn hàng sang RESERVED_APPROVED.\n• Bước 4: Tự động kết xuất Danh sách soạn hàng (Picking List) gửi tới thiết bị của nhân viên kho.",
        "output": "• Đơn hàng được phê duyệt ở trạng thái đã giữ chỗ an toàn (RESERVED).\n• Các mã Serial bị khóa cứng, ngăn chặn tuyệt đối tình trạng tranh chấp hàng giữa nhiều nhân viên.",
        "postconditions": "Sản phẩm được bảo vệ giữ chỗ, sẵn sàng cho khâu soạn hàng và đóng gói xuất bến.",
        "rules": "• Sau 24 giờ kể từ khi duyệt nếu không thực hiện đóng kiện xuất kho, lệnh giữ chỗ sẽ tự động bị hủy để hoàn trả tồn khả dụng."
    },
    {
        "title": "Bảng 4.2.9: Bảng IPO Picking, Quét Serial Đối Soát & In Chứng Từ A4 (MOD-03-03 - Tô Đức Thảo)",
        "module_code": "MOD-03-03",
        "name": "Soạn Hàng Picking, Quét Camera ML Kit Đối Soát Serial Thực Xuất & In Phiếu A4",
        "actor": "Nhân viên xuất kho (OPERATIONS_STAFF) và Thủ kho (WAREHOUSE_MANAGER)",
        "priority": "Cao (Bắt buộc hoàn thành)",
        "preconditions": "Đơn xuất kho đang ở trạng thái RESERVED_APPROVED, danh sách soạn hàng Picking List đã được in.",
        "input": "• Mã đơn xuất kho B2B cần đóng gói xuất bến.\n• Luồng hình ảnh camera quét mã vạch Serial từng chiếc đồng hồ khi đưa vào kiện xuất.\n• Thao tác xác nhận đóng gói và chọn lệnh in chứng từ xuất kho.",
        "process": "• Bước 1: Nhân viên kho lấy đồng hồ từ các ô kệ K1/K2 theo đúng chỉ dẫn trên Picking List.\n• Bước 2: Tại bàn đóng gói Dispatch, mở camera quét mã Serial từng chiếc: Hệ thống thực hiện đối soát tự động:\n  + Kiểm tra mã quét có nằm trong danh sách Serial đã được duyệt giữ chỗ của đơn hàng hay không.\n  + Kiểm tra trạng thái chất lượng: Nếu Serial có trạng thái DEFECTIVE (hàng lỗi), lập tức phát chuông báo động và chặn đóng gói.\n• Bước 3: Khi quét đủ và đúng 100% danh sách Serial, mở khóa nút 'Xác nhận xuất kho vật lý'.\n• Bước 4: Thực thi Transaction `@Transaction`:\n  + Chuyển toàn bộ Serial đã quét sang trạng thái SOLD, xóa liên kết ô kệ lưu trữ.\n  + Chuyển trạng thái đơn hàng sang COMPLETED.\n  + Tăng số dư nợ của đại lý: `current_debt += total_amount`.\n  + Phát sinh bút toán ghi giảm Thẻ kho điện tử (StockCard) loại OUTBOUND.\n• Bước 5: Gọi lớp `ReportPrintManager` tạo lệnh in Phiếu xuất kho kiêm Biên bản bàn giao khổ A4 có in chi tiết danh sách Serial.",
        "output": "• Đơn xuất hoàn tất 100%, hàng hóa chính thức rời khỏi kho vật lý.\n• Chứng từ A4 được in ấn gửi kèm đơn vị vận chuyển và đại lý đối tác.",
        "postconditions": "Vòng đời sản phẩm chuyển sang trạng thái đã bán, ghi nhận đầy đủ doanh thu và công nợ.",
        "rules": "• Tuyệt đối không cho phép xuất kho khi danh sách quét thực tế chưa khớp đúng 100% với danh sách giữ chỗ."
    },

    # -------------------------------------------------------------
    # TV4: VÕ CÔNG TÂM (MOD-04) - 3 BẢNG IPO
    # -------------------------------------------------------------
    {
        "title": "Bảng 4.2.10: Bảng IPO Phân luồng 3 Kho Chất lượng & Chuyển đổi Trạng thái (MOD-04-01 - Võ Công Tâm)",
        "module_code": "MOD-04-01",
        "name": "Phân luồng 3 Trạng thái Chất lượng & Điều chuyển Kèm Lý do Kỹ thuật",
        "actor": "Thủ kho (WAREHOUSE_MANAGER) và Nhân viên kiểm soát chất lượng (QC)",
        "priority": "Cao (Bắt buộc hoàn thành)",
        "preconditions": "Sản phẩm đồng hồ đang lưu kho tại các ô kệ của tủ sắt an toàn K1/K2.",
        "input": "• Mã Serial của chiếc đồng hồ cần chuyển đổi trạng thái chất lượng.\n• Trạng thái chất lượng đích: HANG_MOI (Mới nguyên seal), TRUNG_BAY (Hàng trưng bày boutique), HANG_LOI (Hàng lỗi kỹ thuật).\n• Lý do chuyển đổi kỹ thuật chi tiết (bắt buộc nhập từ 10 ký tự trở lên).",
        "process": "• Bước 1: Tiếp nhận mã Serial và kiểm tra trạng thái hiện tại trong CSDL Room Database.\n• Bước 2: Kiểm tra lý do chuyển đổi: Nếu để trống hoặc dưới 10 ký tự, chặn thao tác và thông báo: 'Bắt buộc nhập lý do kỹ thuật chi tiết'.\n• Bước 3: Cập nhật trường trạng thái chất lượng trong bảng `serials`.\n• Bước 4: Nếu chuyển sang HANG_LOI, tự động gợi ý điều chuyển sản phẩm về ô cách ly an toàn K2-B01.\n• Bước 5: Ghi nhật ký kiểm toán hệ thống (Audit Log): Lưu vết mã Serial, trạng thái cũ, trạng thái mới, lý do và tài khoản thực hiện.",
        "output": "• Trạng thái chất lượng của chiếc đồng hồ được cập nhật chính xác trong CSDL.\n• Nhật ký kiểm toán lưu vết minh bạch, ngăn ngừa nguy cơ tráo hàng lỗi vào lô hàng mới xuất bán.",
        "postconditions": "Sản phẩm được phân luồng vào đúng phân vùng chất lượng tương ứng để quản lý.",
        "rules": "• Hàng lỗi DEFECTIVE tuyệt đối không được phép đưa vào danh sách xuất bán cho đại lý B2B."
    },
    {
        "title": "Bảng 4.2.11: Bảng IPO Quản trị Ma trận Ô kệ K1/K2 & Quét Barcode Điều chuyển (MOD-04-02 - Võ Công Tâm)",
        "module_code": "MOD-04-02",
        "name": "Quản trị Ma trận Ngăn kệ Tủ sắt K1/K2 & Điều chuyển Ngăn kệ Bằng Quét Mã vạch",
        "actor": "Thủ kho (WAREHOUSE_MANAGER) và Nhân viên xếp dỡ kho",
        "priority": "Cao (Bắt buộc hoàn thành)",
        "preconditions": "Hệ thống ô kệ K1/K2 đã được khai báo tọa độ và dán nhãn mã vạch Barcode chuẩn hóa.",
        "input": "• Sơ đồ trực quan ma trận ô Bin trên màn hình (K1-A01 đến K1-C05, K2-A01 đến K2-B05).\n• Quét mã barcode Serial của chiếc đồng hồ cần điều chuyển vị trí.\n• Quét mã barcode của ô Bin đích tiếp nhận lưu trữ.",
        "process": "• Bước 1: Hiển thị trực quan lưới ma trận ô Bin với 3 màu sắc động: Xanh (Trống = 0), Vàng (Có hàng = 1-4), Đỏ (Đầy tải = 5 chiếc).\n• Bước 2: Nhân viên bấm 'Điều chuyển vị trí', mở camera quét mã Serial đồng hồ cần chuyển.\n• Bước 3: Quét tiếp mã barcode dán trên hộc ô Bin đích: Hệ thống kiểm tra sức chứa tối đa: `current_quantity < max_capacity`.\n• Bước 4: Nếu ô Bin đích đã đầy (màu Đỏ), báo lỗi từ chối và yêu cầu chọn ô Bin khác.\n• Bước 5: Cập nhật CSDL: Giảm số lượng ô Bin cũ, tăng số lượng ô Bin mới, cập nhật `bin_location_id` cho Serial.\n• Bước 6: Ghi nhận biến động vào Sổ Thẻ kho điện tử (StockCard) loại RELOCATION.",
        "output": "• Vị trí lưu trữ vật lý của chiếc đồng hồ được cập nhật chính xác theo thời gian thực.\n• Màu sắc cảnh báo của ô Bin nguồn và ô Bin đích tự động đổi màu theo số lượng tồn mới.",
        "postconditions": "Sản phẩm được định vị chính xác tại ngăn kệ mới, phục vụ soạn hàng nhanh chóng.",
        "rules": "• Mỗi ô Bin tủ sắt K1/K2 có sức chứa tối đa 5 chiếc để đảm bảo an toàn chống chèn ép cơ học."
    },
    {
        "title": "Bảng 4.2.12: Bảng IPO Quy trình Kiểm kê Kho 5 Bước & Đối soát Tự động (MOD-04-03 - Võ Công Tâm)",
        "module_code": "MOD-04-03",
        "name": "Quy trình Kiểm kê Kho Thực tế 5 Bước, Khóa sổ Tạm thời & Đối soát Tự động",
        "actor": "Nhân viên kiểm kê (auditor) và Thủ kho điều hành (WAREHOUSE_MANAGER)",
        "priority": "Cao (Bắt buộc hoàn thành)",
        "preconditions": "Kế hoạch kiểm kê được phê duyệt, các ô kệ cần kiểm kê không có lệnh xuất nhập đang dở dang.",
        "input": "• Phạm vi kiểm kê (chọn toàn bộ kho, theo kệ K1/K2, hoặc theo danh mục ô Bin cụ thể).\n• Luồng hình ảnh camera quét mã Serial của toàn bộ đồng hồ thực tế có mặt tại ngăn kệ.",
        "process": "• Bước 1: Khởi tạo đợt kiểm kê mới trong bảng `stock_audits` với trạng thái IN_PROGRESS.\n• Bước 2: Kích hoạt cơ chế Khóa sổ tạm thời (Temporary Locking) đối với các ô Bin được chọn (đóng băng biến động xuất nhập).\n• Bước 3: Nhân viên kiểm kê cầm điện thoại quét camera toàn bộ Serial thực tế tại hiện trường.\n• Bước 4: Hệ thống thực thi thuật toán so khớp lý thuyết tập hợp tự động:\n  + Tập A (Sổ sách WMS), Tập B (Thực tế quét được).\n  + Khớp đúng (Matched) = A ∩ B (Trùng khớp 100% cả số lượng và mã Serial).\n  + Thừa kho (Surplus) = B \\ A (Serial có thực tế tại kệ nhưng sổ sách không ghi nhận tồn tại ô này).\n  + Thiếu kho (Deficit) = A \\ B (Serial có trên sổ sách nhưng vắng mặt thực tế tại ngăn kệ).\n• Bước 5: Kết xuất Biên bản kiểm toán đối soát: Thủ kho nhập giải trình nguyên nhân chênh lệch, ký xác nhận số và bấm 'Hoàn tất kiểm kê'. Giải phóng khóa sổ tạm thời.",
        "output": "• Biên bản kiểm kê điện tử hoàn chỉnh với đầy đủ số liệu Khớp / Thừa / Thiếu chi tiết từng mã Serial.\n• Sổ Thẻ kho ghi nhận bút toán kiểm kê và cập nhật trạng thái cân bằng kho nếu có điều chỉnh.",
        "postconditions": "Kho hàng được đối soát minh bạch, phát hiện ngay lập tức các sai lệch thất thoát nếu có.",
        "rules": "• Biên bản có chênh lệch thiếu hàng giá trị cao bắt buộc phải chuyển lên Chủ cửa hàng phê duyệt xử lý."
    },

    # -------------------------------------------------------------
    # TV5: TRẦN CÔNG TÚ (MOD-05) - 3 BẢNG IPO
    # -------------------------------------------------------------
    {
        "title": "Bảng 4.2.13: Bảng IPO Executive BI Dashboard 5 Chỉ số KPI Điều hành (MOD-05-01 - Trần Công Tú)",
        "module_code": "MOD-05-01",
        "name": "Executive BI Dashboard Đo lường 5 Chỉ số KPI Điều hành Thời gian thực",
        "actor": "Chủ cửa hàng (STORE_OWNER), Kế toán kho (ACCOUNTANT), Thủ kho",
        "priority": "Cao (Bắt buộc hoàn thành)",
        "preconditions": "Đăng nhập thành công với vai trò có thẩm quyền giám sát điều hành.",
        "input": "• Tín hiệu kích hoạt tải dữ liệu khi mở màn hình DashboardOverviewFragment.\n• Thao tác chọn khoảng thời gian phân tích (Hôm nay, Tuần này, Tháng này, Năm nay).",
        "process": "• Bước 1: Tiếp nhận khoảng thời gian phân tích, khởi tạo các luồng truy vấn bất đồng bộ bằng Kotlin Coroutines (`Dispatchers.IO`).\n• Bước 2: Tính KPI 1 (Giá trị tài sản kho): Tính tổng `specific_cost` của toàn bộ Serial có trạng thái AVAILABLE và RESERVED.\n• Bước 3: Tính KPI 2 (Doanh thu thuần B2B): Tính tổng `total_amount` của các OutboundOrder có trạng thái COMPLETED trong kỳ.\n• Bước 4: Tính KPI 3 (Đơn hàng mới): Đếm số lượng đơn xuất kho có trạng thái PENDING hoặc RESERVED_APPROVED.\n• Bước 5: Tính KPI 4 (Tồn kho an toàn): Đếm số lượng Serial AVAILABLE và kiểm tra số SKU chạm ngưỡng cảnh báo tồn an toàn.\n• Bước 6: Tính KPI 5 (Tỷ lệ đổi trả hàng lỗi): Tỷ lệ = (Số Serial lỗi / Tổng số Serial nhập) × 100%. Nếu tỷ lệ > 2%, hiển thị cảnh báo đỏ.\n• Bước 7: Đóng gói các chỉ số vào đối tượng `DashboardSummary` và phát ra luồng StateFlow cập nhật UI.",
        "output": "• 5 thẻ KPI trực quan hiển thị số liệu tài chính và kho vận chính xác theo thời gian thực.\n• Biểu tượng cảnh báo nhấp nháy nếu có chỉ số vượt ngưỡng an toàn cho phép.",
        "postconditions": "Cung cấp bức tranh toàn cảnh tức thời cho Ban giám đốc ra quyết định điều hành.",
        "rules": "• Dữ liệu KPI được tự động làm mới mỗi khi có bất kỳ giao dịch nhập/xuất kho nào hoàn tất."
    },
    {
        "title": "Bảng 4.2.14: Bảng IPO Biểu đồ Doanh thu 6 Tháng Bằng MPAndroidChart (MOD-05-02 - Trần Công Tú)",
        "module_code": "MOD-05-02",
        "name": "Biểu đồ Tương tác MPAndroidChart Xu hướng Doanh thu 6 Tháng Liên tiếp",
        "actor": "Chủ cửa hàng (STORE_OWNER) và Kế toán kho (ACCOUNTANT)",
        "priority": "Cao (Bắt buộc hoàn thành)",
        "preconditions": "Hệ thống đã có dữ liệu giao dịch xuất kho B2B phân bổ qua các tháng.",
        "input": "• Lựa chọn xem phân tích xu hướng doanh thu từ giao diện Dashboard.\n• Dữ liệu giao dịch xuất kho lịch sử từ CSDL Room Database.",
        "process": "• Bước 1: Xác định mốc thời gian 6 tháng liên tiếp gần nhất tính từ ngày hiện tại.\n• Bước 2: Thực thi câu lệnh truy vấn SQL Room DAO nhóm doanh thu theo từng tháng:\n  `SELECT strftime('%m/%Y', created_at) as month, SUM(total_amount) as revenue FROM outbound_orders WHERE order_status = 'COMPLETED' GROUP BY month`.\n• Bước 3: Ánh xạ kết quả truy vấn thành danh sách các điểm dữ liệu `Entry(x, y)` của thư viện MPAndroidChart.\n• Bước 4: Thiết lập cấu hình đồ họa chuẩn nhận diện Luxury Horology: Đường biểu diễn màu Vàng Gold (#C59B27), vùng đổ bóng gradient Xanh Navy (#1B365D), nhãn trục tọa độ màu trắng trên nền tối.\n• Bước 5: Kích hoạt bộ xử lý tương tác chạm cử chỉ: Hỗ trợ phóng to (Pinch Zoom), kéo trượt (Pan) và hiển thị Marker View chi tiết số tiền khi chạm tay vào từng điểm mốc.",
        "output": "• Biểu đồ đường tương tác mượt mà biểu diễn trực quan xu hướng tăng trưởng doanh thu.\n• Phản hồi xúc giác tức thời khi người dùng tương tác chạm trên biểu đồ.",
        "postconditions": "Ban lãnh đạo đánh giá trực quan hiệu quả kinh doanh của các chiến dịch phân phối B2B.",
        "rules": "• Các tháng không phát sinh doanh thu vẫn phải hiển thị mốc với giá trị 0 VNĐ trên trục thời gian."
    },
    {
        "title": "Bảng 4.2.15: Bảng IPO Trung tâm 9 Báo cáo Chuyên sâu, Xuất CSV & In A4 (MOD-05-03 - Trần Công Tú)",
        "module_code": "MOD-05-03",
        "name": "Trung tâm 9 Mẫu Báo cáo Quản trị Chuyên sâu, Kết xuất Tệp CSV & In ấn Khổ A4",
        "actor": "Kế toán kho (ACCOUNTANT), Chủ cửa hàng (STORE_OWNER), Thủ kho",
        "priority": "Cao (Bắt buộc hoàn thành)",
        "preconditions": "Người dùng đăng nhập với vai trò có quyền xem và in báo cáo quản trị.",
        "input": "• Mã báo cáo cần kết xuất (BC01 đến BC09).\n• Bộ lọc khoảng thời gian phân tích (Từ ngày - Đến ngày).\n• Lựa chọn hành động: 'Xem trên ứng dụng', 'Xuất tệp CSV', hoặc 'In phiếu A4'.",
        "process": "• Bước 1: Tiếp nhận yêu cầu, lớp `ReportViewModel` gọi hàm truy vấn tương ứng trong `RoomDashboardRepository`.\n• Bước 2: Tổng hợp dữ liệu đa bảng từ SQLite, đóng gói thành cấu trúc `ReportTable` gồm tiêu đề, các cột dữ liệu và dòng tổng cộng.\n• Bước 3: Nếu chọn 'Xuất tệp CSV':\n  + Lớp `ReportExportManager` chuyển đổi dữ liệu thành chuỗi CSV chuẩn hóa mã Unicode UTF-8 kèm ký tự BOM.\n  + Ghi tệp tin vào thư mục lưu trữ `Downloads/ChronoVault` trên thiết bị và phát thông báo tải về thành công.\n• Bước 4: Nếu chọn 'In phiếu A4':\n  + Lớp `ReportPrintManager` tạo mã HTML/CSS định dạng chuẩn trang in khổ giấy A4 (khổ chuẩn 210 x 297mm, lề 15mm).\n  + Gửi văn bản tới dịch vụ `Android PrintManager`, mở giao diện xem trước trang in (Print Preview) cho phép kết nối máy in Wi-Fi hoặc lưu thành tệp PDF.",
        "output": "• Báo cáo quản trị được hiển thị chi tiết trên bảng dữ liệu hoặc kết xuất ra tệp tin CSV/PDF chuẩn mực.\n• Cung cấp đầy đủ hồ sơ chứng từ hợp lệ phục vụ công tác thanh tra kế toán và kiểm toán độc lập.",
        "postconditions": "Dữ liệu báo cáo được lưu trữ ngoài thiết bị, sẵn sàng chia sẻ cho các bên liên quan.",
        "rules": "• Báo cáo tài chính (BC06, BC07, BC08) bắt buộc chỉ tài khoản Kế toán và Chủ cửa hàng mới được quyền truy cập."
    }
]

SEC4_USE_CASES_DATA = [
    {
        "code": "UC-01",
        "name": "Nhập Kho Lô Hàng Đồng Hồ Mới & Phân Bổ Giá Vốn Đích Danh",
        "actor": "Nhân viên nhập kho (Chính), Thủ kho (Phụ)",
        "pre": "Lô hàng từ NCC quốc tế đã về đến kho kèm hóa đơn; mã sản phẩm đã được khai báo trên hệ thống.",
        "main_flow": "1. Nhân viên mở màn hình 'Tạo Phiếu Nhập Kho', chọn Nhà cung cấp và mã SKU sản phẩm.\n2. Chọn ĐVT là 'Thùng', nhập số thùng và số chiếc lẻ; hệ thống tự động tính tổng số chiếc quy đổi.\n3. Khai báo các chi phí logistics: Cước vận chuyển, thuế hải quan, bảo hiểm lô hàng.\n4. Bấm 'Bắt đầu quét Serial': Mở Camera Google ML Kit, nhân viên lần lượt quét mã vạch trên từng hộp đồng hồ.\n5. Hệ thống kiểm tra chống trùng lặp mã Serial 2 cấp, phát tiếng bip và hiển thị danh sách đã quét.\n6. Sau khi quét đủ 100% số lượng quy đổi, nhân viên bấm 'Hoàn tất nhập kho'.\n7. Hệ thống tự động tính giá vốn đích danh từng Serial, lưu CSDL Room, tăng công nợ NCC và ghi Thẻ kho.",
        "alt_flow": "• 4a. Camera quét phải mã Serial đã tồn tại trong kho: Hệ thống rung chuông cảnh báo, viền đỏ ô quét và từ chối thêm mã này.\n• 6a. Số mã quét chưa đủ 100% số lượng quy đổi: Nút 'Hoàn tất' bị vô hiệu hóa, thông báo số lượng còn thiếu.",
        "post": "Toàn bộ Serial được lưu trạng thái AVAILABLE mang giá vốn đích danh riêng biệt."
    },
    {
        "code": "UC-02",
        "name": "Phê Duyệt Đơn Xuất Kho B2B & Kích Hoạt Khóa Giữ Chỗ Tồn Kho (Reservation)",
        "actor": "Kế toán kho (Chính), Chủ cửa hàng (Phụ)",
        "pre": "Đại lý B2B đã gửi yêu cầu đặt hàng mua sỉ; đơn hàng đang ở trạng thái DRAFT.",
        "main_flow": "1. Kế toán mở danh sách đơn hàng chờ duyệt, chọn đơn hàng cần xử lý.\n2. Hệ thống tự động kiểm tra điều kiện hạn mức tín dụng: Dư nợ hiện tại + Giá trị đơn mới <= Hạn mức nợ đại lý.\n3. Hệ thống kiểm tra số lượng đặt so với ngưỡng MOQ và kiểm tra tồn kho khả dụng.\n4. Kế toán bấm nút 'Phê duyệt đơn hàng'.\n5. Hệ thống kích hoạt Reservation Engine: Khóa N mã Serial tương ứng sang trạng thái RESERVED, giảm trừ tồn khả dụng.\n6. Đơn hàng chuyển sang trạng thái RESERVED_APPROVED; hệ thống tự động sinh danh sách soạn hàng Picking List.",
        "alt_flow": "• 2a. Tổng dư nợ dự kiến vượt quá hạn mức tín dụng của đại lý: Hệ thống tự động khóa nút duyệt đơn, viền đỏ cảnh báo. Kế toán hướng dẫn đại lý thanh toán nợ cũ hoặc xin duyệt ngoại lệ từ Chủ cửa hàng.\n• 3a. Tồn khả dụng không đủ đáp ứng số lượng đặt: Hệ thống báo lỗi thiếu hàng và không cho duyệt.",
        "post": "Hàng hóa được giữ chỗ an toàn, không thể bị xuất nhầm cho đơn hàng khác."
    },
    {
        "code": "UC-03",
        "name": "Soạn Hàng, Quét Camera Đối Soát Serial & Đóng Kiện Xuất Bến B2B",
        "actor": "Thủ kho (Chính), Nhân viên xuất kho (Phụ)",
        "pre": "Đơn hàng đã được duyệt giữ chỗ (RESERVED_APPROVED); Picking List đã được in.",
        "main_flow": "1. Nhân viên kho cầm Picking List tới đúng các ô kệ K1/K2 lấy đồng hồ mang về bàn đóng gói Dispatch.\n2. Mở màn hình đóng gói đơn hàng, bật Camera ML Kit quét mã Serial trên từng hộp đồng hồ thực tế.\n3. Hệ thống so khớp tự động mã Serial thực tế với danh sách Serial đã được duyệt giữ chỗ trong đơn.\n4. Khi quét đủ và đúng 100%, thủ kho bấm 'Xác nhận xuất kho vật lý'.\n5. Hệ thống thực thi giao dịch: Chuyển Serial sang SOLD, đơn sang COMPLETED, tăng công nợ đại lý, ghi Thẻ kho.\n6. Kết xuất và in ấn Phiếu xuất kho kiêm Biên bản bàn giao khổ A4 gửi kèm kiện hàng.",
        "alt_flow": "• 3a. Quét phải Serial có trạng thái DEFECTIVE (hàng lỗi): Hệ thống phát còi báo động viền đỏ và chặn đóng gói.\n• 3b. Quét mã Serial không nằm trong danh sách giữ chỗ: Báo lỗi 'Serial không thuộc đơn hàng này'.",
        "post": "Hàng hóa xuất kho hợp lệ, chứng từ A4 được in ấn bàn giao đại lý."
    },
    {
        "code": "UC-04",
        "name": "Kiểm Kê Kho Thực Tế 5 Bước & Thuật Toán Đối Soát Tự Động",
        "actor": "Thủ kho (Chính), Nhân viên kiểm kê (Phụ)",
        "pre": "Kế hoạch kiểm kê được phê duyệt; xác định phạm vi ô kệ tủ sắt cần kiểm tra.",
        "main_flow": "1. Thủ kho mở chức năng kiểm kê, chọn phạm vi ô kệ K1/K2 và bấm 'Bắt đầu kiểm kê'.\n2. Hệ thống kích hoạt cơ chế Khóa sổ tạm thời (Temporary Locking) đóng băng ô kệ được chọn.\n3. Nhân viên kiểm kê dùng Camera quét toàn bộ mã Serial thực tế tại hiện trường.\n4. Hệ thống chạy thuật toán so khớp tập hợp tự động phân loại kết quả: Khớp đúng, Thừa kho, Thiếu kho.\n5. Thủ kho xem xét báo cáo chênh lệch, nhập lý do giải trình và bấm 'Hoàn tất & Cân bằng kho'.\n6. Hệ thống lưu Biên bản kiểm kê điện tử, mở khóa sổ tạm thời và ghi nhận bút toán thẻ kho.",
        "alt_flow": "• 4a. Phát hiện chênh lệch thiếu hàng giá trị cao: Hệ thống yêu cầu chữ ký số xác nhận của Chủ cửa hàng trước khi cho phép đóng đợt kiểm kê.",
        "post": "Số liệu tồn kho trên sổ sách WMS được chuẩn hóa khớp đúng 100% với thực tế vật lý."
    },
    {
        "code": "UC-05",
        "name": "Giám Sát BI Dashboard Thời Gian Thực & Kết Xuất Báo Cáo A4",
        "actor": "Chủ cửa hàng (Chính), Kế toán kho (Phụ)",
        "pre": "Người dùng đăng nhập với quyền xem báo cáo quản trị.",
        "main_flow": "1. Mở màn hình Executive Dashboard: Hệ thống tự động tính toán và hiển thị 5 thẻ KPI thời gian thực.\n2. Quan sát biểu đồ tương tác MPAndroidChart phân tích xu hướng doanh thu 6 tháng liên tiếp.\n3. Chuyển sang tab 'Báo cáo chuyên sâu', chọn mẫu báo cáo (ví dụ: BC07 Sổ chi tiết công nợ đại lý).\n4. Chọn bộ lọc thời gian: 'Tháng này' và bấm 'Lọc dữ liệu'.\n5. Hệ thống truy vấn CSDL và kết xuất bảng dữ liệu hoàn chỉnh.\n6. Người dùng chọn 'In phiếu A4' để in qua Android PrintManager hoặc chọn 'Xuất CSV' để lưu vào thiết bị.",
        "alt_flow": "• 6a. Không có máy in kết nối: Người dùng chọn chức năng 'Lưu dưới dạng PDF' của hệ điều hành Android.",
        "post": "Ban lãnh đạo nắm bắt kịp thời tình hình sức khỏe tài chính và vận hành kho của doanh nghiệp."
    }
]

SEC4_TEST_CASES_DATA = [
    # TV2 Test cases
    ("TC-01", "Kiểm tra quy đổi ĐVT lô hàng nhập", "Nhập 2 thùng (1 thùng = 12 chiếc) và 5 chiếc lẻ.", "Hệ thống tính đúng tổng số chiếc quy đổi = 2 × 12 + 5 = 29 chiếc. -> ĐẠT"),
    ("TC-02", "Quét Camera Serial chặn trùng mã", "Quét mã Serial RX-1001 đã tồn tại trong CSDL Room.", "Ứng dụng rung cảnh báo, viền đỏ ô quét và từ chối thêm mã trùng. -> ĐẠT"),
    ("TC-03", "Bắt buộc quét đủ 100% Serial", "Quy đổi 29 chiếc nhưng nhân viên chỉ quét 28 mã.", "Nút 'Hoàn tất nhập kho' bị vô hiệu hóa, thông báo thiếu 1 mã. -> ĐẠT"),
    ("TC-04", "Phân bổ chi phí tính giá vốn đích danh", "Đơn giá 100tr, nhập 10 chiếc, chi phí thuế & ship 20tr.", "Giá vốn mỗi Serial = 100tr + (20tr/10) = 102.000.000 VNĐ. -> ĐẠT"),
    ("TC-05", "Xuất trả hàng lỗi kỹ thuật cho NCC", "Lập phiếu xuất trả 2 Serial lỗi từ Kho Hàng Lỗi.", "Tồn kho lỗi giảm 2 chiếc, công nợ phải trả NCC giảm trừ tương ứng. -> ĐẠT"),

    # TV3 Test cases
    ("TC-06", "Chặn duyệt đơn vượt Credit Limit", "Galle Watch nợ 1.8 tỷ, hạn mức 3 tỷ. Đơn mới = 1.3125 tỷ.", "Dư nợ mới 3.1125 tỷ > 3 tỷ. Tự động khóa nút duyệt đơn, viền đỏ cảnh báo. -> ĐẠT"),
    ("TC-07", "Thu nợ đại lý khôi phục hạn mức", "Lập Phiếu thu tiền đại lý thu 500tr từ Galle Watch.", "Dư nợ giảm còn 1.3 tỷ. Dư nợ mới = 1.3B + 1.3125B = 2.6125B <= 3B -> Mở nút Duyệt. -> ĐẠT"),
    ("TC-08", "Khóa giữ chỗ tồn kho (Reservation)", "Omega tồn vật lý = 5 chiếc. Duyệt đơn 1 lấy 3 chiếc.", "reservedQuantity = 3, Tồn khả dụng còn 2 chiếc. Đơn 2 đặt 4 chiếc bị từ chối do thiếu hàng. -> ĐẠT"),
    ("TC-09", "Quy đổi Thùng và kiểm tra MOQ", "Chọn ĐVT 'Thùng' (12 chiếc), số lượng = 1, MOQ = 10 chiếc.", "convertedQuantity = 12 >= 10 MOQ -> Đạt điều kiện xuất kho sỉ. -> ĐẠT"),
    ("TC-10", "Camera quét đối soát chặn hàng lỗi", "Thủ kho quét mã Serial RX-9921 có trạng thái DEFECTIVE.", "Ứng dụng phát âm thanh lỗi, viền đỏ và chặn không cho đóng kiện xuất. -> ĐẠT"),
    ("TC-11", "Transaction xuất kho và in biên bản A4", "Quét đủ 100% 5 Serial Rolex, bấm 'Xác nhận xuất kho'.", "Serial sang SOLD, trừ tồn vật lý, giải phóng giữ chỗ, tăng nợ đại lý, in phiếu A4. -> ĐẠT"),

    # TV4 Test cases
    ("TC-12", "Chuyển kho chất lượng bắt buộc lý do", "Chuyển Serial từ Hàng Mới sang Hàng Lỗi nhưng để trống lý do.", "Hệ thống từ chối cập nhật, yêu cầu nhập lý do kỹ thuật >= 10 ký tự. -> ĐẠT"),
    ("TC-13", "Quản trị màu sắc ma trận ô Bin K1/K2", "Thêm đồng hồ vào ô Bin từ 0 -> 2 -> 5 chiếc.", "Ô Bin chuyển màu tương ứng: Xanh (Trống) -> Vàng (Có hàng) -> Đỏ (Đầy tải). -> ĐẠT"),
    ("TC-14", "Điều chuyển ngăn kệ nội bộ 2 bước", "Quét mã Serial đồng hồ và quét mã ô Bin K1-A02 còn trống.", "Serial cập nhật vị trí mới, ô cũ giảm 1, ô mới tăng 1, ghi Thẻ kho RELOCATION. -> ĐẠT"),
    ("TC-15", "Khóa sổ tạm thời khi kiểm kê ô kệ", "Kích hoạt đợt kiểm kê ô K1-A01, nhân viên khác tạo đơn xuất.", "Hệ thống từ chối lấy hàng từ K1-A01 do ô kệ đang bị khóa sổ kiểm kê. -> ĐẠT"),
    ("TC-16", "Thuật toán đối soát kiểm kê tập hợp", "Sổ sách có 3 Serial, thực tế quét được 2 mã khớp và 1 mã lạ.", "Báo cáo phân loại chính xác: Khớp = 2, Thừa = 1 (mã lạ), Thiếu = 1 (mã vắng mặt). -> ĐẠT"),

    # TV5 Test cases
    ("TC-17", "Tính toán 5 chỉ số KPI Dashboard", "Thực hiện nhập 10 chiếc và xuất 3 chiếc đồng hồ.", "Dashboard cập nhật tức thời giá trị kho, doanh thu, tồn khả dụng thời gian thực. -> ĐẠT"),
    ("TC-18", "Cảnh báo tỷ lệ đổi trả vượt ngưỡng 2%", "Nhập 100 chiếc, phát sinh 3 chiếc lỗi kỹ thuật (3%).", "Huy hiệu cảnh báo đỏ nhấp nháy trên Dashboard báo động tỷ lệ lỗi vượt ngưỡng 2%. -> ĐẠT"),
    ("TC-19", "Vẽ biểu đồ tương tác MPAndroidChart", "Mở tab biểu đồ phân tích doanh thu 6 tháng gần nhất.", "Biểu đồ đường mượt mà, hỗ trợ Pinch Zoom và chạm điểm hiển thị tooltip doanh thu. -> ĐẠT"),
    ("TC-20", "Kết xuất tệp tin CSV chuẩn Unicode", "Chọn báo cáo BC07 Công nợ đại lý, bấm 'Xuất CSV'.", "Tệp tin CSV định dạng UTF-8 BOM được lưu thành công vào Downloads/ChronoVault. -> ĐẠT"),
    ("TC-21", "In ấn báo cáo chuẩn khổ A4 PrintManager", "Chọn báo cáo BC02 Doanh thu đại lý, bấm 'In báo cáo A4'.", "Giao diện Print Preview mở thành công, hiển thị chuẩn khổ giấy A4, hỗ trợ lưu PDF. -> ĐẠT")
]


# -*- coding: utf-8 -*-
"""
Module: tools/report_data_sec5_sec8.py
Chứa dữ liệu chuyên sâu cho Mục 5, Mục 6, Mục 7 và Mục 8 của Báo cáo Master ChronoVault WMS:
- Ma trận CRUD (16 thực thể x 25 chức năng)
- Bảng mô tả 15 Luồng dữ liệu chính (DF-01 -> DF-15)
- Bảng danh mục 16 bảng CSDL Room Database
- Hệ thống 16 Bảng Từ điển Dữ liệu (Data Dictionary) chi tiết từng cột
- Bảng Phân công vai trò (Mục 7.1), Giai đoạn (Mục 7.2), Nhật ký tiến độ 12 tuần (Mục 7.3)
- Bộ 8 Câu hỏi & Trả lời phản biện chuyên sâu (Mục 8)
"""

# ==============================================================================
# MỤC 5: MA TRẬN CRUD VÀ LUỒNG DỮ LIỆU
# ==============================================================================

SEC5_CRUD_MATRIX_DATA = [
    ("Đối tượng \\ Chức năng", "Tạo (C)", "Đọc (R)", "Cập nhật (U)", "Xóa (D)", "Ghi chú & Ràng buộc bảo mật"),
    ("User (Người dùng)", "Admin", "Admin, Owner, Chính chủ", "Admin, Chính chủ (đổi pass)", "Admin (Soft delete - is_active=0)", "Không xóa cứng để bảo toàn khóa ngoại nhật ký"),
    ("Role (Vai trò RBAC)", "Hệ thống (Seed)", "Tất cả vai trò", "Admin (chỉnh sửa mô tả)", "Nghiêm cấm xóa (RESTRICT)", "Quản lý 5 nhóm quyền hạn chuẩn bất biến"),
    ("Product (Mẫu đồng hồ)", "Admin, Owner", "Tất cả vai trò", "Admin, Owner", "Admin (khi chưa phát sinh giao dịch)", "Mã SKU bắt buộc viết hoa và duy nhất 100%"),
    ("Brand (Thương hiệu)", "Admin, Owner", "Tất cả vai trò", "Admin, Owner", "Admin (khi chưa có sản phẩm liên kết)", "Lưu trữ danh bạ các hãng xa xỉ Thụy Sỹ"),
    ("UnitOfMeasure (ĐVT)", "Admin, Owner", "Tất cả vai trò", "Admin, Owner", "Nghiêm cấm xóa khi đã có SKU sử dụng", "Định nghĩa tỷ lệ quy đổi Thùng -> Chiếc và MOQ"),
    ("Supplier (Nhà cung cấp)", "Ops Staff, Kế toán", "Tất cả vai trò", "Ops Staff, Kế toán", "Kế toán (khi current_debt = 0)", "Kiểm tra trùng lặp Mã số thuế doanh nghiệp"),
    ("InboundReceipt (Phiếu nhập)", "Ops Staff", "Tất cả vai trò", "Ops Staff (khi DRAFT)", "Nghiêm cấm xóa khi đã duyệt COMPLETED", "Bắt buộc quét đủ 100% Serial mới cho duyệt"),
    ("InboundReceiptDetail (Chi tiết)", "Ops Staff", "Tất cả vai trò", "Ops Staff (khi DRAFT)", "Ops Staff (khi DRAFT)", "Lưu số lượng thùng, chiếc lẻ và đơn giá mua"),
    ("SerialEntity (Mã Serial)", "Hệ thống (từ Nhập kho)", "Tất cả vai trò", "Thủ kho (đổi ô Bin/trạng thái)", "Nghiêm cấm xóa (bảo toàn lịch sử vòng đời)", "Khóa chính duy nhất 100% toàn hệ thống"),
    ("Dealer (Đại lý B2B)", "Kế toán, Ops Staff", "Tất cả vai trò", "Kế toán (sửa Credit Limit)", "Kế toán (khi current_debt = 0)", "Kiểm soát hạn mức tín dụng công nợ tự động"),
    ("OutboundOrder (Lệnh xuất)", "Ops Staff", "Tất cả vai trò", "Kế toán (duyệt), Ops (sửa DRAFT)", "Ops Staff (chỉ khi đang ở trạng thái DRAFT)", "Kích hoạt cơ chế Reservation khi được duyệt"),
    ("OutboundOrderDetail (Chi tiết)", "Ops Staff", "Tất cả vai trò", "Ops Staff (khi DRAFT)", "Ops Staff (khi DRAFT)", "Lưu chi tiết SKU, số lượng đặt, đơn giá và MOQ"),
    ("DealerReceipt (Phiếu thu)", "Kế toán, Thu quỹ", "Tất cả vai trò", "Kế toán (khi lập phiếu)", "Nghiêm cấm xóa sau khi đã ghi sổ thu", "Tự động giảm nợ đại lý và khôi phục hạn mức"),
    ("PaymentVoucher (Phiếu chi)", "Kế toán (lập)", "Tất cả vai trò", "Owner (phê duyệt chi)", "Nghiêm cấm xóa sau khi xuất quỹ", "Giảm trừ công nợ phải trả Nhà cung cấp"),
    ("BinLocation (Vị trí ô kệ)", "Thủ kho", "Tất cả vai trò", "Thủ kho (sức chứa, trạng thái)", "Thủ kho (khi current_quantity = 0)", "Sức chứa tối đa 5 chiếc/ô để đảm bảo an toàn"),
    ("StockAudit (Đợt kiểm kê)", "Thủ kho", "Tất cả vai trò", "Thủ kho, Auditor", "Nghiêm cấm xóa biên bản kiểm toán", "Khóa sổ tạm thời ô kệ và đối soát Khớp/Thừa/Thiếu"),
    ("StockCard (Sổ Thẻ kho)", "Hệ thống (tự động)", "Thủ kho, Kế toán, Owner", "Nghiêm cấm cập nhật (Append-only)", "Tuyệt đối không xóa", "Nhật ký kế toán biến động (+/-) theo chứng từ gốc"),
    ("DashboardKPI (Chỉ số điều hành)", "Hệ thống (tính toán)", "Owner, Kế toán, Thủ kho", "Tự động làm mới theo sự kiện", "Không áp dụng", "Bảng view tổng hợp thời gian thực từ CSDL"),
    ("ReportTable (Bảng báo cáo)", "Hệ thống (truy vấn)", "Owner, Kế toán, Thủ kho", "Tự động làm mới khi đổi bộ lọc", "Không áp dụng", "Cấu trúc dữ liệu phục vụ hiển thị, xuất CSV và in A4"),
    ("SystemAuditLog (Nhật ký hệ thống)", "Hệ thống (AOP/Dao)", "Admin, Owner", "Tuyệt đối không cập nhật", "Nghiêm cấm xóa (Bất biến)", "Ghi nhận timestamp, user_id, action, entity, data")
]

SEC5_DATA_FLOWS_DATA = [
    ("Mã luồng", "Tên luồng nghiệp vụ", "Phân hệ nguồn", "Phân hệ đích", "Dữ liệu trao đổi & Cấu trúc", "Điều kiện & Cơ chế kích hoạt"),
    ("DF-01", "Cung cấp Master Data Hàng hóa", "MOD-01 (Bình)", "MOD-02, MOD-03, MOD-04", "SKU, Tên mẫu, Brand, ĐVT, conversionRate, Giá sỉ, minStockAlert", "Tự động đồng bộ qua Room Database Flow khi có SKU mới"),
    ("DF-02", "Xác thực Phiên & Phân quyền RBAC", "MOD-01 (Bình)", "Toàn bộ hệ thống", "SessionManager: userId, roleCode, permissions_json", "Khi người dùng đăng nhập thành công vào ứng dụng"),
    ("DF-03", "Cảnh báo Tồn kho Chạm Ngưỡng", "MOD-01 (Bình)", "MOD-05 (Dashboard Tú)", "Mã SKU, Tồn khả dụng, Ngưỡng tối thiểu, Mức độ cảnh báo đỏ", "Kích hoạt khi Tồn khả dụng <= minStockAlert"),
    ("DF-04", "Nhập kho Kích hoạt Sinh mới Serial", "MOD-02 (Quân)", "MOD-04 (Tồn kho Tâm)", "Danh sách Serial, specificCost, Mã hóa đơn NCC, Thời gian", "Khi phiếu nhập kho được bấm 'Hoàn tất nhập kho'"),
    ("DF-05", "Ghi tăng Công nợ Phải trả NCC", "MOD-02 (Quân)", "MOD-05 (Kế toán Tú)", "supplierId, receiptCode, totalAmount, Ngày phát sinh nợ", "Kích hoạt ngay khi phê duyệt phiếu nhập khẩu"),
    ("DF-06", "Xuất trả Hàng Lỗi Giảm trừ Nợ", "MOD-02 (Quân)", "MOD-04, MOD-05", "Danh sách Serial lỗi, supplierId, refundAmount, Biên bản", "Khi lập phiếu xuất trả hàng lỗi kỹ thuật cho hãng"),
    ("DF-07", "Kiểm tra Hạn mức Tín dụng Đại lý", "MOD-03 (Thảo)", "MOD-05 (Kế toán Tú)", "dealerId, orderTotal, currentDebt, creditLimit", "Khi kế toán bấm nút 'Phê duyệt đơn hàng xuất B2B'"),
    ("DF-08", "Kích hoạt Khóa Giữ Chỗ Tồn kho", "MOD-03 (Thảo)", "MOD-04 (Tồn kho Tâm)", "orderId, Danh sách Serial chuyển sang trạng thái RESERVED", "Ngay khi đơn xuất kho B2B được phê duyệt hợp lệ"),
    ("DF-09", "Chỉ định Vị trí Soạn hàng Picking", "MOD-04 (Tâm)", "MOD-03 (Thảo)", "Picking List: SKU, SerialNumber, binCode (K1-A01, K2-B02)", "Tự động sinh khi đơn hàng chuyển sang RESERVED_APPROVED"),
    ("DF-10", "Xác nhận Xuất kho Vật lý & Bán", "MOD-03 (Thảo)", "MOD-04 (Tâm)", "Danh sách Serial chuyển SOLD, giải phóng ô Bin, Thẻ kho", "Khi nhân viên quét camera đủ 100% Serial tại bàn đóng gói"),
    ("DF-11", "Ghi tăng Công nợ Phải thu Đại lý", "MOD-03 (Thảo)", "MOD-05 (Kế toán Tú)", "dealerId, orderId, totalAmount, Ngày xuất, Hạn thanh toán", "Khi đơn hàng xuất kho hoàn tất COMPLETED"),
    ("DF-12", "Thu tiền Đại lý Khôi phục Hạn mức", "MOD-03 (Thảo)", "MOD-05 (Kế toán Tú)", "dealerId, receiptCode, amountPaid, Phương thức thanh toán", "Khi thủ quỹ tạo Phiếu thu tiền đại lý thành công"),
    ("DF-13", "Khóa sổ Tạm thời Kiểm kê Ô kệ", "MOD-04 (Tâm)", "MOD-03 (Thảo)", "binCode bị khóa, Trạng thái LOCK, auditorId, Thời gian", "Khi thủ kho bấm 'Bắt đầu kiểm kê' ngăn kệ chỉ định"),
    ("DF-14", "Bút toán Thẻ kho Truy vết Vòng đời", "MOD-02, MOD-03, MOD-04", "MOD-04 (Sổ Thẻ kho Tâm)", "serialNumber, movementType, referenceDoc, quantity, performerId", "Tự động phát sinh tại mọi sự kiện Nhập, Xuất, Điều chuyển, Kiểm kê"),
    ("DF-15", "Đồng bộ Số liệu Realtime lên KPI", "MOD-02, MOD-03, MOD-04", "MOD-05 (Dashboard Tú)", "Tổng giá trị tài sản kho, Doanh thu mới, Tồn khả dụng, Tỷ lệ lỗi", "StateFlow phát tín hiệu cập nhật tức thời khi CSDL thay đổi")
]

# ==============================================================================
# MỤC 6: DANH MỤC BẢNG CSDL VÀ 16 BẢNG TỪ ĐIỂN DỮ LIỆU
# ==============================================================================

SEC6_TABLE_LIST_DATA = [
    ("Tên bảng SQLite", "Mô tả nghiệp vụ", "Khóa chính (PK)", "Khóa ngoại (FK)", "Ghi chú kiến trúc"),
    ("users", "Lưu trữ tài khoản người dùng và thông tin nhân viên", "user_id", "role_code -> roles(role_code)", "Băm mật khẩu bảo mật, kiểm tra is_active"),
    ("roles", "Định nghĩa 5 nhóm vai trò truy cập nghiệp vụ RBAC", "role_code", "Không có", "Dữ liệu cấu hình cố định nạp từ DatabaseSeeder"),
    ("products", "Master Data danh mục mẫu đồng hồ cao cấp", "sku", "brand_id -> brands(brand_code)", "Lưu 12 trường luxury, conversionRate, minStockAlert"),
    ("brands", "Danh bạ các hãng đồng hồ xa xỉ Thụy Sỹ và quốc tế", "brand_id", "Không có", "Rolex, Patek Philippe, Audemars Piguet, Omega..."),
    ("units_of_measure", "Quy chuẩn đóng gói đa cấp (Chiếc, Thùng, Kiện)", "uom_id", "Không có", "Đơn vị tính cơ sở và hệ số quy đổi đóng gói"),
    ("suppliers", "Hồ sơ đối tác Nhà cung cấp quốc tế và nợ phải trả", "supplier_id", "Không có", "Kiểm tra trùng Mã số thuế, theo dõi current_debt"),
    ("inbound_receipts", "Chứng từ lô hàng đồng hồ nhập khẩu từ hãng", "receipt_id", "supplier_id -> suppliers(supplier_id)", "Lưu tổng tiền hàng và tổng chi phí logistics"),
    ("inbound_receipt_details", "Chi tiết các dòng sản phẩm trong phiếu nhập", "detail_id", "receipt_id, sku -> products(sku)", "Lưu số thùng, số chiếc lẻ và đơn giá mua"),
    ("serials", "Định danh độc bản 100% từng chiếc đồng hồ trong kho", "serial_id", "product_sku, bin_location_id, order_id", "Khóa UNIQUE trên serial_number, lưu specific_cost"),
    ("dealers", "Hồ sơ đối tác đại lý phân phối B2B và hạn mức nợ", "dealer_id", "Không có", "Lưu cấp bậc VIP, credit_limit và current_debt"),
    ("outbound_orders", "Lệnh xuất kho phân phối đại lý B2B", "order_id", "dealer_id -> dealers(dealer_id)", "Lưu reservation_status và order_status"),
    ("outbound_order_details", "Chi tiết các sản phẩm đặt mua trong đơn xuất", "detail_id", "order_id, sku -> products(sku)", "Lưu số lượng đặt, đơn giá phân phối và chiết khấu"),
    ("dealer_receipts", "Phiếu thu tiền đại lý thanh toán công nợ", "receipt_id", "dealer_id -> dealers(dealer_id)", "Cấn trừ nợ đại lý, khôi phục hạn mức khả dụng"),
    ("payment_vouchers", "Ủy nhiệm chi thanh toán nợ cho Nhà cung cấp", "voucher_id", "supplier_id -> suppliers(supplier_id)", "Giảm trừ nợ phải trả NCC, cập nhật dòng tiền chi"),
    ("bin_locations", "Ma trận ngăn kệ tủ sắt an toàn K1/K2", "bin_id", "Không có", "Quản lý max_capacity=5, current_quantity, màu sắc"),
    ("stock_audits", "Đợt kiểm kê thực tế theo phạm vi ô kệ tủ sắt", "audit_id", "bin_code -> bin_locations(bin_code)", "Lưu kết quả đối soát tự động Khớp/Thừa/Thiếu"),
    ("stock_cards", "Sổ Thẻ kho điện tử truy vết biến động (+/-)", "card_id", "serial_number -> serials(serial_number)", "Nhật ký kế toán biến động kèm mã chứng từ gốc"),
    ("system_audit_logs", "Nhật ký kiểm toán hệ thống bất biến (Audit Trail)", "log_id", "user_id -> users(user_id)", "Lưu vết timestamp, actor, thao tác và dữ liệu cũ/mới")
]

# 16 Data dictionaries (each list of tuples: (column_name, data_type, is_null, default_val, description, constraints))
SEC6_DATA_DICTIONARIES = {
    "users": [
        ("user_id", "INTEGER", "NO", "AUTOINCREMENT", "Mã định danh duy nhất của tài khoản", "PRIMARY KEY"),
        ("username", "TEXT", "NO", "None", "Tên đăng nhập hệ thống của nhân viên", "UNIQUE, NOT NULL, LENGTH >= 3"),
        ("full_name", "TEXT", "NO", "None", "Họ và tên đầy đủ của nhân sự", "NOT NULL"),
        ("email", "TEXT", "NO", "None", "Địa chỉ email liên hệ chính thức", "UNIQUE, NOT NULL, EMAIL FORMAT"),
        ("password_hash", "TEXT", "NO", "None", "Chuỗi băm mật khẩu bảo mật", "NOT NULL (SHA-256 / PBKDF2)"),
        ("role_code", "TEXT", "NO", "None", "Mã vai trò phân quyền nghiệp vụ", "FOREIGN KEY -> roles(role_code)"),
        ("is_active", "INTEGER", "NO", "1", "Trạng thái kích hoạt (1=Hoạt động, 0=Khóa)", "CHECK (is_active IN (0, 1))"),
        ("created_at", "TEXT", "NO", "CURRENT_TIMESTAMP", "Thời điểm khởi tạo tài khoản", "NOT NULL")
    ],
    "roles": [
        ("role_code", "TEXT", "NO", "None", "Mã định danh vai trò (ADMIN, OWNER, MGR...)", "PRIMARY KEY, NOT NULL"),
        ("role_name", "TEXT", "NO", "None", "Tên hiển thị của vai trò nghiệp vụ", "NOT NULL"),
        ("description", "TEXT", "YES", "NULL", "Mô tả phạm vi quyền hạn và trách nhiệm", "None"),
        ("permissions_json", "TEXT", "YES", "NULL", "Danh sách mã quyền hạn chi tiết định dạng JSON", "VALID JSON FORMAT")
    ],
    "products": [
        ("sku", "TEXT", "NO", "None", "Mã định danh mẫu đồng hồ (Mã SKU viết hoa)", "PRIMARY KEY, NOT NULL"),
        ("name", "TEXT", "NO", "None", "Tên thương mại đầy đủ của mẫu đồng hồ", "NOT NULL"),
        ("brand", "TEXT", "NO", "None", "Thương hiệu chế tác (Rolex, Omega, Patek...)", "NOT NULL, FOREIGN KEY -> brands(brand_code)"),
        ("collection", "TEXT", "YES", "NULL", "Bộ sưu tập (Submariner, Speedmaster...)", "None"),
        ("movement_type", "TEXT", "NO", "'AUTOMATIC'", "Loại bộ máy (Automatic, Manual, Quartz)", "CHECK (movement_type IN ('AUTOMATIC', 'MANUAL', 'QUARTZ'))"),
        ("case_material", "TEXT", "YES", "NULL", "Chất liệu vỏ (Thép 904L, Vàng 18K, Titanium)", "None"),
        ("dial_glass", "TEXT", "NO", "'SAPPHIRE'", "Chất liệu mặt kính (Sapphire nguyên khối chống trầy)", "NOT NULL"),
        ("water_resistance_atm", "INTEGER", "NO", "10", "Độ chịu nước tính theo đơn vị ATM", "CHECK (water_resistance_atm >= 0)"),
        ("wholesale_price", "REAL", "NO", "0.0", "Đơn giá phân phối bán buôn B2B (VNĐ)", "CHECK (wholesale_price > 0)"),
        ("base_uom", "TEXT", "NO", "'Chiếc'", "Đơn vị tính cơ sở nhỏ nhất", "NOT NULL"),
        ("pack_uom", "TEXT", "NO", "'Thùng'", "Đơn vị tính đóng gói vận chuyển", "NOT NULL"),
        ("conversion_rate", "INTEGER", "NO", "1", "Hệ số quy đổi số lượng (1 Thùng = N Chiếc)", "CHECK (conversion_rate >= 1)"),
        ("min_stock_alert", "INTEGER", "NO", "2", "Ngưỡng tồn kho tối thiểu kích hoạt cảnh báo", "CHECK (min_stock_alert >= 1)"),
        ("max_stock_alert", "INTEGER", "NO", "50", "Ngưỡng tồn kho tối đa an toàn", "CHECK (max_stock_alert > min_stock_alert)")
    ],
    "brands": [
        ("brand_id", "INTEGER", "NO", "AUTOINCREMENT", "Mã khóa chính tự tăng của thương hiệu", "PRIMARY KEY"),
        ("brand_code", "TEXT", "NO", "None", "Mã viết tắt thương hiệu (RLX, OMG, PP, AP)", "UNIQUE, NOT NULL"),
        ("name", "TEXT", "NO", "None", "Tên đầy đủ của thương hiệu đồng hồ", "NOT NULL"),
        ("country_of_origin", "TEXT", "NO", "'Thụy Sỹ'", "Quốc gia xuất xứ của hãng chế tác", "NOT NULL"),
        ("website", "TEXT", "YES", "NULL", "Trang thông tin điện tử chính thức", "None")
    ],
    "units_of_measure": [
        ("uom_id", "INTEGER", "NO", "AUTOINCREMENT", "Mã khóa chính tự tăng của đơn vị tính", "PRIMARY KEY"),
        ("uom_code", "TEXT", "NO", "None", "Mã viết tắt quy cách ĐVT (PIECE, BOX, CARTON)", "UNIQUE, NOT NULL"),
        ("uom_name", "TEXT", "NO", "None", "Tên hiển thị tiếng Việt (Chiếc, Hộp, Thùng)", "NOT NULL"),
        ("is_base_unit", "INTEGER", "NO", "0", "Có phải đơn vị cơ sở nhỏ nhất không (1/0)", "CHECK (is_base_unit IN (0, 1))"),
        ("description", "TEXT", "YES", "NULL", "Mô tả chi tiết quy cách đóng gói", "None")
    ],
    "suppliers": [
        ("supplier_id", "INTEGER", "NO", "AUTOINCREMENT", "Mã định danh khóa chính của Nhà cung cấp", "PRIMARY KEY"),
        ("supplier_code", "TEXT", "NO", "None", "Mã quản lý đối tác viết hoa (NCC-RLX-CH)", "UNIQUE, NOT NULL"),
        ("name", "TEXT", "NO", "None", "Tên doanh nghiệp pháp nhân nhà cung cấp", "NOT NULL"),
        ("tax_code", "TEXT", "NO", "None", "Mã số thuế doanh nghiệp quốc tế", "UNIQUE, NOT NULL"),
        ("current_debt", "REAL", "NO", "0.0", "Số dư nợ phải trả Nhà cung cấp hiện tại (VNĐ)", "CHECK (current_debt >= 0)"),
        ("bank_account", "TEXT", "YES", "NULL", "Thông tin tài khoản ngân hàng và mã SWIFT", "None"),
        ("contact_email", "TEXT", "YES", "NULL", "Địa chỉ email đại diện thương mại", "None")
    ],
    "inbound_receipts": [
        ("receipt_id", "INTEGER", "NO", "AUTOINCREMENT", "Mã khóa chính chứng từ nhập kho", "PRIMARY KEY"),
        ("receipt_code", "TEXT", "NO", "None", "Số chứng từ phiếu nhập (PNK-2026-001)", "UNIQUE, NOT NULL"),
        ("supplier_id", "INTEGER", "NO", "None", "Mã nhà cung cấp đối tác", "FOREIGN KEY -> suppliers(supplier_id)"),
        ("total_amount", "REAL", "NO", "0.0", "Tổng giá trị tiền hàng theo hóa đơn (VNĐ)", "CHECK (total_amount >= 0)"),
        ("shipping_fee", "REAL", "NO", "0.0", "Chi phí vận chuyển đường hàng không quốc tế", "CHECK (shipping_fee >= 0)"),
        ("customs_tax", "REAL", "NO", "0.0", "Thuế tiêu thụ đặc biệt và thuế nhập khẩu", "CHECK (customs_tax >= 0)"),
        ("insurance_fee", "REAL", "NO", "0.0", "Phí bảo hiểm hàng hóa giá trị cao", "CHECK (insurance_fee >= 0)"),
        ("status", "TEXT", "NO", "'DRAFT'", "Trạng thái chứng từ (DRAFT, COMPLETED)", "CHECK (status IN ('DRAFT', 'COMPLETED'))"),
        ("created_at", "TEXT", "NO", "CURRENT_TIMESTAMP", "Thời điểm lập phiếu nhập kho", "NOT NULL")
    ],
    "inbound_receipt_details": [
        ("detail_id", "INTEGER", "NO", "AUTOINCREMENT", "Mã khóa chính dòng chi tiết nhập", "PRIMARY KEY"),
        ("receipt_id", "INTEGER", "NO", "None", "Mã phiếu nhập liên kết", "FOREIGN KEY -> inbound_receipts(receipt_id) ON DELETE CASCADE"),
        ("sku", "TEXT", "NO", "None", "Mã mẫu đồng hồ nhập khẩu", "FOREIGN KEY -> products(sku)"),
        ("pack_quantity", "INTEGER", "NO", "0", "Số lượng thùng/kiện nhập", "CHECK (pack_quantity >= 0)"),
        ("unit_quantity", "INTEGER", "NO", "0", "Số lượng chiếc lẻ nhập thêm", "CHECK (unit_quantity >= 0)"),
        ("total_converted_quantity", "INTEGER", "NO", "0", "Tổng số chiếc quy đổi = pack * rate + unit", "CHECK (total_converted_quantity > 0)"),
        ("unit_price", "REAL", "NO", "0.0", "Đơn giá mua gốc theo hóa đơn", "CHECK (unit_price > 0)")
    ],
    "serials": [
        ("serial_id", "INTEGER", "NO", "AUTOINCREMENT", "Mã khóa chính kỹ thuật tự tăng", "PRIMARY KEY"),
        ("serial_number", "TEXT", "NO", "None", "Mã Serial độc bản khắc chìm trên đồng hồ", "UNIQUE, NOT NULL"),
        ("product_sku", "TEXT", "NO", "None", "Mã mẫu đồng hồ tương ứng", "FOREIGN KEY -> products(sku)"),
        ("inbound_receipt_id", "INTEGER", "YES", "NULL", "Mã phiếu nhập kho gốc", "FOREIGN KEY -> inbound_receipts(receipt_id)"),
        ("specific_cost", "REAL", "NO", "0.0", "Giá vốn đích danh (Giá mua + Chi phí logistics)", "CHECK (specific_cost > 0)"),
        ("status", "TEXT", "NO", "'AVAILABLE'", "Trạng thái vòng đời (AVAILABLE, RESERVED, SOLD, DEFECTIVE)", "NOT NULL"),
        ("bin_location_id", "INTEGER", "YES", "NULL", "Mã vị trí ô kệ tủ sắt đang cất giữ", "FOREIGN KEY -> bin_locations(bin_id)"),
        ("order_id", "INTEGER", "YES", "NULL", "Mã đơn hàng xuất kho B2B đang giữ chỗ/xuất bán", "FOREIGN KEY -> outbound_orders(order_id)"),
        ("quality_state", "TEXT", "NO", "'HANG_MOI'", "Trạng thái chất lượng (HANG_MOI, TRUNG_BAY, HANG_LOI)", "NOT NULL")
    ],
    "dealers": [
        ("dealer_id", "INTEGER", "NO", "AUTOINCREMENT", "Mã khóa chính đối tác đại lý B2B", "PRIMARY KEY"),
        ("dealer_code", "TEXT", "NO", "None", "Mã quản lý đại lý viết hoa (DL-GALLE-01)", "UNIQUE, NOT NULL"),
        ("name", "TEXT", "NO", "None", "Tên doanh nghiệp đại lý phân phối chính thức", "NOT NULL"),
        ("tax_code", "TEXT", "NO", "None", "Mã số thuế doanh nghiệp đại lý", "UNIQUE, NOT NULL"),
        ("tier", "TEXT", "NO", "'GOLD'", "Hạng đại lý VIP (GOLD, PLATINUM, DIAMOND)", "NOT NULL"),
        ("discount_rate", "REAL", "NO", "0.10", "Tỷ lệ chiết khấu thương mại (0.10, 0.15, 0.20)", "CHECK (discount_rate BETWEEN 0 AND 1)"),
        ("credit_limit", "REAL", "NO", "3000000000.0", "Hạn mức tín dụng công nợ tối đa (VNĐ)", "CHECK (credit_limit >= 0)"),
        ("current_debt", "REAL", "NO", "0.0", "Số dư nợ thực tế đại lý đang chưa thanh toán", "CHECK (current_debt >= 0)")
    ],
    "outbound_orders": [
        ("order_id", "INTEGER", "NO", "AUTOINCREMENT", "Mã khóa chính đơn xuất kho B2B", "PRIMARY KEY"),
        ("order_code", "TEXT", "NO", "None", "Số chứng từ xuất kho (PXK-2026-001)", "UNIQUE, NOT NULL"),
        ("dealer_id", "INTEGER", "NO", "None", "Mã đại lý tiếp nhận xuất hàng", "FOREIGN KEY -> dealers(dealer_id)"),
        ("total_amount", "REAL", "NO", "0.0", "Tổng giá trị đơn hàng sau chiết khấu (VNĐ)", "CHECK (total_amount >= 0)"),
        ("reservation_status", "TEXT", "NO", "'NONE'", "Trạng thái giữ chỗ (NONE, RESERVED, RELEASED)", "NOT NULL"),
        ("order_status", "TEXT", "NO", "'DRAFT'", "Trạng thái đơn (DRAFT, RESERVED_APPROVED, COMPLETED, CANCELLED)", "NOT NULL"),
        ("created_at", "TEXT", "NO", "CURRENT_TIMESTAMP", "Thời điểm tạo đơn xuất kho B2B", "NOT NULL")
    ],
    "outbound_order_details": [
        ("detail_id", "INTEGER", "NO", "AUTOINCREMENT", "Mã khóa chính dòng chi tiết xuất", "PRIMARY KEY"),
        ("order_id", "INTEGER", "NO", "None", "Mã đơn hàng xuất kho liên kết", "FOREIGN KEY -> outbound_orders(order_id) ON DELETE CASCADE"),
        ("sku", "TEXT", "NO", "None", "Mã mẫu đồng hồ xuất bán", "FOREIGN KEY -> products(sku)"),
        ("quantity_ordered", "INTEGER", "NO", "0", "Số lượng chiếc lẻ đặt mua", "CHECK (quantity_ordered > 0)"),
        ("unit_price", "REAL", "NO", "0.0", "Đơn giá xuất bán trước chiết khấu", "CHECK (unit_price > 0)"),
        ("discount_amount", "REAL", "NO", "0.0", "Số tiền chiết khấu theo cấp bậc VIP", "CHECK (discount_amount >= 0)")
    ],
    "dealer_receipts": [
        ("receipt_id", "INTEGER", "NO", "AUTOINCREMENT", "Mã khóa chính chứng từ thu tiền", "PRIMARY KEY"),
        ("receipt_code", "TEXT", "NO", "None", "Số phiếu thu tiền đại lý (PT-2026-001)", "UNIQUE, NOT NULL"),
        ("dealer_id", "INTEGER", "NO", "None", "Mã đại lý nộp tiền thanh toán công nợ", "FOREIGN KEY -> dealers(dealer_id)"),
        ("amount_paid", "REAL", "NO", "0.0", "Số tiền đại lý thanh toán cấn trừ nợ (VNĐ)", "CHECK (amount_paid > 0)"),
        ("payment_method", "TEXT", "NO", "'BANK_TRANSFER'", "Phương thức (Chuyển khoản, Tiền mặt)", "NOT NULL"),
        ("notes", "TEXT", "YES", "NULL", "Ghi chú số ủy nhiệm chi hoặc mã giao dịch", "None"),
        ("created_at", "TEXT", "NO", "CURRENT_TIMESTAMP", "Thời điểm xác nhận thu tiền", "NOT NULL")
    ],
    "payment_vouchers": [
        ("voucher_id", "INTEGER", "NO", "AUTOINCREMENT", "Mã khóa chính phiếu chi thanh toán NCC", "PRIMARY KEY"),
        ("voucher_code", "TEXT", "NO", "None", "Số phiếu chi ủy nhiệm (PC-2026-001)", "UNIQUE, NOT NULL"),
        ("supplier_id", "INTEGER", "NO", "None", "Mã nhà cung cấp thụ hưởng thanh toán", "FOREIGN KEY -> suppliers(supplier_id)"),
        ("payment_amount", "REAL", "NO", "0.0", "Số tiền thanh toán nợ cho NCC (VNĐ)", "CHECK (payment_amount > 0)"),
        ("payment_method", "TEXT", "NO", "'BANK_TRANSFER'", "Phương thức chuyển khoản ngân hàng", "NOT NULL"),
        ("created_at", "TEXT", "NO", "CURRENT_TIMESTAMP", "Thời điểm lập và ký duyệt phiếu chi", "NOT NULL")
    ],
    "bin_locations": [
        ("bin_id", "INTEGER", "NO", "AUTOINCREMENT", "Mã khóa chính vị trí ngăn kệ", "PRIMARY KEY"),
        ("rack_code", "TEXT", "NO", "None", "Mã kệ tủ sắt an toàn (K1 hoặc K2)", "NOT NULL"),
        ("bin_code", "TEXT", "NO", "None", "Mã định danh ô kệ (K1-A01, K1-B03, K2-B01)", "UNIQUE, NOT NULL"),
        ("zone_type", "TEXT", "NO", "'SPORT_LUXURY'", "Phân khu lưu trữ (SPORT_LUXURY, CLASSIC, QUARANTINE)", "NOT NULL"),
        ("max_capacity", "INTEGER", "NO", "5", "Sức chứa tối đa của ô kệ (5 chiếc/ô)", "CHECK (max_capacity = 5)"),
        ("current_quantity", "INTEGER", "NO", "0", "Số lượng đồng hồ thực tế đang lưu trữ", "CHECK (current_quantity BETWEEN 0 AND max_capacity)"),
        ("status_color", "TEXT", "NO", "'GREEN'", "Màu sắc cảnh báo (GREEN=0, YELLOW=1-4, RED=5)", "CHECK (status_color IN ('GREEN', 'YELLOW', 'RED'))")
    ],
    "stock_audits": [
        ("audit_id", "INTEGER", "NO", "AUTOINCREMENT", "Mã khóa chính đợt kiểm kê", "PRIMARY KEY"),
        ("audit_code", "TEXT", "NO", "None", "Số biên bản kiểm kê (KK-2026-001)", "UNIQUE, NOT NULL"),
        ("bin_code", "TEXT", "NO", "None", "Mã ô kệ tủ sắt được chỉ định kiểm kê", "FOREIGN KEY -> bin_locations(bin_code)"),
        ("auditor_id", "INTEGER", "NO", "None", "Mã nhân viên dùng camera quét thực tế", "FOREIGN KEY -> users(user_id)"),
        ("manager_id", "INTEGER", "YES", "NULL", "Mã thủ kho ký duyệt biên bản cân bằng", "FOREIGN KEY -> users(user_id)"),
        ("status", "TEXT", "NO", "'IN_PROGRESS'", "Trạng thái (IN_PROGRESS, COMPLETED)", "NOT NULL"),
        ("matched_count", "INTEGER", "NO", "0", "Số lượng mã Serial khớp đúng 100%", "CHECK (matched_count >= 0)"),
        ("surplus_count", "INTEGER", "NO", "0", "Số lượng Serial thừa kho (có thực tế, thiếu sổ sách)", "CHECK (surplus_count >= 0)"),
        ("deficit_count", "INTEGER", "NO", "0", "Số lượng Serial thiếu kho (có sổ sách, vắng mặt)", "CHECK (deficit_count >= 0)"),
        ("discrepancy_reason", "TEXT", "YES", "NULL", "Giải trình nguyên nhân sai lệch chênh lệch kho", "None"),
        ("created_at", "TEXT", "NO", "CURRENT_TIMESTAMP", "Thời điểm khởi tạo đợt kiểm kê", "NOT NULL")
    ]
}

# ==============================================================================
# MỤC 7: TỔ CHỨC DỰ ÁN, PHÂN CÔNG VAI TRÒ VÀ TIẾN ĐỘ 12 TUẦN
# ==============================================================================

SEC7_ROLES_DATA = [
    ("STT", "Vai trò trong nhóm", "Trách nhiệm chính đảm nhận", "Người phụ trách"),
    ("1", "Nhóm trưởng / Kiến trúc sư Hệ thống (Team Leader & System Architect)", "Chịu trách nhiệm tổng thể kiến trúc hệ thống WMS; Thiết kế cấu trúc CSDL Room v4 và phân luồng dữ liệu; Lập trình Phân hệ MOD-01 (RBAC, User, Product Master Data, Quy đổi ĐVT, Audit Log); Điều phối tiến độ, rà soát code và đóng gói Báo cáo Master.", "Phan Bá Hải Bình (TV1)"),
    ("2", "Kỹ sư Cung ứng & Nhập kho (Inbound Logistics Engineer)", "Khảo sát và đặc tả quy trình chuỗi cung ứng đầu vào; Lập trình Phân hệ MOD-02 (Quản lý Nhà cung cấp, Tiếp nhận lô hàng, Quét Camera ML Kit chống trùng Serial 100%, Thuật toán phân bổ chi phí tính giá vốn đích danh, Quy trình xuất trả hàng lỗi).", "Nguyễn Đắc Quân (TV2)"),
    ("3", "Kỹ sư Điều phối Phân phối B2B (B2B Distribution Engineer)", "Khảo sát quy chế bán buôn đại lý và kiểm soát rủi ro tín dụng; Lập trình Phân hệ MOD-03 (Quản trị đại lý B2B, Kiểm soát hạn mức tín dụng công nợ tự động, Cơ chế Khóa giữ chỗ Reservation Engine, Quy trình xuất kho 2 bước Picking & Dispatch, In chứng từ A4).", "Tô Đức Thảo (TV3)"),
    ("4", "Kỹ sư Quản trị Kho vận & Kiểm kê (Warehouse & Inventory Specialist)", "Khảo sát thực địa tủ sắt an toàn và quy trình kiểm soát chất lượng; Lập trình Phân hệ MOD-04 (Phân luồng 3 kho chất lượng, Ma trận ô kệ tủ sắt K1/K2, Điều chuyển ngăn kệ bằng barcode, Quy trình kiểm kê 5 bước có khóa sổ tạm thời, Sổ Thẻ kho điện tử).", "Võ Công Tâm (TV4)"),
    ("5", "Kỹ sư Phân tích Dữ liệu BI & Kế toán (BI Data Analyst & Finance Engineer)", "Khảo sát hệ thống chỉ số KPI điều hành và chuẩn mực báo cáo tài chính; Lập trình Phân hệ MOD-05 (Executive BI Dashboard đo lường 5 KPI thời gian thực, Biểu đồ doanh thu 6 tháng MPAndroidChart, Trung tâm 9 báo cáo chuyên sâu, Xuất CSV và In ấn khổ A4).", "Trần Công Tú (TV5)")
]

SEC7_PHASES_DATA = [
    ("Giai đoạn", "Công việc chính", "Người phụ trách chính", "Người hỗ trợ", "Thời gian ước lượng"),
    ("Giai đoạn 1: Khởi động & Đặc tả Nghiệp vụ", "Khảo sát thực tế ngành phân phối đồng hồ xa xỉ; Xây dựng bản đặc tả nhiệm vụ 5 Actor; Xác lập bảng 35 Yêu cầu chức năng FR và 10 Yêu cầu phi chức năng NFR; Phân tích đối sánh 5 phần mềm.", "Phan Bá Hải Bình (TV1)", "Cả 5 thành viên", "Tuần 1 - Tuần 2 (2 tuần)"),
    ("Giai đoạn 2: Thiết kế Hệ thống & CSDL Room", "Xây dựng sơ đồ phân rã chức năng 3 cấp; Thiết lập 15 bảng IPO; Xây dựng Ma trận CRUD và 15 Luồng dữ liệu; Thiết kế 16 bảng CSDL Room v4 và từ điển dữ liệu; Chiến lược đánh chỉ mục Index.", "Phan Bá Hải Bình (TV1)", "Nguyễn Đắc Quân, Võ Công Tâm", "Tuần 3 - Tuần 4 (2 tuần)"),
    ("Giai đoạn 3: Phát triển Mã nguồn Phân hệ Độc lập", "Lập trình Android Studio Native Kotlin theo kiến trúc MVVM: Cài đặt Entity, DAO, Repository; Xây dựng giao diện XML Dark Mode; Tích hợp Camera ML Kit và MPAndroidChart.", "Mỗi thành viên tự lập trình phân hệ của mình", "Phan Bá Hải Bình hỗ trợ kỹ thuật", "Tuần 5 - Tuần 8 (4 tuần)"),
    ("Giai đoạn 4: Tích hợp Hệ thống & Kiểm thử End-to-End", "Tích hợp 5 phân hệ vào một ứng dụng Android thống nhất; Kiểm thử liên thông dữ liệu Nhập -> Kệ -> Giữ chỗ -> Xuất -> Dashboard; Thực hiện bộ 21 Test Cases thực nghiệm; Khắc phục lỗi và tối ưu hiệu năng.", "Cả 5 thành viên", "Phan Bá Hải Bình chủ trì", "Tuần 9 - Tuần 10 (2 tuần)"),
    ("Giai đoạn 5: Đóng gói Báo cáo & Chuẩn bị Bảo vệ", "Tổng hợp và biên soạn Báo cáo Master toàn diện 95-100 trang; Thiết kế slide thuyết trình bảo vệ đồ án; Đóng gói video demo chạy thực nghiệm trên máy ảo Pixel 7 Pro và thiết bị thật; Luyện tập phản biện 8 câu hỏi.", "Phan Bá Hải Bình (TV1)", "Cả 5 thành viên", "Tuần 11 - Tuần 12 (2 tuần)")
]

SEC7_WORK_LOG_DATA = [
    ("Tuần", "Người thực hiện", "Task công việc chi tiết", "% Hoàn thành", "Kết quả bàn giao"),
    ("Tuần 1", "Phan Bá Hải Bình (TV1)", "Khởi tạo Git repo, phân chia branch, viết tài liệu TONG_QUAN_DE_TAI.md và quy chuẩn nhóm.", "100%", "Repo GitHub, cấu trúc thư mục, quy ước đặt tên"),
    ("Tuần 1", "TV2, TV3, TV4, TV5", "Khảo sát tài liệu nghiệp vụ kho đồng hồ xa xỉ, thu thập biểu mẫu hóa đơn và chứng từ xuất nhập.", "100%", "Bộ tài liệu nghiệp vụ thực tế ngành luxury"),
    ("Tuần 2", "Phan Bá Hải Bình (TV1)", "Xây dựng bản Đặc tả nhiệm vụ 5 Actor và bảng phân công trách nhiệm SoD kiểm soát 4 mắt.", "100%", "File DAC_TA_NHIEM_VU_CONG_VIEC_5_ACTOR.docx"),
    ("Tuần 2", "TV2 (Quân) & TV3 (Thảo)", "Khảo sát nghiệp vụ kiểm soát hạn mức tín dụng đại lý B2B và quy trình quy đổi ĐVT lô hàng.", "100%", "Đặc tả nghiệp vụ MOD-02 và MOD-03"),
    ("Tuần 3", "Phan Bá Hải Bình (TV1)", "Thiết kế kiến trúc CSDL Room v4: Khởi tạo 16 Entity, định nghĩa khóa ngoại và ràng buộc toàn vẹn.", "100%", "Bộ mã nguồn Room Entity trong package core/database"),
    ("Tuần 3", "TV4 (Tâm) & TV5 (Tú)", "Khảo sát kích thước tủ sắt K1/K2 và xây dựng danh mục 9 mẫu báo cáo quản trị chuyên sâu.", "100%", "Sơ đồ ma trận ô Bin và danh mục mẫu báo cáo"),
    ("Tuần 4", "Phan Bá Hải Bình (TV1)", "Lập trình DatabaseSeeder nạp sẵn 10 mẫu đồng hồ, 10 Serial, 5 tài khoản và 15 ô Bin mẫu.", "100%", "CSDL mẫu tự động nạp khi khởi chạy ứng dụng"),
    ("Tuần 4", "Cả 5 thành viên", "Hoàn thành bảng 35 Functional Requirements và ma trận CRUD 16 thực thể x 25 chức năng.", "100%", "Chương phân tích yêu cầu trong tài liệu thiết kế"),
    ("Tuần 5", "Phan Bá Hải Bình (TV1)", "Lập trình giao diện ProductListFragment, bộ lọc theo Brand và tính năng thêm mẫu đồng hồ mới.", "100%", "Giao diện danh mục đồng hồ cao cấp chuẩn Luxury"),
    ("Tuần 5", "Nguyễn Đắc Quân (TV2)", "Xây dựng InboundReceiptFragment, form tiếp nhận lô hàng và logic tự động quy đổi ĐVT.", "100%", "Màn hình tạo phiếu nhập kho quy đổi Thùng/Chiếc"),
    ("Tuần 6", "Nguyễn Đắc Quân (TV2)", "Tích hợp Camera Google ML Kit quét mã vạch Serial 100% và thuật toán kiểm tra trùng mã 2 cấp.", "100%", "Tính năng quét mã vạch siêu tốc qua Camera điện thoại"),
    ("Tuần 6", "Tô Đức Thảo (TV3)", "Lập trình OutboundOrderFragment, kiểm tra hạn mức tín dụng đại lý và cơ chế khóa duyệt đơn.", "100%", "Màn hình tạo đơn xuất kho B2B có kiểm soát nợ"),
    ("Tuần 7", "Tô Đức Thảo (TV3)", "Cài đặt Reservation Engine khóa giữ chỗ Serial và màn hình đóng gói Dispatch quét đối soát.", "100%", "Quy trình xuất kho 2 bước hoàn chỉnh"),
    ("Tuần 7", "Võ Công Tâm (TV4)", "Xây dựng WarehouseMapFragment hiển thị ma trận ô kệ K1/K2 với 3 màu Xanh/Vàng/Đỏ.", "100%", "Giao diện trực quan hóa sơ đồ tủ sắt an toàn"),
    ("Tuần 8", "Võ Công Tâm (TV4)", "Lập trình chức năng điều chuyển ngăn kệ bằng barcode và quy trình kiểm kê 5 bước có khóa sổ.", "100%", "Module kiểm kê đối soát tập hợp tự động"),
    ("Tuần 8", "Trần Công Tú (TV5)", "Lập trình DashboardOverviewFragment hiển thị 5 thẻ KPI và vẽ biểu đồ MPAndroidChart 6 tháng.", "100%", "Màn hình Executive BI Dashboard thời gian thực"),
    ("Tuần 9", "Trần Công Tú (TV5)", "Xây dựng ReportContainerFragment, lớp ReportExportManager (CSV) và ReportPrintManager (A4).", "100%", "Module kết xuất 9 báo cáo và in ấn chuẩn khổ A4"),
    ("Tuần 9", "Phan Bá Hải Bình (TV1)", "Tích hợp hệ thống phân quyền RBAC vào MainActivity, tạo thanh chuyển đổi nhanh 1-Click Login.", "100%", "Cơ chế demo phân quyền mượt mà cho buổi bảo vệ"),
    ("Tuần 10", "Cả 5 thành viên", "Chạy kiểm thử liên thông toàn bộ 21 Test Cases thực nghiệm; đo đạc hiệu năng và thời gian quét.", "100%", "Biên bản kiểm thử đạt 21/21 ca kiểm thử nghiệm thu"),
    ("Tuần 11", "Phan Bá Hải Bình (TV1)", "Viết script Python tự động hóa sinh Báo cáo Master tích hợp 5 phân hệ chuẩn quy cách DAU.", "100%", "Bộ công cụ tools/build_master_report_docx.py"),
    ("Tuần 12", "Cả 5 thành viên", "Rà soát toàn diện file Báo cáo Master 95-100 trang, chuẩn bị slide thuyết trình và video demo.", "100%", "Hồ sơ đồ án hoàn chỉnh 100% sẵn sàng nộp và bảo vệ")
]

# ==============================================================================
# MỤC 8: BỘ 8 CÂU HỎI & TRẢ LỜI PHẢN BIỆN CHUYÊN SÂU
# ==============================================================================

SEC8_DEFENSE_QA_DATA = [
    ("Câu hỏi 1: Tại sao hệ thống lại lựa chọn kiến trúc Native Android thuần Kotlin và SQLite Room nhúng mà không sử dụng giải pháp Web App (React/Node.js) hay Flutter/React Native?",
     "Trả lời: Quyết định lựa chọn kiến trúc Native Android (Kotlin + Room Database) xuất phát từ 4 lý do kỹ thuật và thực tiễn cốt lõi:\n"
     "1. Trải nghiệm quét mã vạch thời gian thực (Camera Latency): Thao tác cốt lõi trong kho là quét mã vạch Serial 100% trên hàng trăm chiếc đồng hồ. Google ML Kit Barcode Scanning trên nền tảng Native Kotlin truy cập trực tiếp tầng phần cứng CameraX qua NDK, đạt độ trễ phân tích cực thấp (< 100ms/mã), không bị giật lag hay giảm khung hình như các giải pháp cầu nối (Bridge) của React Native hay Flutter.\n"
     "2. Khả năng hoạt động Ngoại tuyến tuyệt đối (Offline-first Architecture): Nhà kho đồng hồ xa xỉ thường được thiết kế với tường bê tông cốt thép dày và cửa sắt chống cháy đặc chủng, gây suy hao sóng Wi-Fi/4G nghiêm trọng. Kiến trúc Room Database nhúng cục bộ cho phép nhân viên quét mã, đối soát kiểm kê và lập phiếu trơn tru 100% mà không phụ thuộc vào kết nối mạng Internet.\n"
     "3. Tối ưu hóa chi phí đầu tư thiết bị (Zero Hardware Cost): Thay vì doanh nghiệp phải đầu tư hàng trăm triệu đồng mua sắm các thiết bị kiểm kho công nghiệp chuyên dụng (Gun Scanner của Zebra hay Honeywell), ứng dụng biến ngay chiếc điện thoại thông minh Android cá nhân của nhân viên thành một máy kiểm kho thông minh, mạnh mẽ và tiện lợi.\n"
     "4. Tính toàn vẹn dữ liệu chuẩn công nghiệp: Jetpack Room cung cấp cơ chế kiểm tra kiểu dữ liệu tĩnh ngay tại thời điểm biên dịch (Compile-time verification), loại bỏ hoàn toàn các lỗi runtime SQL, đảm bảo tính ổn định tuyệt đối cho tài sản trị giá hàng trăm tỷ đồng."),

    ("Câu hỏi 2: Cơ chế Khóa giữ chỗ tồn kho (Reservation Engine) trong phân hệ TV3 hoạt động như thế nào để giải quyết triệt để bài toán tranh chấp dữ liệu (Race Condition) khi nhiều nhân viên cùng xuất kho đồng thời?",
     "Trả lời: Trong mô hình phân phối B2B đồng hồ xa xỉ, số lượng tồn kho của mỗi mẫu đồng hồ thường rất ít (chỉ từ 3 đến 10 chiếc) nhưng có nhiều đại lý cùng đặt hàng một lúc. Nếu không có cơ chế khóa giữ chỗ, hiện tượng bán âm hoặc tranh chấp một chiếc đồng hồ cho hai đại lý khác nhau chắc chắn sẽ xảy ra.\n"
     "Hệ thống giải quyết bài toán này thông qua Thuật toán Khóa giữ chỗ 3 pha (3-Phase Reservation Engine):\n"
     "• Pha 1: Tách bạch khái niệm Tồn kho Vật lý (On-hand Stock) và Tồn kho Khả dụng (Available Stock). Công thức bất biến: Tồn khả dụng = Tồn vật lý (AVAILABLE) - Số lượng đang giữ chỗ (RESERVED).\n"
     "• Pha 2: Khi Kế toán bấm 'Phê duyệt đơn hàng', hệ thống bọc thao tác trong một Transaction CSDL (`@Transaction`). Thuật toán truy vấn chọn N mã Serial có trạng thái AVAILABLE theo thứ tự ưu tiên ô kệ thuận tiện, lập tức cập nhật trạng thái của chúng sang RESERVED và gắn `order_id` liên kết. Tồn kho khả dụng của sản phẩm trên toàn hệ thống lập tức bị trừ đi N đơn vị ngay trong mili-giây đó.\n"
     "• Pha 3: Nếu một nhân viên khác tạo đơn hàng mới ngay sau đó, câu truy vấn kiểm tra tồn khả dụng sẽ thấy số lượng khả dụng đã giảm và từ chối duyệt đơn nếu không đủ hàng. Khi thủ kho thực xuất vật lý, Serial chuyển từ RESERVED sang SOLD; ngược lại nếu đơn hàng bị hủy, Serial tự động được hoàn trả từ RESERVED về AVAILABLE."),

    ("Câu hỏi 3: Thuật toán Phân bổ Chi phí Logistics và Tính Giá vốn Đích danh (Specific Identification Costing) trong phân hệ TV2 giải quyết bài toán tài chính gì cho doanh nghiệp so với phương pháp Bình quân gia quyền truyền thống?",
     "Trả lời: Đối với hàng tiêu dùng nhanh (FMCG), phương pháp Bình quân gia quyền được áp dụng phổ biến vì giá trị đơn vị thấp và tính chất đồng nhất. Tuy nhiên, đối với đồng hồ xa xỉ phẩm nhập khẩu chính ngạch, phương pháp này bộc lộ sai số tài chính nghiêm trọng:\n"
     "1. Bản chất sai lệch: Một lô đồng hồ Rolex Submariner nhập khẩu qua đường hàng không chuyến bay A có cước phí vận chuyển gấp, phí bảo hiểm rủi ro cao và tỷ giá ngoại tệ biến động sẽ có tổng chi phí cấu thành cao hơn đáng kể so với lô hàng nhập khẩu bằng chuyến bay B trước đó một tuần. Nếu cào bằng giá vốn bình quân, doanh nghiệp sẽ không thể xác định được biên độ lợi nhuận gộp thực tế của từng đơn hàng phân phối cho đại lý.\n"
     "2. Thuật toán của ChronoVault WMS: Hệ thống thực thi hạch toán Giá vốn đích danh chuẩn mực kế toán quốc tế:\n"
     "   - Bước 1: Tính tổng chi phí phụ trợ: Tổng chi phí = Cước vận chuyển quốc tế + Thuế tiêu thụ đặc biệt + Thuế nhập khẩu hải quan + Phí bảo hiểm hàng không + Phí kiểm định.\n"
     "   - Bước 2: Phân bổ đều cho từng chiếc trong lô: Chi phí phân bổ = Tổng chi phí / Tổng số chiếc quy đổi.\n"
     "   - Bước 3: Gán giá vốn đích danh bất biến: SpecificCost = Giá mua hóa đơn gốc + Chi phí phân bổ.\n"
     "   Giá trị này được ghi trực tiếp vào trường `specific_cost` của từng bản ghi SerialEntity cụ thể. Khi chiếc đồng hồ đó xuất bán, kế toán biết chính xác 100% lợi nhuận gộp thu được từ đúng chiếc đồng hồ đó."),

    ("Câu hỏi 4: Quy trình Kiểm kê Kho Thực tế 5 Bước của phân hệ TV4 bảo vệ tính toàn vẹn số liệu như thế nào khi kho hàng đang hoạt động bình thường?",
     "Trả lời: Thách thức lớn nhất trong kiểm kê kho là hiện tượng sai lệch số liệu phát sinh do các giao dịch xuất nhập hàng diễn ra đồng thời trong quá trình nhân viên đang đếm hàng. Phân hệ TV4 giải quyết triệt để vấn đề này thông qua Cơ chế Khóa sổ Tạm thời (Temporary Locking) kết hợp Thuật toán So khớp Đại số Tập hợp 5 bước:\n"
     "• Bước 1: Thủ kho xác định phạm vi kiểm kê (ví dụ: chỉ kiểm kê Kệ K1 hoặc dãy ô K1-A01 đến K1-A05).\n"
     "• Bước 2: Kích hoạt Khóa sổ Tạm thời: Trường `is_locked` của các ô Bin được chỉ định lập tức chuyển sang TRUE. Mọi thao tác xuất kho hoặc điều chuyển nhắm vào các ô Bin này từ các phân hệ khác sẽ bị chặn lại kèm thông báo: 'Ô kệ đang trong phiên kiểm kê đối soát, tạm thời không thể xuất hàng'.\n"
     "• Bước 3: Nhân viên kiểm kê dùng Camera quét mã vạch thực tế của toàn bộ đồng hồ hiện diện tại kệ, tạo ra Tập hợp thực tế B = {Serial_1, Serial_2, ...}.\n"
     "• Bước 4: Thuật toán so khớp với Tập hợp sổ sách WMS A = {Serial_x, Serial_y, ...} lưu trong CSDL Room:\n"
     "  - Khớp đúng (Matched) = A ∩ B (Trùng khớp tuyệt đối cả số lượng và mã Serial).\n"
     "  - Thừa kho (Surplus) = B \\ A (Chiếc đồng hồ có mặt thực tế trên kệ nhưng sổ sách ghi nhận nằm ở ô khác hoặc chưa nhập kho).\n"
     "  - Thiếu kho (Deficit) = A \\ B (Sổ sách ghi nhận đang ở kệ nhưng thực tế kiểm đếm vắng mặt - nguy cơ thất thoát).\n"
     "• Bước 5: Kết xuất Biên bản kiểm toán: Thủ kho nhập giải trình nguyên nhân chênh lệch, ký xác nhận số và thực hiện cân bằng kho trong ngưỡng thẩm quyền cho phép. Mở khóa sổ tạm thời cho các ô Bin."),

    ("Câu hỏi 5: Hệ thống thực hiện việc kiểm soát lỗi người dùng (Human Error Prevention) trong quá trình nhập kho và quét mã vạch Camera như thế nào?",
     "Trả lời: Con người là mắt xích dễ phát sinh sai sót nhất trong chuỗi vận hành kho vận (nhập sót, quét trùng, hoặc quên quét). ChronoVault WMS thiết lập cơ chế phòng vệ 3 lớp (3-Layer Defense Mechanism):\n"
     "1. Lớp 1 - Ép buộc quy tắc số học đóng gói: Khi nhân viên nhập số thùng và số chiếc lẻ, hệ thống tự động tính toán tổng số chiếc bắt buộc phải quét theo công thức: Tổng chiếc = Số thùng × conversionRate + Chiếc lẻ. Nhân viên không thể tự ý sửa đổi con số tổng này.\n"
     "2. Lớp 2 - Kiểm tra trùng lặp mã Serial 2 cấp: Khi camera nhận diện được chuỗi barcode, hệ thống lập tức kiểm tra: (1) Mã có trùng với các mã đã quét trong phiên hiện tại hay không; (2) Mã có trùng với bất kỳ Serial nào đã tồn tại trong CSDL Room Database hay không. Nếu trùng, ứng dụng lập tức rung cảnh báo, phát âm thanh lỗi 'Beep-Beep' và đổi viền ô quét sang màu đỏ rực, ngăn chặn tuyệt đối tình trạng quét một hộp hai lần.\n"
     "3. Lớp 3 - Khóa cứng nút hoàn tất (UI Guarding): Nút 'Hoàn tất nhập kho' bị vô hiệu hóa hoàn toàn (Disabled) trong suốt quá trình quét. Nút này CHỈ ĐƯỢC MỞ KHÓA khi và chỉ khi số lượng mã Serial quét được BẰNG CHÍNH XÁC 100% số lượng quy đổi và không có bất kỳ mã nào bị lỗi. Toàn bộ thao tác ghi nhận sau đó được bọc trong một Database Transaction duy nhất để bảo đảm nguyên tắc ACID."),

    ("Câu hỏi 6: Sự khác biệt cốt lõi giữa Báo cáo Doanh thu (BC02) và Báo cáo Dòng tiền thuần (BC08) trong phân hệ TV5 là gì và tại sao Ban Giám đốc bắt buộc phải phân tách hai báo cáo này?",
     "Trả lời: Trong mô hình phân phối đại lý B2B, việc nhầm lẫn giữa Doanh thu và Dòng tiền là nguyên nhân hàng đầu dẫn đến phá sản doanh nghiệp (tình trạng có lãi trên sổ sách nhưng đứt gãy dòng tiền mặt). Phân hệ TV5 phân tách rạch ròi hai báo cáo theo đúng chuẩn mực kế toán tài chính:\n"
     "1. Báo cáo Doanh thu Xuất kho Đại lý (BC02) - Hoạt động theo Nguyên tắc Dồn tích (Accrual Accounting):\n"
     "   - Doanh thu được ghi nhận ngay tại thời điểm Lệnh xuất kho B2B được hoàn tất giao nhận vật lý (COMPLETED), bất kể đại lý đã trả tiền hay chưa.\n"
     "   - Đại lý được cấp hạn mức tín dụng công nợ (ví dụ 3 tỷ đồng) nên phần lớn đơn hàng được xuất bán dưới hình thức ghi nợ (Accounts Receivable).\n"
     "   - Ý nghĩa: Phản ánh quy mô tiêu thụ thị trường và hiệu quả kinh doanh của mạng lưới phân phối trong kỳ.\n"
     "2. Báo cáo Dòng tiền Thuần Thực tế (BC08) - Hoạt động theo Nguyên tắc Thực thu / Thực chi (Cash Basis):\n"
     "   - Dòng tiền vào (Cash-in) CHỈ ĐƯỢC TĂNG KHI thủ quỹ lập Phiếu thu tiền đại lý (DealerReceipt) ghi nhận tiền mặt hoặc sao kê chuyển khoản ngân hàng thực tế đã về tài khoản công ty.\n"
     "   - Dòng tiền ra (Cash-out) CHỈ ĐƯỢC GHI NHẬN KHI kế toán lập Ủy nhiệm chi (PaymentVoucher) thanh toán tiền nhập khẩu cho Nhà cung cấp quốc tế hoặc chi trả chi phí vận tải hải quan.\n"
     "   - Ý nghĩa: Cho Ban Giám đốc biết chính xác lượng tiền mặt khả dụng hiện có để duy trì hoạt động và tái đầu tư nhập các lô hàng tiếp theo, ngăn ngừa nguy cơ mất thanh khoản."),

    ("Câu hỏi 7: Khi có nhiều nhân viên kho cùng thao tác quét mã Serial hoặc tạo lệnh xuất kho đồng thời trên các thiết bị di động khác nhau, hệ thống xử lý tranh chấp dữ liệu và đồng bộ hóa như thế nào?",
     "Trả lời: Hệ thống ChronoVault WMS áp dụng chiến lược phòng chống tranh chấp dữ liệu ở 3 tầng kỹ thuật:\n"
     "1. Tầng Cơ sở Dữ liệu (Database Constraint Level):\n"
     "   - Thiết lập chỉ mục duy nhất (`@Index(value = [\"serial_number\"], unique = true)`) trên cột `serial_number` trong bảng `serials`.\n"
     "   - Mọi nỗ lực ghi trùng mã Serial từ bất kỳ luồng nào đều bị SQLite từ chối ngay lập tức ở tầng nhân C (Engine level) bằng ngoại lệ `SQLiteConstraintException`.\n"
     "2. Tầng Nghiệp vụ (Business Logic State Machine Level):\n"
     "   - Áp dụng máy trạng thái hữu hạn (Finite State Machine) bất biến cho vòng đời Serial: AVAILABLE -> RESERVED -> SOLD. Không bao giờ cho phép chuyển thẳng từ AVAILABLE sang SOLD mà bắt buộc phải qua bước khóa giữ chỗ RESERVED.\n"
     "   - Khi một thiết bị tạo đơn xuất kho, các Serial được duyệt sẽ chuyển ngay sang RESERVED. Các thiết bị khác khi truy vấn danh sách tồn kho khả dụng để tạo đơn sẽ chỉ thấy các Serial có trạng thái AVAILABLE, loại bỏ hoàn toàn khả năng hai thiết bị chọn trùng một chiếc đồng hồ.\n"
     "3. Tầng Bất đồng bộ & Phản ứng (Reactive StateFlow & Coroutines Level):\n"
     "   - Tầng Repository sử dụng Kotlin `StateFlow` phát ra luồng dữ liệu thời gian thực. Khi Room Database có bất kỳ biến động nào (qua cơ chế InvalidationTracker của Room), giao diện trên toàn bộ các màn hình đang mở tự động được cập nhật lại trạng thái mới nhất mà người dùng không cần phải bấm nút tải lại (Refresh) thủ công."),

    ("Câu hỏi 8: Quy trình xuất trả hàng lỗi kỹ thuật cho Nhà Cung Cấp (TV2) được kiểm soát như thế nào để đảm bảo tính toàn vẹn giữa số liệu tồn kho vật lý và sổ sách kế toán công nợ?",
     "Trả lời: Đồng hồ xa xỉ bị lỗi kỹ thuật (lỗi sai số bộ máy cơ, hấp hơi mặt kính sapphire, lỗi khóa dây) có giá trị rất lớn, quy trình xuất trả cho hãng đòi hỏi tính minh bạch và chuẩn chỉ tuyệt đối qua chu trình 4 bước khép kín:\n"
     "1. Bước 1 - Phát hiện lỗi và Cách ly vật lý (Quarantine):\n"
     "   - Khi nhân viên kho hoặc khách hàng phát hiện sản phẩm có lỗi kỹ thuật, Thủ kho sử dụng phân hệ TV4 chuyển trạng thái chất lượng của Serial từ HANG_MOI sang HANG_LOI, bắt buộc nhập lý do lỗi chi tiết (lưu vết Audit Log).\n"
     "   - Điều chuyển vật lý chiếc đồng hồ về Ô cách ly an toàn K2-B01 trong tủ sắt để tách biệt hoàn toàn với luồng hàng xuất bán.\n"
     "2. Bước 2 - Lập Đề nghị Xuất trả Hãng (Defective Return Request):\n"
     "   - Nhân viên nhập kho (TV2) mở màn hình xuất trả hàng, chọn Nhà cung cấp đối tác và dẫn chiếu đúng Số hóa đơn nhập kho ban đầu của lô hàng.\n"
     "   - Quét mã Serial của chiếc đồng hồ lỗi từ Kho Hàng Lỗi: Hệ thống tự động truy xuất lại giá mua gốc ban đầu từ CSDL.\n"
     "3. Bước 3 - Phê duyệt Xuất trả và Bàn giao Vận chuyển:\n"
     "   - Kế toán kho và Thủ kho ký duyệt chứng từ xuất trả hàng lỗi (kèm biên bản kiểm định lỗi của chuyên gia hãng).\n"
     "   - Đóng gói niêm phong kẹp chì gửi trả về trung tâm dịch vụ khách hàng quốc tế của hãng (Rolex Service Centre Geneva hoặc Omega Biel).\n"
     "4. Bước 4 - Thực thi Bút toán Kế toán Tự động:\n"
     "   - Hệ thống thực thi Transaction: (1) Chuyển trạng thái Serial sang RETURNED; (2) Trừ số lượng tồn kho lỗi; (3) Tự động ghi giảm trừ công nợ phải trả Nhà cung cấp (`current_debt -= originalPurchasePrice`); (4) Phát sinh bút toán Thẻ kho loại DEFECTIVE_RETURN.\n"
     "   Nhờ quy trình này, kho vật lý sạch hàng lỗi và sổ sách kế toán nợ phải trả khớp đúng 100% với biên bản bồi hoàn của nhà cung cấp.")
]


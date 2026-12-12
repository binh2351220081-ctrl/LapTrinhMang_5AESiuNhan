# -*- coding: utf-8 -*-
"""
Module: tools/report_data_reports_and_dao.py
Chứa dữ liệu mở rộng cho:
- Chi tiết 9 Mẫu Báo cáo Quản trị (BC01 -> BC09) kèm bảng mẫu dữ liệu minh họa
- 4 Luồng Trình tự Kỹ thuật (Detailed Sequence Flows)
- Đặc tả 16 Room DAO Interfaces và câu lệnh truy vấn SQL phức tạp
- Hướng dẫn Triển khai & Cẩm nang Vận hành Hệ thống WMS
"""

SEC5_DETAILED_SEQUENCE_FLOWS = """5.3. PHÂN TÍCH CHI TIẾT 4 LUỒNG TRÌNH TỰ KỸ THUẬT LIÊN PHÂN HỆ (SEQUENCE FLOWS):

1. Luồng Trình tự SF-01: Quy trình Nhập kho Lô hàng & Hạch toán Giá vốn Đích danh (MOD-02 & MOD-04)
• Bước 1: Nhân viên nhập kho (OPERATIONS_STAFF) mở màn hình InboundReceiptFragment, chọn Nhà cung cấp và nhập thông tin lô hàng từ vận đơn hàng không (Air Waybill).
• Bước 2: Nhân viên chọn ĐVT là 'Thùng', nhập số lượng thùng (pack_quantity) và chiếc lẻ (unit_quantity). Hệ thống gọi `ProductDao.getConversionRate(sku)` để tự động tính tổng số chiếc quy đổi.
• Bước 3: Khai báo chi phí vận chuyển quốc tế, thuế hải quan, bảo hiểm và bốc xếp. Hệ thống gọi thuật toán `calculateSpecificCost()` phân bổ chi phí đều cho từng chiếc.
• Bước 4: Mở Camera Google ML Kit. CameraX thu nhận từng khung hình (Frame) gửi tới `ImageAnalysis.Analyzer`. ML Kit giải mã chuỗi Barcode/QR Code.
• Bước 5: Kiểm tra chống trùng 2 cấp: (1) Kiểm tra trong `scannedSerialsSet` (RAM); (2) Gọi `SerialDao.isSerialExists(code)` (SQLite). Nếu trùng, rung cảnh báo và từ chối. Nếu hợp lệ, tăng bộ đếm và thêm vào danh sách tạm.
• Bước 6: Khi số mã quét được BẰNG CHÍNH XÁC 100% số lượng quy đổi, nút 'Hoàn tất nhập kho' mở khóa.
• Bước 7: Thực thi Transaction `@Transaction`: (1) Lưu InboundReceiptEntity; (2) Lưu N bản ghi SerialEntity với giá vốn đích danh và trạng thái AVAILABLE; (3) Tăng nợ Nhà cung cấp `SupplierDao.increaseDebt()`; (4) Ghi N bút toán Thẻ kho StockCard loại INBOUND.

2. Luồng Trình tự SF-02: Quy trình Phê duyệt Đơn Xuất kho B2B & Khóa Giữ Chỗ Tồn kho (MOD-03 & MOD-04)
• Bước 1: Đại lý gửi yêu cầu đặt mua sỉ. Nhân viên xuất kho tạo đơn hàng OutboundOrder ở trạng thái DRAFT.
• Bước 2: Kế toán kho (ACCOUNTANT) mở xem chi tiết đơn hàng. Hệ thống tự động thực thi câu lệnh:
  `SELECT (current_debt + :orderTotal) > credit_limit FROM dealers WHERE dealer_id = :dealerId`.
• Bước 3: Nếu kết quả là TRUE (Vượt hạn mức nợ): Hệ thống vô hiệu hóa nút 'Phê duyệt', đổi viền đỏ cảnh báo và hiển thị số tiền nợ vượt hạn mức. Đơn hàng bị chặn lại.
• Bước 4: Nếu kết quả là FALSE (An toàn tín dụng): Mở khóa nút 'Phê duyệt đơn hàng'. Kế toán bấm phê duyệt.
• Bước 5: Kích hoạt Reservation Engine trong `@Transaction`:
  - Hệ thống gọi `SerialDao.getAvailableSerialsForSku(sku, quantity)` lấy ra N mã Serial có trạng thái AVAILABLE.
  - Cập nhật N mã Serial này sang trạng thái RESERVED và gán `order_id = currentOrder.id`.
  - Cập nhật trạng thái đơn hàng sang RESERVED_APPROVED.
• Bước 6: Tự động kết xuất tài liệu Picking List gửi tới màn hình của Thủ kho để chỉ định vị trí ngăn kệ cần lấy.

3. Luồng Trình tự SF-03: Quy trình Soạn hàng Picking, Quét Camera Đối soát & In Phiếu A4 (MOD-03)
• Bước 1: Nhân viên kho mang xe đẩy chuyên dụng tới các ô kệ K1/K2 lấy đồng hồ theo đúng chỉ dẫn trên Picking List và tập kết về bàn đóng gói Dispatch.
• Bước 2: Thủ kho mở màn hình DispatchActivity, chọn đơn hàng cần xuất bến. Mở Camera ML Kit quét mã Serial trên từng hộp đồng hồ thực tế.
• Bước 3: Hệ thống so khớp chéo (Cross-verification):
  - Kiểm tra mã quét có thuộc danh sách `RESERVED` của đơn hàng hay không.
  - Kiểm tra trường `quality_state`: Nếu là DEFECTIVE (hàng lỗi), lập tức phát còi báo động và chặn đưa vào kiện.
• Bước 4: Khi quét đủ và đúng 100% danh sách Serial, thủ kho bấm 'Xác nhận xuất kho vật lý'.
• Bước 5: Thực thi `@Transaction`:
  - Chuyển toàn bộ Serial trong đơn sang trạng thái SOLD, cập nhật `bin_location_id = NULL`.
  - Chuyển trạng thái đơn hàng sang COMPLETED.
  - Cập nhật tăng công nợ đại lý: `DealerDao.increaseDebt(dealerId, orderTotal)`.
  - Ghi nhận các bút toán giảm tồn vào Sổ Thẻ kho điện tử (StockCard) loại OUTBOUND.
• Bước 6: Gọi lớp `ReportPrintManager` tạo giao diện in ấn HTML chuẩn A4 và chuyển tiếp tới dịch vụ `Android PrintManager` để in Phiếu xuất kho kiêm Biên bản bàn giao.

4. Luồng Trình tự SF-04: Quy trình Kiểm kê Kho Thực tế 5 Bước & Cân bằng Sai lệch (MOD-04)
• Bước 1: Thủ kho khởi tạo đợt kiểm kê mới trong bảng `stock_audits`, chọn phạm vi ô kệ tủ sắt (ví dụ: Kệ K1).
• Bước 2: Kích hoạt Khóa sổ tạm thời (Temporary Locking): Cập nhật `bin_locations.is_locked = 1`. Mọi giao dịch xuất kho từ các ô kệ này bị tạm dừng.
• Bước 3: Nhân viên kiểm kê dùng Camera quét toàn bộ mã Serial thực tế hiện diện tại ngăn kệ.
• Bước 4: Thuật toán so khớp đại số tập hợp:
  - Tập hợp sổ sách S = Query từ Room Database (`SELECT serial_number FROM serials WHERE bin_location_id = :binId`).
  - Tập hợp thực tế R = Danh sách quét từ Camera.
  - Phân loại: Matched = S ∩ R, Surplus = R \\ S, Deficit = S \\ R.
• Bước 5: Hiển thị báo cáo so khớp chi tiết. Thủ kho nhập giải trình nguyên nhân, ký duyệt biên bản điện tử và bấm 'Hoàn tất kiểm kê'. Giải phóng khóa sổ ô kệ và cập nhật Thẻ kho."""

SEC5_9_REPORT_SPECS = [
    {
        "code": "BC01",
        "title": "Báo cáo Tổng hợp Nhập hàng Nhà Cung Cấp Quốc Tế",
        "purpose": "Thống kê tổng lượng đồng hồ nhập khẩu, tổng tiền hàng theo hóa đơn và chi phí logistics theo từng đối tác.",
        "headers": ["Mã Phiếu", "Nhà Cung Cấp", "Số Thùng", "Tổng Chiếc Quy Đổi", "Tiền Hàng Hóa Đơn", "Phí Logistics Hải Quan", "Tổng Giá Vốn Đích Danh"],
        "rows": [
            ["PNK-001", "Rolex SA Geneva (Thụy Sỹ)", "2 Thùng", "24 Chiếc", "2.160.000.000 đ", "120.000.000 đ", "2.280.000.000 đ"],
            ["PNK-002", "Omega SA Biel (Thụy Sỹ)", "1 Thùng", "12 Chiếc", "960.000.000 đ", "48.000.000 đ", "1.008.000.000 đ"],
            ["PNK-003", "Patek Philippe Salons", "5 Chiếc lẻ", "5 Chiếc", "1.850.000.000 đ", "75.000.000 đ", "1.925.000.000 đ"],
            ["PNK-004", "Audemars Piguet Le Brassus", "1 Thùng", "10 Chiếc", "2.400.000.000 đ", "110.000.000 đ", "2.510.000.000 đ"],
            ["TỔNG CỘNG", "4 Đối tác quốc tế", "4 Thùng", "51 Chiếc", "7.370.000.000 đ", "353.000.000 đ", "7.723.000.000 đ"]
        ]
    },
    {
        "code": "BC02",
        "title": "Báo cáo Doanh thu Phân phối Đại lý B2B Theo Cấp Bậc VIP",
        "purpose": "Theo dõi doanh số bán buôn, tỷ lệ chiết khấu thương mại và doanh thu thuần phân phối cho các chuỗi đại lý ủy quyền.",
        "headers": ["Mã Đơn", "Tên Đại Lý B2B", "Cấp VIP", "Số Lượng Xuất", "Doanh Thu Niêm Yết", "Chiết Khấu VIP", "Doanh Thu Thực Thu"],
        "rows": [
            ["PXK-101", "Galle Watch Luxury Boutique", "Diamond (20%)", "8 Chiếc", "1.600.000.000 đ", "320.000.000 đ", "1.280.000.000 đ"],
            ["PXK-102", "Donghochinhhang.com Flagship", "Platinum (15%)", "5 Chiếc", "950.000.000 đ", "142.500.000 đ", "807.500.000 đ"],
            ["PXK-103", "Duy Anh Watch Hanoi", "Gold (10%)", "4 Chiếc", "680.000.000 đ", "68.000.000 đ", "612.000.000 đ"],
            ["PXK-104", "Hai Trieu Premium Lounge", "Diamond (20%)", "6 Chiếc", "1.450.000.000 đ", "290.000.000 đ", "1.160.000.000 đ"],
            ["TỔNG CỘNG", "4 Đại lý đối tác", "Toàn kênh", "23 Chiếc", "4.680.000.000 đ", "820.500.000 đ", "3.859.500.000 đ"]
        ]
    },
    {
        "code": "BC03",
        "title": "Báo cáo Cơ cấu Xuất kho và Tỷ trọng Tiêu thụ Theo Thương hiệu",
        "purpose": "Phân tích cơ cấu danh mục sản phẩm tiêu thụ, đo lường tỷ trọng đóng góp doanh số giữa các thương hiệu xa xỉ.",
        "headers": ["Thương Hiệu", "Dòng Sản Phẩm Tiêu Biểu", "Số Lượng Xuất", "Tỷ Trọng Số Lượng", "Doanh Thu Thuần", "Tỷ Trọng Doanh Thu"],
        "rows": [
            ["Rolex", "Submariner, Daytona, Datejust", "10 Chiếc", "43.5 %", "1.850.000.000 đ", "47.9 %"],
            ["Patek Philippe", "Calatrava, Nautilus, Aquanaut", "3 Chiếc", "13.0 %", "1.120.000.000 đ", "29.0 %"],
            ["Omega", "Speedmaster, Seamaster 300M", "6 Chiếc", "26.1 %", "510.000.000 đ", "13.2 %"],
            ["Audemars Piguet", "Royal Oak Selfwinding", "4 Chiếc", "17.4 %", "379.500.000 đ", "9.9 %"],
            ["TỔNG CỘNG", "4 Thương hiệu Thụy Sỹ", "23 Chiếc", "100.0 %", "3.859.500.000 đ", "100.0 %"]
        ]
    },
    {
        "code": "BC04",
        "title": "Báo cáo Tỷ lệ Hàng lỗi Kỹ thuật & Tình hình Xuất trả Bảo hành",
        "purpose": "Giám sát chất lượng hàng hóa nhập khẩu, phân loại nguyên nhân lỗi và kiểm soát tỷ lệ lỗi so với ngưỡng an toàn 2%.",
        "headers": ["Mã Serial", "Tên Sản Phẩm", "Nhà Cung Cấp", "Hiện Trạng Lỗi Kỹ Thuật", "Biện Pháp Xử Lý", "Trạng Thái Bồi Hoàn"],
        "rows": [
            ["RX-9921", "Rolex Submariner Date 126610LN", "Rolex SA Geneva", "Sai số cơ học vượt chuẩn (+18s/ngày)", "Cách ly ô K2-B01", "Đã lập phiếu xuất trả"],
            ["OMG-8832", "Omega Speedmaster Moonwatch", "Omega SA Biel", "Hấp hơi sương mặt kính Sapphire", "Cách ly ô K2-B01", "Đã gửi bảo hành hãng"],
            ["PP-7714", "Patek Philippe Calatrava 5227G", "Patek Salons", "Trầy xước khóa cài nắp lưng", "Kho Hàng Lỗi", "Chờ hãng đổi mới 100%"],
            ["TỔNG KẾT", "3 sản phẩm lỗi / 120 nhập", "Tỷ lệ lỗi: 2.5 %", "Vượt ngưỡng an toàn 2%", "Đã kích hoạt cảnh báo", "Thu hồi 100% công nợ NCC"]
        ]
    },
    {
        "code": "BC05",
        "title": "Báo cáo Tồn kho Lâu ngày & Chậm luân chuyển (Aging Stock Analysis)",
        "purpose": "Nhận diện các mẫu đồng hồ có tuổi thọ lưu kho cao (> 90 ngày) để đề xuất chính sách khuyến mãi phân phối giải phóng vốn.",
        "headers": ["Mã Serial", "Tên Đồng Hồ", "Vị Trí Kệ", "Ngày Nhập Kho", "Thời Gian Lưu Kho", "Giá Vốn Đích Danh", "Đề Xuất Xử Lý"],
        "rows": [
            ["OMG-6621", "Omega Seamaster Aqua Terra 150M", "K2-A03", "15/05/2026", "186 ngày (Chậm)", "112.000.000 đ", "Tăng chiết khấu đại lý thêm 5%"],
            ["CRT-4412", "Cartier Santos de Cartier Medium", "K2-A05", "10/06/2026", "160 ngày (Chậm)", "145.000.000 đ", "Chuyển làm hàng trưng bày VIP"],
            ["HBL-3301", "Hublot Classic Fusion Titanium 42", "K1-C02", "01/08/2026", "108 ngày (Cảnh báo)", "130.000.000 đ", "Gợi ý chào hàng chuỗi Hải Triều"],
            ["TỔNG CỘNG", "3 chiếc chậm luân chuyển", "Tổng vốn đọng", "Khoảng 108 - 186 ngày", "Tổng giá vốn", "387.000.000 đ", "Giải phóng vốn lưu động"]
        ]
    },
    {
        "code": "BC06",
        "title": "Báo cáo Lợi nhuận Gộp Kênh B2B Theo Từng Mã Đồng Hồ",
        "purpose": "Đối chiếu Doanh thu thực xuất với Giá vốn đích danh của từng chiếc đồng hồ để xác định biên độ lãi gộp chính xác.",
        "headers": ["Mã Serial", "Tên Sản Phẩm", "Giá Vốn Đích Danh", "Giá Xuất Bán B2B", "Lợi Nhuận Gộp (VNĐ)", "Tỷ Suất Lãi Gộp"],
        "rows": [
            ["RX-1001", "Rolex Submariner Date 126610LN", "190.000.000 đ", "255.000.000 đ", "+ 65.000.000 đ", "25.5 %"],
            ["RX-1002", "Rolex Cosmograph Daytona 116500LN", "310.000.000 đ", "420.000.000 đ", "+ 110.000.000 đ", "26.2 %"],
            ["OMG-5001", "Omega Speedmaster Professional", "84.000.000 đ", "115.000.000 đ", "+ 31.000.000 đ", "27.0 %"],
            ["PP-9001", "Patek Philippe Aquanaut 5167A", "450.000.000 đ", "610.000.000 đ", "+ 160.000.000 đ", "26.2 %"],
            ["TỔNG CỘNG", "4 Siêu phẩm xuất bán", "1.034.000.000 đ", "1.400.000.000 đ", "+ 366.000.000 đ", "26.1 % (Bình quân)"]
        ]
    },
    {
        "code": "BC07",
        "title": "Báo cáo Sổ Chi tiết Công nợ Phải thu Đại lý B2B & Hạn mức Tín dụng",
        "purpose": "Kiểm soát dư nợ của từng đại lý, đối soát các đợt phát sinh nợ, các khoản thu tiền và kiểm tra ngưỡng an toàn tín dụng.",
        "headers": ["Đại Lý Đối Tác", "Dư Nợ Đầu Kỳ", "Phát Sinh Xuất Kho", "Đã Thu Trong Kỳ", "Dư Nợ Cuối Kỳ", "Hạn Mức Tín Dụng", "Hạn Mức Khả Dụng"],
        "rows": [
            ["Galle Watch Boutique", "1.800.000.000 đ", "1.280.000.000 đ", "1.500.000.000 đ", "1.580.000.000 đ", "3.000.000.000 đ", "1.420.000.000 đ (An toàn)"],
            ["Donghochinhhang.com", "950.000.000 đ", "807.500.000 đ", "600.000.000 đ", "1.157.500.000 đ", "2.000.000.000 đ", "842.500.000 đ (An toàn)"],
            ["Duy Anh Watch Hanoi", "420.000.000 đ", "612.000.000 đ", "500.000.000 đ", "532.000.000 đ", "1.500.000.000 đ", "968.000.000 đ (An toàn)"],
            ["Hai Trieu Premium", "1.100.000.000 đ", "1.160.000.000 đ", "800.000.000 đ", "1.460.000.000 đ", "2.500.000.000 đ", "1.040.000.000 đ (An toàn)"],
            ["TỔNG CỘNG", "4.270.000.000 đ", "3.859.500.000 đ", "3.400.000.000 đ", "4.729.500.000 đ", "9.000.000.000 đ", "4.270.500.000 đ (Khả dụng)"]
        ]
    },
    {
        "code": "BC08",
        "title": "Báo cáo Dòng tiền Thuần Thực tế (Cash Flow Analysis)",
        "purpose": "Bóc tách giữa dòng tiền thực thu từ đại lý và thực chi cho NCC/logistics, đo lường năng lực thanh khoản tiền mặt của kho.",
        "headers": ["Hạng Mục Dòng Tiền", "Chứng Từ Tham Chiếu", "Nội Dung Giao Dịch", "Dòng Tiền Vào (+)", "Dòng Tiền Ra (-)", "Dòng Tiền Thuần (Net)"],
        "rows": [
            ["Tiền thu đại lý đợt 1", "PT-2026-041", "Galle Watch chuyển khoản thanh toán nợ", "1.500.000.000 đ", "0 đ", "+ 1.500.000.000 đ"],
            ["Tiền thu đại lý đợt 2", "PT-2026-042", "Donghochinhhang thanh toán sao kê Vietcombank", "600.000.000 đ", "0 đ", "+ 600.000.000 đ"],
            ["Chi thanh toán NCC đợt 1", "PC-2026-015", "Ủy nhiệm chi VietinBank trả Rolex Geneva", "0 đ", "1.200.000.000 đ", "- 1.200.000.000 đ"],
            ["Chi phí Logistics hàng không", "PC-2026-016", "Nộp thuế hải quan & cước phí hàng không DHL", "0 đ", "168.000.000 đ", "- 168.000.000 đ"],
            ["TỔNG DÒNG TIỀN THUẦN", "Thực thu - Thực chi", "Cân đối dòng tiền mặt trong kỳ", "2.100.000.000 đ", "1.368.000.000 đ", "+ 732.000.000 đ (Dương)"]
        ]
    },
    {
        "code": "BC09",
        "title": "Báo cáo Nhật ký Kiểm toán Hệ thống Bất biến (Audit Trail Trail)",
        "purpose": "Truy vết 100% mọi hành vi đăng nhập, thay đổi thông số sản phẩm, điều chuyển ngăn kệ và duyệt đơn hàng của 5 vai trò.",
        "headers": ["Thời Điểm (Timestamp)", "Tài Khoản Nhân Sự", "Vai Trò (Role)", "Hành Động", "Thực Thể Tác Động", "Chi Tiết Biến Động Dữ Liệu"],
        "rows": [
            ["18/11/2026 08:30:15", "binh_admin", "SYSTEM_ADMIN", "UPDATE_CONFIG", "products(RLX-SUB)", "Cập nhật minStockAlert từ 1 lên 2"],
            ["18/11/2026 09:12:44", "quan_ops", "OPERATIONS_STAFF", "INBOUND_SCAN", "serials(RX-1005)", "Quét nạp Serial mới, giá vốn 192tr, nhập kho"],
            ["18/11/2026 10:05:22", "tu_accountant", "ACCOUNTANT", "APPROVE_RESERVE", "outbound_orders(PXK-105)", "Duyệt đơn Galle Watch, khóa 5 Serial RESERVED"],
            ["18/11/2026 10:45:10", "tam_manager", "WAREHOUSE_MANAGER", "BIN_RELOCATE", "serials(RX-1002)", "Điều chuyển ô K1-A01 sang K1-B03 bằng barcode"],
            ["18/11/2026 11:20:05", "thao_ops", "OPERATIONS_STAFF", "DISPATCH_CONFIRM", "outbound_orders(PXK-105)", "Quét đối soát đủ 5 Serial, in phiếu A4, xuất bán"]
        ]
    }
]

SEC6_ROOM_DAO_SPECIFICATIONS = """6.5. ĐẶC TẢ CHI TIẾT CÁC ROOM DAO INTERFACES VÀ THUẬT TOÁN TRUY VẤN SQL PHỨC TẠP:

1. `ProductDao.kt` - Quản lý Danh mục & Tồn kho Khả dụng:
```kotlin
@Dao
interface ProductDao {
    @Query("SELECT * FROM products ORDER BY name ASC")
    fun getAllProducts(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE sku = :sku LIMIT 1")
    suspend fun getProductBySku(sku: String): ProductEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProduct(product: ProductEntity)

    @Update
    suspend fun updateProduct(product: ProductEntity)

    @Query(\"\"\"
        SELECT p.sku, p.name, p.wholesale_price, p.conversion_rate, p.min_stock_alert,
               COUNT(CASE WHEN s.status = 'AVAILABLE' THEN 1 END) as availableQuantity,
               COUNT(CASE WHEN s.status = 'RESERVED' THEN 1 END) as reservedQuantity,
               COUNT(CASE WHEN s.status IN ('AVAILABLE', 'RESERVED') THEN 1 END) as totalPhysicalStock
        FROM products p
        LEFT JOIN serials s ON p.sku = s.product_sku
        GROUP BY p.sku
    \"\"\")
    fun getProductInventoryOverview(): Flow<List<ProductInventoryOverviewDto>>
}
```

2. `SerialDao.kt` - Quản lý Vòng đời Serial, Giá vốn & Khóa Giữ Chỗ (Trái tim WMS):
```kotlin
@Dao
interface SerialDao {
    @Query("SELECT COUNT(*) FROM serials WHERE serial_number = :serialNumber")
    suspend fun isSerialExists(serialNumber: String): Int

    @Query("SELECT * FROM serials WHERE serial_number = :serialNumber LIMIT 1")
    suspend fun getSerialByNumber(serialNumber: String): SerialEntity?

    @Query("SELECT * FROM serials WHERE product_sku = :sku AND status = 'AVAILABLE' ORDER BY serial_id ASC LIMIT :limit")
    suspend fun getAvailableSerialsForReservation(sku: String, limit: Int): List<SerialEntity>

    @Query("UPDATE serials SET status = 'RESERVED', order_id = :orderId WHERE serial_number IN (:serialNumbers)")
    suspend fun markSerialsAsReserved(serialNumbers: List<String>, orderId: Long)

    @Query("UPDATE serials SET status = 'SOLD', bin_location_id = NULL WHERE order_id = :orderId AND status = 'RESERVED'")
    suspend fun markSerialsAsSoldForOrder(orderId: Long)

    @Query("UPDATE serials SET status = 'AVAILABLE', order_id = NULL WHERE order_id = :orderId AND status = 'RESERVED'")
    suspend fun releaseReservedSerialsForOrder(orderId: Long)

    @Query("UPDATE serials SET bin_location_id = :newBinId WHERE serial_number = :serialNumber")
    suspend fun updateBinLocation(serialNumber: String, newBinId: Long)

    @Query("UPDATE serials SET quality_state = :newQuality WHERE serial_number = :serialNumber")
    suspend fun updateQualityState(serialNumber: String, newQuality: String)

    @Query("SELECT SUM(specific_cost) FROM serials WHERE status IN ('AVAILABLE', 'RESERVED')")
    fun getTotalInventoryAssetValue(): Flow<Double?>
}
```

3. `OutboundOrderDao.kt` - Quản lý Đơn Xuất kho & Kiểm soát Tín dụng:
```kotlin
@Dao
interface OutboundOrderDao {
    @Query("SELECT * FROM outbound_orders ORDER BY order_id DESC")
    fun getAllOrders(): Flow<List<OutboundOrderEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOrder(order: OutboundOrderEntity): Long

    @Query("UPDATE outbound_orders SET order_status = :status WHERE order_id = :orderId")
    suspend fun updateOrderStatus(orderId: Long, status: String)

    @Query(\"\"\"
        SELECT d.credit_limit, d.current_debt, (d.current_debt + :newOrderAmount) as projectedDebt,
               CASE WHEN (d.current_debt + :newOrderAmount) > d.credit_limit THEN 1 ELSE 0 END as isExceeded
        FROM dealers d WHERE d.dealer_id = :dealerId
    \"\"\")
    suspend fun checkCreditLimitExceeded(dealerId: Long, newOrderAmount: Double): CreditCheckResultDto
}
```

4. `BinLocationDao.kt` & `StockAuditDao.kt` - Quản lý Ô Kệ & Đối soát Kiểm kê:
```kotlin
@Dao
interface BinLocationDao {
    @Query("SELECT * FROM bin_locations ORDER BY rack_code, bin_code ASC")
    fun getAllBinLocations(): Flow<List<BinLocationEntity>>

    @Query("UPDATE bin_locations SET current_quantity = :qty, status_color = :color WHERE bin_id = :binId")
    suspend fun updateBinStatus(binId: Long, qty: Int, color: String)

    @Query("SELECT COUNT(*) FROM serials WHERE bin_location_id = :binId")
    suspend fun countSerialsInBin(binId: Long): Int
}

@Dao
interface StockAuditDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAudit(audit: StockAuditEntity): Long

    @Query("UPDATE stock_audits SET matched_count = :matched, surplus_count = :surplus, deficit_count = :deficit, status = 'COMPLETED' WHERE audit_id = :auditId")
    suspend fun completeAudit(auditId: Long, matched: Int, surplus: Int, deficit: Int)
}
```"""

SEC7_DEPLOYMENT_AND_USER_GUIDE = """7.4. HƯỚNG DẪN CÀI ĐẶT, TRIỂN KHAI VÀ VẬN HÀNH HỆ THỐNG TRÊN ANDROID STUDIO:

1. Yêu cầu Môi trường Phần cứng và Phần mềm:
• Phần cứng phát triển: Máy tính cấu hình tối thiểu CPU Intel Core i5 / AMD Ryzen 5, RAM 16GB, ổ cứng SSD còn trống tối thiểu 20GB.
• Phần cứng thiết bị thử nghiệm: Điện thoại thông minh Android hoặc Máy ảo Android Studio (Google Pixel 7 Pro Emulator), chạy hệ điều hành Android 10 (API 29) trở lên, có Camera sau hỗ trợ Auto-focus.
• Phần mềm và SDK:
  - Môi trường phát triển tích hợp (IDE): Android Studio Ladybug (2024.2.1) hoặc Koala.
  - Ngôn ngữ lập trình: Kotlin 1.9.24 / 2.0.
  - Bộ công cụ xây dựng: Gradle Build Tools 8.7.0, Gradle Wrapper 8.9.
  - Java Development Kit: OpenJDK 17 LTS (Java 17).
  - Thư viện then chốt: Android Jetpack (Room v4, Navigation Component, ViewModel, LiveData, StateFlow), Google ML Kit Barcode Scanning 17.3.0, CameraX 1.3.4, MPAndroidChart v3.1.0, Coroutines 1.8.0.

2. Quy trình Biên dịch và Nạp Dữ liệu Mẫu (Build & Database Seeding):
• Bước 1: Mở dự án trong Android Studio tại thư mục: `D:\\cntt\\pbhb\\android`.
• Bước 2: Chờ Gradle đồng bộ hóa hoàn tất các phụ thuộc (Gradle Sync Finished).
• Bước 3: Chọn cấu hình chạy (Run Configuration) là `app` và chọn thiết bị máy ảo Pixel 7 Pro (API 34).
• Bước 4: Nhấn tổ hợp phím `Shift + F10` (hoặc nút Run màu xanh). Ứng dụng sẽ được biên dịch và cài đặt gói APK lên thiết bị.
• Bước 5: Khi ứng dụng khởi chạy lần đầu tiên, lớp `DatabaseSeeder` sẽ tự động phát hiện CSDL trống và thực thi nạp dữ liệu mẫu ban đầu:
  - Nạp 5 tài khoản người dùng tương ứng 5 vai trò (Admin, Owner, Manager, Ops, Accountant).
  - Nạp 4 thương hiệu xa xỉ (Rolex, Omega, Patek Philippe, Audemars Piguet) và 10 mẫu đồng hồ Master Data.
  - Nạp 25 ô Bin ma trận kệ K1/K2 và 10 mã Serial mẫu có sẵn tại các vị trí kệ.
  - Nạp 4 hồ sơ Nhà cung cấp quốc tế và 4 hồ sơ Đại lý phân phối B2B chính hãng.

3. Hướng dẫn Vận hành 5 Phân hệ Dành cho 5 Tác nhân Nghiệp vụ (User Operational Guide):
• Tác nhân 1 - Quản trị viên (`@binh_admin` - Mật khẩu: `admin123`):
  - Mở thanh điều hướng chọn 'Quản trị hệ thống': Quản lý danh sách tài khoản nhân viên, đổi quyền hạn, kiểm tra ma trận RBAC và theo dõi nhật ký kiểm toán hệ thống (Audit Log).
  - Mở 'Danh mục đồng hồ': Bấm nút (+) để thêm mới mẫu đồng hồ, cấu hình tỷ lệ quy đổi ĐVT và ngưỡng tồn kho an toàn Min/Max.
• Tác nhân 2 - Nhân viên Nhập kho (`@quan_thao_ops` - Mật khẩu: `123`):
  - Mở 'Quản lý nhập kho': Bấm 'Tiếp nhận lô hàng mới', chọn Nhà cung cấp, nhập số thùng và chiếc lẻ.
  - Bấm 'Bắt đầu quét Camera': Hướng camera vào mã vạch trên hộp đồng hồ để nạp danh sách Serial. Khi đủ 100%, bấm 'Hoàn tất nhập kho'.
• Tác nhân 3 - Nhân viên Xuất kho B2B (`@thao_ops` - Mật khẩu: `123`):
  - Mở 'Lệnh xuất kho B2B': Tiếp nhận đơn hàng từ đại lý, kiểm tra số lượng và bấm 'Gửi duyệt'.
  - Tại bàn đóng kiện: Mở Camera quét đối soát danh sách Serial thực xuất, bấm 'Xác nhận xuất kho' và bấm 'In chứng từ A4'.
• Tác nhân 4 - Thủ kho Điều hành (`@tam_manager` - Mật khẩu: `123`):
  - Mở 'Sơ đồ vị trí kho': Quan sát trực quan lưới ma trận ô Bin K1/K2 với 3 màu Xanh/Vàng/Đỏ.
  - Chọn 'Điều chuyển ngăn kệ': Quét Serial và quét ô Bin mới để di dời hàng hóa.
  - Chọn 'Kiểm kê kho': Kích hoạt đợt kiểm kê, quét camera đối soát và ký duyệt biên bản xử lý chênh lệch.
• Tác nhân 5 - Kế toán & Chủ cửa hàng (`@tu_accountant` & `@owner_boss`):
  - Mở 'Executive Dashboard': Giám sát 5 chỉ số KPI tài sản và theo dõi biểu đồ doanh thu 6 tháng MPAndroidChart.
  - Mở 'Trung tâm báo cáo': Chọn từ BC01 đến BC09, chọn khoảng ngày, bấm 'Xuất CSV' hoặc 'In báo cáo A4'."""


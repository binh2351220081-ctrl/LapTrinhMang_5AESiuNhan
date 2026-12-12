# -*- coding: utf-8 -*-
"""
Module: tools/report_data_sec1_sec3.py
Chứa dữ liệu chuyên sâu cho Mục 1, Mục 2 và Mục 3 của Báo cáo Master ChronoVault WMS.
"""

SEC1_APP_NAME = "Hệ Thống Quản Lý Kho & Phân Phối Đồng Hồ Cao Cấp B2B (ChronoVault WMS)"

SEC1_3_COMPONENTS_TEXT = """1.1. TÊN ỨNG DỤNG ĐỀ XUẤT:
Hệ Thống Quản Lý Kho & Phân Phối Đồng Hồ Cao Cấp B2B (ChronoVault WMS)

1.2. PHÂN TÍCH CHUYÊN SÂU 3 THÀNH PHẦN CẤU THÀNH TÊN ĐỀ TÀI THEO CHUẨN KHOA HỌC:

■ Thành phần 1: Loại hình / Hành động — "Hệ thống Quản lý Kho vận & Phân phối (Warehouse Management & Distribution System - WMS)"
• Phân biệt bản chất khoa học giữa WMS, IMS và POS:
  - Hệ thống Quản lý Bán hàng (Point of Sale - POS): Tập trung vào giao dịch thương mại bán lẻ đầu cuối tại quầy thu ngân (B2C), in hóa đơn tức thời cho khách lẻ, không có khái niệm phân bổ vị trí lưu trữ vật lý hay quản lý luồng hàng đa tầng.
  - Hệ thống Quản lý Hàng tồn kho (Inventory Management System - IMS): Quản lý tồn kho trên khía cạnh kế toán sổ sách (Book-keeping Inventory), ghi nhận biến động số lượng tổng quát theo phương trình cân bằng kế toán đơn giản: Tồn cuối = Tồn đầu + Nhập - Xuất. IMS hoàn toàn "mù" về không gian vật lý, không quản lý được vị trí tọa độ kệ hàng, không phân luồng chất lượng và không tối ưu hóa đường đi soạn hàng.
  - Hệ thống Quản trị Kho vận & Phân phối (WMS): Là hệ thống tác nghiệp điều hành dòng chảy vật lý (Physical Material Flow) của hàng hóa trong không gian 3 chiều của nhà kho hiện đại kết hợp với quản trị chuỗi cung ứng phân phối B2B. WMS của ChronoVault kiểm soát chặt chẽ toàn bộ chu trình sống của sản phẩm: từ khâu tiếp nhận lô hàng tại cửa nhập (Dock Receiving), kiểm tra kẹp chì niêm phong (Security Seal), định danh duy nhất từng mã Serial độc bản, chỉ định vị trí cất trữ tối ưu vào tủ sắt an toàn K1/K2 (Putaway Strategy), kích hoạt thuật toán khóa giữ chỗ tồn kho (Reservation Engine), điều phối lộ trình soạn hàng thông minh (Smart Picking Route), kiểm soát đối soát camera đóng kiện (Dispatch Verification), cho đến bàn giao vận tải phân phối đa kênh B2B.
• Hành động "Phân phối B2B" (Business-to-Business Distribution):
  - Khác biệt hoàn toàn với mô hình bán lẻ, đối tượng tiếp nhận hàng hóa trong ChronoVault WMS là các pháp nhân đại lý ủy quyền chính thức (như Galle Watch, Donghochinhhang...).
  - Mối quan hệ B2B đòi hỏi hệ thống phải kiểm soát hợp đồng kinh tế, chiết khấu thương mại theo cấp bậc (Tier VIP), phương thức vận chuyển đường dài và đặc biệt là cơ chế kiểm soát rủi ro hạn mức tín dụng công nợ (Credit Limit Enforcement). Hành động phân phối chỉ được phép diễn ra khi trạng thái tài chính của đại lý thỏa mãn các điều kiện bảo lãnh và an toàn nợ theo quy định của ban giám đốc.

■ Thành phần 2: Chức năng chính — Tập hợp 8 trụ cột chức năng công nghệ then chốt giải quyết bài toán đặc thù:
1. Định danh độc bản Serial Number 100% (Item-level Unique Serialization):
   - Tuyệt đối không quản lý theo phương pháp số lượng chung (Batch/Lot quantity) mà mọi sản phẩm đồng hồ xa xỉ khi nhập kho đều được định danh duy nhất bằng một chuỗi Serial độc bản khắc chìm trên đáy vỏ hoặc thẻ bảo hành NFC/Barcode của hãng chế tác (Rolex, Omega, Patek Philippe).
   - Thiết lập cơ chế kiểm tra trùng lặp đa cấp (chặn trùng ngay tại luồng quét camera và kiểm tra ràng buộc UNIQUE trong Room Database), duy trì tính toàn vẹn 100% không thể bị làm giả.
2. Tự động quy đổi Đơn vị tính (ĐVT) đa cấp & Kiểm soát ngưỡng đặt hàng tối thiểu (MOQ):
   - Hỗ trợ mô hình đóng gói 2 cấp chuẩn quốc tế: Nhập khẩu theo Thùng/Kiện (Master Carton/Shipping Case) và xuất kho phân phối theo Thùng hoặc Chiếc lẻ (Piece).
   - Tự động thực thi công thức quy đổi số học: Tổng số chiếc = Số thùng × Tỷ lệ quy đổi (conversionRate) + Số chiếc lẻ.
   - Kiểm soát nghiêm ngặt số lượng đặt hàng tối thiểu (Minimum Order Quantity - MOQ) theo từng hợp đồng đại lý, tự động từ chối các yêu cầu xuất hàng vi phạm quy chế phân phối sỉ.
3. Cơ chế Khóa giữ chỗ Tồn kho Thời gian thực (Real-time Stock Reservation Engine):
   - Giải quyết triệt để bài toán xung đột tranh chấp hàng tồn (Race Condition) trong môi trường nhiều nhân viên cùng thao tác phân phối.
   - Ngay khi kế toán duyệt lệnh xuất kho B2B, hệ thống lập tức khóa cứng các mã Serial khả dụng sang trạng thái RESERVED. Tồn kho khả dụng (Available Stock) tự động bị giảm trừ ngay lập tức trên toàn hệ thống trong khi tồn kho vật lý (On-hand Stock) vẫn được bảo toàn nguyên vẹn cho đến khi thủ kho hoàn tất quét đối soát đóng kiện xuất bến.
4. Kiểm soát Hạn mức Tín dụng Công nợ 2 chiều (Credit Limit & Receivables Enforcement):
   - Thiết lập hạn mức nợ tối đa (Credit Limit) cho từng đại lý đối tác. Hệ thống tự động tính toán tổng dư nợ hiện tại cộng dồn với giá trị đơn hàng mới dự kiến: Nếu (Dư nợ hiện tại + Đơn mới) > Hạn mức tín dụng, hệ thống tự động khóa hoàn toàn nút "Phê duyệt đơn hàng", hiển thị cảnh báo viền đỏ và chỉ cho phép xử lý tiếp khi đại lý thanh toán công nợ hoặc có sự phê duyệt ngoại lệ của Chủ cửa hàng (STORE_OWNER).
   - Quản lý đồng thời công nợ phải trả Nhà cung cấp (Accounts Payable) qua các chứng từ ủy nhiệm chi và cấn trừ hàng đổi trả bảo hành.
5. Quản trị Ma trận Ô kệ K1/K2 Tủ sắt Chống trộm & Phân luồng 3 Kho Chất lượng:
   - Tổ chức mô hình vị trí lưu trữ phân cấp: Phân khu (Zone) - Dãy (Aisle) - Kệ (Rack) - Tầng (Shelf) - Ngăn/Hộc (Bin).
   - Mô phỏng thực tế 2 hệ thống kệ tủ sắt chuyên dụng chống trộm: Kệ K1 (chuyên lưu trữ đồng hồ Thể thao & Luxury bấm giờ như Rolex Submariner, Daytona, AP Royal Oak) và Kệ K2 (chuyên lưu trữ đồng hồ Classic thanh lịch như Patek Calatrava, Cartier Santos, cùng ô cách ly đặc biệt K2-B01).
   - Phân luồng triệt để 3 trạng thái chất lượng: Kho Hàng Mới (New Seal), Kho Hàng Trưng Bày (Display Boutique), và Kho Hàng Lỗi kỹ thuật (Defective / Quarantine). Mọi thao tác điều chuyển trạng thái đều bắt buộc ghi chú nguyên nhân kỹ thuật và lưu nhật ký kiểm toán.
6. Hạch toán Giá vốn Đích danh (Specific Identification Costing Method):
   - Khắc phục hoàn toàn nhược điểm cào bằng của phương pháp Bình quân gia quyền hay FIFO đối với hàng xa xỉ phẩm có giá trị biến động lớn theo từng chuyến bay hoặc tỷ giá ngoại tệ.
   - Cộng dồn chi phí vận chuyển quốc tế, thuế tiêu thụ đặc biệt, thuế nhập khẩu hải quan, phí bảo hiểm hàng không và chi phí kiểm định trực tiếp vào giá vốn gốc của từng mã Serial cụ thể: Giá vốn đích danh = Giá mua hóa đơn + (Tổng chi phí lô hàng / Tổng số chiếc quy đổi).
7. Quy trình Kiểm kê Thực tế 5 Bước & Thuật toán Đối soát Tự động:
   - Kích hoạt cơ chế Khóa sổ tạm thời (Temporary Freeze) đối với các ô kệ đang kiểm kê nhằm ngăn chặn sai lệch số liệu phát sinh do các giao dịch xuất nhập tức thời.
   - Sử dụng Camera AI quét toàn bộ mã Serial thực tế tại hiện trường, hệ thống tự động áp dụng lý thuyết đại số tập hợp để so khớp với dữ liệu sổ sách WMS và phân loại ngay lập tức thành 3 nhóm: Khớp đúng (Matched), Thừa kho (Surplus - có trong kệ nhưng không có trên sổ sách), Thiếu kho (Deficit - có trên sổ sách nhưng vắng mặt tại kệ). Lập biên bản kiểm toán có chữ ký số của Quản lý kho.
8. Hệ thống Executive BI Dashboard & 9 Mẫu Báo cáo Quản trị Chuyên sâu:
   - Trực quan hóa 5 chỉ số hiệu năng KPI sống còn theo thời gian thực: Tổng giá trị tài sản kho theo giá vốn đích danh, Doanh thu xuất kho thuần, Số lượng đơn hàng mới, Tồn kho khả dụng an toàn, và Tỷ lệ đổi trả hàng lỗi.
   - Vẽ biểu đồ đường xu hướng doanh thu 6 tháng liên tiếp bằng thư viện MPAndroidChart hỗ trợ cử chỉ zoom và tương tác dữ liệu.
   - Cung cấp 9 mẫu báo cáo quản trị chuyên sâu đa phân hệ, hỗ trợ xuất tệp tin CSV chuẩn Unicode và kết nối dịch vụ Android PrintManager để in ấn phiếu giao nhận chuẩn khổ giấy A4.

■ Thành phần 3: Đối tượng / Lĩnh vực — "Ngành Phân phối Đồng hồ Cao cấp Xa xỉ (Luxury Horology Wholesale Distribution)"
• Đặc thù giá trị tài sản đặc biệt cao:
  - Đồng hồ cơ khí cao cấp Thụy Sỹ và quốc tế (Rolex, Patek Philippe, Audemars Piguet, Omega, Cartier, Hublot...) là những tuyệt tác vi cơ khí có giá trị giao dịch dao động từ hàng trăm triệu đến hàng chục tỷ đồng cho mỗi chiếc.
  - Tổng giá trị hàng hóa lưu kho trong một nhà kho phân phối quy mô vừa thường xuyên vượt mức hàng trăm tỷ đồng. Một sự sai sót, nhầm lẫn hay thất thoát chỉ 1 sản phẩm cũng gây hậu quả tài chính cực kỳ nghiêm trọng, vượt xa giá trị của toàn bộ phần mềm quản lý.
• Nguy cơ gian lận, hàng giả và tráo đổi linh kiện tinh vi:
  - Thị trường đồng hồ xa xỉ luôn đối mặt với vấn nạn hàng giả siêu cấp (Super Clone / Replica 1:1) với độ tinh xảo mắt thường không thể phân biệt được.
  - Quy trình quản lý kho bắt buộc phải truy vết nguồn gốc xuất xứ chính hãng 100% thông qua mã Serial khắc laser vi điểm của nhà máy, kết hợp chặt chẽ với thẻ bảo hành điện tử chính hãng và hồ sơ hải quan chính ngạch.
• Ràng buộc môi trường lưu trữ khắt khe:
  - Đồng hồ cơ khí cao cấp chịu ảnh hưởng lớn từ từ trường, độ ẩm và va đập vật lý. Hệ thống WMS phải hỗ trợ phân loại ngăn kệ chuyên dụng có bọc nhung chống trầy, đặt trong tủ sắt an toàn chống cháy và theo dõi vị trí chính xác đến từng hộc tủ Bin.
• Mô hình quan hệ phân phối đại lý B2B pháp nhân:
  - Không bán lẻ cho người tiêu dùng cá nhân. Khách hàng của hệ thống là mạng lưới các showroom, boutique cao cấp và chuỗi bán lẻ ủy quyền độc quyền.
  - Giao dịch xuất kho đi kèm hợp đồng kinh tế chặt chẽ, biên bản bàn giao kiểm định có chứng thư bảo hiểm hàng hóa giá trị cao, đòi hỏi hệ thống WMS phải tích hợp sâu sắc giữa logistics kho vận và nghiệp vụ kiểm soát rủi ro công nợ."""

SEC1_COMPARISON_TABLE_DATA = [
    ("Tiêu chí so sánh", "Phần mềm Bán lẻ Phổ thông (KiotViet, Sapo)", "ERP Mã nguồn mở (Odoo WMS)", "ERP Doanh nghiệp Quốc tế (SAP Business One)", "Hệ thống WMS Chuyên sâu (Infor CloudSuite WMS)", "ChronoVault WMS (Đề tài nghiên cứu)"),
    ("Mô hình hoạt động mục tiêu", "Bán lẻ B2C, cửa hàng thời trang, tạp hóa, nhà hàng", "Doanh nghiệp thương mại & sản xuất tổng thể", "Doanh nghiệp vừa và lớn đa ngành", "Trung tâm phân phối logistics 3PL/4PL quy mô lớn", "Phân phối Đại lý B2B Đồng hồ Xa xỉ phẩm chuyên biệt"),
    ("Quản lý định danh Serial/IMEI", "Tùy chọn phụ, phần lớn quản lý theo số lượng tổng; dễ bị bỏ qua khi bán", "Hỗ trợ Serial/Lot nhưng cấu hình phức tạp; cần module trả phí Enterprise", "Hỗ trợ quản lý Serial chặt chẽ nhưng quy trình nhập liệu rất nặng nề", "Quản lý Serial cấp cao chuyên cho kho hàng điện tử & dược phẩm", "BẮT BUỘC 100% định danh từng chiếc; kiểm soát trùng lặp 2 cấp; truy vết 6 bước vòng đời"),
    ("Quy đổi ĐVT đa cấp & MOQ", "Chỉ hỗ trợ nhân chia số lượng giản đơn, không ràng buộc số lượng đặt tối thiểu", "Hỗ trợ đa cấp UoM (Unit of Measure) qua cấu hình hệ số quy đổi", "Hỗ trợ mạnh mẽ đa cấp UoM và bảng giá linh hoạt theo số lượng", "Hỗ trợ cấu hình đóng gói đa tầng (Pallet - Thùng - Hộp - Chiếc)", "Quy đổi Thùng/Kiện ra Chiếc lẻ; Camera ép quét đủ 100% số lượng quy đổi; tự động khóa đơn nếu vi phạm MOQ"),
    ("Phương pháp Giá vốn", "Bình quân gia quyền tức thời hoặc FIFO giản đơn; cào bằng chi phí", "Bình quân gia quyền, Standard Costing; hạn chế phân bổ phí lẻ", "Đầy đủ: Bình quân, FIFO, Đích danh (Specific Identification)", "Hỗ trợ giá vốn theo vị trí lưu trữ và chi phí logistics thực tế", "Hạch toán GIÁ VỐN ĐÍCH DANH: Cộng dồn chính xác thuế hải quan, bảo hiểm, vận chuyển vào từng Serial"),
    ("Kiểm soát Hạn mức Công nợ B2B", "Nhắc nhở công nợ chung chung; không tự động khóa nút duyệt đơn hàng", "Có tính năng cảnh báo nợ nhưng cần tích hợp thêm phân hệ Accounting", "Kiểm soát hạn mức tín dụng nghiêm ngặt theo quy chuẩn tài chính quốc tế", "Tích hợp với ERP tài chính bên ngoài để nhận tín hiệu khóa đơn", "TỰ ĐỘNG KHÓA DUYỆT ĐƠN khi Dư nợ + Đơn mới > Hạn mức tín dụng; viền đỏ cảnh báo; tích hợp phiếu thu/chi"),
    ("Cơ chế Khóa giữ chỗ (Reservation)", "Không có; bán hàng trừ thẳng vào tồn thực tế, dễ xảy ra tình trạng bán âm", "Có cơ chế Reserve hàng nhưng cơ chế giải phóng giữ chỗ khá chậm chạp", "Hỗ trợ Allocation & Soft Reservation trên các đơn hàng bán", "Thuật toán Wave Picking & Dynamic Allocation cực kỳ mạnh mẽ", "Khóa giữ chỗ Serial THỜI GIAN THỰC ngay khi duyệt đơn; tính đúng Tồn khả dụng; chống tranh chấp Race Condition"),
    ("Quản lý Ngăn kệ Bin/Rack", "Chỉ quản lý theo Chi nhánh/Cửa hàng tổng thể, không có sơ đồ kệ", "Quản lý vị trí đa cấp (Location Hierarchy) trực quan trên nền Web", "Quản lý Bin Location chi tiết nhưng giao diện nhập liệu phức tạp", "Tối ưu hóa vị trí cất trữ theo thuật toán Slotting 3D không gian", "Ma trận ô kệ K1/K2 tủ sắt chống trộm; trực quan hóa 3 màu Xanh/Vàng/Đỏ; quét barcode điều chuyển"),
    ("Quy trình Kiểm kê & Đối soát", "Nhập tay số lượng đếm được; so sánh thủ công và ghi đè tồn kho", "Tạo phiên kiểm kê theo địa điểm; hỗ trợ quét mã vạch qua thiết bị", "Hỗ trợ kiểm kê định kỳ/chu kỳ; quy trình đối soát kế toán phức tạp", "Hỗ trợ Cycle Counting tự động với máy quét chuyên dụng RFID/Barcode", "Quy trình kiểm kê 5 BƯỚC: Khóa sổ tạm thời, Camera quét đối soát tập hợp Khớp/Thừa/Thiếu, biên bản số"),
    ("Nền tảng Công nghệ & Trải nghiệm", "Web App responsive và ứng dụng Hybrid chậm, phụ thuộc kết nối mạng liên tục", "Web App trên nền tảng Python/PostgreSQL, giao diện quản trị đồ sộ", "Desktop Client nặng nề trên Windows; ứng dụng di động tính năng hạn chế", "Hệ thống máy chủ doanh nghiệp quy mô lớn, giao diện phức tạp cho chuyên gia", "100% NATIVE ANDROID (Kotlin, Jetpack Room, Coroutines, MVVM), giao diện Luxury Dark Mode tối ưu"),
    ("Thiết bị thu thập dữ liệu tại kho", "Sử dụng máy tính để bàn cồng kềnh hoặc máy quét Bluetooth rời dễ mất kết nối", "Hỗ trợ máy quét chuyên dụng hoặc Web Barcode Scanner cần trình duyệt", "Đòi hỏi thiết bị đầu cuối công nghiệp chuyên dụng (Zebra, Honeywell đắt đỏ)", "Bắt buộc sử dụng thiết bị kiểm kho chuyên dụng cầm tay công nghiệp (Gun Scanner)", "TẬN DỤNG CAMERA ĐIỆN THOẠI THÔNG MINH tích hợp Google ML Kit; quét mã siêu tốc < 100ms; chi phí 0 đồng"),
    ("Chi phí Đầu tư & Tùy biến ngành", "Thuê bao vài trăm ngàn/tháng nhưng thiếu hoàn toàn nghiệp vụ xa xỉ phẩm", "Miễn phí mã nguồn mở nhưng chi phí thuê chuyên gia tùy biến hàng trăm triệu", "Chi phí bản quyền và triển khai hàng chục ngàn USD (rất đắt đỏ)", "Chi phí hàng trăm ngàn USD, chỉ phù hợp tập đoàn đa quốc gia", "TỐI ƯU HÓA HOÀN TOÀN: Triển khai tức thì trên thiết bị Android, zero bản quyền, chuyên sâu 100% cho đồng hồ xa xỉ")
]

SEC1_SCOPING_TEXT = """1.4. ĐỊNH HÌNH BỘ CHỨC NĂNG DỰ KIẾN TỪ KẾT QUẢ ĐỐI SÁNH:

Từ kết quả phân tích đối sánh ma trận 12 tiêu chí ở trên, nhóm nghiên cứu nhận thấy:
• Các phần mềm phổ thông trong nước (KiotViet, Sapo) tuy gọn nhẹ nhưng không đáp ứng được tính khắt khe của ngành đồng hồ xa xỉ: Thiếu vắng hoàn toàn cơ chế bắt buộc định danh Serial 100%, thiếu quản lý vị trí ngăn kệ tủ sắt, thiếu cơ chế khóa giữ chỗ tồn kho và kiểm soát hạn mức tín dụng B2B tự động.
• Các đại diện ERP quốc tế (SAP B1, Infor CloudSuite WMS) có quy trình nghiệp vụ rất chuẩn mực nhưng quá cồng kềnh, chi phí bản quyền và bảo trì hàng năm lên tới hàng chục ngàn USD, yêu cầu hạ tầng máy chủ phức tạp và thiết bị máy quét mã vạch công nghiệp đắt đỏ, không phù hợp với quy mô doanh nghiệp phân phối đồng hồ cao cấp tại Việt Nam.
• Do đó, đề tài ChronoVault WMS định hình mục tiêu: KẾ THỪA TÍNH CHUẨN XÁC, NGHIÊM NGẶT VỀ LOGISTICS VÀ TÀI CHÍNH CỦA ERP QUỐC TẾ, ĐỒNG THỜI ĐÓNG GÓI GỌN NHẸ VÀO MỘT ỨNG DỤNG NATIVE ANDROID DUY NHẤT VỚI CHI PHÍ ĐẦU TƯ TỐI THIỂU.

Bộ chức năng dự kiến được phân rã thành 5 phân hệ cốt lõi tương ứng 5 thành viên nhóm:
1. MOD-01 (Phan Bá Hải Bình phụ trách): Quản trị Hệ thống, Cấu hình Ma trận Phân quyền RBAC 5 Vai trò, Danh mục Luxury Horology Master Data, Quy tắc ĐVT 2 cấp & Giám sát Nhật ký Audit Trail bất biến.
2. MOD-02 (Nguyễn Đắc Quân phụ trách): Quản lý Đối tác Nhà Cung Cấp Quốc Tế, Quy đổi ĐVT Lô Hàng Nhập Khẩu, Quét Camera ML Kit Chống Trùng Serial, Thuật toán Phân bổ Logistics & Giá vốn Đích danh, Quy trình Xuất trả Hàng Lỗi.
3. MOD-03 (Tô Đức Thảo phụ trách): Quản lý Đối tác Đại lý B2B, Kiểm soát Hạn mức Tín dụng Công nợ, Cơ chế Khóa Giữ Chỗ Tồn kho (Reservation Engine), Quy trình Xuất kho 2 bước (Picking & Dispatch), Quét Đối soát Serial & In Chứng từ Giao hàng A4.
4. MOD-04 (Võ Công Tâm phụ trách): Quản lý Tồn kho Nội bộ Phân luồng 3 Kho Chất lượng (Hàng mới, Trưng bày, Hàng lỗi), Ma trận Ô kệ Tủ sắt K1/K2, Điều chuyển Ngăn kệ Bằng Mã vạch, Quy trình Kiểm kê Thực tế 5 Bước & Thuật toán Đối soát Khớp/Thừa/Thiếu, Sổ Thẻ kho Điện tử Truy vết Vòng đời.
5. MOD-05 (Trần Công Tú phụ trách): Executive BI Dashboard Đo lường 5 Chỉ số KPI Thời gian thực, Biểu đồ Doanh thu 6 Tháng MPAndroidChart, Trung tâm 9 Báo cáo Chuyên sâu Đa chiều, Cơ chế Kết xuất Tệp tin CSV và In ấn Khổ giấy A4."""


# ==============================================================================
# MỤC 2: HỆ THỐNG ĐẶC TẢ YÊU CẦU CHỨC NĂNG (FR) VÀ PHI CHỨC NĂNG (NFR)
# ==============================================================================

SEC2_FR_DATA = [
    # MOD-01: TV1 Phan Bá Hải Bình
    ("FR-01", "Đăng nhập xác thực và khởi tạo phiên làm việc bảo mật", "Hệ thống xác thực tài khoản qua username/password, kiểm tra mã hóa băm mật khẩu và khởi tạo phiên làm việc SessionManager lưu mã vai trò.", "Cao", "TV1: Phan Bá Hải Bình"),
    ("FR-02", "Phân quyền truy cập theo ma trận 5 vai trò (RBAC)", "Hệ thống kiểm soát thẩm quyền truy cập màn hình và chức năng dựa trên 5 vai trò: SYSTEM_ADMIN, STORE_OWNER, WAREHOUSE_MANAGER, OPERATIONS_STAFF, ACCOUNTANT.", "Cao", "TV1: Phan Bá Hải Bình"),
    ("FR-03", "Quản lý danh sách tài khoản người dùng và thông tin cá nhân", "Cho phép Quản trị viên thêm mới, chỉnh sửa thông tin nhân viên, đổi mật khẩu và cấp phát vai trò phù hợp với vị trí công tác.", "Trung bình", "TV1: Phan Bá Hải Bình"),
    ("FR-04", "Khóa / Mở khóa tài khoản nhân viên vi phạm", "Cho phép Quản trị viên kích hoạt hoặc vô hiệu hóa tức thời trạng thái hoạt động (is_active) của tài khoản để ngăn chặn truy cập trái phép.", "Cao", "TV1: Phan Bá Hải Bình"),
    ("FR-05", "Quản lý Master Data danh mục đồng hồ cao cấp", "Khai báo đầy đủ 12 trường thông số kỹ thuật xa xỉ phẩm: Mã SKU, Tên mẫu, Thương hiệu, Bộ sưu tập, Bộ máy, Mặt kính, Vỏ, Kháng nước, Đơn giá phân phối, ĐVT.", "Cao", "TV1: Phan Bá Hải Bình"),
    ("FR-06", "Thiết lập quy cách đóng gói và tỷ lệ quy đổi ĐVT đa cấp", "Định nghĩa đơn vị cơ sở ('Chiếc') và đơn vị đóng gói ('Thùng' hoặc 'Kiện'), cùng hệ số quy đổi số lượng (conversionRate) cho từng mã SKU.", "Cao", "TV1: Phan Bá Hải Bình"),
    ("FR-07", "Cấu hình ngưỡng tồn kho an toàn và cảnh báo tự động", "Thiết lập ngưỡng tồn kho tối thiểu (minStockAlert) và tối đa (maxStockAlert), tự động hiển thị huy hiệu cảnh báo đỏ khi tồn khả dụng xuống dưới ngưỡng an toàn.", "Cao", "TV1: Phan Bá Hải Bình"),

    # MOD-02: TV2 Nguyễn Đắc Quân
    ("FR-08", "Quản lý danh bạ hồ sơ Nhà cung cấp quốc tế", "Lưu trữ hồ sơ đối tác chế tác và phân phối ủy quyền: Mã NCC, Tên pháp nhân, Quốc gia, Mã số thuế, Tài khoản ngân hàng, Thông tin liên hệ.", "Cao", "TV2: Nguyễn Đắc Quân"),
    ("FR-09", "Theo dõi sổ chi tiết công nợ phải trả Nhà cung cấp", "Ghi nhận biến động công nợ theo thời gian thực: Tăng nợ khi nhập hàng mới, giảm nợ khi thanh toán qua phiếu chi hoặc khi xuất trả hàng lỗi kỹ thuật.", "Cao", "TV2: Nguyễn Đắc Quân"),
    ("FR-10", "Tiếp nhận lô hàng nhập khẩu và tự động quy đổi ĐVT", "Ghi nhận chứng từ nhập khẩu theo Thùng hoặc Chiếc lẻ, tự động tính tổng số chiếc quy đổi = Số thùng × conversionRate + Chiếc lẻ.", "Cao", "TV2: Nguyễn Đắc Quân"),
    ("FR-11", "Quét mã vạch Serial 100% bằng Camera Google ML Kit", "Sử dụng camera điện thoại thông minh để quét mã vạch trên từng hộp đồng hồ, bắt buộc quét đủ 100% số lượng quy đổi mới mở khóa nút hoàn tất.", "Cao", "TV2: Nguyễn Đắc Quân"),
    ("FR-12", "Kiểm soát trùng lặp mã Serial 2 cấp tuyệt đối", "Thuật toán kiểm tra trùng mã ngay trên danh sách tạm thời khi đang quét và kiểm tra ràng buộc UNIQUE trong Room Database, chặn hoàn toàn nhập trùng.", "Cao", "TV2: Nguyễn Đắc Quân"),
    ("FR-13", "Thuật toán phân bổ chi phí và tính giá vốn đích danh", "Cộng dồn chi phí vận chuyển quốc tế, thuế hải quan, bảo hiểm và bốc dỡ trực tiếp vào giá vốn từng Serial: Giá vốn = Giá mua + (Tổng chi phí / Tổng số chiếc).", "Cao", "TV2: Nguyễn Đắc Quân"),
    ("FR-14", "Quy trình xuất trả hàng lỗi kỹ thuật cho Nhà cung cấp", "Cho phép lập phiếu xuất trả hàng từ Kho Hàng Lỗi về cho hãng, tự động trừ tồn kho lỗi và giảm trừ công nợ phải trả Nhà cung cấp tương ứng.", "Cao", "TV2: Nguyễn Đắc Quân"),

    # MOD-03: TV3 Tô Đức Thảo
    ("FR-15", "Quản lý hồ sơ đối tác Đại lý phân phối B2B và cấp bậc VIP", "Lưu trữ hồ sơ các chuỗi bán lẻ đại lý chính thức: Mã đại lý, Tên doanh nghiệp, Hạng VIP (Gold/Platinum/Diamond), Tỷ lệ chiết khấu, Hạn mức tín dụng.", "Cao", "TV3: Tô Đức Thảo"),
    ("FR-16", "Kiểm soát hạn mức tín dụng công nợ đại lý tự động", "Hệ thống tự động so sánh: Nếu Dư nợ hiện tại + Đơn hàng mới > Hạn mức tín dụng, tự động khóa nút duyệt đơn và hiển thị cảnh báo đỏ vi phạm hạn mức tín dụng.", "Cao", "TV3: Tô Đức Thảo"),
    ("FR-17", "Khởi tạo đơn xuất kho B2B và kiểm tra ràng buộc MOQ", "Tiếp nhận yêu cầu mua buôn từ đại lý, kiểm tra tồn kho khả dụng và kiểm tra điều kiện số lượng đặt tối thiểu (MOQ), lưu đơn ở trạng thái DRAFT.", "Cao", "TV3: Tô Đức Thảo"),
    ("FR-18", "Cơ chế Khóa giữ chỗ tồn kho thời gian thực (Reservation Engine)", "Khi đơn hàng được duyệt, hệ thống lập tức chuyển danh sách Serial tương ứng sang trạng thái RESERVED, giảm trừ tồn khả dụng để chống tranh chấp hàng hóa.", "Cao", "TV3: Tô Đức Thảo"),
    ("FR-19", "Quy trình xuất kho 2 bước (Picking List soạn hàng & Dispatch đóng kiện)", "Tách biệt rõ ràng: Bước 1 xuất danh sách soạn hàng theo vị trí kệ; Bước 2 nhân viên quét camera mã Serial thực tế khi đóng kiện bàn giao.", "Cao", "TV3: Tô Đức Thảo"),
    ("FR-20", "Quét Camera đối soát khớp 100% Serial và chặn hàng lỗi", "Thủ kho quét mã Serial thực tế từng chiếc khi đóng gói, hệ thống so khớp với danh sách giữ chỗ, phát chuông báo lỗi và chặn nếu quét phải hàng lỗi DEFECTIVE.", "Cao", "TV3: Tô Đức Thảo"),
    ("FR-21", "Kết xuất và in ấn Phiếu xuất kho kiêm Biên bản bàn giao A4", "Chuyển trạng thái đơn sang COMPLETED, Serial sang SOLD, tự động tăng dư nợ đại lý và in chứng từ giao nhận chuẩn khổ A4 qua Android PrintManager.", "Cao", "TV3: Tô Đức Thảo"),

    # MOD-04: TV4 Võ Công Tâm
    ("FR-22", "Phân loại tồn kho theo 3 trạng thái chất lượng nghiêm ngặt", "Tổ chức và quản lý hàng hóa trong kho thành 3 phân vùng logic: HANG_MOI (nguyên seal), TRUNG_BAY (hàng mẫu boutique), và HANG_LOI (cách ly chờ xử lý).", "Cao", "TV4: Võ Công Tâm"),
    ("FR-23", "Chuyển đổi trạng thái chất lượng bắt buộc kèm lý do kỹ thuật", "Cho phép điều chuyển trạng thái sản phẩm (ví dụ từ Mới sang Trưng bày hoặc Lỗi) nhưng bắt buộc phải nhập lý do kỹ thuật chi tiết để ghi nhận Audit Log.", "Cao", "TV4: Võ Công Tâm"),
    ("FR-24", "Quản trị trực quan sơ đồ ma trận ô kệ K1/K2 tủ sắt chống trộm", "Hiển thị trực quan lưới ma trận các ô Bin thuộc Kệ K1 (Thể thao) và Kệ K2 (Classic/Lỗi) với 3 màu sắc động: Xanh (Trống), Vàng (Có hàng), Đỏ (Đầy tải).", "Cao", "TV4: Võ Công Tâm"),
    ("FR-25", "Điều chuyển ngăn kệ nội bộ bằng quét mã vạch 2 bước", "Nhân viên kho quét mã vạch Serial chiếc đồng hồ cần chuyển và quét mã barcode ô Bin đích để thực hiện di dời vị trí, tự động kiểm tra sức chứa tối đa.", "Cao", "TV4: Võ Công Tâm"),
    ("FR-26", "Tạo đợt kiểm kê theo phạm vi ô kệ và kích hoạt khóa sổ tạm thời", "Khởi tạo đợt kiểm kê định kỳ hoặc đột xuất, hệ thống tự động khóa sổ tạm thời (Locking) các ô kệ được chỉ định để đóng băng số liệu trong khi đếm.", "Cao", "TV4: Võ Công Tâm"),
    ("FR-27", "Quét mã vạch thực tế và thuật toán đối soát tập hợp tự động", "Kiểm kê viên quét camera các Serial thực tế tại kệ, thuật toán so khớp tự động phân loại thành 3 tập hợp: Khớp đúng (Matched), Thừa kho (Surplus), Thiếu kho (Deficit).", "Cao", "TV4: Võ Công Tâm"),
    ("FR-28", "Sổ Thẻ kho điện tử (Stock Card Ledger) truy vết 100% vòng đời", "Ghi nhận nhật ký kế toán biến động (+/-) theo thời gian, liên kết mã chứng từ gốc (Phiếu nhập, Đơn xuất, Biên bản kiểm kê) cho từng SKU và Serial.", "Cao", "TV4: Võ Công Tâm"),

    # MOD-05: TV5 Trần Công Tú
    ("FR-29", "Executive BI Dashboard đo lường 5 chỉ số KPI điều hành thời gian thực", "Tính toán và hiển thị tức thời: Tổng giá trị tài sản kho theo giá vốn đích danh, Doanh thu xuất kho thuần, Số đơn hàng mới, Tồn kho khả dụng, Tỷ lệ đổi trả.", "Cao", "TV5: Trần Công Tú"),
    ("FR-30", "Biểu đồ trực quan hóa doanh thu 6 tháng liên tiếp bằng MPAndroidChart", "Vẽ biểu đồ tương tác thể hiện chuỗi doanh thu thực tế qua các tháng, hỗ trợ cảm ứng cử chỉ phóng to/thu nhỏ (Zoom/Pinch) và xem chi tiết điểm số liệu.", "Cao", "TV5: Trần Công Tú"),
    ("FR-31", "Trung tâm quản trị hệ thống 9 mẫu báo cáo chuyên sâu đa phân hệ", "Cung cấp danh mục 9 báo cáo: BC01 Nhập hàng, BC02 Đại lý, BC03 Cơ cấu xuất, BC04 Đổi trả, BC05 Tồn chậm luân chuyển, BC06 Lợi nhuận gộp, BC07 Công nợ, BC08 Dòng tiền, BC09 Audit.", "Cao", "TV5: Trần Công Tú"),
    ("FR-32", "Bộ lọc thời gian linh hoạt đa chiều theo nhu cầu phân tích", "Cho phép người dùng lọc số liệu theo: Hôm nay, 7 ngày qua, Tháng này, hoặc tùy chọn Khoảng ngày bắt đầu - kết thúc bất kỳ để tái kết xuất báo cáo.", "Cao", "TV5: Trần Công Tú"),
    ("FR-33", "Cơ chế kết xuất báo cáo dữ liệu dạng tệp tin CSV chuẩn Unicode", "Lớp ReportExportManager chuyển đổi cấu trúc bảng báo cáo thành chuỗi CSV định dạng UTF-8 kèm BOM, lưu trực tiếp vào thư mục Downloads/ChronoVault.", "Cao", "TV5: Trần Công Tú"),
    ("FR-34", "Cơ chế in ấn báo cáo chuẩn khổ giấy A4 qua Android PrintManager", "Lớp ReportPrintManager kết xuất mã HTML/CSS chuẩn trang in, gửi tới dịch vụ PrintManager của hệ điều hành để xem trước và in qua máy in Wi-Fi hoặc xuất PDF.", "Cao", "TV5: Trần Công Tú"),
    ("FR-35", "Báo cáo Dòng tiền thuần và Phân tích Lợi nhuận gộp kênh B2B", "Bóc tách doanh thu ghi nhận dồn tích với dòng tiền thực thu - thực chi; tính toán tỷ suất lợi nhuận gộp từng mã sản phẩm sau khi trừ giá vốn đích danh.", "Cao", "TV5: Trần Công Tú")
]

SEC2_NFR_DATA = [
    ("NFR-01", "Hiệu năng phản hồi giao diện (Response Time)", "Thời gian phản hồi cho các thao tác chuyển tab, mở danh sách hàng hóa và truy vấn lọc dữ liệu không được vượt quá 200ms trên máy ảo và thiết bị thật.", "Cao", "Kiến trúc Coroutines & Room Flow"),
    ("NFR-02", "Tốc độ nhận diện Camera Barcode Scanner", "Thời gian phân tích và giải mã mã vạch/QR Code qua Camera Google ML Kit phải đạt dưới 100ms trong điều kiện ánh sáng phòng tiêu chuẩn.", "Cao", "Google ML Kit Barcode API"),
    ("NFR-03", "Bảo mật xác thực & Mã hóa mật khẩu", "Mật khẩu người dùng không được lưu dạng plain text mà bắt buộc phải băm bằng thuật toán SHA-256 kèm muối (Salt) hoặc PBKDF2 trước khi lưu vào SQLite.", "Rất cao", "Mã hóa bảo mật cấp ứng dụng"),
    ("NFR-04", "Kiểm soát phân quyền nghiêm ngặt (RBAC)", "Mọi lời gọi hàm truy cập dữ liệu nhạy cảm (như duyệt đơn xuất kho, thanh toán công nợ, xóa tài khoản) đều phải kiểm tra quyền hạn SessionManager tại tầng ViewModel.", "Rất cao", "Ma trận phân quyền RBAC 5 Roles"),
    ("NFR-05", "Tính toàn vẹn giao dịch CSDL (ACID Transactions)", "Các thao tác cập nhật đa bảng (ví dụ: Xuất kho = Đổi trạng thái Serial + Trừ tồn kho + Tăng công nợ + Ghi thẻ kho) bắt buộc bọc trong `@Transaction` để tự động Rollback khi có lỗi.", "Rất cao", "Room Database Transaction"),
    ("NFR-06", "Xử lý đa luồng & Chống khóa giao diện (Non-blocking UI)", "Toàn bộ tác vụ I/O đĩa đọc ghi SQLite và xử lý báo cáo nặng phải chạy trên luồng nền (`Dispatchers.IO`), đảm bảo luồng chính (`Dispatchers.Main`) luôn duy trì 60 FPS mượt mà.", "Cao", "Kotlin Coroutines & Flow"),
    ("NFR-07", "Tính sẵn sàng cao & Hoạt động độc lập (Offline-first)", "Hệ thống hoạt động trơn tru 100% các nghiệp vụ quét mã, kiểm kê và xuất nhập kho ngay cả khi mất kết nối Internet nhờ kiến trúc CSDL SQLite Room nhúng cục bộ.", "Cao", "Kiến trúc Offline-first"),
    ("NFR-08", "Khả năng mở rộng dung lượng (Database Scalability)", "CSDL Room được tối ưu hóa với các chỉ mục (Indices) trên các cột truy vấn thường xuyên, đảm bảo tốc độ tìm kiếm không suy giảm khi dung lượng kho vượt 100.000 Serial.", "Trung bình", "Chiến lược đánh chỉ mục Index"),
    ("NFR-09", "Công thái học & Giao diện Luxury Horology Dark Mode", "Giao diện tuân thủ Material Design 3 với bảng màu Luxury tối ưu cho kho vận: Xanh Navy (#1B365D), Vàng Gold (#C59B27), nền tối chống mỏi mắt cho nhân viên làm ca đêm.", "Trung bình", "Material Design 3 & Styling"),
    ("NFR-10", "Tính bất biến và Kiểm toán toàn diện (Auditability)", "Bảng `system_audit_logs` được thiết kế theo nguyên tắc Append-only (chỉ thêm mới, không bao giờ sửa hoặc xóa), lưu vết chính xác Timestamp, Actor, Thao tác và Dữ liệu trước/sau.", "Rất cao", "Audit Trail Ledger Engine")
]

# ==============================================================================
# MỤC 3: PHÂN TÍCH ĐỐI TƯỢNG (ENTITIES) VÀ PHÂN HỆ (SUBSYSTEMS)
# ==============================================================================

SEC3_ENTITIES_DATA = [
    ("ENT-01", "User (Người dùng hệ thống)", "Quản lý thông tin tài khoản nhân viên, thủ kho, kế toán và lãnh đạo vận hành hệ thống WMS.", "user_id, username, full_name, email, password_hash, role_code, is_active", 
     "• N-1 với Role (ENT-02): Mỗi tài khoản liên kết chặt chẽ với duy nhất 1 vai trò phân quyền qua khóa ngoại role_code.\n• 1-N với InboundReceipt (ENT-07): 1 người dùng lập hoặc phê duyệt nhiều chứng từ nhập kho.\n• 1-N với OutboundOrder (ENT-11): 1 nhân viên phụ trách soạn hàng hoặc xác nhận đóng kiện nhiều đơn xuất kho B2B.\n• 1-N với StockAudit (ENT-13): Tham gia kiểm kê với tư cách nhân viên quét mã (auditor_id) hoặc thủ kho ký duyệt cân bằng (manager_id).\n• 1-N với StockCard (ENT-14): Lưu mã nhân viên thực hiện (performer_id) trên từng dòng thẻ kho.\n• 1-N với SystemAuditLog: Ghi nhận toàn bộ vết lịch sử đăng nhập và thao tác hệ thống."),
    
    ("ENT-02", "Role (Vai trò phân quyền RBAC)", "Định nghĩa 5 nhóm vai trò nghiệp vụ kiểm soát truy cập và thẩm quyền tác nghiệp trong toàn hệ thống.", "role_code, role_name, description, permissions_json", 
     "• 1-N với User (ENT-01): Một vai trò được cấp phát cho nhiều tài khoản người dùng.\n• Ràng buộc toàn vẹn: Khóa ngoại role_code trong bảng users tham chiếu đến roles(role_code) với quy tắc RESTRICT (không cho phép xóa vai trò khi đang có người dùng đảm nhiệm). Hệ thống quản lý 5 vai trò bất biến: SYSTEM_ADMIN, STORE_OWNER, WAREHOUSE_MANAGER, OPERATIONS_STAFF, ACCOUNTANT."),
    
    ("ENT-03", "Product (Mẫu đồng hồ Master Data)", "Lưu trữ Master Data thông số kỹ thuật chuẩn hóa của danh mục đồng hồ cao cấp Thụy Sỹ và quốc tế.", "sku, name, brand, collection, wholesale_price, conversion_rate, min_stock_alert", 
     "• N-1 với Brand (ENT-04): Thuộc về duy nhất 1 thương hiệu chế tác chính hãng qua Product.brand.\n• N-1 với UnitOfMeasure (ENT-05): Áp dụng quy tắc đóng gói quy đổi Thùng/Kiện ra Chiếc lẻ theo conversion_rate.\n• 1-N với SerialEntity (ENT-08): Một mẫu đồng hồ quản lý danh mục nhiều mã Serial độc bản thực tế trong kho (SerialEntity.product_sku -> Product.sku).\n• 1-N với InboundReceiptDetail & OutboundOrderDetail: Xuất hiện trên nhiều dòng chi tiết chứng từ nhập và xuất hàng.\n• 1-N với StockCard (ENT-14): Theo dõi dòng biến động nhập-xuất-tồn tổng hợp của từng SKU."),
    
    ("ENT-04", "Brand (Thương hiệu chế tác)", "Danh bạ các hãng đồng hồ xa xỉ chính ngạch (Rolex, Patek Philippe, Audemars Piguet, Omega, Cartier...).", "brand_id, brand_code, name, country_of_origin, website", 
     "• 1-N với Product (ENT-03): Một thương hiệu xa xỉ sở hữu danh mục nhiều dòng sản phẩm SKU khác nhau.\n• N-N với Supplier (ENT-06): Một thương hiệu có thể được cung cấp bởi nhiều nhà nhập khẩu ủy quyền và ngược lại một đối tác phân phối có thể cung cấp nhiều thương hiệu."),
    
    ("ENT-05", "UnitOfMeasure (Quy cách ĐVT)", "Định nghĩa các cấp đơn vị tính đóng gói (Chiếc lẻ cơ sở, Thùng carton vận chuyển, Hộp bảo quản đặc biệt).", "uom_id, uom_code, uom_name, is_base_unit, description", 
     "• 1-N với Product (ENT-03): Quy định hệ số đóng gói quy đổi (ví dụ: 1 Thùng = 10 hoặc 12 Chiếc) và ngưỡng đặt hàng tối thiểu (MOQ) cho từng sản phẩm.\n• 1-N với InboundReceipt & OutboundOrder: Đóng vai trò là đơn vị đo lường giao dịch trên các chứng từ logistics kho vận."),
    
    ("ENT-06", "Supplier (Nhà cung cấp quốc tế)", "Hồ sơ pháp nhân các đối tác sản xuất và phân phối ủy quyền quốc tế kèm sổ theo dõi nợ phải trả.", "supplier_id, supplier_code, name, tax_code, current_debt, bank_account", 
     "• 1-N với InboundReceipt (ENT-07): Một nhà cung cấp phát hành nhiều lô hàng nhập khẩu (InboundReceipt.supplier_id).\n• 1-N với PaymentVoucher (ENT-09): Tiếp nhận các khoản thanh toán công nợ qua ủy nhiệm chi, làm giảm trừ số dư current_debt.\n• 1-N với DefectiveReturn: Tiếp nhận các sản phẩm lỗi kỹ thuật xuất trả bảo hành, cấn trừ công nợ phải trả."),
    
    ("ENT-07", "InboundReceipt (Phiếu nhập kho lô hàng)", "Chứng từ pháp lý ghi nhận lô hàng đồng hồ nhập khẩu, chi phí logistics và danh sách Serial thực nhận.", "receipt_id, receipt_code, supplier_id, total_amount, status, created_at", 
     "• N-1 với Supplier (ENT-06): Thuộc về duy nhất 1 Nhà cung cấp đối tác.\n• N-1 với User (ENT-01): Lập bởi Nhân viên kho và ký duyệt bởi Thủ kho/Chủ cửa hàng.\n• 1-N với SerialEntity (ENT-08): Kích hoạt khởi tạo và ghi nhận giá vốn đích danh cho toàn bộ danh sách mã Serial của lô hàng.\n• 1-N với StockCard (ENT-14): Tự động phát sinh các bút toán ghi tăng Thẻ kho loại INBOUND."),
    
    ("ENT-08", "SerialEntity (Mã Serial định danh độc bản)", "Định danh duy nhất 100% từng chiếc đồng hồ cơ khí trong kho - Trái tim điều hành của ChronoVault WMS.", "serial_id, serial_number, product_sku, specific_cost, status, bin_location_id", 
     "• N-1 với Product (ENT-03): Thuộc về duy nhất 1 mẫu mã đồng hồ SKU xác định.\n• N-1 với InboundReceipt (ENT-07): Ghi vết nhập kho từ chứng từ gốc nào để hạch toán giá vốn đích danh.\n• N-1 với BinLocation (ENT-12): Đang được lưu trữ tại đúng 1 ô kệ vị trí kho tủ sắt (bin_location_id).\n• N-1 với OutboundOrder (ENT-11): Gắn kết và khóa giữ chỗ RESERVED trong 1 đơn xuất kho B2B khi được kế toán duyệt.\n• 1-N với StockCard (ENT-14): Ghi nhận toàn bộ 6 bước chuyển dịch trạng thái vật lý trong suốt chu kỳ sống của sản phẩm."),
    
    ("ENT-09", "PaymentVoucher (Phiếu chi thanh toán NCC)", "Chứng từ kế toán ủy nhiệm chi thanh toán công nợ tiền mua hàng cho các đối tác Nhà cung cấp.", "voucher_id, voucher_code, supplier_id, payment_amount, payment_method", 
     "• N-1 với Supplier (ENT-06): Giảm trừ trực tiếp số dư nợ phải trả của nhà cung cấp thụ hưởng.\n• N-1 với User (ENT-01): Do Kế toán kho (ACCOUNTANT) lập và Chủ cửa hàng (STORE_OWNER) ký duyệt theo nguyên tắc kiểm soát 4 mắt.\n• 1-1 / 1-N với DashboardKPI (ENT-15): Cập nhật chỉ số dòng tiền xuất quỹ thực tế (Cash-out) trong phân hệ tài chính."),
    
    ("ENT-10", "Dealer (Đại lý phân phối B2B)", "Hồ sơ đối tác đại lý tiếp nhận phân phối độc quyền, cấp bậc VIP và kiểm soát hạn mức tín dụng nợ.", "dealer_id, dealer_code, name, tier, credit_limit, current_debt, discount_rate", 
     "• 1-N với OutboundOrder (ENT-11): Một đại lý phát sinh nhiều đơn đặt hàng mua sỉ. Ràng buộc tín dụng tự động: current_debt + order_total <= credit_limit.\n• 1-N với DealerReceipt (Phiếu thu tiền đại lý): Ghi nhận các đợt nộp tiền thanh toán cấn trừ nợ, làm giảm current_debt và khôi phục hạn mức khả dụng."),
    
    ("ENT-11", "OutboundOrder (Lệnh xuất kho B2B)", "Chứng từ xuất kho phân phối đại lý B2B kèm cơ chế khóa giữ chỗ tồn kho và đối soát Serial khi đóng kiện.", "order_id, order_code, dealer_id, total_amount, reservation_status, order_status", 
     "• N-1 với Dealer (ENT-10): Xuất bán buôn cho duy nhất 1 pháp nhân đại lý đối tác.\n• N-1 với User (ENT-01): Tạo bởi Nhân viên xuất kho, duyệt bởi Kế toán/Chủ kho, đóng kiện xác nhận bởi Thủ kho.\n• 1-N với SerialEntity (ENT-08): Khóa giữ chỗ danh sách Serial (RESERVED) và xuất bán (SOLD) khi quét camera đóng thùng.\n• 1-N với StockCard (ENT-14): Phát sinh bút toán ghi giảm Thẻ kho loại OUTBOUND."),
    
    ("ENT-12", "BinLocation (Vị trí ô kệ tủ sắt K1/K2)", "Quản lý ma trận ngăn kệ tủ sắt chống trộm K1/K2, sức chứa tối đa và màu sắc cảnh báo trực quan.", "bin_id, rack_code, bin_code, zone_type, max_capacity, current_quantity, status_color", 
     "• 1-N với SerialEntity (ENT-08): Một ô kệ lưu trữ nhiều mã Serial đồng hồ (Ràng buộc sức chứa: current_quantity <= max_capacity).\n• 1-N với StockAudit (ENT-13): Đóng vai trò là đơn vị phạm vi vật lý để tiến hành các đợt kiểm kê đối soát định kỳ hoặc đột xuất."),
    
    ("ENT-13", "StockAudit (Đợt kiểm kê & Biên bản)", "Lưu trữ đợt kiểm kho theo phạm vi ô kệ, kết quả đối soát tự động tập hợp và biên bản xử lý chênh lệch.", "audit_id, audit_code, bin_code, auditor_id, manager_id, status, matched_count, surplus_count, deficit_count", 
     "• N-1 với BinLocation (ENT-12): Gắn liền với 1 vị trí ngăn kệ cụ thể cần đối soát số liệu.\n• N-1 với User (ENT-01): Liên kết 2 tài khoản tham gia: auditor_id (Nhân viên dùng camera quét thực tế) và manager_id (Thủ kho ký duyệt cân bằng).\n• 1-N với SerialEntity (ENT-08): So khớp tập hợp Serial thực tế quét được với danh sách sổ sách WMS (Khớp đúng, Thừa kho, Thiếu kho)."),
    
    ("ENT-14", "StockCard (Sổ Thẻ kho điện tử)", "Nhật ký kế toán biến động tồn kho (+/-) theo trục thời gian, liên kết mã chứng từ gốc phục vụ kiểm toán.", "card_id, serial_number, movement_type, reference_doc, quantity_change, closing_stock, performer_id", 
     "• N-1 với SerialEntity (ENT-08) & Product (ENT-03): Ghi nhận lịch sử chi tiết cho từng chiếc đồng hồ hoặc từng mã SKU.\n• N-1 với User (ENT-01): Ghi nhận mã nhân sự thực thi thao tác luân chuyển kho (performer_id).\n• N-1 với InboundReceipt, OutboundOrder, StockAudit: Liên kết mã chứng từ gốc (reference_doc) để bảo đảm tính toàn vẹn kiểm toán."),
    
    ("ENT-15", "DashboardKPI (Chỉ số điều hành thời gian thực)", "Bảng chỉ số tổng hợp hiệu năng hoạt động của toàn bộ kho vận theo thời gian thực.", "total_stock_value, monthly_revenue, new_orders_count, available_stock, return_rate", 
     "• Quan hệ tổng hợp (Aggregation View): Không lưu trữ bản ghi độc lập mà được tính toán động (Aggregation) từ: SerialEntity (tổng giá trị tồn kho, tồn khả dụng), OutboundOrder (doanh thu, đơn mới), InboundReceipt (chi phí nhập), và Dealer (công nợ)."),
    
    ("ENT-16", "ReportTable (Bảng dữ liệu báo cáo chuyên sâu)", "Cấu trúc dữ liệu trung gian chuẩn hóa phục vụ hiển thị 9 báo cáo chuyên sâu và xuất tệp CSV/In ấn A4.", "report_code, title, generated_at, filter_date_range, rows, summary_metrics", 
     "• Quan hệ kết xuất (Projection View): Trích xuất và tổng hợp dữ liệu từ Product, SerialEntity, InboundReceipt, OutboundOrder, Supplier, Dealer, StockCard để cung cấp các báo cáo phân tích quản trị chuyên sâu.")
]

SEC3_SUBSYSTEMS_DATA = [
    ("MOD-01", "Quản trị Hệ thống & Danh mục Luxury Horology\n(Phan Bá Hải Bình phụ trách)", 
     "Đảm bảo an ninh thông tin, quản lý định danh người dùng, cấp phát phân quyền theo ma trận RBAC 5 vai trò và giám sát toàn bộ hoạt động kho vận thông qua nhật ký Audit Log Trail bất biến; Thiết lập và chuẩn hóa Master Data danh mục đồng hồ cao cấp với đầy đủ 12 thông số kỹ thuật xa xỉ phẩm; Cấu hình quy cách đóng gói quy đổi ĐVT 2 cấp (Thùng - Chiếc) và thiết lập ngưỡng tồn kho an toàn Min/Max.", 
     "User, Role, Product, Brand, UnitOfMeasure, SystemAuditLog", 
     "• F1.1: Quản trị tài khoản, phiên làm việc SessionManager và phân quyền RBAC 5 vai trò.\n• F1.2: Quản lý danh mục mẫu đồng hồ Luxury Horology Master Data.\n• F1.3: Cấu hình tỷ lệ quy đổi ĐVT đa cấp và cảnh báo ngưỡng tồn kho an toàn."),

    ("MOD-02", "Quản lý Đối tác NCC & Nhập kho Quy đổi ĐVT\n(Nguyễn Đắc Quân phụ trách)", 
     "Quản lý hồ sơ đối tác Nhà cung cấp quốc tế, theo dõi công nợ phải trả theo thời gian thực; Tiếp nhận chứng từ lô hàng nhập khẩu từ hãng chế tác, tự động quy đổi số lượng Thùng ra số chiếc lẻ; Sử dụng Camera Google ML Kit quét mã Serial 100% từng hộp đồng hồ với cơ chế chống trùng 2 cấp; Áp dụng thuật toán phân bổ chi phí logistics hải quan tính giá vốn đích danh; Thực thi quy trình cách ly và xuất trả hàng lỗi kỹ thuật.", 
     "Supplier, InboundReceipt, InboundReceiptDetail, SerialEntity, PaymentVoucher, StockCard", 
     "• F2.1: Quản lý hồ sơ Nhà cung cấp và sổ chi tiết công nợ phải trả.\n• F2.2: Tiếp nhận lô hàng nhập khẩu và tự động quy đổi ĐVT Thùng -> Chiếc.\n• F2.3: Quét mã vạch Serial 100% bằng Camera ML Kit và kiểm soát chống trùng lặp mã.\n• F2.4: Thuật toán phân bổ chi phí logistics và tính giá vốn đích danh từng Serial.\n• F2.5: Quy trình lập phiếu xuất trả hàng lỗi kỹ thuật cho Nhà cung cấp."),

    ("MOD-03", "Đối Tác Đại Lý & Quản Lý Xuất Kho B2B\n(Tô Đức Thảo phụ trách)", 
     "Quản lý hồ sơ đại lý B2B ủy quyền, phân cấp VIP, thiết lập hạn mức tín dụng công nợ và tự động khóa nút duyệt đơn khi vượt hạn mức tín dụng; Khởi tạo đơn xuất kho B2B và kích hoạt cơ chế Reservation Engine khóa giữ chỗ Serial tức thời; Điều phối quy trình xuất kho 2 bước (Picking List soạn hàng & Dispatch đóng kiện); Dùng Camera ML Kit quét đối soát 100% Serial thực tế, loại trừ hàng lỗi; In phiếu giao nhận A4 và thu hồi nợ đại lý.", 
     "Dealer, OutboundOrder, OutboundOrderDetail, SerialEntity, DealerReceipt, StockCard", 
     "• F3.1: Quản trị đại lý B2B, phân cấp VIP và kiểm soát hạn mức tín dụng công nợ.\n• F3.2: Khởi tạo đơn xuất kho B2B, kiểm tra MOQ và cơ chế Khóa giữ chỗ Reservation.\n• F3.3: Quy trình xuất kho 2 bước (Picking List soạn hàng & Dispatch đóng kiện).\n• F3.4: Quét Camera đối soát Serial 100% thực xuất, chặn hàng lỗi DEFECTIVE.\n• F3.5: Kết xuất và in ấn Phiếu xuất kho A4 kiêm Biên bản bàn giao, thu hồi nợ đại lý."),

    ("MOD-04", "Quản lý Tồn kho Nội bộ, Sơ đồ Kệ & Kiểm kê\n(Võ Công Tâm phụ trách)", 
     "Tổ chức và quản lý tồn kho theo 3 trạng thái chất lượng (Hàng mới, Trưng bày, Hàng lỗi) kèm lý do kỹ thuật; Quản lý trực quan ma trận ngăn kệ tủ sắt chống trộm K1/K2 với 3 màu sắc trạng thái Xanh/Vàng/Đỏ; Điều chuyển ngăn kệ nội bộ bằng quét mã vạch 2 bước; Chủ trì quy trình kiểm kê kho thực tế 5 bước có cơ chế khóa sổ tạm thời và thuật toán đối soát tập hợp Khớp/Thừa/Thiếu; Thiết lập Sổ Thẻ kho điện tử truy vết 100% vòng đời.", 
     "BinLocation, SerialEntity, StockAudit, StockCard, Product, User", 
     "• F4.1: Phân luồng tồn kho 3 trạng thái chất lượng nghiêm ngặt và lưu Audit Log.\n• F4.2: Quản trị ma trận ô kệ tủ sắt K1/K2 và trực quan hóa cảnh báo màu sắc.\n• F4.3: Điều chuyển ngăn kệ nội bộ bằng quét mã vạch 2 bước (Serial + Ô Bin).\n• F4.4: Quy trình kiểm kê thực tế 5 bước, khóa sổ tạm thời và thuật toán đối soát tự động.\n• F4.5: Sổ Thẻ kho điện tử truy vết 100% vòng đời luân chuyển sản phẩm."),

    ("MOD-05", "Executive BI Dashboard & Hệ thống 9 Báo cáo\n(Trần Công Tú phụ trách)", 
     "Bảng điều khiển Executive BI Dashboard đo lường 5 chỉ số KPI điều hành thời gian thực (Giá trị tài sản kho, Doanh thu xuất kho, Đơn hàng mới, Tồn khả dụng, Tỷ lệ đổi trả); Trực quan hóa chuỗi doanh thu 6 tháng bằng biểu đồ tương tác MPAndroidChart; Trung tâm 9 báo cáo chuyên sâu đa phân hệ; Bộ lọc thời gian linh hoạt đa chiều; Cơ chế kết xuất tệp CSV lưu Downloads và in ấn tài liệu A4 qua Android PrintManager.", 
     "DashboardKPI, ReportTable, SerialEntity, OutboundOrder, InboundReceipt, Dealer, Supplier", 
     "• F5.1: Executive BI Dashboard đo lường 5 chỉ số KPI điều hành thời gian thực.\n• F5.2: Biểu đồ đường xu hướng doanh thu 6 tháng liên tiếp bằng MPAndroidChart.\n• F5.3: Trung tâm quản trị hệ thống 9 mẫu báo cáo chuyên sâu đa phân hệ.\n• F5.4: Bộ lọc thời gian linh hoạt đa chiều và tái kết xuất báo cáo tức thời.\n• F5.5: Cơ chế kết xuất dữ liệu CSV chuẩn Unicode và in ấn phiếu báo cáo A4.")
]

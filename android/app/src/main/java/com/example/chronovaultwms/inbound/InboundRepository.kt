package com.example.chronovaultwms.inbound

import androidx.room.withTransaction
import com.example.chronovaultwms.core.database.AuditLogEntity
import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.database.SerialEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class InboundRepository(private val db: ChronoVaultDatabase) {
    private val dao get() = db.inboundDao()
    private fun now() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
    private fun requireWarehouseOperator(role: String, username: String = "") {
        require(com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canOperateInbound(role, username)) {
            "Chỉ Nhân viên nhập kho mới được phép lập hồ sơ NCC, PO, phiếu nhập nháp và quét Serial nhập."
        }
    }

    suspend fun suppliers() = dao.getSuppliers()
    suspend fun purchaseOrders() = dao.getPurchaseOrders()
    suspend fun receipts() = dao.getReceipts()
    suspend fun scans(receiptCode: String) = dao.getScans(receiptCode)

    suspend fun addSupplier(supplier: InboundSupplierEntity, actor: String, role: String, username: String = "") = db.withTransaction {
        requireWarehouseOperator(role, username)
        require(supplier.supplierCode.isNotBlank() && supplier.legalName.isNotBlank() && supplier.taxCode.isNotBlank()) { "Mã, tên pháp nhân và mã số thuế là bắt buộc" }
        require(dao.getSupplier(supplier.supplierCode.trim()) == null) { "Mã nhà cung cấp đã tồn tại" }
        require(dao.getSupplierByTaxCode(supplier.taxCode.trim()) == null) { "Mã số thuế đã tồn tại" }
        dao.insertSupplier(supplier.copy(supplierCode = supplier.supplierCode.trim(), legalName = supplier.legalName.trim(), taxCode = supplier.taxCode.trim()))
        db.auditLogDao().insertLog(AuditLogEntity(timestamp=now(), actorName=actor, role=role, action="TẠO NHÀ CUNG CẤP", details="${supplier.supplierCode} - ${supplier.legalName}"))
    }

    suspend fun createPurchaseOrder(order: InboundPurchaseOrderEntity, actor: String, role: String, username: String = "") = db.withTransaction {
        requireWarehouseOperator(role, username)
        require(order.purchaseOrderCode.isNotBlank() && order.expectedPieces > 0 && order.conversionRate > 0) { "Mã PO và số lượng quy đổi phải hợp lệ" }
        require(order.expectedPieces == order.boxes * order.conversionRate + order.loosePieces) { "Số lượng PO không khớp quy đổi thùng/chiếc" }
        require(order.boxes >= 0 && order.loosePieces >= 0) { "Số lượng không được âm" }
        require(listOf(order.purchaseUnitCost, order.estimatedShippingFee, order.estimatedCustomsTax, order.estimatedInsuranceFee).all { it >= 0.0 }) { "Chi phí dự kiến không được âm" }
        require(dao.getSupplier(order.supplierCode) != null) { "Nhà cung cấp không tồn tại" }
        require(db.productDao().getProductByCode(order.productCode) != null) { "SKU không tồn tại" }
        dao.insertPurchaseOrder(order)
        db.auditLogDao().insertLog(AuditLogEntity(timestamp=now(), actorName=actor, role=role, action="LẬP ĐƠN MUA HÀNG", details="${order.purchaseOrderCode} · ${order.supplierName} · ${order.productCode} · ${order.expectedPieces} chiếc"))
    }

    suspend fun createReceipt(receipt: InboundReceiptEntity, actor: String, role: String, username: String = "") = db.withTransaction {
        requireWarehouseOperator(role, username)
        require(receipt.expectedPieces > 0 && receipt.boxes >= 0 && receipt.loosePieces >= 0 && receipt.conversionRate > 0) { "Số lượng hoặc hệ số quy đổi không hợp lệ" }
        require(receipt.expectedPieces == receipt.boxes * receipt.conversionRate + receipt.loosePieces) { "Tổng chiếc phải bằng số thùng × hệ số + số chiếc lẻ" }
        require(receipt.invoiceNumber.isNotBlank() && receipt.warehouseLocation.isNotBlank()) { "Cần nhập số hóa đơn và vị trí lưu kho" }
        require(receipt.purchaseOrderNumber.isNotBlank()) { "Phiếu nhập phải liên kết với đơn mua PO" }
        require(listOf(receipt.purchaseUnitCost, receipt.shippingFee, receipt.customsTax, receipt.insuranceFee).all { it >= 0.0 }) { "Chi phí không được âm" }
        require(dao.getSupplier(receipt.supplierCode) != null) { "Nhà cung cấp không còn tồn tại" }
        require(db.productDao().getProductByCode(receipt.productCode) != null) { "Không tìm thấy SKU trong danh mục" }
        val order = dao.getPurchaseOrder(receipt.purchaseOrderNumber) ?: error("Không tìm thấy đơn mua PO")
        require(order.status in setOf("OPEN", "PARTIAL")) { "Đơn mua PO không còn nhận hàng" }
        require(order.supplierCode == receipt.supplierCode && order.productCode == receipt.productCode) { "Nhà cung cấp hoặc SKU không khớp PO" }
        require(receipt.expectedPieces <= order.expectedPieces - dao.receiptPiecesForPurchaseOrder(order.purchaseOrderCode)) { "Số lượng phiếu vượt số lượng còn lại của PO" }
        dao.insertReceipt(receipt)
        db.auditLogDao().insertLog(AuditLogEntity(timestamp=now(), actorName=actor, role=role, action="TẠO PHIẾU NHẬP NHÁP", details="${receipt.receiptCode} · ${receipt.expectedPieces} chiếc · hóa đơn ${receipt.invoiceNumber}"))
    }

    suspend fun addSerial(receiptCode: String, serialNumber: String, actor: String, role: String, username: String = "") = db.withTransaction {
        requireWarehouseOperator(role, username)
        val receipt = dao.getReceipt(receiptCode) ?: error("Không tìm thấy phiếu nhập")
        require(receipt.status == "DRAFT") { "Phiếu đã duyệt, không thể quét thêm" }
        require(dao.scanCount(receiptCode) < receipt.expectedPieces) { "Đã đủ số serial theo chứng từ" }
        val serial = serialNumber.trim()
        require(serial.isNotBlank()) { "Serial không được để trống" }
        require(db.serialDao().getSerialByNumber(serial) == null && dao.scanExists(serial) == 0) { "Serial đã tồn tại trong hệ thống hoặc phiếu nhập khác" }
        val scannedAt = now()
        dao.insertScan(InboundScanEntity(receiptCode, serial, scannedAt))
        db.auditLogDao().insertLog(AuditLogEntity(timestamp=scannedAt, actorName=actor, role=role, action="QUÉT SERIAL NHẬP KHO", details="$receiptCode · $serial"))
    }


    suspend fun paySupplier(supplierCode: String, amount: Double, method: String, reference: String, actor: String, role: String) = db.withTransaction {
        require(role in setOf("ACCOUNTANT", "STORE_OWNER")) { "Chỉ Kế toán hoặc Chủ cửa hàng mới có quyền thanh toán công nợ NCC" }
        require(amount > 0.0) { "Số tiền thanh toán phải lớn hơn 0" }
        val supplier = dao.getSupplier(supplierCode) ?: error("Không tìm thấy nhà cung cấp")
        require(amount <= supplier.payableBalance) { "Số tiền vượt công nợ hiện tại (${supplier.payableBalance})" }
        val timestamp = now()
        dao.decreasePayable(supplierCode, amount)
        dao.insertPayment(InboundSupplierPaymentEntity("PAY-${System.currentTimeMillis()}", supplierCode, amount, method, reference, timestamp, actor))
        db.auditLogDao().insertLog(
            AuditLogEntity(
                timestamp = timestamp,
                actorName = actor,
                role = role,
                action = "THANH TOÁN NHÀ CUNG CẤP",
                details = "${supplier.legalName} · ${"%.2f".format(Locale.US, amount)} · $method · $reference",
                ipAddress = com.example.chronovaultwms.core.security.DeviceNetworkUtils.getTerminalSignature(),
                severity = "INFO",
                module = "TV5_DASHBOARD"
            )
        )
    }

    suspend fun returnDefective(supplier: InboundSupplierEntity, serialNumber: String, creditAmount: Double, reference: String, actor: String, role: String, username: String = "") = db.withTransaction {
        requireWarehouseOperator(role, username)
        require(creditAmount >= 0.0) { "Khoản giảm trừ không được âm" }
        require(reference.isNotBlank()) { "Cần số credit note hoặc biên bản trả hàng" }
        val serial = db.serialDao().getSerialByNumber(serialNumber.trim()) ?: error("Không tìm thấy serial")
        require(serial.status == "DEFECTIVE" || serial.status == "DEFECT") { "Serial phải ở trạng thái hàng lỗi trước khi trả" }
        require(serial.supplierName.equals(supplier.legalName, ignoreCase = true)) { "Serial không thuộc nhà cung cấp đã chọn" }
        require(dao.returnExists(serial.serialNumber) == 0) { "Serial đã được lập trả NCC" }
        val supplierRecord = dao.getSupplier(supplier.supplierCode) ?: error("Nhà cung cấp không tồn tại")
        require(creditAmount <= supplierRecord.payableBalance) { "Khoản giảm trừ lớn hơn công nợ hiện tại" }
        val product = db.productDao().getProductByCode(serial.productCode) ?: error("Không tìm thấy SKU")
        require(product.stockQuantity > 0) { "Tồn kho SKU không hợp lệ" }
        val timestamp = now()
        db.serialDao().updateSerialQuality(serial.serialNumber, "RETURNED_TO_SUPPLIER", "Trả NCC ${supplier.supplierCode} · $reference")
        db.productDao().updateProduct(product.copy(stockQuantity=(product.stockQuantity - 1).coerceAtLeast(0)))
        dao.insertReturn(InboundSupplierReturnEntity("RTN-${System.currentTimeMillis()}", supplier.supplierCode, serial.serialNumber, serial.productCode, creditAmount, reference, timestamp, actor))
        if (creditAmount > 0.0) dao.decreasePayable(supplier.supplierCode, creditAmount)
        db.auditLogDao().insertLog(AuditLogEntity(timestamp=timestamp, actorName=actor, role=role, action="TRẢ HÀNG LỖI NHÀ CUNG CẤP", details="${serial.serialNumber} · ${supplier.legalName} · giảm trừ ${"%.2f".format(Locale.US, creditAmount)} · $reference"))
    }

    suspend fun approve(receiptCode: String, actor: String, role: String) = db.withTransaction {
        val receipt = dao.getReceipt(receiptCode) ?: error("Không tìm thấy phiếu nhập")
        require(receipt.status == "DRAFT") { "Phiếu không còn ở trạng thái nháp" }
        require(role in setOf("WAREHOUSE_MANAGER", "STORE_OWNER")) { "Chỉ Thủ kho hoặc Chủ cửa hàng được duyệt nhập" }
        require(receipt.createdBy.isBlank() || !receipt.createdBy.equals(actor, ignoreCase = true)) { "Người lập phiếu không được tự duyệt (kiểm soát hai người)" }
        val scans = dao.getScans(receiptCode)
        require(scans.size == receipt.expectedPieces) { "Cần quét đủ ${receipt.expectedPieces} serial; hiện có ${scans.size}" }
        val product = db.productDao().getProductByCode(receipt.productCode) ?: error("SKU không còn trong danh mục")
        require(scans.none { db.serialDao().getSerialByNumber(it.serialNumber) != null }) { "Có serial đã được nhập vào kho trong lúc đối soát; cần rà soát phiếu" }
        val cost = SpecificIdentificationCalculator.unitCost(receipt.purchaseUnitCost, receipt.shippingFee, receipt.customsTax, receipt.insuranceFee, receipt.expectedPieces)
        val importedAt = now()
        db.serialDao().insertAll(scans.map { SerialEntity(serialNumber=it.serialNumber, productCode=receipt.productCode, status="IN_STOCK", currentLocation=receipt.warehouseLocation, importDate=importedAt, unitCost=cost, supplierName=receipt.supplierName) })
        db.productDao().updateProduct(product.copy(stockQuantity=product.stockQuantity + receipt.expectedPieces))
        dao.increasePayable(receipt.supplierCode, receipt.purchaseUnitCost * receipt.expectedPieces)
        check(dao.markApproved(receiptCode, importedAt) == 1) { "Không thể duyệt phiếu nhập" }
        val order = dao.getPurchaseOrder(receipt.purchaseOrderNumber)
        if (order != null) {
            val approvedPieces = dao.approvedReceiptPiecesForPurchaseOrder(order.purchaseOrderCode)
            dao.updatePurchaseOrderStatus(order.purchaseOrderCode, if (approvedPieces >= order.expectedPieces) "RECEIVED" else "PARTIAL")
        }
        db.auditLogDao().insertLog(AuditLogEntity(timestamp=importedAt, actorName=actor, role=role, action="DUYỆT NHẬP KHO", details="${receiptCode}: ${scans.size} serial · ${receipt.productCode} · giá vốn/chiếc ${"%.2f".format(Locale.US, cost)} · công nợ hàng hóa tăng ${receipt.purchaseUnitCost * receipt.expectedPieces}"))
        cost
    }

    suspend fun deleteDraft(receiptCode: String, actor: String, role: String, username: String = "") = db.withTransaction {
        requireWarehouseOperator(role, username)
        val receipt = dao.getReceipt(receiptCode) ?: error("Không tìm thấy phiếu")
        require(receipt.status == "DRAFT") { "Chỉ xóa được phiếu nháp" }
        dao.deleteDraft(receiptCode)
        db.auditLogDao().insertLog(AuditLogEntity(timestamp=now(), actorName=actor, role=role, action="XÓA PHIẾU NHẬP NHÁP", details=receiptCode))
    }
}

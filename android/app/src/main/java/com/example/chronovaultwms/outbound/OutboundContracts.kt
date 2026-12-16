package com.example.chronovaultwms.outbound

import com.example.chronovaultwms.core.database.DealerEntity
import com.example.chronovaultwms.core.database.OutboundLineEntity
import com.example.chronovaultwms.core.database.OutboundOrderEntity
import com.example.chronovaultwms.core.database.ProductEntity
import com.example.chronovaultwms.core.database.SerialEntity
import java.util.Locale

data class OutboundActor(val name: String, val role: String, val username: String = "")

data class OutboundLineRequest(val productCode: String, val isBox: Boolean, val quantity: Int)

data class OutboundState(
    val dealers: List<DealerEntity>,
    val products: List<ProductEntity>,
    val orders: List<OutboundOrderEntity>,
    val serials: List<SerialEntity>,
    val dealerTerms: Map<String, OutboundTradeTerms> = emptyMap(),
    val orderTerms: Map<String, OutboundTradeTerms> = emptyMap(),
    val debts: List<OutboundDebtStatus> = emptyList(),
    val approvalIssues: Map<String, String> = emptyMap(),
    val lockedBins: Map<String, String> = emptyMap()
)

data class OutboundPick(
    val serialNumber: String,
    val productCode: String,
    val productName: String,
    val currentLocation: String,
    val importDate: String,
    val unitCost: Double,
    val lotNumber: Int
)

data class OutboundDocument(
    val code: String,
    val orderCode: String,
    val dealerName: String,
    val address: String,
    val createdAt: String,
    val createdBy: String,
    val approvedBy: String,
    val dispatchedBy: String,
    val carrier: String,
    val trackingNumber: String,
    val note: String,
    val serials: List<OutboundPick>,
    val lines: List<OutboundLineEntity>,
    val terms: OutboundTradeTerms = OutboundTradeTerms(),
    val totalAmount: Double = 0.0,
    val depositAmount: Double = 0.0,
    val dueDate: String = "Chưa ghi nhận"
)

/** Pure invariants also used by unit tests; no Android/session fallback grants mutation access. */
object WarehouseOutboundRules {
    private fun isOutboundOps(actor: OutboundActor): Boolean =
        com.example.chronovaultwms.core.auth.WorkflowRolePolicy.isOutboundSpecialist(actor.role, actor.username)

    fun canPrint(actor: OutboundActor) =
        actor.name.isNotBlank() && com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canPrintOutbound(actor.role, actor.username)

    fun requirePrinter(actor: OutboundActor) {
        require(canPrint(actor)) { "Chỉ Nhân viên xuất kho hoặc Thủ kho được in phiếu xuất." }
    }

    fun requireReceiptDraftCreator(actor: OutboundActor) {
        require(actor.name.isNotBlank() && (isOutboundOps(actor) || actor.role in setOf("ACCOUNTANT", "STORE_OWNER"))) {
            "Chỉ Nhân viên xuất kho, Kế toán hoặc Chủ cửa hàng được lập phiếu thu nháp."
        }
    }

    fun requireDealerEditor(actor: OutboundActor) {
        require(actor.name.isNotBlank() && com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canEditDealerProfile(actor.role, actor.username)) {
            "Chỉ Nhân viên xuất kho, Kế toán hoặc Chủ cửa hàng được sửa hồ sơ đại lý."
        }
    }

    fun requireDraftCreator(actor: OutboundActor) {
        require(actor.name.isNotBlank() && isOutboundOps(actor)) {
            "Chỉ Nhân viên xuất kho chuyên trách được lập lệnh xuất kho nháp (Chủ cửa hàng chỉ duyệt cấp cao)."
        }
    }

    fun requireOrderEditor(actor: OutboundActor) {
        require(actor.name.isNotBlank() && (isOutboundOps(actor) || actor.role in setOf("ACCOUNTANT", "STORE_OWNER"))) {
            "Chỉ Nhân viên xuất kho, Kế toán hoặc Chủ cửa hàng được sửa điều khoản/logistics lệnh nháp."
        }
    }

    fun requireOperator(actor: OutboundActor) {
        require(actor.name.isNotBlank() && isOutboundOps(actor)) {
            "Chỉ Nhân viên xuất kho chuyên trách được soạn hàng, quét Serial và xác nhận xuất bến."
        }
    }

    fun requireCancelPermitted(actor: OutboundActor) {
        require(actor.name.isNotBlank() && com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canCancelOutboundOrder(actor.role, actor.username)) {
            "Chỉ Nhân viên xuất kho, Kế toán hoặc Chủ cửa hàng được hủy lệnh xuất."
        }
    }

    fun requireManager(actor: OutboundActor) {
        require(actor.name.isNotBlank() && actor.role in setOf("WAREHOUSE_MANAGER", "STORE_OWNER")) {
            "Thao tác kho vật lý này cần Thủ kho hoặc Chủ cửa hàng xác nhận."
        }
    }

    fun requireFinanceApprover(actor: OutboundActor) {
        require(actor.name.isNotBlank() && actor.role in setOf("ACCOUNTANT", "STORE_OWNER")) {
            "Thao tác tài chính & duyệt hạn mức cần Kế toán hoặc Chủ cửa hàng xác nhận."
        }
    }
    fun convertQuantity(quantity: Int, isBox: Boolean, conversionRate: Int): Int {
        require(quantity > 0 && conversionRate > 0) { "Số lượng và hệ số quy đổi phải lớn hơn 0." }
        return try { if (isBox) Math.multiplyExact(quantity, conversionRate) else quantity }
        catch (_: ArithmeticException) { throw IllegalArgumentException("Số lượng quy đổi vượt giới hạn cho phép.") }
    }
    fun requireExactScanSet(required: List<String>, scanned: List<String>) {
        require(required.isNotEmpty()) { "Picking List chưa có dữ liệu." }
        val normalizedRequired = required.map { it.trim().uppercase(Locale.ROOT) }
        val normalizedScanned = scanned.map { it.trim().uppercase(Locale.ROOT) }
        require(normalizedScanned.distinct().size == normalizedScanned.size) { "Danh sách quét chứa Serial trùng lặp." }
        require(normalizedScanned.size == normalizedRequired.size && normalizedScanned.toSet() == normalizedRequired.toSet()) { "Phải quét đúng và đủ 100% Serial trong Picking List." }
    }
}

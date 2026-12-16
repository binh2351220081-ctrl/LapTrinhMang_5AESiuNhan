package com.example.chronovaultwms.core.auth

/**
 * Trung tâm định nghĩa ranh giới nghiệp vụ & chuỗi bàn giao (End-to-End Workflow)
 * cho 5 Tác nhân chuẩn SoD trong ChronoVault WMS:
 *  1. SYSTEM_ADMIN      : Quản trị hệ thống, RBAC, Phiên, Cấu hình & Danh mục nền
 *  2. STORE_OWNER       : Chủ cửa hàng — Giám sát KPI & Phê duyệt cấp cao/ngoại lệ (không làm tay chân lập nháp/quét)
 *  3. WAREHOUSE_MANAGER : Thủ kho điều hành — Ký duyệt nhập kho, quản lý kệ Bin, QC, Kiểm kê, Xuất khác & Nhận hàng trả về
 *  4. OPERATIONS_STAFF  : Tách chuyên trách rõ ràng theo tài khoản:
 *       - NV Nhập kho (@quan_inbound)  : Tạo NCC, lập PO, lập Phiếu nhập nháp, quét Serial nhập, lập Trả hàng lỗi NCC
 *       - NV Xuất kho (@thao_outbound) : Sửa liên hệ Đại lý, lập Lệnh xuất nháp, soạn hàng & quét Serial xuất bến, in phiếu
 *  5. ACCOUNTANT        : Kế toán kho & Công nợ — Dashboard/Báo cáo, xem & chi công nợ NCC, quản lý hạn mức/chiết khấu/cọc Đại lý,
 *                         duyệt tài chính lệnh xuất (DRAFT -> RESERVED) & thu hồi công nợ đại lý
 */
object WorkflowRolePolicy {

    fun isInboundSpecialist(role: String?, username: String?): Boolean {
        if (role != "OPERATIONS_STAFF") return false
        val u = username.orEmpty().trim().lowercase()
        // Tài khoản thao_outbound chỉ làm Xuất; quan_inbound và tài khoản OPS khác không gắn outbound làm Nhập
        return u != "thao_outbound" && !u.contains("outbound")
    }

    fun isOutboundSpecialist(role: String?, username: String?): Boolean {
        if (role != "OPERATIONS_STAFF") return false
        val u = username.orEmpty().trim().lowercase()
        // Tài khoản quan_inbound chỉ làm Nhập; thao_outbound và tài khoản OPS khác không gắn inbound làm Xuất
        return u != "quan_inbound" && !u.contains("inbound")
    }

    // ==================== 1. PHÂN HỆ NHẬP KHO (TV2) ====================

    /** NV Nhập kho trực tiếp tạo NCC, lập PO, lập phiếu nhập nháp, quét Serial nhập, xóa nháp, lập trả hàng lỗi NCC. */
    fun canOperateInbound(role: String?, username: String?): Boolean =
        isInboundSpecialist(role, username)

    /** Thủ kho ký duyệt nhập kho chính thức; Chủ cửa hàng duyệt cấp cao/ngoại lệ. */
    fun canApproveInbound(role: String?): Boolean =
        role in setOf("WAREHOUSE_MANAGER", "STORE_OWNER")

    /** Kế toán lập phiếu chi thanh toán công nợ NCC; Chủ cửa hàng duyệt chi cấp cao. */
    fun canPaySupplier(role: String?): Boolean =
        role in setOf("ACCOUNTANT", "STORE_OWNER")

    /** Ai được mở danh sách Nhà cung cấp & xem công nợ phải trả (kể cả chế độ chỉ xem). */
    fun canViewSuppliers(role: String?): Boolean =
        role in setOf("OPERATIONS_STAFF", "WAREHOUSE_MANAGER", "ACCOUNTANT", "STORE_OWNER")

    // ==================== 2. PHÂN HỆ XUẤT KHO B2B (TV3) ====================

    /** NV Xuất kho lập lệnh xuất nháp (DRAFT). Chủ cửa hàng KHÔNG tự lập lệnh nháp tay chân. */
    fun canCreateOutboundDraft(role: String?, username: String?): Boolean =
        isOutboundSpecialist(role, username)

    /** NV Xuất kho trực tiếp soạn hàng theo Picking List, quét Serial & bàn giao xuất bến. */
    fun canPickAndDispatchOutbound(role: String?, username: String?): Boolean =
        isOutboundSpecialist(role, username)

    /** Kế toán thẩm định công nợ/cọc & duyệt tài chính lệnh xuất (DRAFT -> RESERVED); Chủ cửa hàng duyệt ngoại lệ. */
    fun canApproveOutboundFinance(role: String?): Boolean =
        role in setOf("ACCOUNTANT", "STORE_OWNER")

    /** Kế toán & Chủ cửa hàng thu tiền cọc, thu hồi công nợ đại lý và chỉnh hạn mức/chiết khấu/điều khoản. */
    fun canManageDealerFinance(role: String?): Boolean =
        role in setOf("ACCOUNTANT", "STORE_OWNER")

    /** NV Xuất kho thêm/sửa thông tin liên hệ đại lý; Kế toán & Chủ cửa hàng quản lý cả hạn mức/hạng/chiết khấu. */
    fun canEditDealerProfile(role: String?, username: String?): Boolean =
        isOutboundSpecialist(role, username) || role in setOf("ACCOUNTANT", "STORE_OWNER")

    /** Thủ kho khóa/mở ô kệ kiểm kê & thực hiện xuất khác (bảo hành, thanh lý trưng bày, hủy); Chủ cửa hàng duyệt cấp cao. */
    fun canManageOutboundWarehouseControl(role: String?): Boolean =
        role in setOf("WAREHOUSE_MANAGER", "STORE_OWNER")

    /** Thủ kho kiểm định vật lý & tiếp nhận hàng đại lý hoàn trả vào kho Mới/Lỗi; Chủ cửa hàng xử lý ngoại lệ. */
    fun canReceiveCustomerReturn(role: String?): Boolean =
        role in setOf("WAREHOUSE_MANAGER", "STORE_OWNER")

    /** NV Xuất kho hoặc Kế toán/Chủ cửa hàng có quyền hủy lệnh trước khi xuất bến. */
    fun canCancelOutboundOrder(role: String?, username: String?): Boolean =
        isOutboundSpecialist(role, username) || role in setOf("ACCOUNTANT", "STORE_OWNER")

    /** In phiếu xuất kho: NV Xuất kho hoặc Thủ kho. */
    fun canPrintOutbound(role: String?, username: String?): Boolean =
        isOutboundSpecialist(role, username) || role == "WAREHOUSE_MANAGER"

    // ==================== 3. PHÂN HỆ KHO KỆ & KIỂM KÊ (TV4) ====================

    /** Chỉ Thủ kho (và Chủ cửa hàng xử lý ngoại lệ) mới được dời kệ Bin, đổi QC, chủ trì Kiểm kê mù. */
    fun canManageWarehouseInventory(role: String?): Boolean =
        role in setOf("WAREHOUSE_MANAGER", "STORE_OWNER")

    // ==================== HƯỚNG DẪN LUỒNG CÔNG VIỆC THEO VAI TRÒ ====================

    fun roleTitle(role: String?, username: String?): String = when (role) {
        "SYSTEM_ADMIN" -> "Quản trị hệ thống"
        "STORE_OWNER" -> "Chủ cửa hàng (Điều hành & Duyệt cấp cao)"
        "WAREHOUSE_MANAGER" -> "Thủ kho điều hành"
        "ACCOUNTANT" -> "Kế toán kho & Công nợ"
        "OPERATIONS_STAFF" -> when {
            isInboundSpecialist(role, username) && !isOutboundSpecialist(role, username) -> "NV Nhập kho"
            isOutboundSpecialist(role, username) && !isInboundSpecialist(role, username) -> "NV Xuất kho"
            else -> "NV Nhập - Xuất kho"
        }
        else -> role.orEmpty()
    }

    fun inboundWorkflowHint(role: String?, username: String?): String = when {
        canOperateInbound(role, username) ->
            "Luồng của bạn: Lập PO → Tạo phiếu nhập nháp → Quét đủ Serial → Chờ Thủ kho (@tam_manager) ký duyệt nhập kho."
        role == "WAREHOUSE_MANAGER" ->
            "Luồng của bạn: Kiểm tra phiếu nháp đã quét đủ Serial của NV Nhập kho → Bấm 'Duyệt nhập' để đưa hàng lên kệ."
        role == "ACCOUNTANT" ->
            "Luồng của bạn: Xem danh sách NCC & công nợ phải trả → Lập phiếu 'Thanh toán NCC' sau khi Thủ kho đã duyệt nhập."
        role == "STORE_OWNER" ->
            "Chế độ Điều hành: Giám sát tiến độ nhập, duyệt nhập cấp cao & phê duyệt chi thanh toán NCC (không lập phiếu nháp tay chân)."
        else ->
            "Chế độ chỉ xem: Bạn không thuộc luồng thao tác nhập kho."
    }

    fun outboundWorkflowHint(role: String?, username: String?): String = when {
        canCreateOutboundDraft(role, username) ->
            "Luồng của bạn: Lập lệnh xuất nháp → Chờ Kế toán (@tu_accountant) duyệt tài chính & giữ chỗ → Soạn hàng, quét Serial xuất bến."
        role == "ACCOUNTANT" ->
            "Luồng của bạn: Cấu hình hạn mức/cọc Đại lý → Thu cọc & 'Duyệt và giữ chỗ' lệnh nháp → Thu nợ sau khi NV Xuất kho bàn giao."
        role == "WAREHOUSE_MANAGER" ->
            "Luồng của bạn: Khóa/Mở ô kệ kiểm kê, xử lý Xuất khác (bảo hành/thanh lý) và Kiểm nhận vật lý hàng đại lý hoàn trả."
        role == "STORE_OWNER" ->
            "Chế độ Điều hành: Duyệt hạn mức/ngoại lệ tài chính, phê duyệt lệnh xuất & giám sát công nợ (không tự lập nháp/quét hàng)."
        else ->
            "Chế độ chỉ xem: Bạn không thuộc luồng thao tác xuất kho."
    }

    fun inventoryWorkflowHint(role: String?): String = when (role) {
        "WAREHOUSE_MANAGER" ->
            "Thủ kho điều hành: Dời vị trí kệ Bin, phân loại chất lượng QC (Mới/Trưng bày/Lỗi) & chủ trì Kiểm kê mù."
        "STORE_OWNER" ->
            "Chủ cửa hàng: Giám sát tồn kho, phê duyệt cân bằng kiểm kê & xử lý ngoại lệ chất lượng."
        else ->
            "Chế độ chỉ xem sơ đồ kệ & thẻ kho — Liên hệ Thủ kho (@tam_manager) để điều chuyển kệ hoặc đổi QC."
    }
}

package com.example.chronovaultwms.admin

import com.example.chronovaultwms.core.database.ChronoVaultDatabase

/**
 * Trung tâm định nghĩa & kiểm tra Ma trận Phân quyền động (Dynamic RBAC)
 * tích hợp rào chắn Bất kiêm nhiệm vụ (Segregation of Duties - SoD).
 */
object PermissionGuard {
    // --- Mã quyền chuẩn toàn hệ thống ---
    const val ADMIN_USERS = "ADMIN_USERS"
    const val ADMIN_RBAC = "ADMIN_RBAC"
    const val ADMIN_SESSIONS = "ADMIN_SESSIONS"
    const val ADMIN_SETTINGS = "ADMIN_SETTINGS"
    const val ADMIN_AUDIT_VIEW = "ADMIN_AUDIT_VIEW"
    const val ADMIN_AUDIT_EXPORT = "ADMIN_AUDIT_EXPORT"

    const val PRODUCT_VIEW = "PRODUCT_VIEW"
    const val PRODUCT_MANAGE = "PRODUCT_MANAGE"
    const val SERIAL_TRACE = "SERIAL_TRACE"

    const val INBOUND_OPERATE = "INBOUND_OPERATE"
    const val INBOUND_APPROVE = "INBOUND_APPROVE"
    const val OUTBOUND_OPERATE = "OUTBOUND_OPERATE"
    const val OUTBOUND_APPROVE = "OUTBOUND_APPROVE"
    const val INVENTORY_OPERATE = "INVENTORY_OPERATE"
    const val INVENTORY_AUDIT = "INVENTORY_AUDIT"
    const val DASHBOARD_VIEW = "DASHBOARD_VIEW"
    const val FINANCE_APPROVE = "FINANCE_APPROVE"

    data class PermissionDef(
        val key: String,
        val groupName: String,
        val label: String
    )

    val allRoles = listOf(
        "SYSTEM_ADMIN",
        "STORE_OWNER",
        "WAREHOUSE_MANAGER",
        "OPERATIONS_STAFF",
        "ACCOUNTANT"
    )

    val roleDisplayNames = mapOf(
        "SYSTEM_ADMIN" to "Quản trị hệ thống",
        "STORE_OWNER" to "Chủ cửa hàng",
        "WAREHOUSE_MANAGER" to "Thủ kho điều hành",
        "OPERATIONS_STAFF" to "NV Nhập - Xuất kho",
        "ACCOUNTANT" to "Kế toán kho"
    )

    val allPermissionDefs = listOf(
        PermissionDef(ADMIN_USERS, "1. Quản trị Hệ thống", "Quản lý tài khoản (Tạo/Sửa/Khóa/Reset)"),
        PermissionDef(ADMIN_RBAC, "1. Quản trị Hệ thống", "Cấu hình Ma trận phân quyền RBAC"),
        PermissionDef(ADMIN_SESSIONS, "1. Quản trị Hệ thống", "Giám sát & Thu hồi phiên đăng nhập"),
        PermissionDef(ADMIN_SETTINGS, "1. Quản trị Hệ thống", "Cấu hình tham số & Danh mục nền"),
        PermissionDef(ADMIN_AUDIT_VIEW, "1. Quản trị Hệ thống", "Xem Nhật ký kiểm toán (Audit Log)"),
        PermissionDef(ADMIN_AUDIT_EXPORT, "1. Quản trị Hệ thống", "Xuất & Gửi file Audit Log lên Server"),

        PermissionDef(PRODUCT_VIEW, "2. Danh mục & Serial", "Xem danh mục đồng hồ Master Data"),
        PermissionDef(PRODUCT_MANAGE, "2. Danh mục & Serial", "Khai báo / Sửa mẫu đồng hồ mới"),
        PermissionDef(SERIAL_TRACE, "2. Danh mục & Serial", "Tra cứu vòng đời Serial 6 bước"),

        PermissionDef(INBOUND_OPERATE, "3. Nhập / Xuất kho", "Lập phiếu nhập kho & Quét Serial nhập"),
        PermissionDef(INBOUND_APPROVE, "3. Nhập / Xuất kho", "Phê duyệt phiếu nhập kho & Đơn mua PO"),
        PermissionDef(OUTBOUND_OPERATE, "3. Nhập / Xuất kho", "Soạn hàng, đóng gói & Quét Serial xuất"),
        PermissionDef(OUTBOUND_APPROVE, "3. Nhập / Xuất kho", "Duyệt lệnh xuất kho đại lý B2B"),

        PermissionDef(INVENTORY_OPERATE, "4. Tồn kho & Kệ", "Quản lý sơ đồ kệ Bin/Rack & Điều chuyển"),
        PermissionDef(INVENTORY_AUDIT, "4. Tồn kho & Kệ", "Chủ trì kiểm kê & Cân bằng chênh lệch"),

        PermissionDef(DASHBOARD_VIEW, "5. Tài chính & Báo cáo", "Xem Dashboard KPI & Báo cáo tổng hợp"),
        PermissionDef(FINANCE_APPROVE, "5. Tài chính & Báo cáo", "Lập/Duyệt phiếu thu chi & Công nợ")
    )

    /**
     * Khởi tạo ma trận phân quyền mặc định chuẩn SoD cho 5 vai trò.
     */
    fun defaultMatrix(now: String): List<RolePermissionEntity> {
        val result = mutableListOf<RolePermissionEntity>()
        for (role in allRoles) {
            for (def in allPermissionDefs) {
                val (granted, locked, reason) = defaultRule(role, def.key)
                result.add(
                    RolePermissionEntity(
                        role = role,
                        permissionKey = def.key,
                        groupName = def.groupName,
                        label = def.label,
                        granted = granted,
                        lockedBySoD = locked,
                        sodReason = reason,
                        updatedBy = "SYSTEM",
                        updatedAt = now
                    )
                )
            }
        }
        return result
    }

    private fun defaultRule(role: String, key: String): Triple<Boolean, Boolean, String> {
        return when (role) {
            "SYSTEM_ADMIN" -> when (key) {
                ADMIN_USERS, ADMIN_RBAC -> Triple(true, true, "Bắt buộc giữ quyền quản trị cốt lõi cho SYSTEM_ADMIN để tránh mất quyền kiểm soát.")
                ADMIN_SESSIONS, ADMIN_SETTINGS, ADMIN_AUDIT_VIEW, ADMIN_AUDIT_EXPORT,
                PRODUCT_VIEW, PRODUCT_MANAGE, SERIAL_TRACE -> Triple(true, false, "")
                INBOUND_OPERATE, INBOUND_APPROVE, OUTBOUND_OPERATE, OUTBOUND_APPROVE,
                INVENTORY_OPERATE, INVENTORY_AUDIT, FINANCE_APPROVE -> Triple(
                    false,
                    true,
                    "Bị khóa bởi nguyên tắc Bất kiêm nhiệm vụ (SoD): Quản trị hệ thống không được thao tác/duyệt chứng từ kho hoặc thu chi."
                )
                DASHBOARD_VIEW -> Triple(false, false, "")
                else -> Triple(false, false, "")
            }

            "STORE_OWNER" -> when (key) {
                ADMIN_USERS, ADMIN_RBAC, ADMIN_SETTINGS -> Triple(
                    false,
                    true,
                    "Bị khóa bởi SoD: Chủ cửa hàng không can thiệp trực tiếp cấu hình kỹ thuật và ma trận phân quyền của Admin."
                )
                ADMIN_AUDIT_VIEW, ADMIN_AUDIT_EXPORT, PRODUCT_VIEW, PRODUCT_MANAGE, SERIAL_TRACE,
                INBOUND_APPROVE, OUTBOUND_APPROVE, INVENTORY_AUDIT, DASHBOARD_VIEW, FINANCE_APPROVE -> Triple(true, false, "")
                else -> Triple(false, false, "")
            }

            "WAREHOUSE_MANAGER" -> when (key) {
                ADMIN_USERS, ADMIN_RBAC, ADMIN_SESSIONS, ADMIN_SETTINGS, FINANCE_APPROVE -> Triple(
                    false,
                    true,
                    "Bị khóa bởi SoD: Thủ kho không quản trị tài khoản hệ thống và không thao tác chứng từ thu/chi tiền."
                )
                PRODUCT_VIEW, SERIAL_TRACE, INBOUND_APPROVE, OUTBOUND_APPROVE,
                INVENTORY_OPERATE, INVENTORY_AUDIT -> Triple(true, false, "")
                else -> Triple(false, false, "")
            }

            "OPERATIONS_STAFF" -> when (key) {
                ADMIN_USERS, ADMIN_RBAC, ADMIN_SESSIONS, ADMIN_SETTINGS, FINANCE_APPROVE, OUTBOUND_APPROVE -> Triple(
                    false,
                    true,
                    "Bị khóa bởi SoD: Nhân viên kho tác nghiệp không được tự duyệt lệnh xuất đại lý, thu chi hay quản trị quyền."
                )
                PRODUCT_VIEW, SERIAL_TRACE, INBOUND_OPERATE, OUTBOUND_OPERATE, INVENTORY_OPERATE -> Triple(true, false, "")
                else -> Triple(false, false, "")
            }

            "ACCOUNTANT" -> when (key) {
                ADMIN_USERS, ADMIN_RBAC, ADMIN_SESSIONS, ADMIN_SETTINGS, INVENTORY_OPERATE, OUTBOUND_OPERATE -> Triple(
                    false,
                    true,
                    "Bị khóa bởi SoD: Kế toán kho không trực tiếp thao tác vận hành kệ hoặc xuất hàng vật lý thay kho."
                )
                PRODUCT_VIEW, SERIAL_TRACE, DASHBOARD_VIEW, FINANCE_APPROVE, ADMIN_AUDIT_VIEW -> Triple(true, false, "")
                else -> Triple(false, false, "")
            }

            else -> Triple(false, false, "")
        }
    }

    suspend fun hasPermission(db: ChronoVaultDatabase, role: String?, permissionKey: String): Boolean {
        val cleanRole = role?.trim().orEmpty()
        if (cleanRole.isEmpty()) return false
        val row = db.adminDao().getPermission(cleanRole, permissionKey)
        if (row != null) return row.granted
        return defaultRule(cleanRole, permissionKey).first
    }
}

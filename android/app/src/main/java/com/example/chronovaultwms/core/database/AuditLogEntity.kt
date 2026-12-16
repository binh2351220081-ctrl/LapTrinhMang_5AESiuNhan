package com.example.chronovaultwms.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Thực thể Nhật ký Vết Thao Tác (Audit Trail Log)
 * Phục vụ giám sát an ninh và truy vết hành động theo chuẩn Enterprise WMS
 * Phụ trách: TV1 - Phan Bá Hải Bình
 */
@Entity(tableName = "audit_logs")
data class AuditLogEntity(
    @PrimaryKey(autoGenerate = true)
    val logId: Long = 0,
    val timestamp: String,       // Thời điểm thao tác (VD: 16/12/2026 12:45:00)
    val actorName: String,       // Người thực hiện (VD: Phan Bá Hải Bình)
    val role: String,            // Vai trò (VD: SYSTEM_ADMIN, WAREHOUSE_MANAGER)
    val action: String,          // Hành động (ĐĂNG_NHẬP, KHÓA_TÀI_KHOẢN, ĐỔI_QUYỀN...)
    val details: String,         // Mô tả chi tiết hành động
    val ipAddress: String = "Thiết bị kho cục bộ",
    val severity: String = "INFO",      // INFO, WARNING, SECURITY
    val module: String = "TV1_ADMIN",   // TV1_ADMIN, TV1_PRODUCT, TV2_INBOUND, ...
    val beforeValue: String = "",       // Giá trị trước thay đổi (nếu có)
    val afterValue: String = ""         // Giá trị sau thay đổi (nếu có)
)


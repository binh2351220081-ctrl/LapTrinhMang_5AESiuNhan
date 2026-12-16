package com.example.chronovaultwms.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Thực thể Người Dùng & Phân Quyền (RBAC User Entity)
 * Thuộc Phân hệ 1.2: Quản trị Hệ thống & Người dùng (TV1 - Phan Bá Hải Bình)
 */
@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey
    val userId: String,          // Mã người dùng (VD: USR-001)
    val username: String,        // Tên đăng nhập (VD: binh_admin)
    val password: String,        // Mật khẩu (băm SHA-256 + salt)
    val fullName: String,        // Họ và tên (VD: Phan Bá Hải Bình)
    val role: String,            // SYSTEM_ADMIN, STORE_OWNER, WAREHOUSE_MANAGER, OPERATIONS_STAFF, ACCOUNTANT
    val department: String,      // Phòng ban
    val email: String,           // Email liên hệ
    val status: String = "ACTIVE",       // ACTIVE (Hoạt động), LOCKED (Đã khóa)
    val mustChangePassword: Boolean = false,
    val failedLoginAttempts: Int = 0,
    val lockedUntilMillis: Long = 0L,
    val lastLoginAt: String = "",
    val createdAt: String = "",
    val updatedAt: String = ""
)


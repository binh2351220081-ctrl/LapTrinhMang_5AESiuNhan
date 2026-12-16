package com.example.chronovaultwms.admin

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object AdminMigrations {
    val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Mở rộng bảng users với các trường bảo mật xác thực (IAM)
            db.execSQL("ALTER TABLE users ADD COLUMN mustChangePassword INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE users ADD COLUMN failedLoginAttempts INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE users ADD COLUMN lockedUntilMillis INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE users ADD COLUMN lastLoginAt TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE users ADD COLUMN createdAt TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE users ADD COLUMN updatedAt TEXT NOT NULL DEFAULT ''")

            // Mở rộng bảng audit_logs với phân loại mức độ & diff Trước/Sau
            db.execSQL("ALTER TABLE audit_logs ADD COLUMN severity TEXT NOT NULL DEFAULT 'INFO'")
            db.execSQL("ALTER TABLE audit_logs ADD COLUMN module TEXT NOT NULL DEFAULT 'TV1_ADMIN'")
            db.execSQL("ALTER TABLE audit_logs ADD COLUMN beforeValue TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE audit_logs ADD COLUMN afterValue TEXT NOT NULL DEFAULT ''")

            // Bảng ma trận phân quyền động RBAC
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS role_permissions (
                    role TEXT NOT NULL,
                    permissionKey TEXT NOT NULL,
                    groupName TEXT NOT NULL,
                    label TEXT NOT NULL,
                    granted INTEGER NOT NULL,
                    lockedBySoD INTEGER NOT NULL DEFAULT 0,
                    sodReason TEXT NOT NULL DEFAULT '',
                    updatedBy TEXT NOT NULL DEFAULT 'SYSTEM',
                    updatedAt TEXT NOT NULL DEFAULT '',
                    PRIMARY KEY(role, permissionKey)
                )"""
            )

            // Bảng theo dõi phiên đăng nhập & thu hồi phiên
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS user_sessions (
                    sessionId TEXT NOT NULL PRIMARY KEY,
                    userId TEXT NOT NULL,
                    username TEXT NOT NULL,
                    fullName TEXT NOT NULL,
                    role TEXT NOT NULL,
                    deviceInfo TEXT NOT NULL,
                    ipAddress TEXT NOT NULL,
                    startedAt TEXT NOT NULL,
                    lastActiveAtMillis INTEGER NOT NULL,
                    status TEXT NOT NULL DEFAULT 'ACTIVE',
                    revokedBy TEXT NOT NULL DEFAULT '',
                    revokeReason TEXT NOT NULL DEFAULT ''
                )"""
            )

            // Bảng cấu hình tham số hệ thống
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS system_settings (
                    settingKey TEXT NOT NULL PRIMARY KEY,
                    settingValue TEXT NOT NULL,
                    groupName TEXT NOT NULL,
                    label TEXT NOT NULL,
                    description TEXT NOT NULL,
                    valueType TEXT NOT NULL DEFAULT 'STRING',
                    updatedBy TEXT NOT NULL DEFAULT 'SYSTEM',
                    updatedAt TEXT NOT NULL DEFAULT ''
                )"""
            )

            // Bảng danh mục nền Master Data (Thương hiệu, Phân loại, Bộ máy, ĐVT)
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS master_catalog_items (
                    itemId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    catalogType TEXT NOT NULL,
                    code TEXT NOT NULL,
                    name TEXT NOT NULL,
                    extraInfo TEXT NOT NULL DEFAULT '',
                    active INTEGER NOT NULL DEFAULT 1,
                    updatedAt TEXT NOT NULL DEFAULT ''
                )"""
            )
        }
    }
}

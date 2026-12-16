package com.example.chronovaultwms.admin

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(
    tableName = "role_permissions",
    primaryKeys = ["role", "permissionKey"]
)
data class RolePermissionEntity(
    val role: String,
    val permissionKey: String,
    val groupName: String,
    val label: String,
    val granted: Boolean,
    val lockedBySoD: Boolean = false,
    val sodReason: String = "",
    val updatedBy: String = "SYSTEM",
    val updatedAt: String = ""
)

@Entity(tableName = "user_sessions")
data class UserSessionEntity(
    @PrimaryKey
    val sessionId: String,
    val userId: String,
    val username: String,
    val fullName: String,
    val role: String,
    val deviceInfo: String,
    val ipAddress: String,
    val startedAt: String,
    val lastActiveAtMillis: Long,
    val status: String = "ACTIVE", // ACTIVE, REVOKED, EXPIRED, LOGGED_OUT
    val revokedBy: String = "",
    val revokeReason: String = ""
)

@Entity(tableName = "system_settings")
data class SystemSettingEntity(
    @PrimaryKey
    val settingKey: String,
    val settingValue: String,
    val groupName: String, // SECURITY, WAREHOUSE, SYSTEM
    val label: String,
    val description: String,
    val valueType: String = "STRING", // INT, BOOL, STRING
    val updatedBy: String = "SYSTEM",
    val updatedAt: String = ""
)

@Entity(tableName = "master_catalog_items")
data class MasterCatalogItemEntity(
    @PrimaryKey(autoGenerate = true)
    val itemId: Long = 0,
    val catalogType: String, // BRAND, CATEGORY, MOVEMENT, UNIT
    val code: String,
    val name: String,
    val extraInfo: String = "",
    val active: Boolean = true,
    val updatedAt: String = ""
)

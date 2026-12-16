package com.example.chronovaultwms.admin

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface AdminDao {
    // --- Role Permissions (Dynamic RBAC) ---
    @Query("SELECT * FROM role_permissions ORDER BY role ASC, groupName ASC, permissionKey ASC")
    suspend fun getAllPermissions(): List<RolePermissionEntity>

    @Query("SELECT * FROM role_permissions WHERE role = :role ORDER BY groupName ASC, permissionKey ASC")
    suspend fun getPermissionsByRole(role: String): List<RolePermissionEntity>

    @Query("SELECT * FROM role_permissions WHERE role = :role AND permissionKey = :permissionKey LIMIT 1")
    suspend fun getPermission(role: String, permissionKey: String): RolePermissionEntity?

    @Query("SELECT COUNT(*) FROM role_permissions")
    suspend fun countPermissions(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPermissions(items: List<RolePermissionEntity>)

    @Update
    suspend fun updatePermission(item: RolePermissionEntity)

    // --- User Sessions ---
    @Query("SELECT * FROM user_sessions ORDER BY lastActiveAtMillis DESC LIMIT 100")
    suspend fun getAllSessions(): List<UserSessionEntity>

    @Query("SELECT * FROM user_sessions WHERE status = 'ACTIVE' ORDER BY lastActiveAtMillis DESC")
    suspend fun getActiveSessions(): List<UserSessionEntity>

    @Query("SELECT * FROM user_sessions WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: String): UserSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: UserSessionEntity)

    @Query("UPDATE user_sessions SET lastActiveAtMillis = :timestampMillis WHERE sessionId = :sessionId AND status = 'ACTIVE'")
    suspend fun touchSession(sessionId: String, timestampMillis: Long)

    @Query("UPDATE user_sessions SET status = :status, revokedBy = :revokedBy, revokeReason = :reason WHERE sessionId = :sessionId")
    suspend fun updateSessionStatus(sessionId: String, status: String, revokedBy: String, reason: String)

    @Query("UPDATE user_sessions SET status = 'REVOKED', revokedBy = :revokedBy, revokeReason = :reason WHERE userId = :userId AND status = 'ACTIVE'")
    suspend fun revokeActiveSessionsForUser(userId: String, revokedBy: String, reason: String): Int

    @Query("UPDATE user_sessions SET status = 'REVOKED', revokedBy = :revokedBy, revokeReason = :reason WHERE sessionId != :keepSessionId AND status = 'ACTIVE'")
    suspend fun revokeAllOtherActiveSessions(keepSessionId: String, revokedBy: String, reason: String): Int

    // --- System Settings ---
    @Query("SELECT * FROM system_settings ORDER BY groupName ASC, settingKey ASC")
    suspend fun getAllSettings(): List<SystemSettingEntity>

    @Query("SELECT * FROM system_settings WHERE settingKey = :key LIMIT 1")
    suspend fun getSetting(key: String): SystemSettingEntity?

    @Query("SELECT COUNT(*) FROM system_settings")
    suspend fun countSettings(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSettings(settings: List<SystemSettingEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSetting(setting: SystemSettingEntity)

    // --- Master Catalog Items ---
    @Query("SELECT * FROM master_catalog_items ORDER BY catalogType ASC, active DESC, name ASC")
    suspend fun getAllCatalogItems(): List<MasterCatalogItemEntity>

    @Query("SELECT * FROM master_catalog_items WHERE catalogType = :type ORDER BY active DESC, name ASC")
    suspend fun getCatalogItemsByType(type: String): List<MasterCatalogItemEntity>

    @Query("SELECT * FROM master_catalog_items WHERE catalogType = :type AND active = 1 ORDER BY name ASC")
    suspend fun getActiveCatalogItemsByType(type: String): List<MasterCatalogItemEntity>

    @Query("SELECT COUNT(*) FROM master_catalog_items")
    suspend fun countCatalogItems(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCatalogItems(items: List<MasterCatalogItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCatalogItem(item: MasterCatalogItemEntity)

    @Update
    suspend fun updateCatalogItem(item: MasterCatalogItemEntity)
}

package com.example.chronovaultwms.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface AuditLogDao {
    @Query("SELECT * FROM audit_logs ORDER BY logId DESC LIMIT 100")
    suspend fun getAllLogs(): List<AuditLogEntity>

    @Query("SELECT * FROM audit_logs ORDER BY logId DESC LIMIT :limit")
    suspend fun getRecentLogs(limit: Int = 300): List<AuditLogEntity>

    @Query("SELECT COUNT(*) FROM audit_logs")
    suspend fun countLogs(): Int

    @Query("SELECT COUNT(*) FROM audit_logs WHERE severity = :severity")
    suspend fun countLogsBySeverity(severity: String): Int

    @Query("UPDATE audit_logs SET severity = 'SECURITY' WHERE action = 'CẤU_HÌNH_RBAC' AND severity = 'INFO'")
    suspend fun upgradeLegacyRbacLogSeverity()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: AuditLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<AuditLogEntity>)

    @Insert
    suspend fun insert(auditLog: AuditLogEntity)
}


package com.example.chronovaultwms.core.network

import android.content.Context
import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.database.OutboundSyncEventEntity
import com.example.chronovaultwms.outbound.OutboundNetworkClient
import com.example.chronovaultwms.outbound.OutboundSyncConfig
import com.example.chronovaultwms.outbound.OutboundSyncQueue
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID

/**
 * Trung tâm ghi nhận & đồng bộ sự kiện dùng chung cho cả 5 phân hệ (TV1 -> TV5).
 * Nguyên lý Offline-First:
 *  1. Mọi thao tác nghiệp vụ được lưu bền vững vào bảng `outbound_sync_events` trong Room SQLite.
 *  2. Nếu máy đã cấu hình địa chỉ Server & Token (trong hộp thoại "Đồng bộ"), sự kiện tự động
 *     được đẩy lên Server ở luồng nền (Dispatchers.IO) kèm Idempotency-Key chống trùng.
 *  3. Nếu mất mạng / Server tắt, sự kiện vẫn giữ an toàn trong hàng đợi và tự đẩy bù khi có mạng.
 */
object WarehouseEventSyncManager {
    const val MODULE_TV1 = "TV1_PRODUCT"
    const val MODULE_TV2 = "TV2_INBOUND"
    const val MODULE_TV3 = "TV3_OUTBOUND"
    const val MODULE_TV4 = "TV4_INVENTORY"
    const val MODULE_TV5 = "TV5_DASHBOARD"

    private val gson = Gson()
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun recordAndSync(
        context: Context,
        module: String,
        eventType: String,
        aggregateId: String,
        actorName: String,
        summary: String,
        extras: Map<String, Any?> = emptyMap()
    ) {
        val appContext = context.applicationContext
        val payloadMap = LinkedHashMap<String, Any?>()
        payloadMap["module"] = module
        payloadMap["actorName"] = actorName.ifBlank { "System" }
        payloadMap["summary"] = summary
        extras.forEach { (k, v) -> if (v != null) payloadMap[k] = v }

        val event = OutboundSyncEventEntity(
            eventId = UUID.randomUUID().toString(),
            eventType = eventType,
            aggregateId = aggregateId.ifBlank { module },
            payloadJson = gson.toJson(payloadMap),
            createdAt = Instant.now().toString()
        )

        syncScope.launch {
            runCatching {
                val db = ChronoVaultDatabase.getInstance(appContext)
                val dao = db.outboundWorkflowDao()
                dao.insertSyncEvent(event)

                val prefs = appContext.getSharedPreferences("outbound_sync", Context.MODE_PRIVATE)
                val url = prefs.getString("url", "")?.trim().orEmpty()
                val token = prefs.getString("token", "")?.trim().orEmpty()
                if (url.isNotEmpty() && token.isNotEmpty()) {
                    val queue = object : OutboundSyncQueue {
                        override suspend fun pending() = dao.pendingEvents()
                        override suspend fun acknowledge(eventId: String, timestamp: String) =
                            dao.markSynced(eventId, timestamp)
                        override suspend fun fail(eventId: String, message: String) =
                            dao.markFailed(eventId, message)
                        override suspend fun count() = dao.pendingCount()
                    }
                    OutboundNetworkClient.syncPending(queue, OutboundSyncConfig(url, token))
                }
            }
        }
    }
}


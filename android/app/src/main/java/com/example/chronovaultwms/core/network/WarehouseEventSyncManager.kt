package com.example.chronovaultwms.core.network

import android.content.Context
import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.database.OutboundSyncEventEntity
import com.example.chronovaultwms.outbound.OutboundNetworkClient
import com.example.chronovaultwms.outbound.OutboundSyncConfig
import com.example.chronovaultwms.outbound.OutboundSyncQueue
import com.example.chronovaultwms.outbound.OutboundSyncSettings
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.UUID

/**
 * Trung tâm ghi nhận & truyền gói tin (Chuỗi & Tệp) qua TCP Socket thuần cho cả 5 phân hệ (TV1 -> TV5).
 * Không sử dụng HTTP, HTTPS hay REST API.
 */
object WarehouseEventSyncManager {
    const val MODULE_TV1 = "TV1_PRODUCT"
    const val MODULE_TV2 = "TV2_INBOUND"
    const val MODULE_TV3 = "TV3_OUTBOUND"
    const val MODULE_TV4 = "TV4_INVENTORY"
    const val MODULE_TV5 = "TV5_DASHBOARD"

    private val gson = Gson()
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun readSocketConfig(context: Context): OutboundSyncConfig? {
        val prefs = context.getSharedPreferences(OutboundSyncSettings.PREF_NAME, Context.MODE_PRIVATE)
        val addr = prefs.getString(
            OutboundSyncSettings.KEY_SOCKET_ADDR,
            "${ChronoVaultSocketClient.DEFAULT_HOST}:${ChronoVaultSocketClient.DEFAULT_PORT}"
        )?.trim().orEmpty()
        val token = prefs.getString(
            OutboundSyncSettings.KEY_SOCKET_TOKEN,
            "chronovault-demo-2026"
        )?.trim().orEmpty()
        if (addr.isEmpty() || token.isEmpty()) return null
        return OutboundSyncConfig(addr, token)
    }

    /** Ghi nhận gói tin chuỗi vào hàng đợi SQLite Room và tự động gửi qua TCP Socket. */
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

                val cfg = readSocketConfig(appContext) ?: return@runCatching
                val queue = object : OutboundSyncQueue {
                    override suspend fun pending() = dao.pendingEvents()
                    override suspend fun acknowledge(eventId: String, timestamp: String) =
                        dao.markSynced(eventId, timestamp)
                    override suspend fun fail(eventId: String, message: String) =
                        dao.markFailed(eventId, message)
                    override suspend fun count() = dao.pendingCount()
                }
                OutboundNetworkClient.syncPending(queue, cfg)
            }
        }
    }

    /** Đẩy ngay toàn bộ hàng đợi sự kiện đang chờ (TV3 hoặc các phân hệ khác) qua TCP Socket. */
    fun flushPending(context: Context) {
        val appContext = context.applicationContext
        syncScope.launch {
            runCatching {
                val cfg = readSocketConfig(appContext) ?: return@runCatching
                val dao = ChronoVaultDatabase.getInstance(appContext).outboundWorkflowDao()
                val queue = object : OutboundSyncQueue {
                    override suspend fun pending() = dao.pendingEvents()
                    override suspend fun acknowledge(eventId: String, timestamp: String) =
                        dao.markSynced(eventId, timestamp)
                    override suspend fun fail(eventId: String, message: String) =
                        dao.markFailed(eventId, message)
                    override suspend fun count() = dao.pendingCount()
                }
                OutboundNetworkClient.syncPending(queue, cfg)
            }
        }
    }

    /** Truyền trực tiếp tệp báo cáo nhị phân (CSV) qua TCP Socket (UPLOAD_FILE) lên Server. */
    fun uploadReportFile(
        context: Context,
        module: String,
        actorName: String,
        fileName: String,
        fileBytes: ByteArray,
        onResult: ((Result<SocketFileResult>) -> Unit)? = null
    ) {
        val appContext = context.applicationContext
        syncScope.launch {
            val outcome = runCatching {
                val cfg = readSocketConfig(appContext)
                    ?: throw IllegalStateException("Chưa cấu hình IP:Port Socket Server.")
                ChronoVaultSocketClient.uploadFile(
                    rawAddress = cfg.serverAddress,
                    rawToken = cfg.token,
                    module = module,
                    actorName = actorName,
                    fileName = fileName,
                    fileBytes = fileBytes
                )
            }
            onResult?.let { callback ->
                withContext(Dispatchers.Main) { callback(outcome) }
            }
        }
    }
}

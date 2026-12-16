package com.example.chronovaultwms.core.network

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.chronovaultwms.core.auth.SessionManager
import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.database.OutboundSyncEventEntity
import com.example.chronovaultwms.core.database.OutboundWorkflowDao
import com.example.chronovaultwms.outbound.OutboundNetworkClient
import com.example.chronovaultwms.outbound.OutboundSyncConfig
import com.example.chronovaultwms.outbound.OutboundSyncQueue
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Trung tâm ghi nhận & đồng bộ sự kiện dùng chung cho cả 5 phân hệ (TV1 -> TV5) qua TCP Socket thuần.
 * Nguyên lý Offline-First + Standalone Client-Server:
 *  1. Mọi thao tác nghiệp vụ được lưu bền vững vào bảng `outbound_sync_events` trong Room SQLite.
 *  2. Nếu máy đã cấu hình IP, Port Socket & Token (trong hộp thoại "Đồng bộ Socket"), sự kiện tự động
 *     được đóng gói và đẩy lên Socket Server ở luồng nền (Dispatchers.IO).
 *  3. Nếu mất mạng / Server tắt, sự kiện vẫn giữ an toàn trong hàng đợi và tự đẩy bù khi kết nối lại.
 */
object WarehouseEventSyncManager {
    const val PREFS_NAME = "outbound_sync"
    private const val ENCRYPTED_PREFS_NAME = "outbound_sync_secure"
    const val KEY_HOST = "socket_host"
    const val KEY_PORT = "socket_port"
    const val KEY_TOKEN = "token"

    const val MODULE_TV1 = "TV1_PRODUCT"
    const val MODULE_TV2 = "TV2_INBOUND"
    const val MODULE_TV3 = "TV3_OUTBOUND"
    const val MODULE_TV4 = "TV4_INVENTORY"
    const val MODULE_TV5 = "TV5_DASHBOARD"

    private val logger = Logger.getLogger("WarehouseEventSyncManager")
    private val gson = Gson()
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val flushQueued = AtomicBoolean(false)
    @Volatile private var activeFlushJob: Job? = null
    @Volatile private var cachedSecurePrefs: SharedPreferences? = null
    @Volatile private var keepAliveJob: Job? = null
    @Volatile private var sessionRevokedListener: ((String) -> Unit)? = null
    private val keepAliveLock = Any()

    fun setSessionRevokedListener(listener: ((String) -> Unit)?) {
        sessionRevokedListener = listener
    }

    private fun getSecurePrefsOrNull(context: Context): SharedPreferences? {
        cachedSecurePrefs?.let { return it }
        val appContext = context.applicationContext
        val secure = runCatching {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                ENCRYPTED_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.onFailure { err ->
            logger.log(Level.WARNING, "EncryptedSharedPreferences unavailable; token storage disabled until Keystore recovers.", err)
        }.getOrNull() ?: return null

        val legacy = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val legacyHost = legacy.getString(KEY_HOST, null)?.trim()
        val legacyToken = legacy.getString(KEY_TOKEN, null)?.trim()
        if (!legacyHost.isNullOrEmpty() || !legacyToken.isNullOrEmpty()) {
            val editor = secure.edit()
            if (!legacyHost.isNullOrEmpty()) editor.putString(KEY_HOST, legacyHost)
            editor.putInt(KEY_PORT, legacy.getInt(KEY_PORT, ChronoVaultSocketClient.DEFAULT_PORT))
            if (!legacyToken.isNullOrEmpty()) editor.putString(KEY_TOKEN, legacyToken)
            if (editor.commit()) {
                legacy.edit { clear() }
            }
        }
        cachedSecurePrefs = secure
        return secure
    }

    fun loadConfig(context: Context): OutboundSyncConfig? {
        val prefs = getSecurePrefsOrNull(context) ?: return null
        val host = prefs.getString(KEY_HOST, "")?.trim().orEmpty()
        val port = prefs.getInt(KEY_PORT, ChronoVaultSocketClient.DEFAULT_PORT)
        val token = prefs.getString(KEY_TOKEN, "")?.trim().orEmpty()
        if (host.isEmpty() || token.isEmpty()) return null
        return OutboundSyncConfig(host = host, port = port, token = token)
    }

    // commit() is needed synchronously here so check(...) verifies Keystore persistence before returning.
    @SuppressLint("UseKtx")
    fun saveConfig(context: Context, host: String, port: Int, token: String) {
        val prefs = getSecurePrefsOrNull(context)
            ?: throw IllegalStateException("Không thể khởi tạo kho lưu trữ mã hóa Android Keystore cho Token Socket.")
        check(
            prefs.edit()
                .putString(KEY_HOST, host.trim())
                .putInt(KEY_PORT, port)
                .putString(KEY_TOKEN, token.trim())
                .commit()
        ) { "Không thể lưu cấu hình Socket xuống bộ nhớ an toàn." }
        val appContext = context.applicationContext
        ChronoVaultSocketClient.closePersistentConnection()
        val session = runCatching { SessionManager(appContext) }.getOrNull()
        if (session != null && session.isLoggedIn()) {
            startKeepAliveSession(
                context = appContext,
                actorName = session.getFullName().orEmpty().ifBlank { session.getUsername().orEmpty() },
                role = session.getRole().orEmpty(),
                username = session.getUsername().orEmpty(),
                sessionId = session.getSessionId().orEmpty()
            )
        }
    }

    /**
     * Duy trì 1 phiên TCP Socket trực tuyến (Persistent Keep-Alive) trong suốt phiên đăng nhập
     * để màn hình Server hiển thị trực tiếp Client đang kết nối (`Client đang kết nối: 1`)
     * và lắng nghe tín hiệu Thu hồi phiên / Khóa tài khoản từ xa do Quản trị hệ thống gửi xuống.
     */
    fun startKeepAliveSession(
        context: Context,
        actorName: String = "",
        role: String = "",
        username: String = "",
        sessionId: String = ""
    ) {
        val appContext = context.applicationContext
        val config = loadConfig(appContext) ?: return
        val endpoint = runCatching { ChronoVaultSocketClient.parseEndpoint(config.host, config.port) }.getOrNull() ?: return
        val token = runCatching { ChronoVaultSocketClient.normalizeToken(config.token) }.getOrNull() ?: return
        val deviceInfo = com.example.chronovaultwms.core.security.DeviceNetworkUtils.getDeviceLabel()

        synchronized(keepAliveLock) {
            keepAliveJob?.cancel()
            keepAliveJob = syncScope.launch {
                var introduced = false
                while (isActive) {
                    try {
                        val beat = ChronoVaultSocketClient.sendKeepAlive(
                            endpoint = endpoint,
                            token = token,
                            actorName = actorName,
                            role = role,
                            initial = !introduced,
                            username = username,
                            sessionId = sessionId,
                            deviceInfo = deviceInfo
                        )
                        if (!beat.success) {
                            logger.warning("Phiên giữ kết nối TCP Socket bị Server từ chối: ${beat.message}")
                            ChronoVaultSocketClient.closePersistentConnection()
                            break
                        }
                        val revoked = beat.data?.get("sessionRevoked")?.asBoolean == true
                        if (revoked) {
                            val reason = beat.data?.get("revokeReason")?.asString
                                ?.takeIf { it.isNotBlank() }
                                ?: "Phiên làm việc của bạn đã bị Quản trị hệ thống thu hồi."
                            ChronoVaultSocketClient.closePersistentConnection()
                            sessionRevokedListener?.invoke(reason)
                            break
                        }
                        introduced = true
                        delay(15_000L)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        introduced = false
                        logger.log(Level.FINE, "Phiên giữ kết nối TCP Socket gián đoạn, thử kết nối lại sau 5s", e)
                        if (isActive) {
                            delay(5_000L)
                        }
                    }
                }
            }
        }
    }

    /** Đóng sạch phiên giữ kết nối TCP Socket khi người dùng đăng xuất hoặc thoát ứng dụng. */
    fun stopKeepAliveSession() {
        synchronized(keepAliveLock) {
            keepAliveJob?.cancel()
            keepAliveJob = null
        }
        ChronoVaultSocketClient.closePersistentConnection()
    }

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
            try {
                val dao = ChronoVaultDatabase.getInstance(appContext).outboundWorkflowDao()
                dao.insertSyncEvent(event)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.log(Level.WARNING, "Failed to persist sync event $eventType/$aggregateId", e)
                return@launch
            }
            flushPending(appContext)
        }
    }

    /**
     * Ghi nhận & đẩy cảnh báo / lỗi thao tác nghiệp vụ từ App Android (đăng nhập sai mật khẩu,
     * quét sai Serial, vượt công nợ/hạn mức, trái quyền RBAC, kiểm kê lệch...) lên TCP Socket Server
     * để cửa sổ Server GUI hiển thị nổi bật màu cảnh báo và lọc được trong mục "Cảnh báo / Lỗi".
     */
    fun recordClientError(
        context: Context,
        module: String,
        eventType: String,
        aggregateId: String,
        actorName: String,
        errorMessage: String,
        severity: String = "WARN",
        extras: Map<String, Any?> = emptyMap(),
        persistAuditLog: Boolean = true
    ) {
        val merged = LinkedHashMap<String, Any?>()
        merged.putAll(extras)
        merged["clientError"] = true
        merged["severity"] = severity.uppercase()
        recordAndSync(
            context = context,
            module = module,
            eventType = eventType,
            aggregateId = aggregateId.ifBlank { module },
            actorName = actorName.ifBlank { "Khách chưa đăng nhập" },
            summary = errorMessage.trim().ifBlank { "Lỗi thao tác nghiệp vụ trên Client" },
            extras = merged
        )

        if (persistAuditLog) {
            val appContext = context.applicationContext
            val upperType = eventType.uppercase()
            val auditSeverity = if (
                severity.equals("ERROR", ignoreCase = true) ||
                severity.equals("SECURITY", ignoreCase = true) ||
                upperType.contains("DENIED") ||
                upperType.contains("LOCK") ||
                upperType.contains("LOGIN") ||
                upperType.contains("AUTH") ||
                upperType.contains("RBAC")
            ) "SECURITY" else "WARNING"
            val session = runCatching { SessionManager(appContext) }.getOrNull()
            val resolvedRole = session?.getRole().orEmpty().ifBlank { "CLIENT" }
            val ts = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
            syncScope.launch {
                runCatching {
                    ChronoVaultDatabase.getInstance(appContext).auditLogDao().insertLog(
                        com.example.chronovaultwms.core.database.AuditLogEntity(
                            timestamp = ts,
                            actorName = actorName.ifBlank { "Khách chưa đăng nhập" },
                            role = resolvedRole,
                            action = eventType.uppercase(),
                            details = errorMessage.trim().ifBlank { "Cảnh báo thao tác nghiệp vụ" },
                            ipAddress = com.example.chronovaultwms.core.security.DeviceNetworkUtils.getTerminalSignature(),
                            severity = auditSeverity,
                            module = module
                        )
                    )
                }
            }
        }
    }

    /** Đẩy ngay các sự kiện đang chờ trong Room (outbound_sync_events) qua TCP Socket (gộp an toàn không mất wakeup). */
    fun flushPending(context: Context) {
        val appContext = context.applicationContext
        synchronized(this) {
            flushQueued.set(true)
            if (activeFlushJob?.isActive == true) return
            lateinit var launched: Job
            launched = syncScope.launch {
                try {
                    while (true) {
                        val shouldRun = synchronized(this@WarehouseEventSyncManager) {
                            if (!flushQueued.getAndSet(false)) {
                                activeFlushJob = null
                                false
                            } else {
                                true
                            }
                        }
                        if (!shouldRun) break
                        val config = loadConfig(appContext)
                        if (config == null) {
                            logger.info("Bỏ qua tự động đồng bộ Socket: chưa cấu hình IP/Token máy chủ.")
                            continue
                        }
                        try {
                            val dao = ChronoVaultDatabase.getInstance(appContext).outboundWorkflowDao()
                            val report = OutboundNetworkClient.syncPending(createQueue(dao), config)
                            if (!report.error.isNullOrBlank()) {
                                logger.warning("Đồng bộ nền TCP Socket tạm dừng (đã gửi ${report.sent}, còn ${report.pending}): ${report.error}")
                            } else if (report.pending > 0 && report.sent == 0) {
                                logger.warning("Có ${report.pending} sự kiện đang nằm hàng đợi cách ly lỗi chưa thể tự đẩy qua TCP Socket.")
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            logger.log(Level.WARNING, "Unexpected error during background socket sync", e)
                        }
                    }
                } finally {
                    synchronized(this@WarehouseEventSyncManager) {
                        if (activeFlushJob === launched) {
                            activeFlushJob = null
                        }
                    }
                }
            }
            activeFlushJob = launched
        }
    }

    fun createQueue(dao: OutboundWorkflowDao): OutboundSyncQueue = object : OutboundSyncQueue {
        override suspend fun pending() = dao.retryablePendingEvents()
        override suspend fun acknowledge(eventId: String, timestamp: String) =
            dao.markSynced(eventId, timestamp)
        override suspend fun fail(eventId: String, message: String) =
            dao.markFailed(eventId, message)
        override suspend fun quarantine(eventId: String, message: String) =
            dao.markDeadLetter(eventId, message)
        override suspend fun count() = dao.pendingCount()
    }

    fun sendFileIfConfigured(
        context: Context,
        fileName: String,
        fileBytes: ByteArray,
        actorName: String,
        module: String,
        onComplete: ((SocketServerResponse) -> Unit)? = null,
        onError: ((Throwable) -> Unit)? = null
    ) {
        val appContext = context.applicationContext
        syncScope.launch {
            val config = loadConfig(appContext)
            if (config == null) {
                logger.warning("Bỏ qua gửi file '$fileName' qua Socket: chưa cấu hình kết nối Server.")
                onError?.invoke(IllegalStateException("Chưa cấu hình kết nối TCP Socket Server."))
                return@launch
            }
            try {
                val response = ChronoVaultSocketClient.sendFilePacket(
                    host = config.host,
                    port = config.port,
                    token = config.token,
                    fileName = fileName,
                    fileBytes = fileBytes,
                    actorName = actorName,
                    module = module
                )
                if (!response.success) {
                    logger.warning("Server từ chối file '$fileName': ${response.message}")
                }
                onComplete?.invoke(response)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.log(Level.WARNING, "Failed to send file '$fileName' over TCP socket", e)
                onError?.invoke(e)
            }
        }
    }
}

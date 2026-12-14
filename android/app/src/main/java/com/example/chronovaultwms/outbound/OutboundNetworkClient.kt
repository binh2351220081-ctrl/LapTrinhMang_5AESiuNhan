package com.example.chronovaultwms.outbound

import com.example.chronovaultwms.core.database.OutboundOrderEntity
import com.example.chronovaultwms.core.database.OutboundSyncEventEntity
import com.example.chronovaultwms.core.network.ChronoVaultSocketClient
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.logging.Level
import java.util.logging.Logger

data class OutboundSyncConfig(
    val host: String,
    val port: Int = ChronoVaultSocketClient.DEFAULT_PORT,
    val token: String
)

data class OutboundSyncReport(val sent: Int, val pending: Int, val error: String? = null)

interface OutboundSyncQueue {
    suspend fun pending(): List<OutboundSyncEventEntity>
    suspend fun acknowledge(eventId: String, timestamp: String)
    suspend fun fail(eventId: String, message: String)
    suspend fun quarantine(eventId: String, message: String) = fail(eventId, message)
    suspend fun count(): Int
}

/**
 * Bộ vận chuyển sự kiện qua TCP Socket thuần (không dùng HTTP/HTTPS/API).
 * Mỗi sự kiện được đóng gói thành gói tin CVLT gửi qua java.net.Socket và chỉ đánh dấu đã đồng bộ
 * khi nhận được gói tin phản hồi PKT_RESPONSE xác nhận khớp eventId từ Server.
 */
object OutboundNetworkClient {
    const val EVENT_STOCK_RESERVED = "EVENT_STOCK_RESERVED"
    const val EVENT_DISPATCH_COMPLETED = "EVENT_DISPATCH_COMPLETED"
    private val logger = Logger.getLogger("OutboundNetworkClient")
    private val mutex = Mutex()
    private val gson = Gson()

    fun buildEventPayload(event: OutboundSyncEventEntity): String {
        val data = JsonParser.parseString(event.payloadJson)
        require(data.isJsonObject || data.isJsonArray) { "Nội dung sự kiện không hợp lệ." }
        return gson.toJson(
            mapOf(
                "eventId" to event.eventId,
                "eventType" to event.eventType,
                "aggregateId" to event.aggregateId,
                "createdAt" to event.createdAt,
                "payload" to data
            )
        )
    }

    suspend fun syncPending(queue: OutboundSyncQueue, config: OutboundSyncConfig): OutboundSyncReport = mutex.withLock {
        withContext(Dispatchers.IO) {
            val endpoint = try {
                ChronoVaultSocketClient.parseEndpoint(config.host, config.port)
            } catch (e: IllegalArgumentException) {
                return@withContext OutboundSyncReport(0, queue.count(), e.message)
            }
            val token = try {
                ChronoVaultSocketClient.normalizeToken(config.token)
            } catch (e: IllegalArgumentException) {
                return@withContext OutboundSyncReport(0, queue.count(), e.message)
            }

            var sent = 0
            var lastNonFatalError: String? = null
            while (true) {
                currentCoroutineContext().ensureActive()
                val batch = queue.pending()
                if (batch.isEmpty()) break
                var madeProgressOrQuarantined = false
                for (event in batch) {
                    currentCoroutineContext().ensureActive()
                    val envelope = try {
                        buildEventPayload(event)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        if (e is IllegalArgumentException || e is JsonSyntaxException || e is IllegalStateException) {
                            val err = e.message?.takeIf { it.isNotBlank() }?.take(240) ?: "Payload sự kiện không hợp lệ."
                            logger.log(Level.WARNING, "Quarantining malformed sync event ${event.eventId}", e)
                            val failReport = tryQuarantine(queue, event.eventId, err, sent, batch.size)
                            if (failReport != null) return@withContext failReport
                            lastNonFatalError = err
                            madeProgressOrQuarantined = true
                            continue
                        }
                        throw e
                    }

                    try {
                        val ack = ChronoVaultSocketClient.sendEventPacket(
                            host = endpoint.host,
                            port = endpoint.port,
                            token = token,
                            eventEnvelopeJson = envelope
                        )
                        if (!ack.success && ack.packetType == "EVENT") {
                            // Server explicitly rejected this specific event's structure/content; quarantine so newer valid events aren't blocked.
                            val err = ack.message.ifBlank { "Server từ chối dữ liệu sự kiện." }.take(240)
                            logger.warning("Server rejected event ${event.eventId} permanently: $err")
                            val failReport = tryQuarantine(queue, event.eventId, err, sent, batch.size)
                            if (failReport != null) return@withContext failReport
                            lastNonFatalError = err
                            madeProgressOrQuarantined = true
                            continue
                        }
                        check(ack.success) {
                            ack.message.ifBlank { "Server từ chối gói tin sự kiện qua Socket." }
                        }
                        check(ack.eventId == event.eventId) {
                            "Server chưa xác nhận đúng mã sự kiện; dữ liệu được giữ lại trong hàng đợi."
                        }
                        queue.acknowledge(event.eventId, Instant.now().toString())
                        sent++
                        madeProgressOrQuarantined = true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.log(Level.WARNING, "Transient socket sync failure on event ${event.eventId}", e)
                        val error = e.message?.takeIf { it.isNotBlank() }?.take(240)
                            ?: "Không kết nối được Socket Server."
                        try {
                            queue.fail(event.eventId, error)
                        } catch (qErr: CancellationException) {
                            throw qErr
                        } catch (qErr: Exception) {
                            logger.log(Level.WARNING, "Failed to update retry count for ${event.eventId}", qErr)
                        }
                        return@withContext OutboundSyncReport(sent, safeQueueCount(queue, batch.size), error)
                    }
                }
                if (!madeProgressOrQuarantined) break
            }
            OutboundSyncReport(sent, safeQueueCount(queue, 0), lastNonFatalError)
        }
    }

    private suspend fun tryQuarantine(
        queue: OutboundSyncQueue,
        eventId: String,
        err: String,
        sent: Int,
        fallbackPending: Int
    ): OutboundSyncReport? {
        return try {
            queue.quarantine(eventId, err)
            null
        } catch (qErr: CancellationException) {
            throw qErr
        } catch (qErr: Exception) {
            logger.log(Level.WARNING, "Failed to quarantine event $eventId", qErr)
            OutboundSyncReport(sent, safeQueueCount(queue, fallbackPending), err)
        }
    }

    private suspend fun safeQueueCount(queue: OutboundSyncQueue, fallback: Int): Int {
        return try {
            queue.count()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.log(Level.WARNING, "Failed to count pending queue", e)
            fallback
        }
    }

    fun buildStockReservedPayload(order: OutboundOrderEntity): String = gson.toJson(
        mapOf(
            "eventType" to EVENT_STOCK_RESERVED,
            "orderCode" to order.orderCode,
            "dealerId" to order.dealerId,
            "productCode" to order.productCode,
            "quantity" to order.convertedQuantity,
            "serialNumbers" to emptyList<String>(),
            "actorName" to order.createdBy.ifBlank { "System" },
            "timestamp" to order.createdDate
        )
    )

    fun buildDispatchCompletedPayload(order: OutboundOrderEntity, serials: List<String>, timestamp: String): String =
        gson.toJson(
            mapOf(
                "eventType" to EVENT_DISPATCH_COMPLETED,
                "orderCode" to order.orderCode,
                "dealerId" to order.dealerId,
                "productCode" to order.productCode,
                "quantity" to order.convertedQuantity,
                "serialNumbers" to serials,
                "actorName" to order.dispatchedBy.ifBlank { "System" },
                "timestamp" to timestamp
            )
        )
}

package com.example.chronovaultwms.outbound

import com.example.chronovaultwms.core.database.OutboundOrderEntity
import com.example.chronovaultwms.core.database.OutboundSyncEventEntity
import com.example.chronovaultwms.core.network.ChronoVaultSocketClient
import com.example.chronovaultwms.core.network.SocketEndpoint
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant

data class OutboundSyncConfig(val serverAddress: String, val token: String)
data class OutboundSyncReport(val sent: Int, val pending: Int, val error: String? = null)

interface OutboundSyncQueue {
    suspend fun pending(): List<OutboundSyncEventEntity>
    suspend fun acknowledge(eventId: String, timestamp: String)
    suspend fun fail(eventId: String, message: String)
    suspend fun count(): Int
}

/**
 * Durable event transport qua thuần TCP Socket (java.net.Socket).
 * Tuyệt đối không sử dụng HTTP/HTTPS/OkHttp/Retrofit.
 */
object OutboundNetworkClient {
    const val EVENT_STOCK_RESERVED = "EVENT_STOCK_RESERVED"
    const val EVENT_DISPATCH_COMPLETED = "EVENT_DISPATCH_COMPLETED"
    private val mutex = Mutex()
    private val gson = Gson()

    fun parseSocketAddress(rawAddress: String?): SocketEndpoint =
        ChronoVaultSocketClient.parseEndpoint(rawAddress)

    fun validateSocketToken(rawToken: String?): String =
        ChronoVaultSocketClient.validateToken(rawToken)

    private fun extractModule(event: OutboundSyncEventEntity): String {
        val fromPayload = runCatching {
            val obj = JsonParser().parse(event.payloadJson)
            if (obj.isJsonObject) obj.asJsonObject.get("module")?.asString else null
        }.getOrNull()
        if (!fromPayload.isNullOrBlank()) return fromPayload
        return when {
            event.eventType.startsWith("TV1_") -> "TV1_PRODUCT"
            event.eventType.startsWith("TV2_") -> "TV2_INBOUND"
            event.eventType.startsWith("TV4_") -> "TV4_INVENTORY"
            event.eventType.startsWith("TV5_") -> "TV5_DASHBOARD"
            else -> "TV3_OUTBOUND"
        }
    }

    suspend fun syncPending(queue: OutboundSyncQueue, config: OutboundSyncConfig): OutboundSyncReport = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                parseSocketAddress(config.serverAddress)
                validateSocketToken(config.token)
            } catch (e: IllegalArgumentException) {
                return@withContext OutboundSyncReport(0, queue.count(), e.message)
            }

            var sent = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                val batch = queue.pending()
                if (batch.isEmpty()) break
                for (event in batch) {
                    currentCoroutineContext().ensureActive()
                    try {
                        ChronoVaultSocketClient.sendSyncEvent(
                            rawAddress = config.serverAddress,
                            rawToken = config.token,
                            module = extractModule(event),
                            event = event
                        )
                        queue.acknowledge(event.eventId, Instant.now().toString())
                        sent++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val error = e.message?.take(240) ?: "Không kết nối được TCP Socket Server."
                        queue.fail(event.eventId, error)
                        return@withContext OutboundSyncReport(sent, queue.count(), error)
                    }
                }
            }
            OutboundSyncReport(sent, queue.count())
        }
    }

    fun buildStockReservedPayload(order: OutboundOrderEntity): String = gson.toJson(mapOf(
        "module" to "TV3_OUTBOUND",
        "eventType" to EVENT_STOCK_RESERVED, "orderCode" to order.orderCode,
        "dealerId" to order.dealerId, "productCode" to order.productCode,
        "quantity" to order.convertedQuantity, "serialNumbers" to emptyList<String>(),
        "actorName" to order.createdBy.ifBlank { "Tô Đức Thảo" }, "timestamp" to order.createdDate))

    fun buildDispatchCompletedPayload(order: OutboundOrderEntity, serials: List<String>, timestamp: String): String =
        gson.toJson(mapOf(
            "module" to "TV3_OUTBOUND",
            "eventType" to EVENT_DISPATCH_COMPLETED, "orderCode" to order.orderCode,
            "dealerId" to order.dealerId, "productCode" to order.productCode,
            "quantity" to order.convertedQuantity, "serialNumbers" to serials,
            "actorName" to order.dispatchedBy.ifBlank { "Tô Đức Thảo" }, "timestamp" to timestamp))
}

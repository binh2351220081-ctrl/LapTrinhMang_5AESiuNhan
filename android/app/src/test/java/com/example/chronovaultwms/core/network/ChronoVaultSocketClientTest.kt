package com.example.chronovaultwms.core.network

import com.example.chronovaultwms.core.database.OutboundSyncEventEntity
import com.example.chronovaultwms.outbound.OutboundNetworkClient
import com.example.chronovaultwms.outbound.OutboundSyncConfig
import com.example.chronovaultwms.outbound.OutboundSyncQueue
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class ChronoVaultSocketClientTest {

    @Test
    fun parseEndpoint_rejectsHttpAndHttpsUrls() {
        assertThrows(IllegalArgumentException::class.java) {
            ChronoVaultSocketClient.parseEndpoint("http://10.0.2.2:8080", 9090)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ChronoVaultSocketClient.parseEndpoint("https://example.com/api", 9090)
        }
        val valid = ChronoVaultSocketClient.parseEndpoint("192.168.1.50", 9090)
        assertEquals("192.168.1.50", valid.host)
        assertEquals(9090, valid.port)

        assertThrows(IllegalArgumentException::class.java) {
            ChronoVaultSocketClient.parseEndpoint("192.168.1.50:9091", 9090)
        }
        val ipv6 = ChronoVaultSocketClient.parseEndpoint("[::1]:9091")
        assertEquals("::1", ipv6.host)
        assertEquals(9091, ipv6.port)
    }

    @Test
    fun ping_string_file_and_eventPackets_exchangeOverRawTcpSocket() {
        val capturedFileBytes = AtomicReference<ByteArray>()
        val capturedText = AtomicReference<String>()
        val serverSocket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val port = serverSocket.localPort

        val worker = thread(isDaemon = true) {
            repeat(4) {
                serverSocket.accept().use { client ->
                    val input = DataInputStream(BufferedInputStream(client.getInputStream()))
                    val out = DataOutputStream(BufferedOutputStream(client.getOutputStream()))

                    val magic = ByteArray(4)
                    input.readFully(magic)
                    assertTrue(magic.contentEquals(ChronoVaultSocketClient.MAGIC))

                    val pktType = input.readByte()
                    val headerLen = input.readInt()
                    val payloadLen = input.readLong()
                    val headerBytes = ByteArray(headerLen)
                    input.readFully(headerBytes)
                    val payloadBytes = ByteArray(payloadLen.toInt())
                    if (payloadLen > 0) input.readFully(payloadBytes)

                    val headerJson = JsonParser.parseString(String(headerBytes, Charsets.UTF_8)).asJsonObject
                    val replyJson = when (pktType) {
                        ChronoVaultSocketClient.PKT_PING -> """{"success":true,"packetType":"PING","message":"PONG OK","serverIp":"127.0.0.1","serverPort":$port}"""
                        ChronoVaultSocketClient.PKT_STRING_COMMAND -> {
                            capturedText.set(headerJson.get("text").asString)
                            """{"success":true,"packetType":"STRING_RESULT","message":"Processed: ${headerJson.get("text").asString.uppercase()}","serverIp":"127.0.0.1","serverPort":$port}"""
                        }
                        ChronoVaultSocketClient.PKT_FILE_UPLOAD -> {
                            capturedFileBytes.set(payloadBytes)
                            val sha = MessageDigest.getInstance("SHA-256").digest(payloadBytes).joinToString("") { "%02x".format(it) }
                            """{"success":true,"packetType":"FILE_RESULT","message":"Saved ${headerJson.get("fileName").asString} ($sha)","serverIp":"127.0.0.1","serverPort":$port}"""
                        }
                        ChronoVaultSocketClient.PKT_STRING_EVENT -> {
                            val eventId = headerJson.getAsJsonObject("event").get("eventId").asString
                            """{"success":true,"packetType":"EVENT_ACK","message":"ACK","serverIp":"127.0.0.1","serverPort":$port,"eventId":"$eventId","sequence":1,"duplicate":false}"""
                        }
                        else -> """{"success":false,"packetType":"ERROR","message":"Unsupported"}"""
                    }
                    val respBytes = replyJson.toByteArray(Charsets.UTF_8)
                    out.write(ChronoVaultSocketClient.MAGIC)
                    out.writeByte(ChronoVaultSocketClient.PKT_RESPONSE.toInt())
                    out.writeInt(respBytes.size)
                    out.writeLong(0L)
                    out.write(respBytes)
                    out.flush()
                }
            }
        }

        try {
            val pingRes = ChronoVaultSocketClient.ping("127.0.0.1", port, "TEST_TOKEN")
            assertTrue(pingRes.success)
            assertEquals("PONG OK", pingRes.message)

            val strRes = ChronoVaultSocketClient.sendStringPacket("127.0.0.1", port, "TEST_TOKEN", "hello socket")
            assertTrue(strRes.success)
            assertEquals("hello socket", capturedText.get())
            assertTrue(strRes.message.contains("HELLO SOCKET"))

            val sampleCsv = "col1,col2\n1,Rolex\n".toByteArray(Charsets.UTF_8)
            val fileRes = ChronoVaultSocketClient.sendFilePacket("127.0.0.1", port, "TEST_TOKEN", "report.csv", sampleCsv)
            assertTrue(fileRes.success)
            assertTrue(capturedFileBytes.get().contentEquals(sampleCsv))

            val events = mutableListOf(
                OutboundSyncEventEntity(
                    eventId = "evt-1",
                    eventType = "TV3_ORDER_DISPATCHED",
                    aggregateId = "DS-2026-001",
                    payloadJson = """{"module":"TV3_OUTBOUND","summary":"Test"}""",
                    createdAt = "2026-12-12T12:00:00Z"
                )
            )
            val syncedIds = mutableListOf<String>()
            val queue = object : OutboundSyncQueue {
                override suspend fun pending() = events.filter { it.eventId !in syncedIds }
                override suspend fun acknowledge(eventId: String, timestamp: String) {
                    syncedIds.add(eventId)
                }
                override suspend fun fail(eventId: String, message: String) = Unit
                override suspend fun count() = events.count { it.eventId !in syncedIds }
            }
            val syncReport = runBlocking {
                OutboundNetworkClient.syncPending(queue, OutboundSyncConfig("127.0.0.1", port, "TEST_TOKEN"))
            }
            assertEquals(1, syncReport.sent)
            assertEquals(0, syncReport.pending)
            assertFalse(syncedIds.isEmpty())
        } finally {
            runCatching { serverSocket.close() }
            worker.join(3000)
        }
    }

    @Test
    fun syncPending_quarantinesMalformedEventsWithoutBlockingSubsequentValidEvents() {
        val serverSocket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val port = serverSocket.localPort
        val worker = thread(isDaemon = true) {
            serverSocket.accept().use { client ->
                val input = DataInputStream(BufferedInputStream(client.getInputStream()))
                val out = DataOutputStream(BufferedOutputStream(client.getOutputStream()))
                val magic = ByteArray(4)
                input.readFully(magic)
                input.readByte()
                val hLen = input.readInt()
                val pLen = input.readLong()
                val hBytes = ByteArray(hLen)
                input.readFully(hBytes)
                if (pLen > 0) input.readFully(ByteArray(pLen.toInt()))
                val eventId = JsonParser.parseString(String(hBytes, Charsets.UTF_8))
                    .asJsonObject.getAsJsonObject("event").get("eventId").asString
                val reply = """{"success":true,"packetType":"EVENT_ACK","message":null,"serverIp":"127.0.0.1","serverPort":$port,"eventId":"$eventId","sequence":1,"duplicate":null}"""
                val bytes = reply.toByteArray(Charsets.UTF_8)
                out.write(ChronoVaultSocketClient.MAGIC)
                out.writeByte(ChronoVaultSocketClient.PKT_RESPONSE.toInt())
                out.writeInt(bytes.size)
                out.writeLong(0L)
                out.write(bytes)
                out.flush()
            }
        }
        try {
            val events = listOf(
                OutboundSyncEventEntity("bad-evt", "TV3_ORDER", "DS-1", "NOT_JSON", "2026-12-12T12:00:00Z"),
                OutboundSyncEventEntity("good-evt", "TV3_ORDER", "DS-2", """{"module":"TV3_OUTBOUND"}""", "2026-12-12T12:00:01Z")
            )
            val acked = mutableListOf<String>()
            val quarantined = mutableListOf<String>()
            val queue = object : OutboundSyncQueue {
                override suspend fun pending() = events.filter { it.eventId !in acked && it.eventId !in quarantined }
                override suspend fun acknowledge(eventId: String, timestamp: String) { acked.add(eventId) }
                override suspend fun fail(eventId: String, message: String) = Unit
                override suspend fun quarantine(eventId: String, message: String) { quarantined.add(eventId) }
                override suspend fun count() = events.count { it.eventId !in acked }
            }
            val report = runBlocking {
                OutboundNetworkClient.syncPending(queue, OutboundSyncConfig("127.0.0.1", port, "TEST_TOKEN"))
            }
            assertEquals(1, report.sent)
            assertEquals(listOf("good-evt"), acked)
            assertEquals(listOf("bad-evt"), quarantined)
        } finally {
            runCatching { serverSocket.close() }
            worker.join(3000)
        }
    }

    @Test
    fun syncPending_quarantinesServerEventRejectionWithoutBlockingSubsequentEvents() {
        val serverSocket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val port = serverSocket.localPort
        val worker = thread(isDaemon = true) {
            repeat(2) { idx ->
                serverSocket.accept().use { client ->
                    val input = DataInputStream(BufferedInputStream(client.getInputStream()))
                    val out = DataOutputStream(BufferedOutputStream(client.getOutputStream()))
                    input.readFully(ByteArray(4))
                    input.readByte()
                    val hLen = input.readInt()
                    val pLen = input.readLong()
                    val hBytes = ByteArray(hLen)
                    input.readFully(hBytes)
                    if (pLen > 0) input.readFully(ByteArray(pLen.toInt()))
                    val eventId = JsonParser.parseString(String(hBytes, Charsets.UTF_8))
                        .asJsonObject.getAsJsonObject("event").get("eventId").asString
                    val reply = if (idx == 0) {
                        """{"success":false,"packetType":"EVENT","message":"eventId bị trùng nhưng khác dữ liệu.","serverIp":"127.0.0.1","serverPort":$port}"""
                    } else {
                        """{"success":true,"packetType":"EVENT_ACK","message":"ACK","serverIp":"127.0.0.1","serverPort":$port,"eventId":"$eventId","sequence":2,"duplicate":false}"""
                    }
                    val bytes = reply.toByteArray(Charsets.UTF_8)
                    out.write(ChronoVaultSocketClient.MAGIC)
                    out.writeByte(ChronoVaultSocketClient.PKT_RESPONSE.toInt())
                    out.writeInt(bytes.size)
                    out.writeLong(0L)
                    out.write(bytes)
                    out.flush()
                }
            }
        }
        try {
            val events = listOf(
                OutboundSyncEventEntity("conflict-evt", "TV3_ORDER", "DS-1", """{"module":"TV3_OUTBOUND"}""", "2026-12-12T12:00:00Z"),
                OutboundSyncEventEntity("valid-evt", "TV3_ORDER", "DS-2", """{"module":"TV3_OUTBOUND"}""", "2026-12-12T12:00:01Z")
            )
            val acked = mutableListOf<String>()
            val quarantined = mutableListOf<String>()
            val queue = object : OutboundSyncQueue {
                override suspend fun pending() = events.filter { it.eventId !in acked && it.eventId !in quarantined }
                override suspend fun acknowledge(eventId: String, timestamp: String) { acked.add(eventId) }
                override suspend fun fail(eventId: String, message: String) = Unit
                override suspend fun quarantine(eventId: String, message: String) { quarantined.add(eventId) }
                override suspend fun count() = events.count { it.eventId !in acked }
            }
            val report = runBlocking {
                OutboundNetworkClient.syncPending(queue, OutboundSyncConfig("127.0.0.1", port, "TEST_TOKEN"))
            }
            assertEquals(1, report.sent)
            assertEquals(listOf("valid-evt"), acked)
            assertEquals(listOf("conflict-evt"), quarantined)
        } finally {
            runCatching { serverSocket.close() }
            worker.join(3000)
        }
    }

    @Test
    fun syncPending_stopsCleanlyWhenQuarantineThrowsWithoutInfiniteLoop() {
        val events = listOf(
            OutboundSyncEventEntity("bad-evt", "TV3_ORDER", "DS-1", "NOT_JSON", "2026-12-12T12:00:00Z")
        )
        var pendingCalls = 0
        val queue = object : OutboundSyncQueue {
            override suspend fun pending(): List<OutboundSyncEventEntity> {
                pendingCalls++
                return events
            }
            override suspend fun acknowledge(eventId: String, timestamp: String) = Unit
            override suspend fun fail(eventId: String, message: String) = Unit
            override suspend fun quarantine(eventId: String, message: String): Unit =
                throw IllegalStateException("SQLite write error")
            override suspend fun count() = events.size
        }
        val report = runBlocking {
            OutboundNetworkClient.syncPending(queue, OutboundSyncConfig("127.0.0.1", 9090, "TEST_TOKEN"))
        }
        assertEquals(0, report.sent)
        assertEquals(1, report.pending)
        assertEquals(1, pendingCalls)
        assertFalse(report.error.isNullOrBlank())
    }

    @Test
    fun persistentSocket_reusesSingleTcpConnectionAcrossKeepAlivePingStringEventAndFile() {
        ChronoVaultSocketClient.closePersistentConnection()
        val acceptCount = AtomicInteger(0)
        val receivedTypes = mutableListOf<Byte>()
        val serverSocket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val port = serverSocket.localPort

        val worker = thread(isDaemon = true) {
            serverSocket.accept().use { client ->
                acceptCount.incrementAndGet()
                val input = DataInputStream(BufferedInputStream(client.getInputStream()))
                val out = DataOutputStream(BufferedOutputStream(client.getOutputStream()))
                val magic = ByteArray(4)
                while (true) {
                    try {
                        input.readFully(magic)
                    } catch (_: EOFException) {
                        break
                    }
                    assertTrue(magic.contentEquals(ChronoVaultSocketClient.MAGIC))
                    val pktType = input.readByte()
                    receivedTypes.add(pktType)
                    val hLen = input.readInt()
                    val pLen = input.readLong()
                    val hBytes = ByteArray(hLen)
                    input.readFully(hBytes)
                    if (pLen > 0) input.readFully(ByteArray(pLen.toInt()))
                    val headerJson = JsonParser.parseString(String(hBytes, Charsets.UTF_8)).asJsonObject
                    val reply = when (pktType) {
                        ChronoVaultSocketClient.PKT_STRING_EVENT -> {
                            val eventId = headerJson.getAsJsonObject("event").get("eventId").asString
                            """{"success":true,"packetType":"EVENT_ACK","message":"ACK","serverIp":"127.0.0.1","serverPort":$port,"eventId":"$eventId","sequence":1,"duplicate":false}"""
                        }
                        else -> """{"success":true,"packetType":"OK","message":"OK","serverIp":"127.0.0.1","serverPort":$port}"""
                    }
                    val respBytes = reply.toByteArray(Charsets.UTF_8)
                    out.write(ChronoVaultSocketClient.MAGIC)
                    out.writeByte(ChronoVaultSocketClient.PKT_RESPONSE.toInt())
                    out.writeInt(respBytes.size)
                    out.writeLong(0L)
                    out.write(respBytes)
                    out.flush()
                }
            }
        }

        try {
            val endpoint = ChronoVaultSocketClient.parseEndpoint("127.0.0.1", port)
            assertTrue(ChronoVaultSocketClient.sendKeepAlive(endpoint, "T", "Thao", "OPERATIONS_STAFF", true).success)
            assertTrue(ChronoVaultSocketClient.ping("127.0.0.1", port, "T").success)
            assertTrue(ChronoVaultSocketClient.sendStringPacket("127.0.0.1", port, "T", "STATS").success)
            assertTrue(ChronoVaultSocketClient.sendEventPacket("127.0.0.1", port, "T", """{"eventId":"e-1","eventType":"TV3_TEST","aggregateId":"DS-1","createdAt":"2026-12-15T02:27:00Z","payload":{"module":"TV3_OUTBOUND"}}""").success)
            assertTrue(ChronoVaultSocketClient.sendFilePacket("127.0.0.1", port, "T", "test.csv", "a,b\n1,2\n".toByteArray()).success)
            assertTrue(ChronoVaultSocketClient.sendKeepAlive(endpoint, "T", "Thao", "OPERATIONS_STAFF", false).success)

            ChronoVaultSocketClient.closePersistentConnection()
            worker.join(3000)

            assertEquals(1, acceptCount.get())
            assertEquals(6, receivedTypes.size)
        } finally {
            ChronoVaultSocketClient.closePersistentConnection()
            runCatching { serverSocket.close() }
        }
    }
}

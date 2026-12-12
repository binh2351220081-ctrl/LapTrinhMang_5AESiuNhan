package com.example.chronovaultwms.core.network

import com.example.chronovaultwms.core.database.OutboundSyncEventEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket

data class SocketEndpoint(val host: String, val port: Int)

data class SocketAckResult(
    val eventId: String,
    val sequence: Long,
    val status: String
)

data class SocketFileResult(
    val savedName: String,
    val bytesReceived: Long,
    val sha256Prefix: String
)

/**
 * Pure TCP Socket Client sử dụng java.net.Socket (AF_INET / SOCK_STREAM).
 * Tuyệt đối KHÔNG sử dụng HTTP, HTTPS, Retrofit, OkHttp hay REST API.
 *
 * Giao thức đóng khung nhị phân:
 *   [4-byte Big-Endian Length][UTF-8 Command Frame]
 *   (+ raw binary bytes ngay sau khung lệnh khi gửi tệp UPLOAD_FILE)
 */
object ChronoVaultSocketClient {
    const val DEFAULT_HOST = "10.0.2.2"
    const val DEFAULT_PORT = 9090
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val MAX_RESPONSE_BYTES = 1_048_576

    fun parseEndpoint(rawAddress: String?): SocketEndpoint {
        val trimmed = rawAddress?.trim().orEmpty()
        require(trimmed.isNotEmpty()) { "Vui lòng nhập địa chỉ IP:Port của Socket Server (VD: 10.0.2.2:9090)." }
        require(!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            "Hệ thống dùng TCP Socket thuần (IP:Port), không sử dụng giao thức HTTP/HTTPS."
        }
        val colonIndex = trimmed.lastIndexOf(':')
        val host: String
        val port: Int
        if (colonIndex > 0) {
            host = trimmed.substring(0, colonIndex).trim()
            port = trimmed.substring(colonIndex + 1).trim().toIntOrNull()
                ?: throw IllegalArgumentException("Cổng Socket không hợp lệ. Ví dụ đúng: 10.0.2.2:9090")
        } else {
            host = trimmed
            port = DEFAULT_PORT
        }
        require(host.isNotEmpty() && !host.contains('/') && !host.contains(' ')) {
            "Địa chỉ IP / Hostname không hợp lệ."
        }
        require(port in 1..65535) { "Cổng Socket phải nằm trong khoảng 1..65535." }
        return SocketEndpoint(host, port)
    }

    fun validateToken(rawToken: String?): String {
        val value = rawToken?.trim().orEmpty()
        require(value.isNotEmpty()) { "Chưa nhập mã xác thực Socket (Token)." }
        require('|' !in value && '\n' !in value && '\r' !in value) {
            "Mã xác thực Socket chứa ký tự không hợp lệ."
        }
        return value
    }

    private fun writeFrame(out: DataOutputStream, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
        out.flush()
    }

    private fun readFrame(input: DataInputStream): String {
        val length = input.readInt()
        check(length in 1..MAX_RESPONSE_BYTES) { "Gói tin phản hồi từ Server có kích thước bất thường ($length bytes)." }
        val buf = ByteArray(length)
        input.readFully(buf)
        return String(buf, Charsets.UTF_8)
    }

    private fun <T> withSocket(endpoint: SocketEndpoint, block: (DataOutputStream, DataInputStream) -> T): T {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(endpoint.host, endpoint.port), CONNECT_TIMEOUT_MS)
            socket.soTimeout = READ_TIMEOUT_MS
            val out = DataOutputStream(socket.getOutputStream())
            val input = DataInputStream(socket.getInputStream())
            return block(out, input)
        }
    }

    suspend fun ping(rawAddress: String, rawToken: String): String = withContext(Dispatchers.IO) {
        val endpoint = parseEndpoint(rawAddress)
        val token = validateToken(rawToken)
        withSocket(endpoint) { out, input ->
            writeFrame(out, "PING|$token")
            val reply = readFrame(input)
            val parts = reply.split("|")
            if (parts.firstOrNull() != "OK") {
                throw IllegalStateException(parts.getOrNull(2) ?: "Socket Server từ chối kết nối ($reply).")
            }
            val serverAddr = parts.getOrNull(2).orEmpty()
            val eventsInfo = parts.getOrNull(3).orEmpty()
            val filesInfo = parts.getOrNull(4).orEmpty()
            "Kết nối TCP Socket thành công!\nServer Socket: $serverAddr ($eventsInfo, $filesInfo)"
        }
    }

    suspend fun getStats(rawAddress: String, rawToken: String): String = withContext(Dispatchers.IO) {
        val endpoint = parseEndpoint(rawAddress)
        val token = validateToken(rawToken)
        withSocket(endpoint) { out, input ->
            writeFrame(out, "GET_STATS|$token")
            val reply = readFrame(input)
            val parts = reply.split("|", limit = 5)
            if (parts.firstOrNull() != "OK") {
                throw IllegalStateException(parts.getOrNull(2) ?: "Không lấy được thống kê Server ($reply).")
            }
            "Tổng sự kiện: ${parts.getOrNull(2) ?: "0"} • Tệp đã nhận: ${parts.getOrNull(3) ?: "0"}\n${parts.getOrNull(4).orEmpty()}"
        }
    }

    suspend fun sendSyncEvent(
        rawAddress: String,
        rawToken: String,
        module: String,
        event: OutboundSyncEventEntity
    ): SocketAckResult = withContext(Dispatchers.IO) {
        val endpoint = parseEndpoint(rawAddress)
        val token = validateToken(rawToken)
        val cleanPayload = event.payloadJson.replace("\r", " ").replace("\n", " ")
        val frame = listOf(
            "SYNC_EVENT",
            token,
            event.eventId.replace("|", "_"),
            module.replace("|", "_"),
            event.eventType.replace("|", "_"),
            event.aggregateId.replace("|", "_"),
            event.createdAt.replace("|", "_"),
            cleanPayload
        ).joinToString("|")

        withSocket(endpoint) { out, input ->
            writeFrame(out, frame)
            val reply = readFrame(input)
            val parts = reply.split("|")
            if (parts.firstOrNull() != "OK" || parts.getOrNull(1) != "ACK") {
                throw IllegalStateException(parts.getOrNull(2) ?: "Socket Server từ chối gói tin ($reply).")
            }
            val ackId = parts.getOrNull(2).orEmpty()
            check(ackId == event.eventId) {
                "Mã xác nhận ACK từ Server không khớp với sự kiện đã gửi."
            }
            SocketAckResult(
                eventId = ackId,
                sequence = parts.getOrNull(3)?.toLongOrNull() ?: 0L,
                status = parts.getOrNull(4) ?: "NEW"
            )
        }
    }

    suspend fun uploadFile(
        rawAddress: String,
        rawToken: String,
        module: String,
        actorName: String,
        fileName: String,
        fileBytes: ByteArray
    ): SocketFileResult = withContext(Dispatchers.IO) {
        val endpoint = parseEndpoint(rawAddress)
        val token = validateToken(rawToken)
        require(fileBytes.isNotEmpty()) { "Nội dung tệp rỗng, không thể gửi qua Socket." }
        val safeModule = module.replace("|", "_")
        val safeActor = actorName.ifBlank { "System" }.replace("|", "_")
        val safeName = fileName.replace("|", "_")

        withSocket(endpoint) { out, input ->
            writeFrame(out, "UPLOAD_FILE|$token|$safeModule|$safeActor|$safeName|${fileBytes.size}")
            out.write(fileBytes)
            out.flush()
            val reply = readFrame(input)
            val parts = reply.split("|")
            if (parts.firstOrNull() != "OK" || parts.getOrNull(1) != "FILE_SAVED") {
                throw IllegalStateException(parts.getOrNull(2) ?: "Socket Server từ chối tệp ($reply).")
            }
            SocketFileResult(
                savedName = parts.getOrNull(2).orEmpty(),
                bytesReceived = parts.getOrNull(3)?.toLongOrNull() ?: fileBytes.size.toLong(),
                sha256Prefix = parts.getOrNull(4).orEmpty()
            )
        }
    }
}


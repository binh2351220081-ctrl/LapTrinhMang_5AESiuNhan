package com.example.chronovaultwms.core.network

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.util.logging.Logger

data class SocketEndpoint(val host: String, val port: Int)

data class SocketServerResponse(
    val success: Boolean,
    val packetType: String,
    val message: String,
    val serverIp: String = "",
    val serverPort: Int = 0,
    val clientEndpoint: String = "",
    val sequence: Long? = null,
    val duplicate: Boolean = false,
    val eventId: String? = null,
    val data: JsonObject? = null
)

/**
 * Pure TCP Socket Client sử dụng giao thức đóng khung nhị phân CVLT (ChronoVault Socket Protocol v1).
 * Tuyệt đối không sử dụng HTTP, HTTPS, REST API hay thư viện web.
 *
 * Cấu trúc 1 gói tin trên luồng TCP:
 *   [4 bytes MAGIC "CVLT"] [1 byte Type] [4 bytes HeaderLen (BE)] [8 bytes PayloadLen (BE)]
 *   [HeaderLen bytes UTF-8 JSON] [PayloadLen bytes dữ liệu nhị phân (file)]
 */
object ChronoVaultSocketClient {
    const val DEFAULT_PORT = 9090
    val MAGIC = byteArrayOf('C'.code.toByte(), 'V'.code.toByte(), 'L'.code.toByte(), 'T'.code.toByte())

    const val PKT_PING: Byte = 0x01
    const val PKT_STRING_EVENT: Byte = 0x02
    const val PKT_STRING_COMMAND: Byte = 0x03
    const val PKT_FILE_UPLOAD: Byte = 0x04
    const val PKT_RESPONSE: Byte = 0x10

    private class PersistentConnection(
        val socket: Socket,
        val endpoint: SocketEndpoint,
        val input: DataInputStream = DataInputStream(BufferedInputStream(socket.getInputStream())),
        val output: DataOutputStream = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
    )

    private const val MAX_HEADER_BYTES = 16 * 1024 * 1024
    private const val MAX_CLIENT_RESPONSE_HEADER_BYTES = 1 * 1024 * 1024
    private const val MAX_PAYLOAD_BYTES = 50L * 1024L * 1024L
    private val logger = Logger.getLogger("ChronoVaultSocketClient")
    private val gson = Gson()
    private val ioLock = Any()
    private val refLock = Any()
    @Volatile private var persistentConn: PersistentConnection? = null

    fun parseEndpoint(rawHost: String, rawPort: Int? = null): SocketEndpoint {
        val trimmed = rawHost.trim()
        require(trimmed.isNotEmpty()) { "Vui lòng nhập địa chỉ IP máy chủ." }
        require(!trimmed.contains("://")) {
            "Không dùng http:// hoặc https://. Chỉ nhập địa chỉ IP máy chủ (ví dụ: 10.0.2.2 hoặc 192.168.1.10)."
        }
        require('/' !in trimmed && '?' !in trimmed && '#' !in trimmed) {
            "Địa chỉ IP Socket không được chứa đường dẫn URL."
        }

        val (host, parsedPort) = if (rawPort != null) {
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                trimmed.substring(1, trimmed.length - 1).trim() to rawPort
            } else {
                require(':' !in trimmed) {
                    "Vui lòng chỉ nhập IP/tên máy chủ ở ô Host (cổng được cấu hình ở ô Cổng Socket)."
                }
                trimmed to rawPort
            }
        } else if (trimmed.startsWith("[")) {
            val endBracket = trimmed.indexOf(']')
            require(endBracket > 1) { "Địa chỉ IPv6 không hợp lệ." }
            val h = trimmed.substring(1, endBracket).trim()
            val rest = trimmed.substring(endBracket + 1).trim()
            val p = when {
                rest.isEmpty() -> DEFAULT_PORT
                rest.startsWith(":") -> rest.substring(1).toIntOrNull()
                    ?: throw IllegalArgumentException("Cổng Socket không hợp lệ.")
                else -> throw IllegalArgumentException("Địa chỉ IP Socket không hợp lệ.")
            }
            h to p
        } else if (trimmed.count { it == ':' } == 1) {
            val idx = trimmed.lastIndexOf(':')
            val h = trimmed.substring(0, idx).trim()
            val p = trimmed.substring(idx + 1).trim().toIntOrNull()
                ?: throw IllegalArgumentException("Cổng Socket không hợp lệ.")
            h to p
        } else if (':' in trimmed) {
            trimmed to DEFAULT_PORT
        } else {
            trimmed to DEFAULT_PORT
        }

        require(host.isNotEmpty() && '\n' !in host && '\r' !in host) {
            "Địa chỉ IP máy chủ không hợp lệ."
        }
        require(parsedPort in 1..65535) {
            "Cổng Socket phải nằm trong khoảng 1..65535."
        }
        return SocketEndpoint(host, parsedPort)
    }

    fun normalizeToken(rawToken: String?): String {
        val token = rawToken?.trim().orEmpty()
        require(token.isNotEmpty() && '\n' !in token && '\r' !in token) {
            "Chưa cấu hình mã xác thực Socket hợp lệ."
        }
        return token
    }

    fun ping(host: String, port: Int, token: String): SocketServerResponse {
        val endpoint = parseEndpoint(host, port)
        val cleanToken = normalizeToken(token)
        val header = gson.toJson(
            mapOf(
                "token" to cleanToken,
                "command" to "PING",
                "message" to "PING_CHRONOVAULT"
            )
        )
        return exchange(endpoint, PKT_PING, header)
    }

    fun sendStringPacket(
        host: String,
        port: Int,
        token: String,
        text: String,
        actorName: String = "Client",
        module: String = "GENERAL"
    ): SocketServerResponse {
        val endpoint = parseEndpoint(host, port)
        val cleanToken = normalizeToken(token)
        val cleanText = text.trim()
        require(cleanText.isNotEmpty()) { "Nội dung chuỗi gửi đi không được rỗng." }
        val header = gson.toJson(
            mapOf(
                "token" to cleanToken,
                "module" to module,
                "actorName" to actorName.ifBlank { "Client" },
                "text" to cleanText
            )
        )
        return exchange(endpoint, PKT_STRING_COMMAND, header)
    }

    fun sendEventPacket(
        host: String,
        port: Int,
        token: String,
        eventEnvelopeJson: String
    ): SocketServerResponse {
        val endpoint = parseEndpoint(host, port)
        val cleanToken = normalizeToken(token)
        val eventObj = JsonParser.parseString(eventEnvelopeJson).asJsonObject
        val wrapper = JsonObject().apply {
            addProperty("token", cleanToken)
            add("event", eventObj)
        }
        return exchange(endpoint, PKT_STRING_EVENT, gson.toJson(wrapper))
    }

    fun sendFilePacket(
        host: String,
        port: Int,
        token: String,
        fileName: String,
        fileBytes: ByteArray,
        actorName: String = "Client",
        module: String = "GENERAL"
    ): SocketServerResponse {
        val endpoint = parseEndpoint(host, port)
        val cleanToken = normalizeToken(token)
        val safeName = fileName.trim().substringAfterLast('/').substringAfterLast('\\')
        require(safeName.isNotEmpty()) { "Tên file không hợp lệ." }
        require(fileBytes.size.toLong() <= MAX_PAYLOAD_BYTES) { "Kích thước file vượt quá giới hạn 50MB." }
        val sha256 = sha256Hex(fileBytes)
        val header = gson.toJson(
            mapOf(
                "token" to cleanToken,
                "module" to module,
                "actorName" to actorName.ifBlank { "Client" },
                "fileName" to safeName,
                "fileSize" to fileBytes.size,
                "sha256" to sha256
            )
        )
        return exchange(endpoint, PKT_FILE_UPLOAD, header, fileBytes)
    }

    fun queryStats(host: String, port: Int, token: String): SocketServerResponse {
        return sendStringPacket(host, port, token, "STATS", actorName = "Client", module = "SYSTEM")
    }

    fun sendKeepAlive(
        endpoint: SocketEndpoint,
        token: String,
        actorName: String,
        role: String,
        initial: Boolean,
        username: String = "",
        sessionId: String = "",
        deviceInfo: String = ""
    ): SocketServerResponse {
        val cleanToken = normalizeToken(token)
        val header = gson.toJson(
            mapOf(
                "token" to cleanToken,
                "command" to "KEEPALIVE",
                "initial" to initial,
                "actorName" to actorName.trim().ifBlank { "Android Client" },
                "role" to role.trim(),
                "username" to username.trim(),
                "sessionId" to sessionId.trim(),
                "deviceInfo" to deviceInfo.trim()
            )
        )
        return exchange(endpoint, PKT_PING, header)
    }

    /** Đóng sạch kết nối TCP Socket dùng chung khi đăng xuất, thoát app hoặc đổi máy chủ. */
    fun closePersistentConnection() {
        val conn = synchronized(refLock) {
            persistentConn.also { persistentConn = null }
        }
        if (conn != null) {
            runCatching { conn.socket.close() }
        }
    }

    private fun closeIfSame(target: PersistentConnection) {
        val toClose = synchronized(refLock) {
            if (persistentConn === target) {
                persistentConn = null
                target
            } else {
                null
            }
        }
        if (toClose != null) {
            runCatching { toClose.socket.close() }
        }
    }

    private fun openOrReuseConnection(
        endpoint: SocketEndpoint,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): Pair<PersistentConnection, Boolean> {
        val existing = synchronized(refLock) { persistentConn }
        if (existing != null &&
            existing.endpoint == endpoint &&
            existing.socket.isConnected &&
            !existing.socket.isClosed &&
            !existing.socket.isInputShutdown &&
            !existing.socket.isOutputShutdown
        ) {
            runCatching { existing.socket.soTimeout = readTimeoutMs }
            return existing to true
        }
        if (existing != null) {
            closeIfSame(existing)
        }
        val socket = Socket().apply {
            keepAlive = true
            connect(InetSocketAddress(endpoint.host, endpoint.port), connectTimeoutMs)
            soTimeout = readTimeoutMs
        }
        val created = PersistentConnection(socket, endpoint)
        synchronized(refLock) {
            persistentConn?.let { stale ->
                if (stale !== created) runCatching { stale.socket.close() }
            }
            persistentConn = created
        }
        return created to false
    }

    private fun exchange(
        endpoint: SocketEndpoint,
        packetType: Byte,
        headerJson: String,
        payloadBytes: ByteArray = ByteArray(0),
        connectTimeoutMs: Int = 5000,
        readTimeoutMs: Int = 10000
    ): SocketServerResponse = synchronized(ioLock) {
        val (conn, reusedExisting) = openOrReuseConnection(endpoint, connectTimeoutMs, readTimeoutMs)
        try {
            sendFrameOnStreams(conn.input, conn.output, endpoint, packetType, headerJson, payloadBytes)
        } catch (e: IOException) {
            closeIfSame(conn)
            if (!reusedExisting) throw e
            val (freshConn, _) = openOrReuseConnection(endpoint, connectTimeoutMs, readTimeoutMs)
            try {
                sendFrameOnStreams(freshConn.input, freshConn.output, endpoint, packetType, headerJson, payloadBytes)
            } catch (retryErr: IOException) {
                closeIfSame(freshConn)
                throw retryErr
            }
        } catch (e: IllegalStateException) {
            closeIfSame(conn)
            throw e
        }
    }

    internal fun sendFrameOnSocket(
        socket: Socket,
        endpoint: SocketEndpoint,
        packetType: Byte,
        headerJson: String,
        payloadBytes: ByteArray = ByteArray(0)
    ): SocketServerResponse {
        val out = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
        val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
        return sendFrameOnStreams(input, out, endpoint, packetType, headerJson, payloadBytes)
    }

    private fun sendFrameOnStreams(
        input: DataInputStream,
        out: DataOutputStream,
        endpoint: SocketEndpoint,
        packetType: Byte,
        headerJson: String,
        payloadBytes: ByteArray = ByteArray(0)
    ): SocketServerResponse {
        val headerBytes = headerJson.toByteArray(Charsets.UTF_8)
        require(headerBytes.size in 1..MAX_HEADER_BYTES) { "Kích thước header gói tin không hợp lệ." }
        require(payloadBytes.size.toLong() <= MAX_PAYLOAD_BYTES) { "Kích thước dữ liệu vượt quá giới hạn 50MB." }

        out.write(MAGIC)
        out.writeByte(packetType.toInt())
        out.writeInt(headerBytes.size)
        out.writeLong(payloadBytes.size.toLong())
        out.write(headerBytes)
        if (payloadBytes.isNotEmpty()) {
            out.write(payloadBytes)
        }
        out.flush()

        val magicBuf = ByteArray(4)
        input.readFully(magicBuf)
        check(magicBuf.contentEquals(MAGIC)) { "Phản hồi không đúng định dạng giao thức CVLT Socket." }

        val respType = input.readByte()
        check(respType == PKT_RESPONSE) { "Loại gói tin phản hồi không hợp lệ: $respType" }

        val respHeaderLen = input.readInt()
        check(respHeaderLen in 1..MAX_CLIENT_RESPONSE_HEADER_BYTES) { "Độ dài header phản hồi không hợp lệ." }

        val respPayloadLen = input.readLong()
        check(respPayloadLen in 0L..MAX_PAYLOAD_BYTES) { "Độ dài payload phản hồi không hợp lệ." }

        val respHeaderBytes = ByteArray(respHeaderLen)
        input.readFully(respHeaderBytes)
        if (respPayloadLen > 0L) {
            logger.warning("Bỏ qua payload phản hồi ngoài dự kiến ($respPayloadLen bytes) từ ${endpoint.host}:${endpoint.port}")
            var remaining = respPayloadLen
            val skipBuf = ByteArray(8192)
            while (remaining > 0L) {
                val toRead = minOf(remaining, skipBuf.size.toLong()).toInt()
                input.readFully(skipBuf, 0, toRead)
                remaining -= toRead
            }
        }

        val parsed = JsonParser.parseString(String(respHeaderBytes, Charsets.UTF_8))
        check(parsed.isJsonObject) { "Header phản hồi từ Server phải là JSON object." }
        val root = parsed.asJsonObject
        val successElem = root.get("success")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
            ?: throw IllegalStateException("Phản hồi thiếu trường boolean 'success'.")

        return SocketServerResponse(
            success = successElem.asBoolean,
            packetType = root.optString("packetType") ?: "RESPONSE",
            message = root.optString("message") ?: "",
            serverIp = root.optString("serverIp") ?: endpoint.host,
            serverPort = root.optInt("serverPort") ?: endpoint.port,
            clientEndpoint = root.optString("clientEndpoint") ?: "",
            sequence = root.optLong("sequence"),
            duplicate = root.optBoolean("duplicate") ?: false,
            eventId = root.optString("eventId"),
            data = root.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
        )
    }

    private fun JsonObject.optString(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonObject.optBoolean(key: String): Boolean? =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean

    private fun JsonObject.optInt(key: String): Int? =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt

    private fun JsonObject.optLong(key: String): Long? =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}

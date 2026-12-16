package com.example.chronovaultwms.core.security

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Tiện ích băm và kiểm tra mật khẩu an toàn (SHA-256 + 16-byte random salt).
 * Tương thích ngược với mật khẩu cũ (plaintext) trong CSDL seed để tự động nâng cấp khi đăng nhập.
 */
object PasswordHasher {
    private const val PREFIX = "sha256$"
    private val secureRandom = SecureRandom()

    fun isHashed(stored: String): Boolean = stored.startsWith(PREFIX) && stored.count { it == '$' } == 2

    fun hash(plainPassword: String): String {
        val salt = ByteArray(16)
        secureRandom.nextBytes(salt)
        val saltHex = salt.toHex()
        val digestHex = sha256Hex("$saltHex:$plainPassword")
        return "$PREFIX$saltHex$$digestHex"
    }

    fun verify(plainPassword: String, storedPassword: String): Boolean {
        if (storedPassword.isEmpty()) return false
        if (isHashed(storedPassword)) {
            val parts = storedPassword.split('$')
            if (parts.size != 3) return false
            val expectedHex = parts[2]
            val actualHex = sha256Hex("${parts[1]}:$plainPassword")
            return MessageDigest.isEqual(
                actualHex.toByteArray(Charsets.UTF_8),
                expectedHex.toByteArray(Charsets.UTF_8)
            )
        }
        return MessageDigest.isEqual(
            plainPassword.toByteArray(Charsets.UTF_8),
            storedPassword.toByteArray(Charsets.UTF_8)
        )
    }

    fun validatePolicy(
        password: String,
        minLength: Int = 6,
        requireDigit: Boolean = true
    ): String? {
        if (password.length < minLength) {
            return "Mật khẩu phải có ít nhất $minLength ký tự."
        }
        if (requireDigit && password.none { it.isDigit() }) {
            return "Mật khẩu phải chứa ít nhất 1 chữ số."
        }
        if (password.any { it.isWhitespace() }) {
            return "Mật khẩu không được chứa khoảng trắng."
        }
        return null
    }

    private fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}

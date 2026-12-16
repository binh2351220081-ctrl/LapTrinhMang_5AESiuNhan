package com.example.chronovaultwms.core.security

import android.os.Build
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Lấy địa chỉ IP nội bộ thực tế và thông tin thiết bị Android cho Audit Log và quản lý phiên.
 */
object DeviceNetworkUtils {

    fun getLocalIpAddress(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                for (addr in ni.inetAddresses.toList()) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val hostAddress = addr.hostAddress
                        if (!hostAddress.isNullOrBlank()) return@runCatching hostAddress
                    }
                }
            }
            "127.0.0.1"
        }.getOrDefault("127.0.0.1")
    }

    fun getDeviceLabel(): String {
        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        val release = Build.VERSION.RELEASE?.trim().orEmpty()
        val deviceName = when {
            model.startsWith(manufacturer, ignoreCase = true) -> model
            manufacturer.isNotEmpty() -> "$manufacturer $model"
            else -> model.ifBlank { "Android Terminal" }
        }
        return if (release.isNotEmpty()) "$deviceName (Android $release)" else deviceName
    }

    fun getTerminalSignature(): String = "${getLocalIpAddress()} · ${getDeviceLabel()}"
}

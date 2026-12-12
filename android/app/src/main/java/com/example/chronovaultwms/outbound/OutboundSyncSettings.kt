package com.example.chronovaultwms.outbound

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.network.ChronoVaultSocketClient
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Cấu hình kết nối thuần TCP Socket (IP:Port) tới Standalone Socket Server. */
object OutboundSyncSettings {
    const val PREF_NAME = "socket_sync_config"
    const val KEY_SOCKET_ADDR = "socket_addr"
    const val KEY_SOCKET_TOKEN = "socket_token"

    fun show(context: Context, database: ChronoVaultDatabase, actor: OutboundActor, onChanged: () -> Unit) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val padding = (20 * context.resources.displayMetrics.density).toInt()
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, padding / 2)
        }
        val status = TextView(context).apply {
            text = "Kết nối TCP Socket thuần (không dùng HTTP/API). Dữ liệu chưa gửi được lưu an toàn trong máy."
        }
        val server = EditText(context).apply {
            hint = "IP:Port Socket Server (VD: 10.0.2.2:9090)"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(prefs.getString(KEY_SOCKET_ADDR, "${ChronoVaultSocketClient.DEFAULT_HOST}:${ChronoVaultSocketClient.DEFAULT_PORT}"))
        }
        val token = EditText(context).apply {
            hint = "Mã xác thực Socket (VD: chronovault-demo-2026)"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(prefs.getString(KEY_SOCKET_TOKEN, "chronovault-demo-2026"))
        }
        layout.addView(status)
        layout.addView(server)
        layout.addView(token)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle("Đồng bộ TCP Socket (Client ↔ Server)")
            .setView(layout)
            .setPositiveButton("Gửi gói tin", null)
            .setNeutralButton("Kiểm tra Socket", null)
            .setNegativeButton("Đóng", null)
            .create()
        dialog.setOnDismissListener { scope.cancel() }
        dialog.setOnShowListener {
            fun save() = prefs.edit()
                .putString(KEY_SOCKET_ADDR, server.text.toString().trim())
                .putString(KEY_SOCKET_TOKEN, token.text.toString().trim())
                .apply()

            val sendBtn = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
            val pingBtn = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL)

            pingBtn.setOnClickListener {
                save()
                pingBtn.isEnabled = false
                status.text = "Đang mở kết nối TCP Socket (PING)…"
                scope.launch {
                    try {
                        val reply = ChronoVaultSocketClient.ping(
                            server.text.toString(),
                            token.text.toString()
                        )
                        status.text = "✅ $reply\n(Đã lưu cấu hình cho ${actor.name})"
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        status.text = "❌ Lỗi Socket: ${e.message ?: "Không kết nối được Server"}"
                    } finally {
                        pingBtn.isEnabled = true
                    }
                }
            }

            sendBtn.setOnClickListener {
                save()
                sendBtn.isEnabled = false
                status.text = "Đang truyền gói tin chuỗi qua TCP Socket…"
                scope.launch {
                    try {
                        val dao = database.outboundWorkflowDao()
                        val queue = object : OutboundSyncQueue {
                            override suspend fun pending() = dao.pendingEvents()
                            override suspend fun acknowledge(eventId: String, timestamp: String) = dao.markSynced(eventId, timestamp)
                            override suspend fun fail(eventId: String, message: String) = dao.markFailed(eventId, message)
                            override suspend fun count() = dao.pendingCount()
                        }
                        val result = OutboundNetworkClient.syncPending(
                            queue,
                            OutboundSyncConfig(server.text.toString(), token.text.toString())
                        )
                        status.text = if (result.error == null) {
                            "✅ Đã gửi: ${result.sent} gói tin • Còn chờ: ${result.pending}\nTCP Socket Server đã xác nhận ACK!"
                        } else {
                            "⚠️ Đã gửi: ${result.sent} • Còn chờ: ${result.pending}\n${result.error}"
                        }
                        onChanged()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        status.text = "❌ Chưa đồng bộ: ${e.message ?: "Lỗi kết nối TCP Socket"}"
                    } finally {
                        sendBtn.isEnabled = true
                    }
                }
            }

            scope.launch {
                val count = withContext(Dispatchers.IO) { database.outboundWorkflowDao().pendingCount() }
                status.text = "Có $count gói tin đang chờ gửi qua TCP Socket.\nNhập IP:Port (máy ảo: 10.0.2.2:9090) rồi bấm Kiểm tra hoặc Gửi."
            }
        }
        dialog.show()
    }
}

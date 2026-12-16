package com.example.chronovaultwms.outbound

import android.content.Context
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.example.chronovaultwms.R
import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.network.ChronoVaultSocketClient
import com.example.chronovaultwms.core.network.WarehouseEventSyncManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.time.Instant
import java.util.Locale
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Cấu hình & kiểm thử kết nối Client–Server qua TCP Socket thuần (không dùng HTTP/HTTPS/API).
 * Hỗ trợ:
 *  - Kết nối IP + Cổng Socket phục vụ của Server
 *  - Gửi gói tin chuỗi (lệnh / thông điệp / đồng bộ sự kiện)
 *  - Gửi gói tin file (biên bản xuất kho / dữ liệu CSV) và nhận kết quả xử lý từ Server
 */
object OutboundSyncSettings {
    private val logger = Logger.getLogger("OutboundSyncSettings")

    private fun defaultModuleFor(actor: OutboundActor): String = when (actor.role) {
        "SYSTEM_ADMIN" -> WarehouseEventSyncManager.MODULE_TV1
        "WAREHOUSE_MANAGER" -> WarehouseEventSyncManager.MODULE_TV4
        "ACCOUNTANT", "STORE_OWNER" -> WarehouseEventSyncManager.MODULE_TV5
        "OPERATIONS_STAFF" -> if (com.example.chronovaultwms.core.auth.WorkflowRolePolicy.isInboundSpecialist(actor.role, actor.username) &&
            !com.example.chronovaultwms.core.auth.WorkflowRolePolicy.isOutboundSpecialist(actor.role, actor.username)
        ) {
            WarehouseEventSyncManager.MODULE_TV2
        } else {
            WarehouseEventSyncManager.MODULE_TV3
        }
        else -> WarehouseEventSyncManager.MODULE_TV3
    }

    fun show(
        context: Context,
        database: ChronoVaultDatabase,
        actor: OutboundActor,
        module: String = defaultModuleFor(actor),
        onChanged: () -> Unit
    ): AlertDialog {
        if (actor.role !in setOf("OPERATIONS_STAFF", "WAREHOUSE_MANAGER", "STORE_OWNER", "SYSTEM_ADMIN", "ACCOUNTANT")) {
            return MaterialAlertDialogBuilder(context)
                .setTitle("Từ chối truy cập")
                .setMessage("Vui lòng đăng nhập tài khoản hợp lệ để cấu hình và đồng bộ TCP Socket.")
                .setNegativeButton("Đóng", null)
                .show()
        }
        val activeModule = module.ifBlank { defaultModuleFor(actor) }
        val existingConfig = WarehouseEventSyncManager.loadConfig(context)
        val density = context.resources.displayMetrics.density
        val padding = (18 * density).toInt()

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, padding / 2)
        }
        val status = TextView(context).apply {
            text = "${context.getString(R.string.code_sync_intro)}\nPhân hệ đang gửi: $activeModule (${actor.name})"
        }
        val hostInput = EditText(context).apply {
            hint = "Địa chỉ IP Server (VD: 10.0.2.2 hoặc 192.168.1.x)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(existingConfig?.host ?: "10.0.2.2")
        }
        val portInput = EditText(context).apply {
            hint = "Cổng Socket (mặc định 9090)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(String.format(Locale.US, "%d", existingConfig?.port ?: ChronoVaultSocketClient.DEFAULT_PORT))
        }
        val tokenInput = EditText(context).apply {
            hint = "Mã xác thực Socket (mặc định: CHRONOVAULT_SOCKET_2026)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(existingConfig?.token?.ifBlank { "CHRONOVAULT_SOCKET_2026" } ?: "CHRONOVAULT_SOCKET_2026")
        }
        val messageInput = EditText(context).apply {
            hint = "Chuỗi gửi Server (VD: STATS hoặc thông điệp kiểm tra)"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(context.getString(R.string.code_sync_default_msg, actor.name))
        }

        val btnPing = Button(context).apply { text = context.getString(R.string.code_sync_btn_ping) }
        val btnSendString = Button(context).apply { text = "Gửi gói tin chuỗi [$activeModule]" }
        val fileButtonLabel = when (activeModule) {
            WarehouseEventSyncManager.MODULE_TV1 -> "Gửi file CSV Kiểm toán & Master Data [TV1]"
            WarehouseEventSyncManager.MODULE_TV2 -> "Gửi file CSV Phiếu nhập kho [TV2]"
            WarehouseEventSyncManager.MODULE_TV4 -> "Gửi file CSV Tồn kho & Vị trí kệ [TV4]"
            WarehouseEventSyncManager.MODULE_TV5 -> "Gửi file CSV Tổng hợp KPI & Công nợ [TV5]"
            else -> "Gửi file CSV Lệnh xuất kho [TV3]"
        }
        val btnSendFile = Button(context).apply { text = fileButtonLabel }

        container.addView(status)
        container.addView(hostInput)
        container.addView(portInput)
        container.addView(tokenInput)
        container.addView(messageInput)
        container.addView(btnPing)
        container.addView(btnSendString)
        container.addView(btnSendFile)

        val scrollView = ScrollView(context).apply { addView(container) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scrollView.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) = Unit
            override fun onViewDetachedFromWindow(v: android.view.View) {
                scope.cancel()
            }
        })

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle("Kết nối TCP Socket Server")
            .setView(scrollView)
            .setPositiveButton("Đồng bộ sự kiện", null)
            .setNeutralButton("Lưu cấu hình", null)
            .setNegativeButton("Đóng", null)
            .create()

        dialog.setOnDismissListener { scope.cancel() }
        dialog.setOnShowListener {
            fun readEndpoint(): Pair<String, Int> {
                val port = portInput.text.toString().trim().toIntOrNull()
                    ?: throw IllegalArgumentException("Cổng Socket phải là số từ 1..65535.")
                val ep = ChronoVaultSocketClient.parseEndpoint(hostInput.text.toString(), port)
                return ep.host to ep.port
            }

            fun save(): Boolean = try {
                val (host, port) = readEndpoint()
                val token = ChronoVaultSocketClient.normalizeToken(tokenInput.text.toString())
                WarehouseEventSyncManager.saveConfig(context, host, port, token)
                true
            } catch (e: Exception) {
                if (e is IllegalArgumentException || e is IllegalStateException) {
                    status.text = e.message
                    false
                } else {
                    throw e
                }
            }

            val sendEventsBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val actionButtons = listOf(sendEventsBtn, btnPing, btnSendString, btnSendFile)
            var hasUserAction = false
            fun setBusy(busy: Boolean) {
                actionButtons.forEach { it.isEnabled = !busy }
            }

            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                hasUserAction = true
                if (save()) {
                    status.text = context.getString(R.string.code_sync_saved_for, actor.name)
                }
            }

            btnPing.setOnClickListener {
                hasUserAction = true
                if (!save()) return@setOnClickListener
                setBusy(true)
                status.text = context.getString(R.string.code_sync_connecting)
                scope.launch {
                    try {
                        val (host, port) = readEndpoint()
                        val token = ChronoVaultSocketClient.normalizeToken(tokenInput.text.toString())
                        val res = withContext(Dispatchers.IO) {
                            ChronoVaultSocketClient.ping(host, port, token)
                        }
                        status.text = buildString {
                            append(if (res.success) "Kết nối thành công\n" else "Server từ chối\n")
                            append("Server IP: ${res.serverIp}:${res.serverPort}\n")
                            if (res.clientEndpoint.isNotEmpty()) append("Client Socket: ${res.clientEndpoint}\n")
                            append(res.message)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.log(Level.WARNING, "Socket ping failed", e)
                        status.text = context.getString(R.string.code_sync_err_ping, e.message?.takeIf { it.isNotBlank() } ?: "Không kết nối được Server")
                    } finally {
                        setBusy(false)
                    }
                }
            }

            btnSendString.setOnClickListener {
                hasUserAction = true
                if (!save()) return@setOnClickListener
                val textPayload = messageInput.text.toString().trim()
                if (textPayload.isEmpty()) {
                    status.text = context.getString(R.string.code_sync_err_empty_string)
                    return@setOnClickListener
                }
                setBusy(true)
                status.text = context.getString(R.string.code_sync_sending_string)
                scope.launch {
                    try {
                        val (host, port) = readEndpoint()
                        val token = ChronoVaultSocketClient.normalizeToken(tokenInput.text.toString())
                        val res = withContext(Dispatchers.IO) {
                            ChronoVaultSocketClient.sendStringPacket(
                                host = host,
                                port = port,
                                token = token,
                                text = textPayload,
                                actorName = actor.name,
                                module = activeModule
                            )
                        }
                        status.text = buildString {
                            append(if (res.success) "Server (${res.serverIp}:${res.serverPort}) trả kết quả:\n" else "Server (${res.serverIp}:${res.serverPort}) từ chối:\n")
                            append(res.message)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.log(Level.WARNING, "Socket string packet failed", e)
                        status.text = context.getString(R.string.code_sync_err_string, e.message?.takeIf { it.isNotBlank() } ?: "Mất kết nối")
                    } finally {
                        setBusy(false)
                    }
                }
            }

            btnSendFile.setOnClickListener {
                hasUserAction = true
                if (!save()) return@setOnClickListener
                setBusy(true)
                status.text = context.getString(R.string.code_sync_sending_file)
                scope.launch {
                    try {
                        val (host, port) = readEndpoint()
                        val token = ChronoVaultSocketClient.normalizeToken(tokenInput.text.toString())
                        val (fileName, fileBytes) = withContext(Dispatchers.IO) {
                            buildModuleSnapshotCsv(database, activeModule)
                        }
                        val res = withContext(Dispatchers.IO) {
                            ChronoVaultSocketClient.sendFilePacket(
                                host = host,
                                port = port,
                                token = token,
                                fileName = fileName,
                                fileBytes = fileBytes,
                                actorName = actor.name,
                                module = activeModule
                            )
                        }
                        status.text = buildString {
                            append(if (res.success) "Gửi file qua Socket (${res.serverIp}:${res.serverPort}):\n" else "Server (${res.serverIp}:${res.serverPort}) từ chối file:\n")
                            append(res.message)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.log(Level.WARNING, "Socket file upload failed", e)
                        status.text = context.getString(R.string.code_sync_err_file, e.message?.takeIf { it.isNotBlank() } ?: "Mất kết nối")
                    } finally {
                        setBusy(false)
                    }
                }
            }

            sendEventsBtn.setOnClickListener {
                hasUserAction = true
                if (!save()) return@setOnClickListener
                setBusy(true)
                status.text = context.getString(R.string.code_sync_syncing_events)
                scope.launch {
                    try {
                        val (host, port) = readEndpoint()
                        val token = ChronoVaultSocketClient.normalizeToken(tokenInput.text.toString())
                        val dao = database.outboundWorkflowDao()
                        withContext(Dispatchers.IO) { dao.resetQuarantinedEvents() }
                        val result = OutboundNetworkClient.syncPending(
                            WarehouseEventSyncManager.createQueue(dao),
                            OutboundSyncConfig(host = host, port = port, token = token)
                        )
                        val detail = when {
                            !result.error.isNullOrBlank() -> "\n${result.error}"
                            result.pending > 0 -> "\nCòn ${result.pending} sự kiện chưa gửi được (kiểm tra kết nối hoặc hàng đợi lỗi)."
                            else -> "\nServer Socket đã xác nhận toàn bộ sự kiện."
                        }
                        status.text = context.getString(R.string.code_sync_events_result, result.sent, result.pending, detail)
                        onChanged()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.log(Level.WARNING, "Outbound event queue sync failed", e)
                        status.text = context.getString(R.string.code_sync_events_failed, e.message?.takeIf { it.isNotBlank() } ?: "Lỗi kết nối Socket")
                    } finally {
                        setBusy(false)
                    }
                }
            }

            scope.launch {
                try {
                    val (count, quarantined) = withContext(Dispatchers.IO) {
                        val dao = database.outboundWorkflowDao()
                        dao.pendingCount() to dao.quarantinedCount()
                    }
                    if (!hasUserAction) {
                        val extra = if (quarantined > 0) " ($quarantined sự kiện tạm cách ly lỗi)" else ""
                        status.text = "Phân hệ đang gửi: $activeModule (${actor.name})\n" +
                            context.getString(R.string.code_sync_pending_prompt, count, extra)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (err: Exception) {
                    logger.log(Level.WARNING, "Failed to query pending sync count", err)
                    if (!hasUserAction) {
                        status.text = context.getString(R.string.code_sync_pending_read_err)
                    }
                }
            }
        }
        dialog.show()
        return dialog
    }

    private suspend fun buildModuleSnapshotCsv(
        database: ChronoVaultDatabase,
        activeModule: String
    ): Pair<String, ByteArray> {
        return when (activeModule) {
            WarehouseEventSyncManager.MODULE_TV1 -> {
                val logs = database.auditLogDao().getRecentLogs(200)
                val users = database.userDao().getAllUsers()
                val products = database.productDao().getAllProducts()
                val csv = buildString {
                    append('\uFEFF')
                    appendLine("# TV1_SYSTEM_ADMIN_AUDIT_AND_MASTER_SNAPSHOT")
                    appendLine("# Users=${users.size}, Products=${products.size}, AuditLogs=${logs.size}, ExportedAt=${Instant.now()}")
                    appendLine("LogId,Timestamp,Severity,Module,Actor,Role,Action,Details,Terminal")
                    logs.forEach { l ->
                        appendLine(
                            listOf(
                                csvCell(l.logId.toString()),
                                csvCell(l.timestamp),
                                csvCell(l.severity),
                                csvCell(l.module),
                                csvCell(l.actorName),
                                csvCell(l.role),
                                csvCell(l.action),
                                csvCell(l.details),
                                csvCell(l.ipAddress)
                            ).joinToString(",")
                        )
                    }
                }
                "tv1_admin_audit_snapshot.csv" to csv.toByteArray(Charsets.UTF_8)
            }

            WarehouseEventSyncManager.MODULE_TV2 -> {
                val receipts = database.inboundDao().getReceipts()
                val csv = buildString {
                    append('\uFEFF')
                    appendLine("ReceiptCode,PurchaseOrder,Supplier,ProductCode,ExpectedPieces,Status,Location,CreatedBy,CreatedAt")
                    receipts.forEach { r ->
                        appendLine(
                            listOf(
                                csvCell(r.receiptCode),
                                csvCell(r.purchaseOrderNumber),
                                csvCell(r.supplierName),
                                csvCell(r.productCode),
                                csvCell(r.expectedPieces.toString()),
                                csvCell(r.status),
                                csvCell(r.warehouseLocation),
                                csvCell(r.createdBy),
                                csvCell(r.createdAt)
                            ).joinToString(",")
                        )
                    }
                    appendLine("# ExportedAt,${Instant.now()}")
                }
                "tv2_inbound_receipts_snapshot.csv" to csv.toByteArray(Charsets.UTF_8)
            }

            WarehouseEventSyncManager.MODULE_TV4 -> {
                val serials = database.serialDao().getAllSerials()
                val csv = buildString {
                    append('\uFEFF')
                    appendLine("SerialNumber,ProductCode,Status,Location,UnitCost,Supplier,ImportDate")
                    serials.forEach { s ->
                        val cost = s.unitCost.takeIf { it.isFinite() }?.let {
                            BigDecimal.valueOf(it).stripTrailingZeros().toPlainString()
                        } ?: "0"
                        appendLine(
                            listOf(
                                csvCell(s.serialNumber),
                                csvCell(s.productCode),
                                csvCell(s.status),
                                csvCell(s.currentLocation),
                                csvCell(cost),
                                csvCell(s.supplierName),
                                csvCell(s.importDate)
                            ).joinToString(",")
                        )
                    }
                    appendLine("# ExportedAt,${Instant.now()}")
                }
                "tv4_inventory_serials_snapshot.csv" to csv.toByteArray(Charsets.UTF_8)
            }

            WarehouseEventSyncManager.MODULE_TV5 -> {
                val dealers = database.dealerDao().getAllDealers()
                val csv = buildString {
                    append('\uFEFF')
                    appendLine("DealerId,Name,Tier,CreditLimit,CurrentDebt,Status")
                    dealers.forEach { d ->
                        appendLine(
                            listOf(
                                csvCell(d.dealerId),
                                csvCell(d.name),
                                csvCell(d.tier),
                                csvCell(BigDecimal.valueOf(d.creditLimit).stripTrailingZeros().toPlainString()),
                                csvCell(BigDecimal.valueOf(d.currentDebt).stripTrailingZeros().toPlainString()),
                                csvCell(d.status)
                            ).joinToString(",")
                        )
                    }
                    appendLine("# ExportedAt,${Instant.now()}")
                }
                "tv5_finance_dealers_snapshot.csv" to csv.toByteArray(Charsets.UTF_8)
            }

            else -> {
                val orders = database.outboundOrderDao().getAllOrders()
                val csv = buildString {
                    append('\uFEFF')
                    appendLine("OrderCode,DealerId,ProductCode,Quantity,TotalAmount,Status,CreatedAt")
                    orders.forEach { o ->
                        val amt = o.totalAmount.takeIf { it.isFinite() }?.let {
                            BigDecimal.valueOf(it).stripTrailingZeros().toPlainString()
                        } ?: "0"
                        appendLine(
                            listOf(
                                csvCell(o.orderCode),
                                csvCell(o.dealerId),
                                csvCell(o.productCode),
                                csvCell(o.convertedQuantity.toString()),
                                csvCell(amt),
                                csvCell(o.status),
                                csvCell(o.createdDate)
                            ).joinToString(",")
                        )
                    }
                    appendLine("# ExportedAt,${Instant.now()}")
                }
                "outbound_orders_snapshot.csv" to csv.toByteArray(Charsets.UTF_8)
            }
        }
    }

    private fun csvCell(raw: String): String {
        val triggers = charArrayOf('=', '+', '-', '@', '\t', '\r')
        val sanitizedLines = raw.split('\n').joinToString("\n") { segment ->
            val trimmed = segment.trimStart()
            if (trimmed.isNotEmpty() && trimmed[0] in triggers) "'$segment" else segment
        }
        val firstTrigger = sanitizedLines.trimStart().firstOrNull()
        val safe = if (firstTrigger != null && firstTrigger in triggers) "'$sanitizedLines" else sanitizedLines
        return "\"${safe.replace("\"", "\"\"")}\""
    }
}

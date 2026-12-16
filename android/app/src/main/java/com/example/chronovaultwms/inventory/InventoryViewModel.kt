package com.example.chronovaultwms.inventory

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.chronovaultwms.core.database.AuditLogEntity
import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.database.SerialEntity
import com.example.chronovaultwms.core.database.StockMovementEntity
import com.example.chronovaultwms.core.network.WarehouseEventSyncManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** TV4 - Võ Công Tâm: ViewModel dùng chung cho tồn kho, sơ đồ vị trí kệ, thẻ kho và kiểm kê. */
class InventoryViewModel(application: Application) : AndroidViewModel(application) {
    private val database = ChronoVaultDatabase.getInstance(application)
    private val serialDao = database.serialDao()
    private val auditLogDao = database.auditLogDao()
    private val workflowDao = database.outboundWorkflowDao()

    private val _serialList = MutableLiveData<List<SerialEntity>>()
    val serialList: LiveData<List<SerialEntity>> get() = _serialList

    private val _allSerials = MutableLiveData<List<SerialEntity>>()
    val allSerials: LiveData<List<SerialEntity>> get() = _allSerials

    private val _movements = MutableLiveData<List<StockMovementEntity>>()
    val movements: LiveData<List<StockMovementEntity>> get() = _movements

    private val _auditLogs = MutableLiveData<List<AuditLogEntity>>()
    val auditLogs: LiveData<List<AuditLogEntity>> get() = _auditLogs

    private val _auditResult = MutableLiveData<AuditComparisonResult>()
    val auditResult: LiveData<AuditComparisonResult> get() = _auditResult

    private fun nowFormatted(): String =
        SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date())

    fun loadAllSerials() {
        viewModelScope.launch(Dispatchers.IO) {
            _allSerials.postValue(serialDao.getAllSerials())
        }
    }

    fun loadSerialsByQuality(qualityGroup: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val statuses = when (qualityGroup) {
                "HANG_MOI" -> listOf("IN_STOCK", "ALLOCATED")
                "TRUNG_BAY" -> listOf("DISPLAY")
                "HANG_LOI" -> listOf("DEFECTIVE", "DEFECT")
                else -> listOf(qualityGroup)
            }
            _serialList.postValue(serialDao.getSerialsByStatuses(statuses))
        }
    }

    fun loadSerialsByBin(binLocation: String, onLoaded: ((List<SerialEntity>) -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val list = serialDao.getSerialsByBin(binLocation)
            _serialList.postValue(list)
            onLoaded?.let { callback ->
                launch(Dispatchers.Main) { callback(list) }
            }
        }
    }

    fun loadStockCardData() {
        viewModelScope.launch(Dispatchers.IO) {
            _movements.postValue(workflowDao.allMovements())
            _auditLogs.postValue(auditLogDao.getAllLogs())
        }
    }

    fun changeSerialQuality(
        serialNumber: String,
        newStatus: String,
        reason: String,
        actorName: String,
        role: String,
        currentGroup: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val note = reason.ifBlank { "Cập nhật trạng thái thành $newStatus" }
            serialDao.updateSerialQuality(serialNumber, newStatus, note)
            auditLogDao.insertLog(
                AuditLogEntity(
                    timestamp = nowFormatted(),
                    actorName = actorName,
                    role = role,
                    action = "DOI_TRANG_THAI_CHAT_LUONG",
                    details = "Serial $serialNumber chuyển sang $newStatus. Lý do: $note",
                    ipAddress = "192.168.1.104 - Inventory Terminal"
                )
            )
            WarehouseEventSyncManager.recordAndSync(
                context = getApplication(),
                module = WarehouseEventSyncManager.MODULE_TV4,
                eventType = "TV4_QUALITY_CHANGED",
                aggregateId = serialNumber,
                actorName = actorName,
                summary = "Đổi chất lượng $serialNumber -> $newStatus ($note)",
                extras = mapOf("serialNumber" to serialNumber, "newStatus" to newStatus)
            )
            loadSerialsByQuality(currentGroup)
            loadAllSerials()
        }
    }

    fun relocateSerialBin(
        serialNumber: String,
        newBin: String,
        actorName: String,
        role: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            serialDao.updateSerialBin(serialNumber, newBin)
            auditLogDao.insertLog(
                AuditLogEntity(
                    timestamp = nowFormatted(),
                    actorName = actorName,
                    role = role,
                    action = "DIEU_CHUYEN_KE_BIN",
                    details = "Điều chuyển Serial $serialNumber sang vị trí $newBin",
                    ipAddress = "192.168.1.104 - Inventory Terminal"
                )
            )
            WarehouseEventSyncManager.recordAndSync(
                context = getApplication(),
                module = WarehouseEventSyncManager.MODULE_TV4,
                eventType = "TV4_BIN_RELOCATED",
                aggregateId = serialNumber,
                actorName = actorName,
                summary = "Điều chuyển $serialNumber sang $newBin",
                extras = mapOf("serialNumber" to serialNumber, "newBin" to newBin)
            )
            loadAllSerials()
        }
    }

    fun performStockAudit(
        targetBin: String,
        scannedSerials: List<String>,
        actorName: String,
        role: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val systemSerials = serialDao.getSerialsByBin(targetBin)
                .filter { it.status in setOf("IN_STOCK", "ALLOCATED", "DISPLAY", "DEFECTIVE", "DEFECT") }
                .map { it.serialNumber }
            val systemSet = systemSerials.toSet()
            val scannedSet = scannedSerials.map { it.trim() }.filter { it.isNotEmpty() }.toSet()

            val matched = scannedSet.intersect(systemSet).toList()
            val surplus = scannedSet.subtract(systemSet).toList()
            val deficit = systemSet.subtract(scannedSet).toList()

            _auditResult.postValue(AuditComparisonResult(targetBin, matched, surplus, deficit))

            auditLogDao.insertLog(
                AuditLogEntity(
                    timestamp = nowFormatted(),
                    actorName = actorName,
                    role = role,
                    action = "KIEM_KE_KHO",
                    details = "Kiểm kê khu vực $targetBin: Khớp ${matched.size}, Thừa ${surplus.size}, Thiếu ${deficit.size}.",
                    ipAddress = "192.168.1.104 - Audit Terminal"
                )
            )
            if (surplus.isNotEmpty() || deficit.isNotEmpty()) {
                WarehouseEventSyncManager.recordClientError(
                    context = getApplication(),
                    module = WarehouseEventSyncManager.MODULE_TV4,
                    eventType = "TV4_AUDIT_DISCREPANCY",
                    aggregateId = targetBin,
                    actorName = actorName,
                    errorMessage = "Cảnh báo lệch kiểm kê $targetBin: Khớp ${matched.size} | Thừa ${surplus.size} | Thiếu ${deficit.size}",
                    extras = mapOf("targetBin" to targetBin, "matched" to matched.size, "surplus" to surplus.size, "deficit" to deficit.size)
                )
            } else {
                WarehouseEventSyncManager.recordAndSync(
                    context = getApplication(),
                    module = WarehouseEventSyncManager.MODULE_TV4,
                    eventType = "TV4_STOCK_AUDITED",
                    aggregateId = targetBin,
                    actorName = actorName,
                    summary = "Kiểm kê $targetBin khớp 100%: ${matched.size} chiếc",
                    extras = mapOf("targetBin" to targetBin, "matched" to matched.size, "surplus" to 0, "deficit" to 0)
                )
            }
        }
    }
}

data class AuditComparisonResult(
    val targetBin: String,
    val matched: List<String>,
    val surplus: List<String>,
    val deficit: List<String>
)


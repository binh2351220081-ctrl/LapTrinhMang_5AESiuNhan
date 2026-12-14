package com.example.chronovaultwms.outbound

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.database.DealerEntity
import com.example.chronovaultwms.core.database.OutboundOrderEntity
import com.example.chronovaultwms.core.network.WarehouseEventSyncManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect
import java.util.logging.Level
import java.util.logging.Logger

/** The ViewModel owns requests; the Fragment only gathers input and renders results. */
class OutboundViewModel(application: Application) : AndroidViewModel(application) {
    private val logger = Logger.getLogger("OutboundViewModel")
    private val repository = OutboundRepository(ChronoVaultDatabase.getInstance(application)) {
        WarehouseEventSyncManager.flushPending(application)
    }
    private val mutableState = MutableLiveData<OutboundState>()
    private val mutableBusy = MutableLiveData(false)
    private val mutableResult = MutableLiveData<OutboundUiEvent>()
    val state: LiveData<OutboundState> = mutableState
    val busy: LiveData<Boolean> = mutableBusy
    val results: LiveData<OutboundUiEvent> = mutableResult
    private var nextRequest = 0
    private var pendingRefresh = false

    fun requestId(): Int = ++nextRequest

    fun refresh() = execute(0, isRefresh = true) { OutboundUiResult() }

    fun binLock(id: Int, bin: String, locked: Boolean, reason: String, actor: OutboundActor) = execute(id) {
        repository.setBinLock(bin, locked, reason, actor)
        OutboundUiResult(message = "Đã ${if (locked) "khóa" else "mở"} xuất ô $bin.")
    }

    fun refundReturn(id: Int, dealerId: String, code: String, amount: Double, method: String, reference: String, actor: OutboundActor) = execute(id) {
        val receipt = repository.refundReturn(dealerId, code, amount, method, reference, actor)
        OutboundUiResult(message = "Đã ghi chứng từ hoàn tiền $receipt.", history = repository.dealerHistory(dealerId))
    }

    suspend fun watchChanges() = repository.observeChanges().collect { refresh() }

    fun saveDealerTerms(id: Int, dealerId: String, terms: OutboundTradeTerms, actor: OutboundActor) = execute(id) {
        repository.saveDealerTerms(dealerId, terms, actor)
        OutboundUiResult(message = "Đã lưu điều khoản hợp đồng. Lệnh đã lập giữ điều khoản đã chốt.")
    }

    fun saveOrderTerms(id: Int, code: String, terms: OutboundTradeTerms, actor: OutboundActor) = execute(id) {
        repository.saveOrderTerms(code, terms, actor)
        OutboundUiResult(message = "Đã lưu điều khoản và logistics của lệnh.")
    }

    fun history(id: Int, dealerId: String) = execute(id, reload = false) {
        OutboundUiResult(history = repository.dealerHistory(dealerId))
    }

    fun saveDealer(id: Int, dealer: DealerEntity, actor: OutboundActor) = execute(id) {
        repository.saveDealer(dealer, actor)
        OutboundUiResult(message = "Đã lưu đơn vị nhận hàng.")
    }

    fun createDraft(id: Int, dealerId: String, lines: List<OutboundLineRequest>, note: String, actor: OutboundActor) = execute(id) {
        val code = repository.createDraft(dealerId, lines, note, actor)
        OutboundUiResult(message = "Đã lưu lệnh nháp $code. Hàng chỉ được giữ chỗ sau khi duyệt.")
    }

    fun approve(id: Int, code: String, actor: OutboundActor) = execute(id) {
        repository.approveOrder(code, actor)
        OutboundUiResult(message = "Đã duyệt $code và phân bổ Serial cho lệnh.")
    }

    fun cancel(id: Int, code: String, reason: String, actor: OutboundActor) = execute(id) {
        repository.cancelOrder(code, reason, actor)
        OutboundUiResult(message = "Đã hủy $code và giải phóng hàng giữ chỗ.")
    }

    fun openPicking(id: Int, order: OutboundOrderEntity, actor: OutboundActor) = execute(id) {
        repository.startPacking(order.orderCode, actor)
        val updatedOrder = if (order.status == "RESERVED") order.copy(status = "PACKING") else order
        OutboundUiResult(order = updatedOrder, picking = repository.pickingList(order.orderCode), scannedSerials = repository.scannedSerials(order.orderCode))
    }

    fun recordScan(id: Int, code: String, input: String, actor: OutboundActor) = execute(id, reload = false) {
        OutboundUiResult(scannedSerials = repository.recordScan(code, input, actor))
    }

    fun complete(id: Int, code: String, scanned: List<String>, carrier: String, tracking: String, actor: OutboundActor) = execute(id) {
        val document = repository.completeDispatch(code, scanned, carrier, tracking, actor)
        OutboundUiResult(message = "Đã hoàn tất xuất kho $code.", document = document)
    }

    fun document(id: Int, code: String) = execute(id, reload = false) {
        OutboundUiResult(document = repository.dispatchDocument(code))
    }

    fun receiveReturn(id: Int, dealerId: String, serial: String, condition: String, reason: String, actor: OutboundActor) = execute(id) {
        val code = repository.receiveReturn(dealerId, serial, condition, reason, actor)
        OutboundUiResult(message = "Đã ghi nhận phiếu hoàn trả $code.")
    }

    fun otherDispatch(id: Int, serial: String, purpose: String, reason: String, actor: OutboundActor) = execute(id) {
        val code = repository.recordOtherDispatch(serial, purpose, reason, actor)
        OutboundUiResult(message = "Đã lưu phiếu xuất khác $code.")
    }

    fun recordReceipt(id: Int, dealerId: String, amount: Double, paymentMethod: String, referenceDoc: String, note: String, actor: OutboundActor) = execute(id) {
        val receiptId = repository.recordReceiptVoucher(dealerId, amount, paymentMethod, referenceDoc, note, actor)
        OutboundUiResult(message = "Đã lập phiếu thu $receiptId và giải phóng hạn mức cho đại lý.")
    }

    fun receiptDraft(id: Int, dealerId: String, amount: Double, method: String, reference: String, note: String, actor: OutboundActor) = execute(id) {
        val code = repository.createReceiptDraft(dealerId, amount, method, reference, note, actor)
        OutboundUiResult(message = "Đã lưu phiếu thu nháp $code; chưa ghi tiền hoặc giảm nợ.")
    }

    fun approveReceipt(id: Int, code: String, dealerId: String, actor: OutboundActor) = execute(id) {
        val receipt = repository.approveReceiptDraft(code, actor)
        OutboundUiResult(message = "Đã duyệt và ghi sổ $receipt.", history = repository.dealerHistory(dealerId))
    }

    fun rejectReceipt(id: Int, code: String, dealerId: String, reason: String, actor: OutboundActor) = execute(id) {
        repository.rejectReceiptDraft(code, reason, actor)
        OutboundUiResult(message = "Đã từ chối phiếu thu nháp.", history = repository.dealerHistory(dealerId))
    }

    fun deposit(id: Int, code: String, amount: Double, refund: Boolean, method: String, reference: String, actor: OutboundActor) = execute(id) {
        val receipt = repository.recordDeposit(code, amount, refund, method, reference, actor)
        OutboundUiResult(message = "Đã ghi chứng từ cọc $receipt.")
    }

    fun billingReview(id: Int, code: String) = execute(id, reload = false) {
        OutboundUiResult(billingReview = repository.billingReconciliation(code))
    }

    fun reconcile(id: Int, code: String, prices: Map<String, Double>, credits: Map<String, Double>, actor: OutboundActor) = execute(id) {
        repository.reconcileBilling(code, prices, credits, actor)
        OutboundUiResult(message = "Đã đối soát và chốt giá gốc $code.")
    }

    private fun execute(
        id: Int,
        reload: Boolean = true,
        isRefresh: Boolean = false,
        operation: suspend () -> OutboundUiResult
    ) {
        if (mutableBusy.value == true) {
            if (isRefresh) {
                pendingRefresh = true
            } else if (id != 0) {
                mutableResult.value = OutboundUiEvent(id, error = "Đang xử lý tác vụ trước, vui lòng thử lại sau giây lát.")
            }
            return
        }
        mutableBusy.value = true
        viewModelScope.launch {
            var postReloadError: String? = null
            try {
                val (result, loaded) = withContext(Dispatchers.IO) {
                    val opResult = operation()
                    val refreshed = if (reload) {
                        runCatching { repository.loadState() }
                            .onFailure { err ->
                                if (err is CancellationException) throw err
                                logger.log(Level.WARNING, "Failed to reload outbound state after operation", err)
                                postReloadError = err.message?.takeIf { it.isNotBlank() }
                                    ?: "Đã lưu thay đổi nhưng chưa thể làm mới danh sách."
                            }.getOrNull()
                    } else null
                    opResult to refreshed
                }
                loaded?.let { nonNullState -> mutableState.value = nonNullState }
                val finalResult = if (postReloadError != null) result.copy(warning = postReloadError) else result
                if (id != 0 || finalResult.message != null) {
                    mutableResult.value = OutboundUiEvent(id, finalResult)
                } else if (postReloadError != null) {
                    mutableResult.value = OutboundUiEvent(id, error = postReloadError)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                logger.log(Level.WARNING, "Outbound operation failed", error)
                val msg = error.message?.takeIf { it.isNotBlank() } ?: "Không thể xử lý yêu cầu. Vui lòng thử lại."
                mutableResult.value = OutboundUiEvent(id, error = msg)
            } finally {
                mutableBusy.value = false
                if (pendingRefresh) {
                    pendingRefresh = false
                    refresh()
                }
            }
        }
    }
}

data class OutboundUiResult(
    val message: String? = null,
    val warning: String? = null,
    val order: OutboundOrderEntity? = null,
    val picking: List<OutboundPick>? = null,
    val scannedSerials: List<String>? = null,
    val document: OutboundDocument? = null,
    val billingReview: OutboundBillingReview? = null,
    val history: OutboundDealerHistory? = null
)

class OutboundUiEvent(val requestId: Int, val result: OutboundUiResult? = null, val error: String? = null) {
    private var consumed = false
    fun consume(): Boolean = if (consumed) false else { consumed = true; true }
}

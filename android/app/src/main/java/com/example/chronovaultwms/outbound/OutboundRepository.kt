package com.example.chronovaultwms.outbound

import androidx.room.withTransaction
import com.example.chronovaultwms.core.database.*
import com.google.gson.Gson
import java.time.Instant
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.logging.Level
import java.util.logging.Logger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.debounce

/** TV3 warehouse workflow. All local state changes and their durable outbox event commit together. */
class OutboundRepository(
    private val database: ChronoVaultDatabase,
    private val clock: Clock = Clock.system(ZoneId.of("Asia/Ho_Chi_Minh")),
    private val onEventRecorded: (() -> Unit)? = null
) {
    private val logger = Logger.getLogger("OutboundRepository")
    private val workflow get() = database.outboundWorkflowDao()
    private val serials get() = database.serialDao()
    private val orders get() = database.outboundOrderDao()
    private val gson = Gson()
    private val finance = OutboundFinance(database)

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    fun observeChanges(): Flow<Unit> = database.invalidationTracker.createFlow(
        "serials", "products", "dealers", "outbound_orders", "dealer_receipts", "outbound_sync_events"
    ).debounce(300).map { Unit }

    suspend fun loadState(): OutboundState {
        DatabaseSeeder.checkAndSeed(
            database.productDao(),
            serials,
            database.userDao(),
            database.auditLogDao(),
            database.dealerDao(),
            orders,
            database.dealerReceiptDao()
        )
        val legacyUnallocated = database.withTransaction {
            importLegacyDetails()
        }
        var emittedEvents = false
        for (orderCode in legacyUnallocated) {
            try {
                val reserved = database.withTransaction {
                    val order = orders.getOrderByCode(orderCode) ?: return@withTransaction false
                    if (order.status in setOf("RESERVED", "PACKING") && workflow.allocations(order.orderCode).isEmpty()) {
                        ensureLegacyReservation(order)
                        true
                    } else false
                }
                if (reserved) emittedEvents = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (err: Exception) {
                logger.log(Level.WARNING, "Không thể tự gắn Serial giữ chỗ cho lệnh cũ $orderCode", err)
            }
        }
        val state = database.withTransaction {
            // stockQuantity is a derived cache for TV1. Never invent Serial inventory to match a counter.
            database.productDao().getAllProducts().forEach { refreshProductCount(it.productCode) }
            OutboundState(
                database.dealerDao().getAllDealers(),
                database.productDao().getAllProducts(),
                orders.getAllOrders().sortedByDescending { OutboundLogisticsManager.parseImportDateKey(it.createdDate) },
                serials.getAllSerials(),
                database.dealerDao().getAllDealers().associate { it.dealerId to dealerTerms(it.dealerId) },
                orders.getAllOrders().associate { it.orderCode to orderTerms(it.orderCode) },
                debtStatuses(),
                orders.getAllOrders().filter { it.status == "DRAFT" }.mapNotNull { order ->
                    approvalProblem(order)?.let { order.orderCode to it }
                }.toMap(),
                serials.getAllSerials().map { it.currentLocation }.distinct().mapNotNull { bin ->
                    binLockReason(bin)?.let { bin to it }
                }.toMap()
            )
        }
        if (emittedEvents) onEventRecorded?.invoke()
        return state
    }

    private fun dealerTerms(id: String) = finance.terms("OUTBOUND_DEALER_TERMS", id) ?: OutboundTradeTerms()
    private fun orderTerms(code: String) = finance.terms("OUTBOUND_ORDER_TERMS", code) ?: OutboundTradeTerms()

    private fun binKey(bin: String) = bin.trim().uppercase(Locale.ROOT)
    private fun binLockReason(bin: String): String? = finance.records("TV3_BIN_LOCK", binKey(bin)).lastOrNull()
        ?.takeIf { it.get("locked").asBoolean }?.get("reason")?.asString

    suspend fun setBinLock(bin: String, locked: Boolean, reason: String, actor: OutboundActor) = runRecordedTransaction {
        WarehouseOutboundRules.requireManager(actor)
        require(bin.isNotBlank() && bin.trim().length <= 200 && reason.isNotBlank()) { "Cần vị trí ô kệ và lý do khóa/mở." }
        record("TV3_BIN_LOCK", binKey(bin), actor, "${if (locked) "Khóa" else "Mở"} xuất ô $bin: ${reason.trim()}",
            mapOf("bin" to bin.trim(), "locked" to locked, "reason" to reason.trim()))
    }

    private fun requireBinUnlocked(bin: String) {
        require(binLockReason(bin) == null) { "Ô $bin đang khóa kiểm kê; không được soạn/xuất hàng." }
    }

    private suspend fun requireCreditForDispatch(order: OutboundOrderEntity) {
        val dealer = requireNotNull(database.dealerDao().getDealerById(order.dealerId))
        val committed = orders.getAllOrders().filter {
            it.dealerId == order.dealerId && it.orderCode != order.orderCode && it.status in setOf("RESERVED", "PACKING")
        }.sumOf { it.remainingDebt.also(OutboundMoney::requireAmount) }
        val evaluation = OutboundLogisticsManager.evaluateDealerCustody(dealer, order.totalAmount, order.depositAmount, committed)
        require(!evaluation.isOverCustodyLimit) { "Vượt hạn mức tín dụng hiện tại; cần thu nợ hoặc duyệt lại hạn mức trước khi xuất." }
    }

    private suspend fun approvalProblem(order: OutboundOrderEntity): String? = try {
        val dealer = requireNotNull(database.dealerDao().getDealerById(order.dealerId)) { "Không tìm thấy đại lý." }
        require(dealer.status == "ACTIVE") { "Đại lý không còn hoạt động." }
        requireNoOverdueDebt(order.dealerId)
        requireCreditForDispatch(order)
        val terms = orderTerms(order.orderCode)
        require(order.depositAmount >= terms.requiredDeposit(goodsValue(order))) { "Chưa đủ tiền cọc bắt buộc." }
        val lines = workflow.orderLines(order.orderCode)
        require(lines.isNotEmpty()) { "Lệnh thiếu chi tiết mặt hàng." }
        lines.forEach { line ->
            val product = requireNotNull(database.productDao().getProductByCode(line.productCode)) { "Không tìm thấy SKU." }
            require(product.status != "DISCONTINUED" && line.convertedQuantity >= product.minDispatchQuantity) { "SKU không đạt điều kiện xuất hiện tại." }
            val candidates = serials.getSerialsByProduct(line.productCode).filter { it.status == "IN_STOCK" && it.allocatedOrderCode == null }
                .sortedWith(compareBy<SerialEntity> { OutboundLogisticsManager.parseImportDateKey(it.importDate) }.thenBy { it.serialNumber })
            require(candidates.size >= line.convertedQuantity) { "SKU ${line.productCode} không đủ tồn khả dụng." }
            candidates.take(line.convertedQuantity).forEach { requireBinUnlocked(it.currentLocation) }
        }
        null
    } catch (e: IllegalArgumentException) { e.message ?: "Lệnh chưa đủ điều kiện duyệt." }

    suspend fun saveDealerTerms(id: String, terms: OutboundTradeTerms, actor: OutboundActor) = runRecordedTransaction {
        WarehouseOutboundRules.requireFinanceApprover(actor)
        requireNotNull(database.dealerDao().getDealerById(id)) { "Không tìm thấy đại lý." }
        terms.validate()
        require(terms.packagingCost == 0.0 && terms.shippingCost == 0.0) { "Chi phí logistics ghi trên từng lệnh." }
        record("OUTBOUND_DEALER_TERMS", id, actor, "Cập nhật Net ${terms.netDays} và chính sách cọc đại lý $id.", mapOf("terms" to terms))
    }

    suspend fun saveOrderTerms(code: String, terms: OutboundTradeTerms, actor: OutboundActor) = runRecordedTransaction {
        WarehouseOutboundRules.requireOrderEditor(actor)
        val order = requireOrder(code)
        require(order.status == "DRAFT") { "Chỉ sửa điều khoản/logistics khi lệnh còn nháp." }
        terms.validate()
        if (actor.role !in setOf("ACCOUNTANT", "STORE_OWNER")) {
            val old = orderTerms(code)
            require(terms.netDays == old.netDays && terms.depositMinimum == old.depositMinimum &&
                terms.depositPercent == old.depositPercent && terms.warranty == old.warranty) { "Chỉ Kế toán/Chủ kho được sửa điều khoản hợp đồng." }
        }
        val goods = goodsValue(order)
        val total = terms.invoiceTotal(goods)
        require(total >= order.depositAmount) { "Tổng mới thấp hơn cọc đã thu; cần hoàn phần dư trước." }
        orders.update(order.copy(totalAmount = total, remainingDebt = total - order.depositAmount))
        record("OUTBOUND_ORDER_TERMS", code, actor, "Cập nhật điều khoản và logistics $code.", mapOf("terms" to terms))
    }

    private suspend fun goodsValue(order: OutboundOrderEntity): Double {
        val prices = finance.prices(order.orderCode)
        return if (prices != null) workflow.orderLines(order.orderCode).sumOf {
            prices.getValue(it.productCode) * it.convertedQuantity
        }.also(OutboundMoney::requireAmount) else (order.totalAmount - orderTerms(order.orderCode).dealerFees()).also(OutboundMoney::requireAmount)
    }

    private suspend fun debtStatuses(): List<OutboundDebtStatus> = orders.getAllOrders()
        .filter { it.status == "COMPLETED" }.map { order ->
            val issued = finance.records("OUTBOUND_DISPATCH_TERMS", order.orderCode).singleOrNull()
            val initial = issued?.get("initialDebt")?.asDouble
            if (initial == null) OutboundDebtStatus(order.orderCode, 0.0, null)
            else OutboundDebtStatus(order.orderCode, (initial - finance.reductions(order.orderCode)).coerceAtLeast(0.0),
                LocalDate.parse(issued.get("dueDate").asString))
        }

    private suspend fun requireNoOverdueDebt(dealerId: String) {
        val codes = orders.getAllOrders().filter { it.dealerId == dealerId }.map { it.orderCode }.toSet()
        val overdue = debtStatuses().filter { it.orderCode in codes && it.overdueDays(LocalDate.now(clock)) > 0 }
        require(overdue.isEmpty()) { "Đại lý còn nợ quá hạn: ${overdue.joinToString { it.orderCode }}. Cần thu nợ trước khi duyệt/xuất thêm." }
    }

    suspend fun saveDealer(dealer: DealerEntity, actor: OutboundActor) = runRecordedTransaction {
        WarehouseOutboundRules.requireDealerEditor(actor)
        require(dealer.dealerId.isNotBlank() && dealer.name.isNotBlank() && dealer.address.isNotBlank()) {
            "Mã, tên đơn vị và địa chỉ nhận hàng là bắt buộc."
        }
        require(dealer.status in setOf("ACTIVE", "LOCKED", "SUSPENDED")) { "Trạng thái đơn vị nhận không hợp lệ." }
        val normalizedId = dealer.dealerId.trim()
        val previous = database.dealerDao().getDealerById(normalizedId)
        if (previous != null && previous.status != dealer.status) WarehouseOutboundRules.requireFinanceApprover(actor)
        if (previous == null && dealer.status != "ACTIVE") WarehouseOutboundRules.requireFinanceApprover(actor)
        if (dealer.taxCode.isNotBlank()) {
            require(database.dealerDao().findTaxCodeOwner(dealer.taxCode.trim(), normalizedId) == null) { "Mã số đơn vị/MST đã thuộc đơn vị khác." }
        }
        val isFinancialApprover = actor.role in setOf("ACCOUNTANT", "STORE_OWNER")
        OutboundMoney.requireDealerPolicy(dealer.tier, dealer.discountPercent, dealer.creditLimit)
        val normalizedDiscount = dealer.discountPercent.coerceIn(0.0, 0.5)
        val normalizedLimit = dealer.creditLimit
        val contact = dealer.copy(dealerId = normalizedId, name = dealer.name.trim(), address = dealer.address.trim(),
            taxCode = dealer.taxCode.trim(), representative = dealer.representative.trim(), email = dealer.email.trim(), phone = dealer.phone.trim())
        val saved = if (previous == null) {
            contact.copy(
                discountPercent = if (isFinancialApprover) normalizedDiscount else 0.0,
                creditLimit = if (isFinancialApprover) normalizedLimit else 0.0,
                currentDebt = 0.0,
                tier = if (isFinancialApprover) dealer.tier else "BRONZE"
            )
        } else {
            contact.copy(
                creditLimit = if (isFinancialApprover) normalizedLimit else previous.creditLimit,
                currentDebt = previous.currentDebt,
                discountPercent = if (isFinancialApprover) normalizedDiscount else previous.discountPercent,
                tier = if (isFinancialApprover && dealer.tier.isNotBlank()) dealer.tier else previous.tier
            )
        }
        if (previous == null) database.dealerDao().insert(saved) else database.dealerDao().update(saved)
        record("UNIT_SAVED", saved.dealerId, actor, "Cập nhật hồ sơ đơn vị ${saved.name}.", saved)
    }

    suspend fun createDraft(dealerId: String, requests: List<OutboundLineRequest>, note: String, actor: OutboundActor): String = runRecordedTransaction {
        WarehouseOutboundRules.requireDraftCreator(actor)
        val dealer = requireNotNull(database.dealerDao().getDealerById(dealerId)) { "Không tìm thấy đơn vị nhận." }
        require(dealer.status == "ACTIVE") { "Đơn vị nhận đang bị khóa hoặc ngừng tiếp nhận." }
        require(requests.isNotEmpty()) { "Lệnh xuất phải có ít nhất một mặt hàng." }
        require(requests.map { it.productCode }.distinct().size == requests.size) { "Một SKU chỉ được xuất hiện một lần; hãy gộp số lượng." }
        val code = newCode("DS")
        val lines = requests.map { input ->
            val product = requireNotNull(database.productDao().getProductByCode(input.productCode)) { "Không tìm thấy SKU ${input.productCode}." }
            require(product.status != "DISCONTINUED") { "SKU ${product.productCode} đã ngừng sử dụng." }
            val converted = WarehouseOutboundRules.convertQuantity(input.quantity, input.isBox, product.conversionRate)
            require(converted >= product.minDispatchQuantity) { "SKU ${product.productCode} yêu cầu tối thiểu ${product.minDispatchQuantity} chiếc." }
            val availableSerials = serials.getSerialsByProduct(product.productCode)
                .filter { it.status == "IN_STOCK" && it.allocatedOrderCode == null }
            val available = availableSerials.size
            require(converted <= available) { "SKU ${product.productCode} chỉ còn $available Serial khả dụng; yêu cầu $converted." }
            val validCosts = availableSerials.map { it.unitCost }.filter { it.isFinite() && it >= 0.0 }
            val unitCost = if (validCosts.isNotEmpty()) validCosts.average()
            else product.wholesalePrice.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            OutboundLineEntity(code, product.productCode, product.name, if (input.isBox) "BOX" else "PIECE", input.quantity, converted, unitCost)
        }
        val first = lines.first()
        val effectiveDiscount = dealer.discountPercent.takeIf { it.isFinite() }?.coerceIn(0.0, 0.5) ?: 0.0
        val totalGross = computeOrderGrossValuation(lines)
        val totalValuation = totalGross * (1.0 - effectiveDiscount)
        OutboundMoney.requireAmount(totalValuation)
        val totalPieces = lines.sumOf { it.convertedQuantity }
        orders.insert(OutboundOrderEntity(code, dealer.dealerId, dealer.name, first.productCode,
            if (lines.size == 1) first.productName else "${lines.size} mã hàng", first.unit, first.quantity,
            totalPieces, if (totalPieces > 0) totalGross / totalPieces else 0.0, effectiveDiscount, totalValuation,
            0.0, totalValuation, "DRAFT", now(), note = note.trim(), createdBy = actor.name))
        workflow.insertLines(lines)
        saveBillingSnapshot(code, lines, effectiveDiscount, actor)
        record("OUTBOUND_ORDER_TERMS", code, actor, "Chốt điều khoản hợp đồng cho $code.", mapOf("terms" to dealerTerms(dealerId)))
        record("OUTBOUND_DRAFT_CREATED", code, actor, "Lập lệnh nháp $code cho ${dealer.name}; ${lines.size} SKU.", mapOf("order" to orders.getOrderByCode(code), "lines" to lines))
        code
    }

    suspend fun approveOrder(code: String, actor: OutboundActor) = runRecordedTransaction {
        WarehouseOutboundRules.requireFinanceApprover(actor)
        val order = requireOrder(code)
        if (order.status in setOf("RESERVED", "PACKING")) {
            ensureLegacyReservation(order)
            return@runRecordedTransaction
        }
        require(order.status == "DRAFT") { "Chỉ có thể duyệt lệnh nháp." }
        val dealer = requireNotNull(database.dealerDao().getDealerById(order.dealerId)) { "Đơn vị nhận không tồn tại." }
        require(dealer.status == "ACTIVE") { "Đơn vị nhận không còn hoạt động." }
        requireNoOverdueDebt(dealer.dealerId)
        val lines = workflow.orderLines(code)
        require(lines.isNotEmpty()) { "Lệnh thiếu chi tiết mặt hàng." }
        val prices = finance.prices(code) ?: saveBillingSnapshot(code, lines, order.discountPercent, actor)
        require(prices.keys == lines.map { it.productCode }.toSet()) { "Bản giá không khớp chi tiết lệnh." }
        val goodsValuation = lines.sumOf { prices.getValue(it.productCode) * it.convertedQuantity }
        val terms = orderTerms(code)
        val totalValuation = terms.invoiceTotal(goodsValuation)
        OutboundMoney.requireAmount(totalValuation)
        val committed = orders.getAllOrders()
            .filter { it.dealerId == dealer.dealerId && it.orderCode != code && it.status in setOf("RESERVED", "PACKING") }
            .sumOf { it.remainingDebt.takeIf { d -> d.isFinite() && d >= 0.0 } ?: 0.0 }
        val safeDeposit = order.depositAmount.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        require(safeDeposit <= totalValuation) { "Tiền cọc vượt giá trị lệnh; cần hoàn phần dư trước khi duyệt." }
        require(safeDeposit >= terms.requiredDeposit(goodsValuation)) { "Chưa đủ cọc bắt buộc: cần ${OutboundLogisticsManager.formatVnd(terms.requiredDeposit(goodsValuation))} đ." }
        val custody = OutboundLogisticsManager.evaluateDealerCustody(dealer, totalValuation, safeDeposit, committed)
        require(!custody.isOverCustodyLimit) {
            "⚠️ Vượt hạn mức tín dụng/bảo lãnh tài sản của ${dealer.name}! (${OutboundLogisticsManager.formatVnd(custody.projectedCustody)} đ > ${OutboundLogisticsManager.formatVnd(dealer.creditLimit)} đ, vượt ${OutboundLogisticsManager.formatVnd(custody.excessCustodyAmount)} đ)."
        }
        reserveExactSerials(order)
        val sanitizedDeposit = safeDeposit.coerceIn(0.0, totalValuation)
        val approved = order.copy(status = "RESERVED", approvedBy = actor.name, approvedAt = now(),
            totalAmount = totalValuation,
            depositAmount = sanitizedDeposit, remainingDebt = custody.newCustodyLiability)
        orders.update(approved)
        record("EVENT_STOCK_RESERVED", code, actor, "Duyệt và phân bổ Serial đích danh cho $code.", mapOf("order" to approved, "allocations" to workflow.allocations(code)))
    }

    suspend fun startPacking(code: String, actor: OutboundActor) = runRecordedTransaction {
        WarehouseOutboundRules.requireOperator(actor)
        val order = requireOrder(code)
        require(order.status in setOf("RESERVED", "PACKING")) { "Chỉ soạn hàng cho lệnh đã được duyệt giữ chỗ." }
        ensureLegacyReservation(order)
        workflow.allocations(code).forEach { allocation ->
            serials.getSerialByNumber(allocation.serialNumber)?.let { requireBinUnlocked(it.currentLocation) }
        }
        if (order.status == "RESERVED") {
            orders.update(order.copy(status = "PACKING"))
            record("OUTBOUND_PACKING_STARTED", code, actor, "Bắt đầu soạn hàng $code.", mapOf("orderCode" to code))
        }
    }

    suspend fun cancelOrder(code: String, reason: String, actor: OutboundActor) = runRecordedTransaction {
        WarehouseOutboundRules.requireOperator(actor)
        require(reason.isNotBlank()) { "Vui lòng nhập lý do hủy lệnh." }
        val order = requireOrder(code)
        if (order.status == "CANCELLED") return@runRecordedTransaction
        require(order.status in setOf("DRAFT", "RESERVED", "PACKING")) { "Không được hủy lệnh đã xuất kho." }
        require(order.depositAmount == 0.0) { "Kế toán/Chủ kho cần hoàn tiền cọc trước khi hủy lệnh." }
        if (order.createdBy.isNotBlank() && order.createdBy != actor.name && actor.role == "OPERATIONS_STAFF") {
            error("Chỉ người lập hoặc Thủ kho mới được hủy lệnh này.")
        }
        releaseOrderAllocations(code)
        orders.update(order.copy(status = "CANCELLED", cancelReason = reason.trim()))
        record("OUTBOUND_CANCELLED", code, actor, "Hủy $code, giải phóng giữ chỗ. Lý do: ${reason.trim()}", mapOf("orderCode" to code, "reason" to reason.trim()))
    }

    private suspend fun releaseOrderAllocations(code: String) {
        workflow.allocations(code).forEach { allocation ->
            val serial = requireNotNull(serials.getSerialByNumber(allocation.serialNumber)) { "Thiếu Serial; cần đối soát trước khi giải phóng." }
            require(serial.allocatedOrderCode == null || serial.allocatedOrderCode == code) { "Serial thuộc giữ chỗ của lệnh khác; không được giải phóng." }
            require(serial.status in setOf("ALLOCATED", "IN_STOCK", "DEFECTIVE", "DEFECT", "DISPLAY", "RETURNED")) {
                "Serial không còn trong kho; cần đối soát trước khi giải phóng."
            }
            if (serial.allocatedOrderCode == code) {
                serials.update(serial.copy(status = if (serial.status == "ALLOCATED") "IN_STOCK" else serial.status, allocatedOrderCode = null))
            }
        }
    }

    private fun normalizedReference(reference: String) = reference.trim().uppercase(Locale.ROOT)

    /** All TV3 receipt writers call this within the same Room transaction, including draft approval. */
    private suspend fun requireUnusedPaymentReference(reference: String, excludedDraft: String? = null) {
        val normalized = normalizedReference(reference)
        require(normalized.isNotEmpty()) { "Cần số chứng từ / mã giao dịch." }
        require(database.dealerReceiptDao().getAllReceipts().none { normalizedReference(it.referenceDoc) == normalized }) {
            "Mã giao dịch đã được ghi sổ TV3; không được dùng lại cho lệnh hoặc loại chứng từ khác."
        }
        require(receiptDrafts().none { it.status == "DRAFT" && it.code != excludedDraft && normalizedReference(it.reference) == normalized }) {
            "Mã giao dịch đã thuộc phiếu thu nháp chờ duyệt."
        }
    }

    private fun receiptDrafts(): List<OutboundReceiptDraft> = database.openHelper.writableDatabase.query(
        "SELECT payloadJson FROM outbound_sync_events WHERE eventType = ? ORDER BY createdAt, eventId",
        arrayOf("OUTBOUND_RECEIPT_DRAFT_CREATED")
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val data = com.google.gson.JsonParser.parseString(cursor.getString(0)).asJsonObject.getAsJsonObject("data")
                val draft = gson.fromJson(data, OutboundReceiptDraft::class.java)
                val decision = finance.records("OUTBOUND_RECEIPT_DRAFT_DECIDED", draft.code).singleOrNull()
                add(draft.copy(status = decision?.get("status")?.asString ?: "DRAFT", receiptId = decision?.get("receiptId")?.asString))
            }
        }
    }

    suspend fun createReceiptDraft(dealerId: String, amount: Double, method: String, reference: String,
                                   note: String, actor: OutboundActor): String = runRecordedTransaction {
        WarehouseOutboundRules.requireReceiptDraftCreator(actor)
        require(method in setOf("TIEN_MAT", "CHUYEN_KHOAN")) { "Hình thức thanh toán không hợp lệ." }
        val dealer = requireNotNull(database.dealerDao().getDealerById(dealerId)) { "Không tìm thấy đại lý." }
        val validation = OutboundLogisticsManager.validateClearanceVoucher(amount, dealer.currentDebt)
        require(validation.isValid) { validation.errorMessage.orEmpty() }
        requireUnusedPaymentReference(reference)
        val draft = OutboundReceiptDraft(newCode("PTN"), dealerId, dealer.name, amount, method,
            reference.trim(), note.trim(), actor.name, now())
        record("OUTBOUND_RECEIPT_DRAFT_CREATED", draft.code, actor, "Lập phiếu thu nháp ${draft.code}; chưa ghi tiền hoặc giảm nợ.", draft)
        draft.code
    }

    suspend fun approveReceiptDraft(code: String, actor: OutboundActor): String = runRecordedTransaction {
        WarehouseOutboundRules.requireFinanceApprover(actor)
        val draft = requireNotNull(receiptDrafts().firstOrNull { it.code == code }) { "Không tìm thấy phiếu thu nháp." }
        if (draft.status == "APPROVED") return@runRecordedTransaction requireNotNull(draft.receiptId)
        require(draft.status == "DRAFT") { "Phiếu đã bị từ chối." }
        val receipt = postReceipt(draft.dealerId, draft.amount, draft.method, draft.reference, draft.note, actor, excludedDraft = code)
        record("OUTBOUND_RECEIPT_DRAFT_DECIDED", code, actor, "Duyệt phiếu thu nháp $code thành $receipt.",
            mapOf("status" to "APPROVED", "receiptId" to receipt, "approvedBy" to actor.name))
        receipt
    }

    suspend fun rejectReceiptDraft(code: String, reason: String, actor: OutboundActor) = runRecordedTransaction {
        WarehouseOutboundRules.requireFinanceApprover(actor)
        require(reason.isNotBlank()) { "Cần lý do từ chối." }
        val draft = requireNotNull(receiptDrafts().firstOrNull { it.code == code }) { "Không tìm thấy phiếu thu nháp." }
        require(draft.status == "DRAFT") { "Chỉ từ chối phiếu đang chờ duyệt." }
        record("OUTBOUND_RECEIPT_DRAFT_DECIDED", code, actor, "Từ chối phiếu $code: ${reason.trim()}", mapOf("status" to "REJECTED", "reason" to reason.trim()))
    }

    suspend fun pickingList(code: String): List<OutboundPick> = database.withTransaction {
        val order = requireOrder(code)
        require(order.status in setOf("RESERVED", "PACKING", "COMPLETED")) { "Lệnh chưa được duyệt giữ chỗ." }
        if (order.status != "COMPLETED") ensureLegacyReservation(order)
        OutboundPickingRoute.arrange(workflow.allocations(code).map { it.toPick() })
    }

    suspend fun validateScan(code: String, input: String, alreadyScanned: List<String>): SerialEntity = database.withTransaction {
        val order = requireOrder(code)
        require(order.status in setOf("RESERVED", "PACKING")) { "Lệnh không còn ở trạng thái cho phép đóng kiện." }
        val number = input.trim().uppercase(Locale.ROOT)
        require(number.isNotBlank()) { "Vui lòng quét hoặc nhập mã Serial." }
        require(alreadyScanned.none { it.equals(number, ignoreCase = true) }) { "Serial $number đã được quét rồi." }
        val allocations = workflow.allocations(code)
        require(allocations.isNotEmpty()) { "Picking List chưa sẵn sàng; tải lại lệnh trước khi quét." }
        require(alreadyScanned.size < allocations.size) { "Đã quét đủ số Serial của phiếu." }
        val allocation = allocations.firstOrNull { it.serialNumber.equals(number, ignoreCase = true) }
            ?: throw IllegalArgumentException("Serial $number không thuộc Picking List của lệnh này.")
        val serial = requireNotNull(serials.getSerialByNumber(allocation.serialNumber)) { "Không tìm thấy Serial ${allocation.serialNumber}." }
        requireBinUnlocked(serial.currentLocation)
        require(serial.status == "ALLOCATED" && serial.allocatedOrderCode == code) { "Serial ${serial.serialNumber} không còn được giữ chỗ hợp lệ cho lệnh này (${serial.status})." }
        serial
    }

    suspend fun scannedSerials(code: String): List<String> = database.withTransaction {
        workflow.allocations(code).filter { it.scannedAt.isNotBlank() }.map { it.serialNumber }
    }

    suspend fun recordScan(code: String, input: String, actor: OutboundActor): List<String> = runRecordedTransaction {
        WarehouseOutboundRules.requireOperator(actor)
        val previous = workflow.allocations(code).filter { it.scannedAt.isNotBlank() }.map { it.serialNumber }
        val serial = validateScan(code, input, previous)
        check(workflow.recordScan(code, serial.serialNumber, now(), actor.name) == 1) { "Serial này đã được quét trên phiên khác; hãy tải lại." }
        record("OUTBOUND_SERIAL_SCANNED", code, actor, "Quét đối soát ${serial.serialNumber} cho $code.",
            mapOf("orderCode" to code, "serialNumber" to serial.serialNumber, "scannedBy" to actor.name))
        previous + serial.serialNumber
    }

    suspend fun completeDispatch(code: String, scannedNumbers: List<String>, carrier: String, trackingNumber: String, actor: OutboundActor): OutboundDocument = runRecordedTransaction {
        WarehouseOutboundRules.requireOperator(actor)
        val order = requireOrder(code)
        val allocations = workflow.allocations(code)
        val scanned = scannedNumbers.map { it.trim().uppercase(Locale.ROOT) }
        WarehouseOutboundRules.requireExactScanSet(allocations.map { it.serialNumber }, scanned)
        if (order.status == "COMPLETED") return@runRecordedTransaction documentInsideTransaction(code)
        WarehouseOutboundRules.requireExactScanSet(allocations.map { it.serialNumber }, allocations.filter { it.scannedAt.isNotBlank() }.map { it.serialNumber })
        require(order.status in setOf("RESERVED", "PACKING")) { "Chỉ xuất lệnh đã duyệt và đang soạn hàng." }
        val dealer = requireNotNull(database.dealerDao().getDealerById(order.dealerId)) { "Không tìm thấy đơn vị nhận." }
        require(dealer.status == "ACTIVE") { "Đơn vị nhận đã bị khóa; không thể bàn giao." }
        requireNoOverdueDebt(dealer.dealerId)
        requireCreditForDispatch(order)
        val currentSerials = allocations.map { allocation ->
            val serial = requireNotNull(serials.getSerialByNumber(allocation.serialNumber)) { "Serial ${allocation.serialNumber} không còn tồn tại." }
            require(serial.status == "ALLOCATED" && serial.allocatedOrderCode == code && serial.productCode == allocation.productCode) {
                "Serial ${serial.serialNumber} không còn hợp lệ; dừng toàn bộ phiếu xuất."
            }
            requireBinUnlocked(serial.currentLocation)
            serial
        }
        val time = now()
        val dispatchCode = newCode("PX")
        val dispatch = OutboundDispatchEntity(dispatchCode, code, dealer.dealerId, dealer.name, dealer.address,
            time, actor.name, carrier.trim(), trackingNumber.trim(), order.note)
        workflow.insertDispatch(dispatch)
        currentSerials.forEach { serial ->
            val destination = "Đã xuất bàn giao: ${dealer.name}"
            serials.update(serial.copy(status = "DISPATCHED", allocatedOrderCode = null, dealerId = dealer.dealerId,
                dealerName = dealer.name, currentLocation = destination, lastDispatchCode = dispatchCode, lastDispatchAt = time))
            movement("OUTBOUND", dispatchCode, serial, serial.currentLocation, destination, -1, actor)
        }
        currentSerials.map { it.productCode }.distinct().forEach { refreshProductCount(it) }
        require(dealer.currentDebt.isFinite() && dealer.currentDebt >= 0.0) {
            "Dư nợ hiện tại của đơn vị nhận không hợp lệ."
        }
        val orderDebt = order.remainingDebt.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        val updatedDebt = dealer.currentDebt + orderDebt
        database.dealerDao().update(dealer.copy(currentDebt = updatedDebt))
        orders.update(order.copy(status = "COMPLETED", dispatchedSerials = scanned.joinToString(", "), dispatchedBy = actor.name, dispatchedAt = time))
        val terms = orderTerms(code)
        record("OUTBOUND_DISPATCH_TERMS", code, actor, "Chốt hạn thanh toán $code.", mapOf(
            "terms" to terms, "dueDate" to terms.dueDate(LocalDate.parse(time.take(10))).toString(), "initialDebt" to orderDebt))
        record("EVENT_DISPATCH_COMPLETED", code, actor, "Xác nhận phiếu $dispatchCode: xuất ${scanned.size} Serial cho ${dealer.name}.",
            mapOf("dispatch" to dispatch, "lines" to workflow.orderLines(code), "serials" to allocations))
        documentInsideTransaction(code)
    }

    suspend fun receiveReturn(dealerId: String, input: String, condition: String, reason: String, actor: OutboundActor): String = runRecordedTransaction {
        WarehouseOutboundRules.requireFinanceApprover(actor)
        require(reason.isNotBlank()) { "Vui lòng nhập lý do hoàn trả/biên bản kiểm định." }
        require(condition in setOf("HANG_MOI", "PERFECT", "DEFECTIVE")) { "Tình trạng kiểm định không hợp lệ." }
        val serial = requireNotNull(serials.getSerialByNumber(input.trim().uppercase(Locale.ROOT))) { "Không tìm thấy Serial hoàn trả." }
        val previousReturn = serial.lastDispatchCode?.let { workflow.returnForDispatchSerial(it, serial.serialNumber) }
        if (serial.status in setOf("IN_STOCK", "DEFECTIVE") && previousReturn?.dealerId == dealerId &&
            previousReturn.inspectedCondition == condition && previousReturn.reason == reason.trim()) {
            return@runRecordedTransaction previousReturn.returnCode
        }
        require(serial.status in setOf("DISPATCHED", "DELIVERED", "SOLD")) { "Serial chưa xuất hoặc đã nhận trả trước đó." }
        require(serial.dealerId == dealerId && serial.lastDispatchCode != null) { "Không có chứng từ xuất đích danh cho đơn vị này." }
        val dispatch = requireNotNull(workflow.dispatchByCode(serial.lastDispatchCode)) { "Không tìm thấy phiếu xuất gốc; cần đối soát dữ liệu cũ trước khi nhận." }
        require(dispatch.dealerId == dealerId && workflow.allocations(dispatch.orderCode).any { it.serialNumber == serial.serialNumber }) { "Nguồn gốc Serial không khớp phiếu xuất gốc." }
        val newSeal = condition in setOf("HANG_MOI", "PERFECT")
        val target = if (newSeal) "Kho Mới - Khu tiếp nhận hoàn trả" else "Kho Lỗi C-01 - Chờ kiểm định"
        val code = newCode("TS")
        workflow.insertReturn(OutboundReturnEntity(code, dispatch.dispatchCode, dealerId, serial.serialNumber,
            condition, reason.trim(), target, now(), actor.name))
        serials.update(serial.copy(status = if (newSeal) "IN_STOCK" else "DEFECTIVE", currentLocation = target,
            allocatedOrderCode = null, dealerId = null, dealerName = null))
        refreshProductCount(serial.productCode)
        val returningDealer = requireNotNull(database.dealerDao().getDealerById(dealerId)) {
            "Không tìm thấy hồ sơ đơn vị hoàn trả ($dealerId)."
        }
        val acceptedValue = billedUnitValue(dispatch.orderCode, serial)
        val quotedReturnValuation = computeReturnUnitValuation(dispatch.dispatchCode, dispatch.orderCode, serial)
        require(returningDealer.currentDebt.isFinite() && returningDealer.currentDebt >= 0.0 && quotedReturnValuation.isFinite() && quotedReturnValuation >= 0.0) {
            "Giá trị công nợ hoàn trả không hợp lệ."
        }
        val returnValuation = minOf(quotedReturnValuation, returningDealer.currentDebt)
        val refundDue = (acceptedValue - returnValuation).coerceAtLeast(0.0)
        val reducedDebt = (returningDealer.currentDebt - returnValuation).coerceAtLeast(0.0)
        database.dealerDao().update(returningDealer.copy(currentDebt = reducedDebt))
        if (returnValuation > 0) record("OUTBOUND_DEBT_REDUCED", dispatch.orderCode, actor,
            "Cấn trừ phiếu trả $code.", mapOf("amount" to returnValuation, "reference" to code, "kind" to "RETURN"))
        movement("RETURN_DEALER", code, serial, serial.currentLocation, target, 1, actor)
        record("OUTBOUND_RETURN_RECEIVED", code, actor, "Nhận trả ${serial.serialNumber}, phiếu gốc ${dispatch.dispatchCode}; $target.",
            mapOf("returnCode" to code, "dispatchCode" to dispatch.dispatchCode, "serialNumber" to serial.serialNumber, "condition" to condition, "reason" to reason.trim(), "acceptedAmount" to acceptedValue, "creditedAmount" to returnValuation, "refundDue" to refundDue))
        code
    }

    suspend fun recordDeposit(code: String, amount: Double, refund: Boolean, paymentMethod: String,
                              reference: String, actor: OutboundActor): String = runRecordedTransaction {
        WarehouseOutboundRules.requireFinanceApprover(actor)
        require(reference.isNotBlank() && paymentMethod in setOf("TIEN_MAT", "CHUYEN_KHOAN")) { "Cần chứng từ tham chiếu và hình thức thanh toán hợp lệ." }
        val order = requireOrder(code)
        require(order.status in setOf("DRAFT", "RESERVED", "PACKING")) { "Chỉ thu/hoàn cọc trước khi xuất hoặc hủy lệnh." }
        require(refund || order.status == "DRAFT") { "Chỉ thu thêm cọc khi lệnh còn nháp." }
        val type = if (refund) "OUTBOUND_DEPOSIT_REFUNDED" else "OUTBOUND_DEPOSIT_RECEIVED"
        requireUnusedPaymentReference(reference)
        val next = OutboundMoney.depositBalance(order.totalAmount, order.depositAmount, amount, refund)
        if (refund && order.status != "DRAFT") {
            require(next == 0.0) { "Lệnh đã giữ chỗ cần hoàn toàn bộ cọc và hủy lệnh cùng lúc." }
            // Refunding a reserved order must release the reservation first; never increase committed exposure silently.
            releaseOrderAllocations(code)
            // Refund and cancellation commit together; no dispatched assets can enter this path.
            orders.update(order.copy(status = "CANCELLED", depositAmount = 0.0, remainingDebt = 0.0,
                cancelReason = "Hoàn toàn bộ cọc theo chứng từ ${reference.trim()}"))
            record("OUTBOUND_CANCELLED", code, actor, "Hoàn cọc và hủy $code, giải phóng toàn bộ giữ chỗ.", mapOf("orderCode" to code))
        } else {
            orders.update(order.copy(depositAmount = next, remainingDebt = order.totalAmount - next))
        }
        val receiptId = newCode(if (refund) "HC" else "PC")
        database.dealerReceiptDao().insert(DealerReceiptEntity(receiptId, order.dealerId, order.dealerName,
            if (refund) -amount else amount, paymentMethod, reference.trim(), now(),
            "${if (refund) "Hoàn" else "Thu"} cọc lệnh $code"))
        record(type, code, actor, "${if (refund) "Hoàn" else "Thu"} cọc $code; chứng từ $receiptId.",
            mapOf("receiptId" to receiptId, "amount" to amount, "balance" to next, "reference" to reference.trim()))
        receiptId
    }

    private fun remainingReturnRefund(code: String): Double {
        val original = finance.records("OUTBOUND_RETURN_RECEIVED", code).singleOrNull() ?: return 0.0
        val due = original.get("refundDue")?.asDouble ?: 0.0
        OutboundMoney.requireAmount(due)
        val refunded = finance.records("OUTBOUND_RETURN_REFUNDED", code).sumOf { it.get("amount").asDouble.also(OutboundMoney::requireAmount) }
        OutboundMoney.requireAmount(refunded)
        return (due - refunded).coerceAtLeast(0.0)
    }

    suspend fun refundReturn(dealerId: String, returnCode: String, amount: Double, method: String,
                             reference: String, actor: OutboundActor): String = runRecordedTransaction {
        WarehouseOutboundRules.requireFinanceApprover(actor)
        require(reference.isNotBlank() && method in setOf("TIEN_MAT", "CHUYEN_KHOAN")) { "Cần hình thức và chứng từ hoàn tiền hợp lệ." }
        val returned = workflow.allReturns().firstOrNull { it.returnCode == returnCode && it.dealerId == dealerId }
            ?: error("Phiếu trả không thuộc đại lý này.")
        OutboundMoney.requireAmount(amount)
        require(amount > 0 && amount <= remainingReturnRefund(returnCode)) { "Không được hoàn vượt số tiền còn phải hoàn của phiếu trả." }
        requireUnusedPaymentReference(reference)
        val dealer = requireNotNull(database.dealerDao().getDealerById(dealerId))
        val receipt = DealerReceiptEntity(newCode("HR"), dealerId, dealer.name, -amount, method, reference.trim(), now(), "Hoàn tiền hàng trả ${returned.returnCode}")
        database.dealerReceiptDao().insert(receipt)
        record("OUTBOUND_RETURN_REFUNDED", returnCode, actor, "Hoàn tiền phiếu $returnCode, chứng từ ${receipt.receiptId}.",
            mapOf("amount" to amount, "receiptId" to receipt.receiptId, "reference" to reference.trim(), "dealerId" to dealerId))
        receipt.receiptId
    }

    suspend fun recordOtherDispatch(input: String, purpose: String, reason: String, actor: OutboundActor): String = runRecordedTransaction {
        WarehouseOutboundRules.requireManager(actor)
        require(reason.isNotBlank()) { "Lý do và căn cứ kiểm định là bắt buộc." }
        val serial = requireNotNull(serials.getSerialByNumber(input.trim().uppercase(Locale.ROOT))) { "Không tìm thấy Serial." }
        requireBinUnlocked(serial.currentLocation)
        val normalizedPurpose = when (purpose) {
            "WARRANTY", "BAO_HANH_HANG" -> "BAO_HANH_HANG"
            "DISPOSE", "TIEU_HUY" -> "TIEU_HUY"
            "LIQUIDATE", "LIQUIDATION", "THANH_LY" -> "THANH_LY"
            else -> error("Mục đích xuất khác không hợp lệ.")
        }
        if (normalizedPurpose == "TIEU_HUY") require(actor.role == "STORE_OWNER") { "Tiêu hủy cần Chủ kho xác nhận phê duyệt và biên bản kiểm định." }
        val previous = workflow.latestOtherForSerial(serial.serialNumber)
        val expectedStatus = when (normalizedPurpose) {
            OutboundLogisticsManager.PURPOSE_WARRANTY -> OutboundLogisticsManager.SERIAL_WARRANTY
            OutboundLogisticsManager.PURPOSE_DESTROY -> OutboundLogisticsManager.SERIAL_DESTROYED
            else -> OutboundLogisticsManager.SERIAL_LIQUIDATED
        }
        if (serial.status == expectedStatus && previous?.purpose == normalizedPurpose && previous.reason == reason.trim()) {
            return@runRecordedTransaction previous.dispatchCode
        }
        require(serial.status in setOf("DEFECTIVE", "DEFECT", "DISPLAY") && serial.allocatedOrderCode == null) { "Chỉ xuất bảo hành/tiêu hủy hàng lỗi hoặc hàng trưng bày chưa được giữ chỗ." }
        val code = newCode("XK")
        val targetStatus = expectedStatus
        val target = when (normalizedPurpose) {
            OutboundLogisticsManager.PURPOSE_WARRANTY -> "Đã gửi Trung tâm bảo hành"
            OutboundLogisticsManager.PURPOSE_DESTROY -> "Đã xuất tiêu hủy"
            else -> "Đã xuất bán thanh lý (Display)"
        }
        workflow.insertOtherDispatch(OutboundOtherDispatchEntity(code, serial.serialNumber, normalizedPurpose, reason.trim(), serial.currentLocation,
            now(), actor.name, actor.name))
        serials.update(serial.copy(status = targetStatus, currentLocation = target))
        refreshProductCount(serial.productCode)
        val movementKind = when (targetStatus) {
            OutboundLogisticsManager.SERIAL_WARRANTY -> "WARRANTY"
            OutboundLogisticsManager.SERIAL_LIQUIDATED -> "LIQUIDATION"
            else -> "DISPOSAL"
        }
        movement(movementKind, code, serial, serial.currentLocation, target, -1, actor)
        record("OUTBOUND_OTHER_DISPATCHED", code, actor, "$normalizedPurpose Serial ${serial.serialNumber}; lý do: ${reason.trim()}.",
            mapOf("dispatchCode" to code, "serialNumber" to serial.serialNumber, "purpose" to normalizedPurpose, "reason" to reason.trim()))
        code
    }

    suspend fun recordReceiptVoucher(
        dealerId: String, amount: Double, paymentMethod: String, referenceDoc: String,
        note: String, actor: OutboundActor
    ): String = runRecordedTransaction {
        WarehouseOutboundRules.requireFinanceApprover(actor)
        postReceipt(dealerId, amount, paymentMethod, referenceDoc, note, actor)
    }

    private suspend fun postReceipt(
        dealerId: String, amount: Double, paymentMethod: String, referenceDoc: String,
        note: String, actor: OutboundActor, excludedDraft: String? = null
    ): String {
        require(referenceDoc.isNotBlank() && paymentMethod in setOf("TIEN_MAT", "CHUYEN_KHOAN"))
        val dealer = requireNotNull(database.dealerDao().getDealerById(dealerId)) { "Không tìm thấy đơn vị nhận." }
        requireUnusedPaymentReference(referenceDoc, excludedDraft)
        val eval = OutboundLogisticsManager.validateClearanceVoucher(amount, dealer.currentDebt)
        require(eval.isValid) { eval.errorMessage ?: "Số tiền giải phóng bảo lãnh không hợp lệ." }
        val receiptId = newCode("PT")
        val receipt = DealerReceiptEntity(
            receiptId = receiptId,
            dealerId = dealer.dealerId,
            dealerName = dealer.name,
            amount = amount,
            paymentMethod = paymentMethod,
            referenceDoc = referenceDoc.trim(),
            date = now(),
            note = note.trim()
        )
        database.dealerReceiptDao().insert(receipt)
        val updatedDealer = dealer.copy(currentDebt = eval.remainingCustody)
        database.dealerDao().update(updatedDealer)
        // Allocate receipts to tracked invoices in due-date order. Historical unallocated debt stays explicit.
        val dealerCodes = orders.getAllOrders().filter { it.dealerId == dealerId }.map { it.orderCode }.toSet()
        var unallocated = amount
        debtStatuses().filter { it.orderCode in dealerCodes && it.dueDate != null && it.outstanding > 0 }
            .sortedWith(compareBy<OutboundDebtStatus> { it.dueDate }.thenBy { it.orderCode }).forEach { debt ->
                val paid = minOf(unallocated, debt.outstanding)
                if (paid > 0) {
                    record("OUTBOUND_DEBT_REDUCED", debt.orderCode, actor, "Phân bổ phiếu thu $receiptId.",
                        mapOf("amount" to paid, "reference" to receiptId, "kind" to "PAYMENT"))
                    unallocated -= paid
                }
            }
        record(
            "EVENT_DEBT_CLEARED",
            receiptId,
            actor,
            "Lập phiếu thu/giải phóng nợ $receiptId: thu ${OutboundLogisticsManager.formatVnd(amount)} đ cho ${dealer.name}, dư nợ còn ${OutboundLogisticsManager.formatVnd(eval.remainingCustody)} đ.",
            mapOf("receipt" to receipt, "unallocatedLegacyAmount" to unallocated)
        )
        return receiptId
    }

    suspend fun dispatchDocument(code: String): OutboundDocument = database.withTransaction { documentInsideTransaction(code) }

    suspend fun dealerHistory(id: String): OutboundDealerHistory = database.withTransaction {
        val dealer = requireNotNull(database.dealerDao().getDealerById(id)) { "Không tìm thấy đại lý." }
        val receipts = database.dealerReceiptDao().getReceiptsByDealer(id).map { receipt ->
            val kind = when {
                receipt.receiptId.startsWith("HR-") -> "Hoàn tiền hàng trả"
                receipt.receiptId.startsWith("HC-") -> "Hoàn cọc"
                receipt.receiptId.startsWith("PC-") -> "Thu cọc"
                else -> "Thu nợ"
            }
            OutboundHistoryEntry(receipt.receiptId, receipt.date, kind, receipt.amount, receipt.referenceDoc,
                "Hình thức: ${receipt.paymentMethod}\n${receipt.note}")
        }
        val returns = workflow.allReturns().filter { it.dealerId == id }.map { item ->
            val amount = finance.records("OUTBOUND_RETURN_RECEIVED", item.returnCode).singleOrNull()?.get("creditedAmount")?.asDouble
                ?: finance.records("OUTBOUND_RETURN_CREDIT_RECONCILED", item.returnCode).singleOrNull()?.get("creditedAmount")?.asDouble
            val remaining = remainingReturnRefund(item.returnCode)
            OutboundHistoryEntry(item.returnCode, item.receivedAt, "Trả hàng", amount, item.dispatchCode,
                "Serial: ${item.serialNumber}\nKiểm định: ${item.inspectedCondition}\nKho nhận: ${item.targetLocation}\nNgười duyệt nhận: ${item.receivedBy}\nCòn phải hoàn tiền: ${OutboundLogisticsManager.formatVnd(remaining)} đ\n${item.reason}", remaining)
        }
        val debts = debtStatuses().associateBy { it.orderCode }
        val dispatches = workflow.allDispatches().filter { it.dealerId == id }.map { item ->
            val debt = debts[item.orderCode]
            OutboundHistoryEntry(item.dispatchCode, item.dispatchedAt, "Xuất hàng", requireOrder(item.orderCode).totalAmount,
                item.orderCode, "Người xuất: ${item.dispatchedBy}\nVận chuyển: ${item.carrier}\nVận đơn: ${item.trackingNumber}\n" +
                    if (debt?.dueDate != null) "Hạn: ${debt.dueDate}\nCòn nợ: ${OutboundLogisticsManager.formatVnd(debt.outstanding)} đ\nQuá hạn: ${debt.overdueDays(LocalDate.now(clock))} ngày"
                    else "Phiếu lịch sử chưa có phân bổ nợ/ngày đến hạn; đối chiếu dư nợ tổng đại lý.")
        }
        val drafts = receiptDrafts().filter { it.dealerId == id }.map { draft ->
            OutboundHistoryEntry(draft.code, draft.createdAt, "Phiếu thu nháp", null, draft.reference,
                "Số tiền đề nghị: ${OutboundLogisticsManager.formatVnd(draft.amount)} đ\nTrạng thái: ${draft.status}\nNgười lập: ${draft.createdBy}\nChứng từ đã ghi sổ: ${draft.receiptId ?: "Chưa có"}\n${draft.note}", receiptDraft = draft)
        }
        OutboundDealerHistory(dealer.name, (receipts + returns + dispatches + drafts).sortedByDescending { OutboundLogisticsManager.parseImportDateKey(it.date) }, dealerId = id)
    }

    private suspend fun documentInsideTransaction(code: String): OutboundDocument {
        val order = requireOrder(code)
        val dispatch = workflow.dispatchForOrder(code)
        val dealer = database.dealerDao().getDealerById(order.dealerId)
        val allocations = workflow.allocations(code).map { it.toPick() }
        val picks = if (allocations.isNotEmpty()) {
            allocations
        } else {
            val serialNumbers = if (order.dispatchedSerials.isNotBlank()) {
                order.dispatchedSerials.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            } else {
                emptyList()
            }
            serialNumbers.mapNotNull { sn ->
                serials.getSerialByNumber(sn)?.let { entity ->
                    OutboundPick(
                        serialNumber = entity.serialNumber,
                        productCode = entity.productCode,
                        productName = order.productName,
                        currentLocation = entity.currentLocation,
                        importDate = entity.importDate,
                        unitCost = entity.unitCost,
                        lotNumber = OutboundLogisticsManager.inferLotNumber(entity, serials.getSerialsByProduct(entity.productCode))
                    )
                } ?: OutboundPick(
                    serialNumber = sn,
                    productCode = order.productCode,
                    productName = order.productName,
                    currentLocation = "Đã xuất",
                    importDate = order.createdDate,
                    unitCost = order.unitPrice,
                    lotNumber = 1
                )
            }
        }
        val lines = workflow.orderLines(code).ifEmpty {
            listOf(
                OutboundLineEntity(
                    orderCode = order.orderCode,
                    productCode = order.productCode,
                    productName = order.productName,
                    unit = order.unit,
                    quantity = order.quantity,
                    convertedQuantity = order.convertedQuantity,
                    unitCost = order.unitPrice
                )
            )
        }
        val dispatchCode = dispatch?.dispatchCode ?: "PX-${order.orderCode}"
        val address = dispatch?.address?.ifBlank { null } ?: dealer?.address?.ifBlank { null } ?: "Chưa ghi nhận"
        val createdAt = dispatch?.dispatchedAt?.ifBlank { null } ?: order.dispatchedAt.ifBlank { null } ?: order.createdDate.ifBlank { "Chưa ghi nhận" }
        val createdBy = order.createdBy.ifBlank { "Chưa ghi nhận" }
        val approvedBy = order.approvedBy.ifBlank { "Chưa duyệt" }
        val dispatchedBy = dispatch?.dispatchedBy?.ifBlank { null } ?: order.dispatchedBy.ifBlank { "Chưa ghi nhận" }
        val carrier = dispatch?.carrier?.ifBlank { null } ?: "Chưa ghi nhận"
        val tracking = dispatch?.trackingNumber?.ifBlank { null } ?: "Chưa ghi nhận"
        val note = dispatch?.note?.ifBlank { null } ?: order.note.ifBlank { "Không có ghi chú" }

        return OutboundDocument(
            code = dispatchCode,
            orderCode = order.orderCode,
            dealerName = order.dealerName,
            address = address,
            createdAt = createdAt,
            createdBy = createdBy,
            approvedBy = approvedBy,
            dispatchedBy = dispatchedBy,
            carrier = carrier,
            trackingNumber = tracking,
            note = note,
            serials = picks,
            lines = lines,
            terms = orderTerms(code), totalAmount = order.totalAmount, depositAmount = order.depositAmount,
            dueDate = finance.records("OUTBOUND_DISPATCH_TERMS", code).singleOrNull()?.get("dueDate")?.asString ?: "Chưa ghi nhận (phiếu cũ/chưa xuất)"
        )
    }

    private suspend fun reserveExactSerials(order: OutboundOrderEntity) {
        val lines = workflow.orderLines(order.orderCode)
        require(lines.isNotEmpty()) { "Lệnh thiếu chi tiết mặt hàng." }
        val picks = lines.flatMap { line ->
            val product = requireNotNull(database.productDao().getProductByCode(line.productCode)) { "Không tìm thấy SKU ${line.productCode}." }
            require(product.status != "DISCONTINUED" && line.convertedQuantity >= product.minDispatchQuantity) { "SKU ${line.productCode} không đạt điều kiện xuất hiện tại." }
            val candidates = serials.getSerialsByProduct(line.productCode).filter { it.status == "IN_STOCK" && it.allocatedOrderCode == null }
                .sortedWith(compareBy<SerialEntity> { OutboundLogisticsManager.parseImportDateKey(it.importDate) }.thenBy { it.serialNumber })
            require(candidates.size >= line.convertedQuantity) { "SKU ${line.productCode} chỉ còn ${candidates.size} Serial khả dụng; không thể duyệt ${line.convertedQuantity}." }
            candidates.take(line.convertedQuantity).map { serial ->
                requireBinUnlocked(serial.currentLocation)
                require(serial.unitCost.isFinite() && serial.unitCost >= 0.0) { "Giá trị Serial ${serial.serialNumber} không hợp lệ; cần đối soát trước khi xuất." }
                OutboundAllocationEntity(order.orderCode, serial.serialNumber, serial.productCode, line.productName,
                    serial.currentLocation, serial.importDate, serial.unitCost, OutboundLogisticsManager.inferLotNumber(serial, candidates))
            }
        }
        picks.forEach { check(serials.reserve(it.serialNumber, order.orderCode) == 1) { "Serial ${it.serialNumber} vừa được lệnh khác giữ chỗ; hãy tải lại." } }
        workflow.insertAllocations(picks)
        picks.groupBy { it.productCode }.forEach { (productCode, allocated) ->
            val validCosts = allocated.map { it.unitCost }.filter { it.isFinite() && it >= 0.0 }
            workflow.updateLineCost(order.orderCode, productCode, if (validCosts.isNotEmpty()) validCosts.average() else 0.0)
        }
    }

    private suspend fun ensureLegacyReservation(order: OutboundOrderEntity) {
        if (workflow.allocations(order.orderCode).isEmpty()) {
            // v5 reserved quantities did not identify Serials. Adopt only if the full order is available.
            reserveExactSerials(order)
            record("LEGACY_RESERVATION_LINKED", order.orderCode, OutboundActor("Chuyển dữ liệu v5", "SYSTEM_MIGRATION"),
                "Gắn Serial đích danh cho lệnh đã giữ chỗ từ v5; không tạo mới phê duyệt.",
                mapOf("orderCode" to order.orderCode, "allocations" to workflow.allocations(order.orderCode)))
        }
    }

    private suspend fun importLegacyDetails(): List<String> {
        val unallocatedReserved = mutableListOf<String>()
        orders.getAllOrders().forEach { order ->
            if (workflow.orderLines(order.orderCode).isEmpty()) {
                workflow.insertLines(listOf(OutboundLineEntity(order.orderCode, order.productCode, order.productName,
                    order.unit, order.quantity, order.convertedQuantity, order.unitPrice)))
            }
            if (order.status in setOf("RESERVED", "PACKING") && workflow.allocations(order.orderCode).isEmpty()) {
                unallocatedReserved.add(order.orderCode)
            }
            if (order.status == "COMPLETED" && workflow.dispatchForOrder(order.orderCode) == null) {
                val dealer = database.dealerDao().getDealerById(order.dealerId)
                val code = "PX-MIG-${order.orderCode}"
                workflow.insertDispatch(OutboundDispatchEntity(code, order.orderCode, order.dealerId, order.dealerName,
                    dealer?.address.orEmpty(), order.dispatchedAt.ifBlank { order.createdDate }, order.dispatchedBy, "", "", "Dữ liệu chuyển từ v5; chưa ghi riêng thông tin bàn giao."))
                if (workflow.allocations(order.orderCode).isEmpty()) {
                    val allocations = order.dispatchedSerials.split(',').map { it.trim() }.filter { it.isNotBlank() }.distinct().mapNotNull { sn ->
                        val found = serials.getSerialByNumber(sn)
                        if (found == null) {
                            logger.warning("importLegacyDetails(${order.orderCode}): Không tìm thấy Serial cũ '$sn'")
                            null
                        } else {
                            if (found.status in setOf("DISPATCHED", "DELIVERED", "SOLD") && found.dealerId == null) {
                                serials.update(found.copy(dealerId = order.dealerId, lastDispatchCode = code, lastDispatchAt = order.dispatchedAt.ifBlank { order.createdDate }))
                            }
                            OutboundAllocationEntity(order.orderCode, found.serialNumber, found.productCode, order.productName,
                                found.currentLocation, found.importDate, found.unitCost, 1)
                        }
                    }
                    if (allocations.isNotEmpty()) workflow.insertAllocations(allocations)
                }
            }
        }
        return unallocatedReserved
    }

    private suspend fun refreshProductCount(productCode: String) {
        val product = database.productDao().getProductByCode(productCode)
        if (product == null) {
            logger.warning("refreshProductCount: Không tìm thấy sản phẩm $productCode")
            return
        }
        val physical = serials.newPhysicalCount(productCode)
        if (product.stockQuantity != physical) database.productDao().updateProduct(product.copy(stockQuantity = physical))
    }

    private suspend fun movement(type: String, reference: String, serial: SerialEntity, from: String, to: String, change: Int, actor: OutboundActor) {
        workflow.insertMovement(StockMovementEntity(UUID.randomUUID().toString(), type, reference, serial.serialNumber,
            serial.productCode, from, to, change, serials.warehouseCount(serial.productCode), actor.name, now()))
    }

    private suspend fun record(type: String, aggregate: String, actor: OutboundActor, detail: String, payload: Any) {
        val time = now()
        val syncCreatedAt = Instant.now().toString()
        database.auditLogDao().insertLog(AuditLogEntity(timestamp = time, actorName = actor.name, role = actor.role, action = type, details = detail, ipAddress = "Thiết bị kho cục bộ"))
        val envelopePayload = mapOf(
            "module" to "TV3_OUTBOUND",
            "actorName" to actor.name.ifBlank { "System" },
            "actorRole" to actor.role,
            "summary" to detail,
            "data" to payload
        )
        workflow.insertSyncEvent(OutboundSyncEventEntity(UUID.randomUUID().toString(), type, aggregate, gson.toJson(envelopePayload), syncCreatedAt))
    }

    private suspend fun <T> runRecordedTransaction(block: suspend () -> T): T {
        val result = database.withTransaction { block() }
        onEventRecorded?.invoke()
        return result
    }

    private suspend fun computeOrderGrossValuation(lines: List<OutboundLineEntity>): Double {
        return lines.sumOf { line ->
            val product = database.productDao().getProductByCode(line.productCode)
            val basePrice = product?.wholesalePrice?.takeIf { it.isFinite() && it > 0.0 }
                ?: product?.retailPrice?.takeIf { it.isFinite() && it > 0.0 }
                ?: line.unitCost.takeIf { it.isFinite() && it >= 0.0 }
            if (basePrice == null) {
                logger.warning("computeOrderGrossValuation: Thiếu đơn giá cho SKU ${line.productCode}, dùng 0.0")
            }
            (basePrice ?: 0.0) * line.convertedQuantity
        }
    }

    private suspend fun saveBillingSnapshot(code: String, lines: List<OutboundLineEntity>, discount: Double,
                                            actor: OutboundActor): Map<String, Double> {
        require(discount.isFinite() && discount in 0.0..0.5) { "Chiết khấu không hợp lệ." }
        check(finance.prices(code) == null) { "Bản giá đã được chốt." }
        val prices = lines.associate { line ->
            require(line.convertedQuantity > 0) { "Số lượng dòng hàng không hợp lệ." }
            val gross = computeOrderGrossValuation(listOf(line)) / line.convertedQuantity
            val net = gross * (1.0 - discount)
            OutboundMoney.requireAmount(net)
            line.productCode to net
        }
        record("OUTBOUND_BILLING_SNAPSHOT", code, actor, "Chốt đơn giá sau chiết khấu từng SKU cho $code.", mapOf("prices" to prices))
        return prices
    }

    /** Explicit reconciliation for historical orders that did not retain per-SKU billed prices. */
    suspend fun reconcileBilling(code: String, prices: Map<String, Double>, priorCredits: Map<String, Double>,
                                 actor: OutboundActor) = runRecordedTransaction {
        WarehouseOutboundRules.requireFinanceApprover(actor)
        val order = requireOrder(code)
        require(order.status in setOf("RESERVED", "PACKING", "COMPLETED")) { "Chỉ đối soát chứng từ lịch sử đã duyệt." }
        require(finance.prices(code) == null) { "Bản giá đã chốt, không được ghi đè." }
        val lines = workflow.orderLines(code)
        require(lines.isNotEmpty() && prices.keys == lines.map { it.productCode }.toSet()) { "Cần nhập giá gốc của đủ SKU." }
        prices.values.forEach(OutboundMoney::requireAmount)
        val total = lines.sumOf { prices.getValue(it.productCode) * it.convertedQuantity }
        OutboundMoney.requireAmount(total)
        require(kotlin.math.abs(total - order.totalAmount) <= 0.01) { "Tổng giá từng dòng phải bằng giá trị phiếu gốc." }
        val dispatch = workflow.dispatchForOrder(code)
        val returns = workflow.allReturns().filter { it.dispatchCode == dispatch?.dispatchCode }
        val missing = returns.filter { finance.records("OUTBOUND_RETURN_RECEIVED", it.returnCode)
            .none { data -> data.has("creditedAmount") } }
        require(priorCredits.keys == missing.map { it.returnCode }.toSet()) { "Cần đối soát khoản giảm nợ thực tế của đủ phiếu trả cũ." }
        priorCredits.values.forEach(OutboundMoney::requireAmount)
        require(priorCredits.values.sum().isFinite() && priorCredits.values.sum() <= order.remainingDebt) { "Tổng giảm nợ vượt nợ phát sinh phiếu gốc." }
        record("OUTBOUND_BILLING_SNAPSHOT", code, actor, "Đối soát bản giá phiếu gốc $code.", mapOf("prices" to prices))
        priorCredits.forEach { (returnCode, amount) ->
            record("OUTBOUND_RETURN_CREDIT_RECONCILED", returnCode, actor, "Đối soát giảm nợ đã ghi của $returnCode.", mapOf("creditedAmount" to amount))
        }
    }

    suspend fun billingReconciliation(code: String): OutboundBillingReview = database.withTransaction {
        val order = requireOrder(code)
        require(finance.prices(code) == null) { "Lệnh đã có bản giá bất biến." }
        val dispatch = workflow.dispatchForOrder(code)
        val missing = workflow.allReturns().filter { it.dispatchCode == dispatch?.dispatchCode }
            .filter { finance.records("OUTBOUND_RETURN_RECEIVED", it.returnCode).none { data -> data.has("creditedAmount") } }
        OutboundBillingReview(order, workflow.orderLines(code), missing.map { it.returnCode })
    }

    private suspend fun billedUnitValue(orderCode: String, serial: SerialEntity): Double {
        val order = requireOrder(orderCode)
        val lines = workflow.orderLines(orderCode)
        val prices = finance.prices(orderCode)
        return (prices?.get(serial.productCode) ?: if (lines.size == 1) {
            // A historical single-SKU invoice retains an authoritative total, even when its unitPrice was zero.
            require(order.convertedQuantity > 0) { "Số lượng phiếu gốc không hợp lệ." }
            order.totalAmount / order.convertedQuantity
        } else error("Phiếu cũ thiếu đơn giá từng SKU. Kế toán/Chủ kho mở lệnh gốc và chọn Đối soát giá gốc trước khi nhận trả.")).also(OutboundMoney::requireAmount)
    }

    private suspend fun computeReturnUnitValuation(dispatchCode: String, orderCode: String, serial: SerialEntity): Double {
        val order = requireOrder(orderCode)
        val billedUnit = billedUnitValue(orderCode, serial)
        val tracked = finance.records("OUTBOUND_DISPATCH_TERMS", orderCode).singleOrNull()
        if (tracked != null) return minOf(billedUnit, (tracked.get("initialDebt").asDouble - finance.reductions(orderCode)).coerceAtLeast(0.0))
        val priorReturns = workflow.allReturns().filter { it.dispatchCode == dispatchCode && it.serialNumber != serial.serialNumber }
        val credited = priorReturns.map { previous ->
            val records = finance.records("OUTBOUND_RETURN_RECEIVED", previous.returnCode) +
                finance.records("OUTBOUND_RETURN_CREDIT_RECONCILED", previous.returnCode)
            records.singleOrNull { it.has("creditedAmount") }?.get("creditedAmount")?.asDouble
                ?: error("Phiếu trả cũ thiếu số tiền đã giảm nợ. Cần đối soát tài chính phiếu gốc trước khi nhận thêm.")
        }
        return OutboundMoney.returnCredit(billedUnit, order.remainingDebt, credited)
    }

    private suspend fun requireOrder(code: String) = requireNotNull(orders.getOrderByCode(code)) { "Không tìm thấy lệnh $code." }
    private fun OutboundAllocationEntity.toPick() = OutboundPick(serialNumber, productCode, productName, sourceLocation, importDate, unitCost, lotNumber)
    private fun newCode(prefix: String) = "$prefix-${LocalDate.now(clock).year}-${UUID.randomUUID()}"
    private fun now(): String = LocalDateTime.now(clock).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"))
}

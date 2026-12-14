package com.example.chronovaultwms.outbound

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.chronovaultwms.core.database.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** Each test uses an isolated real Room/SQLite database; it never clears the user's database or session. */
@RunWith(AndroidJUnit4::class)
class OutboundWorkflowInstrumentedTest {
    private lateinit var context: Context
    private lateinit var db: ChronoVaultDatabase
    private lateinit var dbName: String
    private lateinit var repository: OutboundRepository
    private val owner = OutboundActor("TV3 integration owner", "STORE_OWNER")
    private val staff = OutboundActor("TV3 integration staff", "OPERATIONS_STAFF")
    private val accountant = OutboundActor("TV3 integration accountant", "ACCOUNTANT")
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private fun clock(day: String) = Clock.fixed(Instant.parse("${day}T02:00:00Z"), zone)
    private fun open() = Room.databaseBuilder(context, ChronoVaultDatabase::class.java, dbName).build()

    @Before fun setup() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        dbName = "tv3-integration-${UUID.randomUUID()}.db"
        db = open()
        repository = OutboundRepository(db, clock("2026-12-13"))
        runBlocking {
            val sample = DatabaseSeeder.sampleProducts.first()
            db.productDao().insertAll(listOf(
                sample.copy(productCode = "TV3-A", name = "TV3 A", wholesalePrice = 100.0, retailPrice = 120.0,
                    stockQuantity = 2, conversionRate = 2, minDispatchQuantity = 1),
                sample.copy(productCode = "TV3-B", name = "TV3 B", wholesalePrice = 200.0, retailPrice = 220.0,
                    stockQuantity = 2, conversionRate = 2, minDispatchQuantity = 1)))
            db.serialDao().insertAll(listOf(
                SerialEntity("TV3-A1", "TV3-A", "IN_STOCK", "K1", "2026-11-01T08:00:00+07:00", 50.0, "NCC"),
                SerialEntity("TV3-A2", "TV3-A", "IN_STOCK", "K2", "2026-11-01T02:00:00Z", 50.0, "NCC"),
                SerialEntity("TV3-B1", "TV3-B", "IN_STOCK", "K3", "2026-10-01 08:00", 75.0, "NCC"),
                SerialEntity("TV3-B2", "TV3-B", "IN_STOCK", "K4", "2026-10-02 08:00", 75.0, "NCC")))
            db.dealerDao().insert(DealerEntity("TV3-DEALER", "TV3 dealer", "BRONZE", 0.0, 10000.0,
                0.0, "0900000000", "TV3 address", "TV3-TAX"))
        }
    }

    @After fun cleanup() { db.close(); context.deleteDatabase(dbName) }

    private suspend fun rejects(block: suspend () -> Unit) {
        try { block(); fail("Expected operation to be rejected") } catch (_: IllegalArgumentException) { }
    }

    private suspend fun draftA() = repository.createDraft("TV3-DEALER", listOf(OutboundLineRequest("TV3-A", false, 1)), "Integration", staff)

    private suspend fun dispatch(code: String): OutboundDocument {
        repository.approveOrder(code, owner)
        repository.startPacking(code, staff)
        val picks = repository.pickingList(code)
        picks.forEach { repository.recordScan(code, it.serialNumber, staff) }
        return repository.completeDispatch(code, picks.map { it.serialNumber }, "TV3 carrier", "TRACK-1", owner)
    }

    @Test fun fullWorkflowPersistsTermsAfterAckAndReopenAndReturnsAtHistoricalSkuPrice() = runBlocking<Unit> {
        repository.saveDealerTerms("TV3-DEALER", OutboundTradeTerms(netDays = 15, depositPercent = 25.0, depositMinimum = 50.0), owner)
        val code = repository.createDraft("TV3-DEALER", listOf(
            OutboundLineRequest("TV3-A", false, 2), OutboundLineRequest("TV3-B", false, 1)), "Integration multi SKU", staff)
        val terms = OutboundTradeTerms(netDays = 15, depositPercent = 25.0, depositMinimum = 50.0,
            packagingCost = 10.0, shippingCost = 20.0, feePayer = "DEALER", warranty = "Original warranty <TV3>")
        repository.saveOrderTerms(code, terms, owner)
        rejects { repository.approveOrder(code, owner) }
        assertEquals(0, db.serialDao().getAllSerials().count { it.status == "ALLOCATED" })
        repository.recordDeposit(code, 100.0, false, "CHUYEN_KHOAN", "DEPOSIT-1", accountant)
        val document = dispatch(code)
        assertEquals(430.0, document.totalAmount, 0.0)
        assertEquals("2026-12-28", document.dueDate)
        assertEquals(330.0, db.dealerDao().getDealerById("TV3-DEALER")!!.currentDebt, 0.0)
        assertEquals(3, db.serialDao().getAllSerials().count { it.status == "DISPATCHED" })
        db.outboundWorkflowDao().pendingEvents().forEach { db.outboundWorkflowDao().markSynced(it.eventId, "ACK") }
        db.close()
        db = open()
        repository = OutboundRepository(db, clock("2026-12-13"))
        assertEquals(terms, repository.dispatchDocument(code).terms)
        repository.recordReceiptVoucher("TV3-DEALER", 50.0, "TIEN_MAT", "PAY-1", "Partial", accountant)
        val product = db.productDao().getProductByCode("TV3-A")!!
        db.productDao().updateProduct(product.copy(wholesalePrice = 999.0))
        val returned = repository.receiveReturn("TV3-DEALER", "TV3-A1", "PERFECT", "Original reason", owner)
        assertEquals(180.0, db.dealerDao().getDealerById("TV3-DEALER")!!.currentDebt, 0.0)
        assertEquals(returned, repository.receiveReturn("TV3-DEALER", "TV3-A1", "PERFECT", "Original reason", owner))
        val history = repository.dealerHistory("TV3-DEALER")
        assertEquals(setOf("Thu cọc", "Thu nợ", "Trả hàng", "Xuất hàng"), history.entries.map { it.type }.toSet())
        assertEquals(100.0, history.entries.single { it.code == returned }.amount!!, 0.0)
        val debt = repository.loadState().debts.single { it.orderCode == code }
        assertEquals(180.0, debt.outstanding, 0.0)
    }

    @Test fun overdueDebtBlocksNewApprovalUntilReceiptSettlesIt() = runBlocking<Unit> {
        repository = OutboundRepository(db, clock("2026-11-01"))
        repository.saveDealerTerms("TV3-DEALER", OutboundTradeTerms(netDays = 15), owner)
        val old = draftA()
        dispatch(old)
        repository = OutboundRepository(db, clock("2026-12-13"))
        val fresh = draftA()
        rejects { repository.approveOrder(fresh, owner) }
        val debt = repository.loadState().debts.single { it.orderCode == old }
        assertEquals(27L, debt.overdueDays(java.time.LocalDate.of(2026, 12, 13)))
        repository.recordReceiptVoucher("TV3-DEALER", 100.0, "CHUYEN_KHOAN", "CLEAR-OVERDUE", "", accountant)
        repository.approveOrder(fresh, owner)
        assertEquals("RESERVED", db.outboundOrderDao().getOrderByCode(fresh)!!.status)
    }

    @Test fun refundCancelsReservationAndDuplicateReceiptCannotDebitTwice() = runBlocking<Unit> {
        val code = draftA()
        repository.recordDeposit(code, 100.0, false, "TIEN_MAT", "DEPOSIT-2", accountant)
        rejects { repository.recordDeposit(code, 100.0, false, "TIEN_MAT", "DEPOSIT-2", accountant) }
        repository.approveOrder(code, owner)
        rejects { repository.cancelOrder(code, "Cancel with deposit", owner) }
        repository.recordDeposit(code, 100.0, true, "TIEN_MAT", "REFUND-2", accountant)
        assertEquals("CANCELLED", db.outboundOrderDao().getOrderByCode(code)!!.status)
        assertTrue(db.serialDao().getAllSerials().all { it.status == "IN_STOCK" && it.allocatedOrderCode == null })
        assertEquals(0.0, db.dealerReceiptDao().getReceiptsByDealer("TV3-DEALER").sumOf { it.amount }, 0.0)
        assertEquals(setOf("Thu cọc", "Hoàn cọc"), repository.dealerHistory("TV3-DEALER").entries.map { it.type }.toSet())
    }

    @Test fun failedDispatchRollsBackDocumentStockDebtAndOutboxTogether() = runBlocking<Unit> {
        val code = draftA()
        repository.approveOrder(code, owner)
        repository.startPacking(code, staff)
        val sn = repository.pickingList(code).single().serialNumber
        repository.recordScan(code, sn, staff)
        val entity = db.serialDao().getSerialByNumber(sn)!!
        db.serialDao().update(entity.copy(status = "DEFECTIVE"))
        val before = db.outboundWorkflowDao().pendingCount()
        rejects { repository.completeDispatch(code, listOf(sn), "C", "T", owner) }
        assertNull(db.outboundWorkflowDao().dispatchForOrder(code))
        assertEquals("PACKING", db.outboundOrderDao().getOrderByCode(code)!!.status)
        assertEquals(0.0, db.dealerDao().getDealerById("TV3-DEALER")!!.currentDebt, 0.0)
        assertEquals(before, db.outboundWorkflowDao().pendingCount())
    }

    @Test fun policyPermissionsAndFrozenContractsSurviveDealerPolicyChanges() = runBlocking<Unit> {
        val original = OutboundTradeTerms(netDays = 15, depositPercent = 20.0)
        repository.saveDealerTerms("TV3-DEALER", original, owner)
        val code = draftA()
        repository.saveDealerTerms("TV3-DEALER", OutboundTradeTerms(netDays = 45, depositPercent = 100.0), owner)
        rejects { repository.saveOrderTerms(code, original.copy(netDays = 30), staff) }
        rejects { repository.saveDealerTerms("TV3-DEALER", original, staff) }
        repository.saveOrderTerms(code, original.copy(shippingCost = 10.0, feePayer = "WAREHOUSE"), staff)
        assertEquals(100.0, db.outboundOrderDao().getOrderByCode(code)!!.totalAmount, 0.0)
        assertEquals(15, repository.loadState().orderTerms.getValue(code).netDays)
    }

    @Test fun returningPaidOrderDoesNotReduceDebtOfAnotherOrder() = runBlocking<Unit> {
        val first = draftA(); dispatch(first)
        repository.recordReceiptVoucher("TV3-DEALER", 100.0, "TIEN_MAT", "SETTLED-FIRST", "", accountant)
        val second = draftA(); dispatch(second)
        repository.receiveReturn("TV3-DEALER", "TV3-A1", "PERFECT", "Paid invoice return", owner)
        assertEquals(100.0, db.dealerDao().getDealerById("TV3-DEALER")!!.currentDebt, 0.0)
        assertEquals(100.0, repository.loadState().debts.single { it.orderCode == second }.outstanding, 0.0)
    }

    @Test fun roomInvalidationEmitsWhenAnotherModuleChangesSerialStock() = runBlocking<Unit> {
        val events = Channel<Unit>(Channel.UNLIMITED)
        val watcher = launch { repository.observeChanges().collect { events.send(Unit) } }
        try {
            withTimeout(10000) { events.receive() }
            val serial = db.serialDao().getSerialByNumber("TV3-A1")!!
            db.serialDao().update(serial.copy(status = "DISPLAY"))
            withTimeout(10000) { events.receive() }
            assertEquals("DISPLAY", db.serialDao().getSerialByNumber("TV3-A1")!!.status)
        } finally { watcher.cancelAndJoin(); events.close() }
    }

    @Test fun reportRolesSeparateCreditApprovalFromPhysicalDispatchAndReturnApproval() = runBlocking<Unit> {
        val manager = OutboundActor("Report warehouse manager", "WAREHOUSE_MANAGER")
        val dealer = db.dealerDao().getDealerById("TV3-DEALER")!!
        repository.saveDealer(dealer.copy(phone = "0911111111"), accountant)
        rejects { repository.saveDealer(dealer, manager) }
        rejects { repository.createDraft("TV3-DEALER", listOf(OutboundLineRequest("TV3-A", false, 1)), "Not allowed", accountant) }
        val code = draftA()
        rejects { repository.approveOrder(code, manager) }
        repository.approveOrder(code, accountant)
        repository.startPacking(code, staff)
        val number = repository.pickingList(code).single().serialNumber
        repository.recordScan(code, number, staff)
        rejects { repository.completeDispatch(code, listOf(number), "", "", accountant) }
        repository.completeDispatch(code, listOf(number), "", "", staff)
        rejects { repository.receiveReturn("TV3-DEALER", number, "PERFECT", "Report roles", manager) }
        repository.receiveReturn("TV3-DEALER", number, "PERFECT", "Report roles", accountant)
    }

    @Test fun lockedBinBlocksApprovalScanAndDispatchUntilExplicitlyUnlocked() = runBlocking<Unit> {
        val code = draftA()
        repository.setBinLock("K1", true, "AUDIT-1", owner)
        assertTrue(repository.loadState().approvalIssues.getValue(code).contains("khóa"))
        rejects { repository.approveOrder(code, accountant) }
        repository.setBinLock("K1", false, "AUDIT-1 done", owner)
        repository.approveOrder(code, accountant)
        repository.startPacking(code, staff)
        val sn = repository.pickingList(code).single().serialNumber
        repository.setBinLock("K1", true, "AUDIT-2", owner)
        rejects { repository.recordScan(code, sn, staff) }
        repository.setBinLock("K1", false, "AUDIT-2 done", owner)
        repository.recordScan(code, sn, staff)
        repository.setBinLock("K1", true, "AUDIT-3", owner)
        rejects { repository.completeDispatch(code, listOf(sn), "", "", staff) }
        assertNull(db.outboundWorkflowDao().dispatchForOrder(code))
        repository.setBinLock("K1", false, "AUDIT-3 done", owner)
        repository.completeDispatch(code, listOf(sn), "", "", staff)
    }

    @Test fun dispatchRechecksCreditAfterLimitChangesWithoutChangingStockOnFailure() = runBlocking<Unit> {
        val code = draftA()
        repository.approveOrder(code, accountant)
        val sn = repository.pickingList(code).single().serialNumber
        repository.recordScan(code, sn, staff)
        val dealer = db.dealerDao().getDealerById("TV3-DEALER")!!
        repository.saveDealer(dealer.copy(creditLimit = 50.0), accountant)
        rejects { repository.completeDispatch(code, listOf(sn), "", "", staff) }
        assertNull(db.outboundWorkflowDao().dispatchForOrder(code))
        assertEquals("ALLOCATED", db.serialDao().getSerialByNumber(sn)!!.status)
        assertEquals(0.0, db.dealerDao().getDealerById("TV3-DEALER")!!.currentDebt, 0.0)
        repository.saveDealer(dealer.copy(creditLimit = 10000.0), accountant)
        repository.completeDispatch(code, listOf(sn), "", "", staff)
    }

    @Test fun excessReturnValueRemainsPayableAndRefundCannotBeDuplicatedOrExceedBalance() = runBlocking<Unit> {
        val code = draftA(); dispatch(code)
        repository.recordReceiptVoucher("TV3-DEALER", 100.0, "TIEN_MAT", "PAID-FOR-RETURN", "", accountant)
        val returned = repository.receiveReturn("TV3-DEALER", "TV3-A1", "PERFECT", "Paid goods", accountant)
        val before = repository.dealerHistory("TV3-DEALER").entries.single { it.code == returned }
        assertEquals(0.0, before.amount!!, 0.0)
        assertEquals(100.0, before.refundRemaining, 0.0)
        repository.refundReturn("TV3-DEALER", returned, 40.0, "TIEN_MAT", "REFUND-R1", accountant)
        assertEquals(60.0, repository.dealerHistory("TV3-DEALER").entries.single { it.code == returned }.refundRemaining, 0.0)
        rejects { repository.refundReturn("TV3-DEALER", returned, 40.0, "TIEN_MAT", "REFUND-R1", accountant) }
        rejects { repository.refundReturn("TV3-DEALER", returned, 61.0, "TIEN_MAT", "REFUND-R2", accountant) }
        rejects { repository.refundReturn("TV3-DEALER", returned, 60.0, "TIEN_MAT", "REFUND-R2", staff) }
        repository.refundReturn("TV3-DEALER", returned, 60.0, "CHUYEN_KHOAN", "REFUND-R2", accountant)
        assertEquals(0.0, repository.dealerHistory("TV3-DEALER").entries.single { it.code == returned }.refundRemaining, 0.0)
        assertEquals(0.0, db.dealerDao().getDealerById("TV3-DEALER")!!.currentDebt, 0.0)
        assertEquals(-100.0, db.dealerReceiptDao().getReceiptsByDealer("TV3-DEALER").filter { it.receiptId.startsWith("HR-") }.sumOf { it.amount }, 0.0)
    }

    @Test fun receiptProposalDoesNotChangeMoneyAndApprovalIsIdempotentAndRoleProtected() = runBlocking<Unit> {
        val dealer = db.dealerDao().getDealerById("TV3-DEALER")!!
        db.dealerDao().update(dealer.copy(currentDebt = 100.0))
        val code = repository.createReceiptDraft(dealer.dealerId, 40.0, "CHUYEN_KHOAN", "PROPOSAL-1", "Bank evidence", staff)
        assertEquals(0, db.dealerReceiptDao().getReceiptsByDealer(dealer.dealerId).size)
        assertEquals(100.0, db.dealerDao().getDealerById(dealer.dealerId)!!.currentDebt, 0.0)
        rejects { repository.approveReceiptDraft(code, staff) }
        rejects { repository.approveReceiptDraft(code, OutboundActor("Manager", "WAREHOUSE_MANAGER")) }
        val results = listOf(1, 2).map { async(Dispatchers.IO) { repository.approveReceiptDraft(code, accountant) } }.awaitAll()
        assertEquals(1, results.distinct().size)
        assertEquals(1, db.dealerReceiptDao().getReceiptsByDealer(dealer.dealerId).size)
        assertEquals(60.0, db.dealerDao().getDealerById(dealer.dealerId)!!.currentDebt, 0.0)
        assertEquals("APPROVED", repository.dealerHistory(dealer.dealerId).entries.single { it.code == code }.receiptDraft!!.status)
    }

    @Test fun rejectedAndStaleReceiptProposalsCannotPostUnexpectedDebt() = runBlocking<Unit> {
        val dealer = db.dealerDao().getDealerById("TV3-DEALER")!!
        db.dealerDao().update(dealer.copy(currentDebt = 100.0))
        val code = repository.createReceiptDraft(dealer.dealerId, 80.0, "TIEN_MAT", "DRAFT-STALE", "", staff)
        rejects { repository.createReceiptDraft(dealer.dealerId, 10.0, "TIEN_MAT", " draft-stale ", "", staff) }
        repository.recordReceiptVoucher(dealer.dealerId, 30.0, "TIEN_MAT", "OTHER-RECEIPT", "", accountant)
        rejects { repository.approveReceiptDraft(code, accountant) }
        assertEquals("DRAFT", repository.dealerHistory(dealer.dealerId).entries.single { it.code == code }.receiptDraft!!.status)
        rejects { repository.rejectReceiptDraft(code, "No evidence", staff) }
        repository.rejectReceiptDraft(code, "Amount no longer matches debt", accountant)
        rejects { repository.approveReceiptDraft(code, accountant) }
        assertEquals(70.0, db.dealerDao().getDealerById(dealer.dealerId)!!.currentDebt, 0.0)
        assertEquals(1, db.dealerReceiptDao().getReceiptsByDealer(dealer.dealerId).size)
    }

    @Test fun concurrentDepositsShareOneGlobalCaseInsensitiveReferenceCheck() = runBlocking<Unit> {
        val first = draftA(); val second = draftA()
        val results = listOf(first to "ONE-UNC", second to " one-unc ").map { (code, reference) ->
            async(Dispatchers.IO) { runCatching { repository.recordDeposit(code, 50.0, false, "CHUYEN_KHOAN", reference, accountant) }.isSuccess }
        }.awaitAll()
        assertEquals(1, results.count { it })
        assertEquals(50.0, db.dealerReceiptDao().getAllReceipts().sumOf { it.amount }, 0.0)
    }

    @Test fun cancellationReleasesDefectiveOwnershipWithoutChangingQualityOrOtherOrders() = runBlocking<Unit> {
        val code = draftA(); repository.approveOrder(code, accountant)
        val sn = repository.pickingList(code).single().serialNumber
        val serial = db.serialDao().getSerialByNumber(sn)!!
        db.serialDao().update(serial.copy(status = "DEFECTIVE"))
        repository.cancelOrder(code, "Failed QC", staff)
        assertEquals("DEFECTIVE", db.serialDao().getSerialByNumber(sn)!!.status)
        assertNull(db.serialDao().getSerialByNumber(sn)!!.allocatedOrderCode)
        val next = draftA()
        repository.recordDeposit(next, 100.0, false, "TIEN_MAT", "OWNER-GUARD", accountant)
        repository.approveOrder(next, accountant)
        val nextSn = repository.pickingList(next).single().serialNumber
        val entity = db.serialDao().getSerialByNumber(nextSn)!!
        db.serialDao().update(entity.copy(allocatedOrderCode = "ANOTHER-ORDER"))
        rejects { repository.recordDeposit(next, 100.0, true, "TIEN_MAT", "GUARDED-REFUND", accountant) }
        assertEquals("ANOTHER-ORDER", db.serialDao().getSerialByNumber(nextSn)!!.allocatedOrderCode)
        assertEquals(100.0, db.outboundOrderDao().getOrderByCode(next)!!.depositAmount, 0.0)
    }
}

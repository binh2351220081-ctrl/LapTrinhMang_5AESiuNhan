package com.example.chronovaultwms.outbound

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.chronovaultwms.core.database.*
import com.example.chronovaultwms.dashboard.data.RoomDashboardRepository
import com.example.chronovaultwms.dashboard.model.DateRange
import com.example.chronovaultwms.dashboard.model.ReportType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class OutboundRepositoryInstrumentedTest {
    private lateinit var db: ChronoVaultDatabase
    private lateinit var repository: OutboundRepository
    private val operator = OutboundActor("Tô Đức Thảo", "OPERATIONS_STAFF")
    private val manager = OutboundActor("Võ Công Tâm", "WAREHOUSE_MANAGER")
    private val accountant = OutboundActor("Trần Công Tú", "ACCOUNTANT")
    private val owner = OutboundActor("Chủ kho", "STORE_OWNER")

    private var syncTriggers = 0

    @Before fun setup() = runBlocking {
        syncTriggers = 0
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, ChronoVaultDatabase::class.java).build()
        repository = OutboundRepository(db) { syncTriggers++ }
        // Distinct wholesalePrice (200.0), discount (25% -> 150.0 net), and supplier unitCost (120.0).
        db.productDao().insert(ProductEntity("SKU-A", "Đồng hồ A", "Test", "Test", 200.0, 0.0, 5, "40", "Đen", "Cơ", "10ATM", conversionRate = 2))
        db.dealerDao().insert(DealerEntity("UNIT-A", "Đơn vị A", "VIP", 0.25, 1000.0, 0.0, "0900000000", "Kho nhận A", "MST-A"))
        db.dealerDao().insert(DealerEntity("UNIT-B", "Đơn vị B", "NORMAL", 0.0, 1000.0, 0.0, "0900000001", "Kho nhận B", "MST-B"))
        (1..5).forEach { number ->
            db.serialDao().insert(SerialEntity("A-$number", "SKU-A", "IN_STOCK", "K1-A0$number", "0$number/01/2026 08:00", 120.0, "Đơn vị giao"))
        }
    }

    @After fun teardown() { db.close() }

    private suspend fun draft(quantity: Int) = repository.createDraft("UNIT-A", listOf(OutboundLineRequest("SKU-A", false, quantity)), "Xuất điều phối", operator)

    @Test fun reservationCancelDispatchReturnPreserveTheStockLedger() = runBlocking {
        val cancelled = draft(2)
        repository.approveOrder(cancelled, accountant)
        assertEquals(2, db.serialDao().getAllSerials().count { it.status == "ALLOCATED" })
        assertEquals(5, db.serialDao().newPhysicalCount("SKU-A"))
        repository.cancelOrder(cancelled, "Đơn vị nhận đổi lịch", operator)
        assertEquals(5, db.serialDao().getAllSerials().count { it.status == "IN_STOCK" })

        val code = draft(2)
        repository.approveOrder(code, accountant)
        repository.startPacking(code, operator)
        val numbers = repository.pickingList(code).map { it.serialNumber }
        assertEquals(listOf("A-1", "A-2"), numbers)
        numbers.forEach { repository.recordScan(code, it, operator) }
        assertEquals(numbers, repository.scannedSerials(code))
        val document = repository.completeDispatch(code, numbers, "Xe kho", "VD-001", manager)
        val repeated = repository.completeDispatch(code, numbers, "Xe kho", "VD-001", manager)
        assertEquals(document.code, repeated.code)
        assertEquals(3, db.serialDao().newPhysicalCount("SKU-A"))
        assertEquals(2, db.outboundWorkflowDao().allMovements().size)
        // 2 * 200.0 * (1 - 0.25) = 300.0 net billed valuation (not 2 * 120.0 supplier cost)
        assertEquals(300.0, db.dealerDao().getDealerById("UNIT-A")!!.currentDebt, 0.01)
        assertTrue(syncTriggers > 0)

        val returnCode = repository.receiveReturn("UNIT-A", numbers.first(), "HANG_MOI", "Nguyên seal, xác nhận nhập lại", accountant)
        assertEquals(returnCode, repository.receiveReturn("UNIT-A", numbers.first(), "HANG_MOI", "Nguyên seal, xác nhận nhập lại", accountant))
        // Returning 1 unit restores 150.0 (billed net valuation), leaving 150.0 debt
        assertEquals(150.0, db.dealerDao().getDealerById("UNIT-A")!!.currentDebt, 0.01)
        assertEquals(4, db.serialDao().newPhysicalCount("SKU-A"))
        assertEquals(3, db.outboundWorkflowDao().allMovements().size)
        assertTrue(db.outboundWorkflowDao().pendingCount() > 0)
        val reports = RoomDashboardRepository(db)
        val range = DateRange(LocalDate.of(2000, 1, 1), LocalDate.of(2100, 1, 1))
        val outboundReport = reports.loadReport(ReportType.OUTBOUND, range)
        assertEquals(document.code, outboundReport.rows.single().values[0])
        assertEquals("2", outboundReport.rows.single().values[4])
        val returnsReport = reports.loadReport(ReportType.RETURNS_QUALITY, range)
        assertEquals(returnCode, returnsReport.rows.single().values[0])
        assertEquals(document.code, returnsReport.rows.single().values[1])
        val ledger = reports.loadReport(ReportType.CASHFLOW, range)
        assertEquals(3, ledger.rows.size)
        assertEquals(-1, ledger.rows.sumOf { it.values[5].toInt() })
    }

    @Test fun competingApprovalsCannotAllocateTheSameSerial() = runBlocking {
        val one = draft(3)
        val two = draft(3)
        val results = listOf(one, two).map { code -> async(Dispatchers.IO) { runCatching { repository.approveOrder(code, accountant) }.isSuccess } }.awaitAll()
        assertEquals(1, results.count { it })
        assertEquals(3, db.serialDao().getAllSerials().count { it.status == "ALLOCATED" })
        assertEquals(2, db.serialDao().getAllSerials().count { it.status == "IN_STOCK" })
    }

    @Test fun multiSkuOrderReservesAndDispatchesEveryLine() = runBlocking {
        db.productDao().insert(ProductEntity("SKU-B", "Đồng hồ B", "Test", "Test", 200.0, 0.0, 2, "40", "Trắng", "Cơ", "10ATM"))
        (1..2).forEach { db.serialDao().insert(SerialEntity("B-$it", "SKU-B", "IN_STOCK", "K2-B0$it", "01/01/2026", 200.0, "Đơn vị giao")) }
        val code = repository.createDraft("UNIT-A", listOf(OutboundLineRequest("SKU-A", true, 1), OutboundLineRequest("SKU-B", false, 1)), "Hai SKU", operator)
        repository.approveOrder(code, accountant)
        val picks = repository.pickingList(code)
        assertEquals(3, picks.size)
        picks.forEach { repository.recordScan(code, it.serialNumber, operator) }
        val document = repository.completeDispatch(code, picks.map { it.serialNumber }, "Xe kho", "VD-MULTI", manager)
        assertEquals(2, document.lines.size)
        assertEquals(3, document.serials.size)
        assertEquals(3, db.serialDao().newPhysicalCount("SKU-A"))
        assertEquals(1, db.serialDao().newPhysicalCount("SKU-B"))
    }

    @Test fun rolesScansAndDealerIdentityAreCheckedAtCommit() = runBlocking {
        val code = draft(2)
        assertTrue(runCatching { repository.approveOrder(code, operator) }.isFailure)
        repository.approveOrder(code, accountant)
        val numbers = repository.pickingList(code).map { it.serialNumber }
        assertTrue(runCatching { repository.completeDispatch(code, numbers, "", "", manager) }.isFailure)
        repository.recordScan(code, numbers.first(), operator)
        assertTrue(runCatching { repository.recordScan(code, numbers.first(), operator) }.isFailure)
        repository.recordScan(code, numbers.last(), operator)
        assertTrue(runCatching { repository.completeDispatch(code, numbers, "", "", accountant) }.isFailure)
        repository.completeDispatch(code, numbers, "", "", manager)
        assertTrue(runCatching { repository.receiveReturn("UNIT-B", numbers.first(), "HANG_MOI", "Sai đơn vị", accountant) }.isFailure)
        assertEquals("DISPATCHED", db.serialDao().getSerialByNumber(numbers.first())!!.status)
    }

    @Test fun aSerialChangedAfterScanningRollsBackTheWholeDispatch() = runBlocking {
        val code = draft(2)
        repository.approveOrder(code, accountant)
        val numbers = repository.pickingList(code).map { it.serialNumber }
        numbers.forEach { repository.recordScan(code, it, operator) }
        val damaged = db.serialDao().getSerialByNumber(numbers.last())!!
        db.serialDao().update(damaged.copy(status = "DEFECTIVE"))
        assertTrue(runCatching { repository.completeDispatch(code, numbers, "", "", manager) }.isFailure)
        assertEquals("ALLOCATED", db.serialDao().getSerialByNumber(numbers.first())!!.status)
        assertNull(db.outboundWorkflowDao().dispatchForOrder(code))
        assertTrue(db.outboundWorkflowDao().allMovements().isEmpty())
    }

    @Test fun destructionRequiresOwnerAndCreatesARealDocument() = runBlocking {
        val defective = SerialEntity("ERR-1", "SKU-A", "DEFECTIVE", "Kho Lỗi C-01", "01/01/2026", 100.0, "Đơn vị giao")
        db.serialDao().insert(defective)
        assertTrue(runCatching { repository.recordOtherDispatch("ERR-1", "TIEU_HUY", "Biên bản BB-01", manager) }.isFailure)
        assertEquals("DEFECTIVE", db.serialDao().getSerialByNumber("ERR-1")!!.status)
        val code = repository.recordOtherDispatch("ERR-1", "TIEU_HUY", "Biên bản BB-01", owner)
        assertEquals(code, repository.recordOtherDispatch("ERR-1", "TIEU_HUY", "Biên bản BB-01", owner))
        assertEquals("LIQUIDATED", db.serialDao().getSerialByNumber("ERR-1")!!.status)
        assertEquals(1, db.outboundWorkflowDao().allOtherDispatches().size)
        assertEquals(-1, db.outboundWorkflowDao().allMovements().single().changeQuantity)
    }

    @Test fun approveOrderEnforcesCreditLimitAcrossCommittedOrders() = runBlocking {
        db.dealerDao().update(db.dealerDao().getDealerById("UNIT-A")!!.copy(creditLimit = 300.0, currentDebt = 100.0))
        val withinLimit = draft(1) // 150.0 -> 250.0 <= 300.0
        repository.approveOrder(withinLimit, accountant)
        val overLimit = draft(1) // +150.0 -> 400.0 > 300.0
        assertTrue(runCatching { repository.approveOrder(overLimit, accountant) }.isFailure)
        assertEquals("DRAFT", db.outboundOrderDao().getOrderByCode(overLimit)!!.status)
    }

    @Test fun zeroCreditLimitBlocksUncollateralizedApproveAndReceiptRequiresFinanceRole() = runBlocking {
        repository.saveDealer(
            DealerEntity("UNIT-NEW", "Đơn vị mới", "BRONZE", 0.0, 0.0, 0.0, "0901112222", "Địa chỉ mới", "MST-NEW"),
            operator
        )
        val zeroLimitOrder = repository.createDraft("UNIT-NEW", listOf(OutboundLineRequest("SKU-A", false, 1)), "Thử hạn mức 0", operator)
        assertTrue(runCatching { repository.approveOrder(zeroLimitOrder, accountant) }.isFailure)

        db.dealerDao().update(db.dealerDao().getDealerById("UNIT-A")!!.copy(currentDebt = 150.0))
        assertTrue(runCatching { repository.recordReceiptVoucher("UNIT-A", 50.0, "TIEN_MAT", "PT-1", "Thủ kho không được thu", manager) }.isFailure)
        val receiptId = repository.recordReceiptVoucher("UNIT-A", 50.0, "CHUYEN_KHOAN", "UNC-01", "Kế toán thu nợ", accountant)
        assertTrue(receiptId.startsWith("PT-"))
        assertEquals(100.0, db.dealerDao().getDealerById("UNIT-A")!!.currentDebt, 0.01)
    }

    @Test fun multiUnitReturnWithDepositNeverOverDeductsAndDaoQuarantineWorks() = runBlocking {
        db.dealerDao().update(db.dealerDao().getDealerById("UNIT-A")!!.copy(currentDebt = 0.0, creditLimit = 1000.0))
        val code = draft(2)
        val existing = db.outboundOrderDao().getOrderByCode(code)!!
        db.outboundOrderDao().update(existing.copy(depositAmount = 100.0)) // Net 300 - 100 deposit = 200 remainingDebt
        repository.approveOrder(code, accountant)
        val numbers = repository.pickingList(code).map { it.serialNumber }
        numbers.forEach { repository.recordScan(code, it, operator) }
        repository.completeDispatch(code, numbers, "Xe kho", "VD-DEP", manager)
        assertEquals(200.0, db.dealerDao().getDealerById("UNIT-A")!!.currentDebt, 0.01)

        // Return 1st watch: 150.0 credited (50.0 left on order)
        repository.receiveReturn("UNIT-A", numbers[0], "HANG_MOI", "Hoàn 1 chiếc", accountant)
        assertEquals(50.0, db.dealerDao().getDealerById("UNIT-A")!!.currentDebt, 0.01)
        // Return 2nd watch: capped at remaining 50.0 (total 200.0, never erodes deposit)
        repository.receiveReturn("UNIT-A", numbers[1], "HANG_MOI", "Hoàn chiếc 2", accountant)
        assertEquals(0.0, db.dealerDao().getDealerById("UNIT-A")!!.currentDebt, 0.01)

        val dao = db.outboundWorkflowDao()
        val firstPending = dao.pendingEvents().first().eventId
        dao.markDeadLetter(firstPending, "Bad JSON")
        assertTrue(dao.quarantinedCount() >= 1)
        assertFalse(dao.retryablePendingEvents().any { it.eventId == firstPending })
        dao.resetQuarantinedEvents()
        assertEquals(0, dao.quarantinedCount())
        assertTrue(dao.retryablePendingEvents().any { it.eventId == firstPending })
        dao.markSynced(firstPending, "2026-12-13T00:00:00Z")
        assertFalse(dao.pendingEvents().any { it.eventId == firstPending })
    }
}

package com.example.chronovaultwms.outbound

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.chronovaultwms.core.database.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Regression cases from the audit: money references and damaged reservations. */
@RunWith(AndroidJUnit4::class)
class OutboundFinanceAuditRegressionTest {
    private lateinit var db: ChronoVaultDatabase
    private lateinit var repository: OutboundRepository
    private val staff = OutboundActor("Audit staff", "OPERATIONS_STAFF")
    private val finance = OutboundActor("Audit accountant", "ACCOUNTANT")

    @Before fun setup() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, ChronoVaultDatabase::class.java).build()
        repository = OutboundRepository(db)
        db.productDao().insertAll(listOf(DatabaseSeeder.sampleProducts.first().copy(
            productCode = "AUDIT-SKU", wholesalePrice = 100.0, retailPrice = 100.0,
            stockQuantity = 2, conversionRate = 1, minDispatchQuantity = 1)))
        db.serialDao().insertAll((1..2).map { SerialEntity("AUDIT-$it", "AUDIT-SKU", "IN_STOCK", "K1", "2026-12-01", 50.0, "NCC") })
        db.dealerDao().insert(DealerEntity("AUDIT-DEALER", "Audit dealer", "BRONZE", 0.0, 1000.0, 100.0, "0900000000", "Address", "TAX"))
    }

    @After fun teardown() { db.close() }
    private suspend fun draft() = repository.createDraft("AUDIT-DEALER", listOf(OutboundLineRequest("AUDIT-SKU", false, 1)), "Audit", staff)

    @Test fun bankReferenceCannotFundTwoDifferentOrders() = runBlocking<Unit> {
        val first = draft(); val second = draft()
        repository.recordDeposit(first, 50.0, false, "CHUYEN_KHOAN", "ONE-BANK-TRANSFER", finance)
        val accepted = runCatching { repository.recordDeposit(second, 50.0, false, "CHUYEN_KHOAN", "ONE-BANK-TRANSFER", finance) }.isSuccess
        val receipts = db.dealerReceiptDao().getReceiptsByDealer("AUDIT-DEALER")
        assertFalse("Same bank reference accepted for two orders: rows=${receipts.size}, cash=${receipts.sumOf { it.amount }}", accepted)
    }

    @Test fun bankReferenceAlreadyUsedForDebtCannotAlsoFundDeposit() = runBlocking<Unit> {
        repository.recordReceiptVoucher("AUDIT-DEALER", 50.0, "CHUYEN_KHOAN", "ONE-BANK-TRANSFER", "Audit", finance)
        val code = draft()
        val accepted = runCatching { repository.recordDeposit(code, 50.0, false, "CHUYEN_KHOAN", "ONE-BANK-TRANSFER", finance) }.isSuccess
        val receipts = db.dealerReceiptDao().getReceiptsByDealer("AUDIT-DEALER")
        assertFalse("Bank transfer counted as debt receipt and deposit: rows=${receipts.size}, cash=${receipts.sumOf { it.amount }}", accepted)
    }

    @Test fun qualityChangeMustNotTrapRefundAndCancellation() = runBlocking<Unit> {
        val code = draft()
        repository.recordDeposit(code, 100.0, false, "CHUYEN_KHOAN", "DEPOSIT-QUALITY", finance)
        repository.approveOrder(code, finance)
        val number = repository.pickingList(code).single().serialNumber
        val serial = db.serialDao().getSerialByNumber(number)!!
        // This is the same quality mutation TV4's DAO performs; allocation ownership remains.
        db.serialDao().update(serial.copy(status = "DEFECTIVE"))
        val refund = runCatching { repository.recordDeposit(code, 100.0, true, "CHUYEN_KHOAN", "REFUND-QUALITY", finance) }
        val cancel = runCatching { repository.cancelOrder(code, "Damaged reserved goods", staff) }
        assertTrue("Refund blocked: ${refund.exceptionOrNull()?.message}; cancellation blocked: ${cancel.exceptionOrNull()?.message}", refund.isSuccess)
        assertEquals("CANCELLED", db.outboundOrderDao().getOrderByCode(code)!!.status)
        assertEquals("DEFECTIVE", db.serialDao().getSerialByNumber(number)!!.status)
    }
}

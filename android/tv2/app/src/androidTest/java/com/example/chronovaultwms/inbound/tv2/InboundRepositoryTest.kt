package com.example.chronovaultwms.inbound.tv2

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.chronovaultwms.core.database.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InboundRepositoryTest {
    private lateinit var db: ChronoVaultDatabase
    private lateinit var repo: InboundRepository
    private val ops=DatabaseSeeder.sampleUsers.first { it.username=="quan_inbound" }
    private val accountant=DatabaseSeeder.sampleUsers.first { it.role=="ACCOUNTANT" }
    private val manager=DatabaseSeeder.sampleUsers.first { it.role=="WAREHOUSE_MANAGER" }
    private val owner=DatabaseSeeder.sampleUsers.first { it.role=="STORE_OWNER" }
    private val sku=DatabaseSeeder.sampleProducts.first().productCode
    private fun supplier(id: String="NCC-TEST")=Supplier(id,"Supplier "+id,"TAX-"+id,"Contact","+84901234567",
        "test@example.com","Address","Bank","0123456789","Supplier "+id)
    @Before fun prepare()=runBlocking {
        db=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),ChronoVaultDatabase::class.java).build()
        db.userDao().insertAll(DatabaseSeeder.sampleUsers)
        db.productDao().insert(DatabaseSeeder.sampleProducts.first().copy(stockQuantity=0))
        repo=InboundRepository(db);repo.initialize();repo.saveSupplier(accountant,supplier())
    }
    @After fun finish() { db.close() }
    private fun draft(id: String="PN-T",serials: List<String> = listOf("TEST-A","TEST-B")) =
        Receipt(id,"NCC-TEST","INV-"+id,"01/12/2026","",101,0,0,0,0,0,0,
            listOf(InboundLine(sku,"Watch",0,serials.size,10,10000,"K1-A01",serials)))
    private suspend fun received(id: String="PN-T",serials: List<String> = listOf("TEST-A","TEST-B")): Receipt {
        val r=repo.saveReceipt(ops,draft(id,serials))
        repo.checkReceipt(accountant,r.id);repo.approveReceipt(manager,r.id,true)
        return repo.receipts().first { it.id==id }
    }
    private suspend fun rejected(block: suspend ()->Unit) {
        var failed=false
        try { block() } catch(_: IllegalArgumentException) { failed=true }
        assertTrue("Expected rejection",failed)
    }
    @Test fun draftThenApprovalUpdatesStockDebtAndOutboxExactlyOnce()=runBlocking {
        val r=repo.saveReceipt(ops,draft())
        assertEquals(0,db.serialDao().countSerials());assertTrue(repo.balances().isEmpty())
        rejected { repo.approveReceipt(manager,r.id,true) }
        repo.checkReceipt(accountant,r.id);repo.approveReceipt(manager,r.id,true);repo.approveReceipt(manager,r.id,true)
        assertEquals(2,db.serialDao().countSerials())
        assertEquals(2,db.productDao().getProductByCode(sku)!!.stockQuantity)
        assertEquals(20000L,repo.balances()["NCC-TEST"])
        assertEquals(1,repo.ledger("NCC-TEST").size)
        val all=db.serialDao().getAllSerials()
        assertEquals(20101L,all.sumOf { kotlin.math.round(it.unitCost*100).toLong() })
        assertTrue(db.outboundWorkflowDao().pendingEvents().any { it.eventType=="INBOUND_RECEIVED" })
    }
    @Test fun permissionsSelfApprovalAndStaleEditingAreRejected()=runBlocking {
        rejected { repo.saveSupplier(ops,supplier("OTHER")) }
        val r=repo.saveReceipt(manager,draft())
        repo.checkReceipt(accountant,r.id)
        rejected { repo.approveReceipt(manager,r.id,true) }
        rejected { repo.saveReceipt(manager,r.copy(note="stale")) }
        rejected { repo.approveReceipt(ops,r.id,true) }
        assertEquals(0,db.serialDao().countSerials())
    }
    @Test fun concurrentReceiptsCannotOverwriteSameSerial()=runBlocking {
        val a=repo.saveReceipt(ops,draft("A",listOf("SAME")))
        val b=repo.saveReceipt(ops,draft("B",listOf("SAME")))
        repo.checkReceipt(accountant,a.id);repo.checkReceipt(accountant,b.id)
        val successes=coroutineScope {
            listOf(a,b).map { r -> async { runCatching { repo.approveReceipt(manager,r.id,true) }.isSuccess } }.map { it.await() }
        }
        assertEquals(1,successes.count { it })
        assertEquals(1,db.serialDao().countSerials());assertEquals(1,repo.ledger("NCC-TEST").size)
    }
    @Test fun duplicateTaxInvoiceAndSuspendedSupplierAreRejected()=runBlocking {
        rejected { repo.saveSupplier(accountant,supplier("OTHER").copy(tax=supplier().tax)) }
        val r=repo.saveReceipt(ops,draft())
        rejected { repo.saveReceipt(ops,draft("OTHER").copy(invoice=r.invoice)) }
        repo.toggleSupplier(owner,"NCC-TEST","Pause testing")
        rejected { repo.saveReceipt(ops,draft("NEXT")) }
        assertEquals(1,repo.receipts().size)
    }
    @Test fun paymentReferencesDebtLimitsAndRepeatedPostingAreChecked()=runBlocking {
        received()
        val p=repo.createPayment(accountant,"NCC-TEST",10000,"TRANSFER","BANK-001","Invoice settlement")
        rejected { repo.createPayment(accountant,"NCC-TEST",1000,"TRANSFER","BANK-001","Duplicate") }
        repo.postPayment(accountant,p.id);repo.postPayment(accountant,p.id)
        assertEquals(10000L,repo.balances()["NCC-TEST"])
        rejected { repo.createPayment(accountant,"NCC-TEST",10001,"CASH","CASH-1","Too much") }
        assertEquals(2,repo.ledger("NCC-TEST").size)
    }
    @Test fun returnsRequireOriginDefectiveStockAndOwnerAndAreIdempotent()=runBlocking {
        received()
        rejected { repo.createReturn(ops,"NCC-TEST",listOf("TEST-A"),"Defect","CN-1",5000) }
        val serial=db.serialDao().getSerialByNumber("TEST-A")!!
        db.serialDao().update(serial.copy(status="DEFECTIVE"))
        repo.saveSupplier(accountant,supplier("OTHER"))
        rejected { repo.createReturn(ops,"OTHER",listOf("TEST-A"),"Defect","CN-1",5000) }
        val r=repo.createReturn(ops,"NCC-TEST",listOf("TEST-A"),"Defect","CN-1",5000)
        rejected { repo.approveReturn(manager,r.id,true) }
        repo.approveReturn(owner,r.id,true);repo.approveReturn(owner,r.id,true)
        assertEquals("RETURNED_SUPPLIER",db.serialDao().getSerialByNumber("TEST-A")!!.status)
        assertEquals(1,db.productDao().getProductByCode(sku)!!.stockQuantity)
        assertEquals(15000L,repo.balances()["NCC-TEST"])
        assertEquals(2,repo.ledger("NCC-TEST").size)
    }
    @Test fun cancelDraftDoesNotAlterStockAndReleasesInvoice()=runBlocking {
        val r=repo.saveReceipt(ops,draft())
        repo.cancelReceipt(ops,r.id,"Wrong shipment")
        repo.saveReceipt(ops,draft("NEXT").copy(invoice=r.invoice))
        assertEquals(0,db.serialDao().countSerials());assertTrue(repo.balances().isEmpty())
    }

    @Test fun storageFailureRollsBackSerialStockDebtAndReceiptTogether()=runBlocking {
        val r=repo.saveReceipt(ops,draft())
        repo.checkReceipt(accountant,r.id)
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER fail_tv2_test BEFORE INSERT ON stock_movements BEGIN SELECT RAISE(ABORT,'Injected storage failure'); END")
        var failed=false
        try { repo.approveReceipt(manager,r.id,true) } catch(_: Exception) { failed=true }
        assertTrue(failed)
        assertEquals(0,db.serialDao().countSerials())
        assertEquals(0,db.productDao().getProductByCode(sku)!!.stockQuantity)
        assertTrue(repo.balances().isEmpty())
        assertEquals("DRAFT",repo.receipts().first().status)
        assertFalse(db.outboundWorkflowDao().pendingEvents().any { it.eventType=="INBOUND_RECEIVED" })
    }
}

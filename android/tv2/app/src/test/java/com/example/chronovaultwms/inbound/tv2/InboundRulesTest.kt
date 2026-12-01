package com.example.chronovaultwms.inbound.tv2

import org.junit.Assert.*
import org.junit.Test

class InboundRulesTest {
    private fun r(lines: List<InboundLine>,discount: Long=0,fees: Long=0,owed: Long=0,vat: Long=0)=
        Receipt("R","S","I","01/12/2026","",fees,0,0,0,discount,vat,owed,lines)
    private fun line(sku: String,price: Long,codes: List<String>)=InboundLine(sku,sku,0,codes.size,10,price,"K1",codes)
    @Test fun mixedBoxesAndLooseAreConverted() { assertEquals(23,InboundRules.quantity(2,10,3)) }
    @Test fun fractionalMoneyDoesNotUseBinaryFloatingPoint() { assertEquals(123456789012L,InboundRules.money("1234567890.12")) }
    @Test fun costPreservesEveryCentAcrossDifferentSkuAndDiscount() {
        val receipt=r(listOf(line("A",100,listOf("A1","A2")),line("B",333,listOf("B1"))),53,101,40,17)
        val totals=InboundRules.totals(receipt)
        val costs=InboundRules.costs(receipt)
        assertEquals(581L,costs.values.sum());assertEquals(537L,totals.payable);assertEquals(581L,totals.assets)
    }
    @Test fun logisticsPaidElsewhereDoesNotBecomeSupplierDebt() {
        val t=InboundRules.totals(r(listOf(line("A",20000000000L,listOf("X","Y"))),fees=4000000000L))
        assertEquals(40000000000L,t.payable);assertEquals(44000000000L,t.assets)
    }
    @Test(expected=IllegalArgumentException::class) fun duplicateSerialAcrossSkuIsRejected() {
        InboundRules.costs(r(listOf(line("A",100,listOf("S")),line("B",200,listOf("S")))))
    }
    @Test(expected=IllegalArgumentException::class) fun incompleteSerialListCannotBeCosted() {
        InboundRules.costs(r(listOf(line("A",100,listOf("A")).copy(loose=2))))
    }
    @Test(expected=IllegalArgumentException::class) fun supplierFeesCannotExceedRealFees() {
        InboundRules.totals(r(listOf(line("A",100,listOf("A"))),fees=10,owed=11))
    }
    @Test fun roleSeparationAndLargePaymentApprovalAreEnforced() {
        assertFalse(InboundRules.allowed("OPERATIONS_STAFF","RECEIVE"))
        assertFalse(InboundRules.allowed("SYSTEM_ADMIN","PAYMENT"))
        assertTrue(InboundRules.allowed("WAREHOUSE_MANAGER","RECEIVE"))
        assertFalse(InboundRules.paymentApproval("ACCOUNTANT",InboundRules.OWNER_APPROVAL_LIMIT+1))
        assertTrue(InboundRules.paymentApproval("STORE_OWNER",InboundRules.OWNER_APPROVAL_LIMIT+1))
    }
    @Test(expected=ArithmeticException::class) fun quantityOverflowDoesNotSilentlyWrap() {
        InboundRules.quantity(Int.MAX_VALUE,10,0)
    }
}

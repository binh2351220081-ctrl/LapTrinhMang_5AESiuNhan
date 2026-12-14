package com.example.chronovaultwms.outbound

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class OutboundTradeTermsTest {
    private fun rejects(block: () -> Unit) {
        try { block(); fail("Expected invalid contract to be rejected") } catch (_: IllegalArgumentException) { }
    }

    @Test fun requiredDepositUsesHigherContractMinimumAndCapsAtGoodsValue() {
        val policy = OutboundTradeTerms(depositPercent = 30.0, depositMinimum = 100.0)
        assertEquals(300.0, policy.requiredDeposit(1000.0), 0.0)
        assertEquals(100.0, policy.requiredDeposit(200.0), 0.0)
        assertEquals(50.0, policy.requiredDeposit(50.0), 0.0)
        assertEquals(0.0, policy.requiredDeposit(0.0), 0.0)
    }

    @Test fun logisticsOnlyAddsDealerPaidCostsToInvoice() {
        val terms = OutboundTradeTerms(packagingCost = 10.0, shippingCost = 20.0)
        assertEquals(400.0, terms.invoiceTotal(400.0), 0.0)
        assertEquals(430.0, terms.copy(feePayer = "DEALER").invoiceTotal(400.0), 0.0)
        assertEquals(100.0, terms.copy(feePayer = "DEALER", depositPercent = 25.0).requiredDeposit(400.0), 0.0)
    }

    @Test fun netTermsHandleMonthYearAndLeapYearBoundaries() {
        assertEquals(LocalDate.of(2027, 1, 9), OutboundTradeTerms(netDays = 15).dueDate(LocalDate.of(2026, 12, 25)))
        assertEquals(LocalDate.of(2028, 3, 1), OutboundTradeTerms(netDays = 30).dueDate(LocalDate.of(2028, 1, 31)))
        assertEquals(LocalDate.of(2027, 2, 8), OutboundTradeTerms(netDays = 45).dueDate(LocalDate.of(2026, 12, 25)))
    }

    @Test fun dueTodayIsNotOverdueAndSettledDebtNeverRemainsOverdue() {
        val due = LocalDate.of(2026, 12, 1)
        assertEquals(0, OutboundDebtStatus("A", 100.0, due).overdueDays(due))
        assertEquals(12, OutboundDebtStatus("A", 100.0, due).overdueDays(due.plusDays(12)))
        assertEquals(0, OutboundDebtStatus("A", 0.0, due).overdueDays(due.plusDays(12)))
        assertEquals(0, OutboundDebtStatus("OLD", 0.0, null).overdueDays(due))
    }

    @Test fun invalidContractsAndOverflowingCostsAreRejected() {
        rejects { OutboundTradeTerms(netDays = 20).validate() }
        rejects { OutboundTradeTerms(depositPercent = 101.0).validate() }
        rejects { OutboundTradeTerms(depositPercent = Double.NaN).validate() }
        rejects { OutboundTradeTerms(shippingCost = -1.0).validate() }
        rejects { OutboundTradeTerms(packagingCost = Double.MAX_VALUE, shippingCost = Double.MAX_VALUE).validate() }
        rejects { OutboundTradeTerms(feePayer = "UNKNOWN").validate() }
        rejects { OutboundTradeTerms(warranty = " ").validate() }
    }

    @Test fun printedDocumentEscapesWarrantyAndIncludesPaymentAndLogistics() {
        val document = OutboundDocument("PX-1", "DS-1", "Đại lý", "Địa chỉ", "2026-12-13", "A", "B", "C",
            "Carrier", "Tracking", "", emptyList(), emptyList(),
            OutboundTradeTerms(netDays = 15, packagingCost = 10.0, shippingCost = 20.0, feePayer = "DEALER", warranty = "Hãng <script> & Serial"),
            430.0, 100.0, "2026-12-28")
        val html = OutboundPrintManager.buildHtml(document)
        assertTrue(html.contains("Net 15"))
        assertTrue(html.contains("2026-12-28"))
        assertTrue(html.contains("Hãng &lt;script&gt; &amp; Serial"))
        assertFalse(html.contains("Hãng <script>"))
        assertTrue(html.contains("Đại lý"))
        assertTrue(html.contains("430"))
    }
}

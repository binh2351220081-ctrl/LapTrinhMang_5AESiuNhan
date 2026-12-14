package com.example.chronovaultwms.outbound

import com.example.chronovaultwms.core.database.DatabaseSeeder
import com.example.chronovaultwms.core.database.SerialEntity
import org.junit.Assert.*
import org.junit.Test
import com.google.gson.JsonParser

class OutboundFinanceRegressionTest {
    private fun rejects(operation: () -> Unit) {
        try { operation(); fail("Expected invalid finance input to be rejected") }
        catch (_: IllegalArgumentException) { }
    }

    @Test fun fifoComparesInstantsAcrossOffsetsAndWarehouseLocalTime() {
        val parse = OutboundLogisticsManager::parseImportDateKey
        assertTrue(parse("2026-11-01T08:00:00+07:00") < parse("2026-11-01T02:00:00Z"))
        assertEquals(parse("2026-11-01T08:00:00+07:00"), parse("01/11/2026 08:00"))
        assertEquals(parse("2026-11-01T08:00:00+0700"), parse("2026-11-01T01:00:00Z"))
        assertEquals(Long.MAX_VALUE, parse("2026-02-31T08:00:00+07:00"))
    }

    @Test fun pickingUsesActualChronologyAndGroupsEquivalentLocalDays() {
        val serials = listOf(
            SerialEntity("A", "SKU", "IN_STOCK", "K1", "2026-11-01T08:00:00+07:00", 50.0, "NCC"),
            SerialEntity("B", "SKU", "IN_STOCK", "K2", "2026-11-01T02:00:00Z", 50.0, "NCC"),
            SerialEntity("C", "SKU", "IN_STOCK", "K3", "2026-10-31T18:00:00Z", 50.0, "NCC")
        )
        val picks = OutboundLogisticsManager.generateSmartPickingList(serials, "SKU", 3)
        assertEquals(listOf("C", "A", "B"), picks.map { it.serialNumber })
        assertEquals(1, picks.map { it.lotNumber }.distinct().size)
    }

    @Test fun fullDepositEnablesZeroLimitDealerWithoutCreatingDebt() {
        val balance = OutboundMoney.depositBalance(300.0, 0.0, 300.0, false)
        val dealer = DatabaseSeeder.sampleDealers.first().copy(currentDebt = 0.0, creditLimit = 0.0)
        val result = OutboundLogisticsManager.evaluateDealerCustody(dealer, 300.0, balance, 0.0)
        assertFalse(result.isOverCustodyLimit)
        assertEquals(0.0, result.newCustodyLiability, 0.0)
    }

    @Test fun depositSupportsPartialReceiptsAndRefundsWithoutExceedingInvoice() {
        val first = OutboundMoney.depositBalance(300.0, 0.0, 100.0, false)
        val second = OutboundMoney.depositBalance(300.0, first, 50.0, false)
        assertEquals(150.0, second, 0.0)
        assertEquals(100.0, OutboundMoney.depositBalance(300.0, second, 50.0, true), 0.0)
        assertEquals(0.0, OutboundMoney.depositBalance(300.0, second, 150.0, true), 0.0)
        rejects { OutboundMoney.depositBalance(300.0, second, 151.0, true) }
        rejects { OutboundMoney.depositBalance(300.0, second, 151.0, false) }
    }

    @Test fun invalidOrOverflowingMoneyCannotEnterFinance() {
        listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -1.0).forEach { value ->
            rejects { OutboundMoney.depositBalance(300.0, 0.0, value, false) }
            rejects { OutboundMoney.returnCredit(value, 300.0, emptyList()) }
        }
        rejects { OutboundMoney.depositBalance(300.0, 0.0, 0.0, false) }
        rejects { OutboundMoney.returnCredit(100.0, 300.0, listOf(Double.MAX_VALUE, Double.MAX_VALUE)) }
    }

    @Test fun returnCreditsUseActualPriorCreditsAndCannotExceedOriginalLiability() {
        assertEquals(100.0, OutboundMoney.returnCredit(100.0, 300.0, emptyList()), 0.0)
        assertEquals(200.0, OutboundMoney.returnCredit(200.0, 300.0, listOf(100.0)), 0.0)
        assertEquals(50.0, OutboundMoney.returnCredit(200.0, 150.0, listOf(100.0)), 0.0)
        assertEquals(0.0, OutboundMoney.returnCredit(200.0, 150.0, listOf(100.0, 50.0)), 0.0)
    }

    @Test fun negativeDepositOrPendingExposureCannotBeSubmitted() {
        val dealer = DatabaseSeeder.sampleDealers.first().copy(currentDebt = 0.0, creditLimit = 1e12)
        val product = DatabaseSeeder.sampleProducts.first().copy(stockQuantity = 100, minDispatchQuantity = 1)
        assertFalse(OutboundLogisticsManager.evaluateOutboundOrder(dealer, product, false, 1, -1.0, 0).canSubmit)
        assertFalse(OutboundLogisticsManager.evaluateOutboundOrder(dealer, product, false, 1, 0.0, 0, pendingReservedExposure = -1.0).canSubmit)
    }

    @Test fun replayedSnapshotPreservesPerSkuPricesWhenCatalogChanges() {
        val snapshot = JsonParser.parseString("""{"prices":{"A":100.0,"B":200.0}}""").asJsonObject
        val finance = OutboundFinance { type, code ->
            if (type == "OUTBOUND_BILLING_SNAPSHOT" && code == "ORDER") listOf(snapshot) else emptyList()
        }
        val catalog = mutableMapOf("A" to 100.0, "B" to 200.0)
        catalog["A"] = 150.0
        val prices = finance.prices("ORDER")!!
        assertEquals(150.0, catalog.getValue("A"), 0.0)
        assertEquals(100.0, OutboundMoney.returnCredit(prices.getValue("A"), 300.0, emptyList()), 0.0)
        assertEquals(200.0, OutboundMoney.returnCredit(prices.getValue("B"), 300.0, listOf(100.0)), 0.0)
        assertNull(finance.prices("UNKNOWN"))
    }

    @Test fun corruptOrDuplicateSnapshotsFailClosed() {
        val duplicate = JsonParser.parseString("""{"prices":{"A":100.0}}""").asJsonObject
        try {
            OutboundFinance { _, _ -> listOf(duplicate, duplicate) }.prices("ORDER")
            fail("Duplicate snapshots must not silently select a price")
        } catch (_: IllegalStateException) { }
        val negative = JsonParser.parseString("""{"prices":{"A":-1.0}}""").asJsonObject
        rejects { OutboundFinance { _, _ -> listOf(negative) }.prices("ORDER") }
        val missing = JsonParser.parseString("{}").asJsonObject
        rejects { OutboundFinance { _, _ -> listOf(missing) }.prices("ORDER") }
    }

    @Test fun dealerPolicyAllowsAllSupportedTiersAndRejectsInvalidDiscounts() {
        listOf("VIP", "SILVER", "BRONZE").forEach { tier ->
            OutboundMoney.requireDealerPolicy(tier, 0.0, 0.0)
            OutboundMoney.requireDealerPolicy(tier, 0.5, 1000.0)
        }
        listOf(-0.01, 0.51, Double.NaN, Double.POSITIVE_INFINITY).forEach { discount ->
            rejects { OutboundMoney.requireDealerPolicy("VIP", discount, 1000.0) }
        }
        rejects { OutboundMoney.requireDealerPolicy("UNKNOWN", 0.0, 0.0) }
        rejects { OutboundMoney.requireDealerPolicy("BRONZE", 0.0, -1.0) }
    }
}

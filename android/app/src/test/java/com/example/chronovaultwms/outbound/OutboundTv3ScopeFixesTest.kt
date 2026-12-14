package com.example.chronovaultwms.outbound

import org.junit.Assert.*
import org.junit.Test

class OutboundTv3ScopeFixesTest {
    @Test fun printPermissionIsWarehouseOnlyAndSeparateFromReceiptProposalPermission() {
        for (role in listOf("SYSTEM_ADMIN", "STORE_OWNER", "ACCOUNTANT", "WAREHOUSE_MANAGER", "OPERATIONS_STAFF")) {
            val actor = OutboundActor("Actor", role)
            assertEquals(role in setOf("OPERATIONS_STAFF", "WAREHOUSE_MANAGER"), WarehouseOutboundRules.canPrint(actor))
            assertEquals(role in setOf("OPERATIONS_STAFF", "ACCOUNTANT", "STORE_OWNER"), runCatching { WarehouseOutboundRules.requireReceiptDraftCreator(actor) }.isSuccess)
        }
        assertFalse(WarehouseOutboundRules.canPrint(OutboundActor("", "OPERATIONS_STAFF")))
    }

    @Test fun shelfRouteVisitsEachBinTogetherWithNaturalNumbersAndPreservesFifoChosenSet() {
        fun pick(sn: String, sku: String, bin: String) = OutboundPick(sn, sku, sku, bin, "2026-01-01", 10.0, 1)
        val chosen = listOf(pick("S1", "A", "K1-A10"), pick("S2", "B", "K1-A2"),
            pick("S3", "A", "K2-A1"), pick("S4", "A", "K1-A2"), pick("S5", "B", "K1-A1"))
        val route = OutboundPickingRoute.arrange(chosen)
        assertEquals(listOf("K1-A1", "K1-A2", "K1-A10", "K2-A1"), route.map { it.currentLocation }.distinct())
        assertEquals(setOf("S2", "S4"), route.subList(1, 3).map { it.serialNumber }.toSet())
        assertEquals(chosen.toSet(), route.toSet())
        assertEquals(route, OutboundPickingRoute.arrange(chosen.reversed()))
        assertTrue(OutboundPickingRoute.compareLocations("K1-A999999999999999999999", "K1-A1000000000000000000000") < 0)
    }
}

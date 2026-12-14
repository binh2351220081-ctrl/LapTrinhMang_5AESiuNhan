package com.example.chronovaultwms.outbound

import java.util.Locale

/** FIFO chooses inventory first. Walking order then groups those immutable picks by aisle/rack/bin.
 * Natural ordering keeps K1-A2 before K1-A10 and visits each named bin once.
 * This is a deterministic shelf route, not a geometric shortest path without warehouse coordinates.
 */
object OutboundPickingRoute {
    private val tokens = Regex("\\d+|\\D+")
    fun compareLocations(left: String, right: String): Int {
        val a = tokens.findAll(left.trim().uppercase(Locale.ROOT)).map { it.value }.toList()
        val b = tokens.findAll(right.trim().uppercase(Locale.ROOT)).map { it.value }.toList()
        for (i in 0 until minOf(a.size, b.size)) {
            val x = a[i]; val y = b[i]
            val compared = if (x.first().isDigit() && y.first().isDigit()) {
                val xn = x.trimStart('0').ifEmpty { "0" }; val yn = y.trimStart('0').ifEmpty { "0" }
                xn.length.compareTo(yn.length).takeIf { it != 0 } ?: xn.compareTo(yn)
            } else x.compareTo(y)
            if (compared != 0) return compared
        }
        return a.size.compareTo(b.size)
    }

    fun arrange(picks: List<OutboundPick>): List<OutboundPick> = picks.sortedWith { a, b ->
        compareLocations(a.currentLocation, b.currentLocation).takeIf { it != 0 }
            ?: a.currentLocation.compareTo(b.currentLocation).takeIf { it != 0 }
            ?: a.productCode.compareTo(b.productCode).takeIf { it != 0 }
            ?: a.lotNumber.compareTo(b.lotNumber).takeIf { it != 0 }
            ?: a.serialNumber.compareTo(b.serialNumber)
    }
}

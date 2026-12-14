package com.example.chronovaultwms.outbound

import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.database.OutboundOrderEntity
import com.example.chronovaultwms.core.database.OutboundLineEntity
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.Gson

/** Immutable financial records live in TV3's existing durable outbox, including after ACK.
 * Read inside the same Room transaction as the corresponding order mutation.
 * No shared schema or other module needs to change. Never purge these financial events.
 */
internal class OutboundFinance(private val readRecords: (String, String) -> List<JsonObject>) {
    constructor(database: ChronoVaultDatabase) : this({ type, aggregate ->
        database.openHelper.writableDatabase.query(
            "SELECT payloadJson FROM outbound_sync_events WHERE eventType = ? AND aggregateId = ? ORDER BY createdAt, eventId",
            arrayOf(type, aggregate)
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val envelope = JsonParser.parseString(cursor.getString(0)).asJsonObject
                    add(envelope.getAsJsonObject("data"))
                }
            }
        }
    })

    fun records(type: String, aggregate: String): List<JsonObject> = readRecords(type, aggregate)

    fun terms(type: String, aggregate: String): OutboundTradeTerms? = records(type, aggregate).lastOrNull()
        ?.let { Gson().fromJson(it.getAsJsonObject("terms"), OutboundTradeTerms::class.java).validate() }

    fun reductions(orderCode: String): Double = records("OUTBOUND_DEBT_REDUCED", orderCode)
        .sumOf { it.get("amount").asDouble.also(OutboundMoney::requireAmount) }
        .also(OutboundMoney::requireAmount)

    fun prices(orderCode: String): Map<String, Double>? {
        val records = records("OUTBOUND_BILLING_SNAPSHOT", orderCode)
        check(records.size <= 1) { "Lệnh có nhiều bản giá; cần đối soát tài chính." }
        val record = records.singleOrNull() ?: return null
        val prices = requireNotNull(record.getAsJsonObject("prices")) { "Bản giá bị thiếu dữ liệu." }
        require(prices.size() > 0) { "Bản giá không có SKU." }
        return prices.entrySet().associate { (sku, value) ->
            require(sku.isNotBlank()) { "SKU trong bản giá không hợp lệ." }
            sku to value.asDouble.also { OutboundMoney.requireAmount(it) }
        }
    }
}

data class OutboundBillingReview(val order: OutboundOrderEntity, val lines: List<OutboundLineEntity>, val returnCodes: List<String>)

internal object OutboundMoney {
    fun requireAmount(amount: Double) {
        require(amount.isFinite() && amount >= 0.0) { "Giá trị tiền phải hữu hạn và không âm." }
    }

    fun depositBalance(total: Double, current: Double, amount: Double, refund: Boolean): Double {
        listOf(total, current, amount).forEach(::requireAmount)
        require(current <= total) { "Số cọc hiện tại vượt giá trị lệnh; cần đối soát." }
        require(amount > 0.0) { "Số tiền phải lớn hơn 0." }
        val next = current + if (refund) -amount else amount
        require(next.isFinite() && next >= 0.0 && next <= total) { "Tiền cọc phải nằm trong tổng giá trị lệnh; không hoàn quá số đã cọc." }
        return next
    }

    fun returnCredit(billedUnit: Double, orderDebt: Double, priorCredits: List<Double>): Double {
        listOf(billedUnit, orderDebt).forEach(::requireAmount)
        priorCredits.forEach(::requireAmount)
        val prior = priorCredits.sum()
        requireAmount(prior)
        return minOf(billedUnit, (orderDebt - prior).coerceAtLeast(0.0))
    }

    fun requireDealerPolicy(tier: String, discount: Double, limit: Double) {
        require(tier in setOf("VIP", "SILVER", "BRONZE")) { "Hạng đại lý không hợp lệ." }
        require(discount.isFinite() && discount in 0.0..0.5) { "Chiết khấu phải từ 0 đến 50%." }
        requireAmount(limit)
    }
}

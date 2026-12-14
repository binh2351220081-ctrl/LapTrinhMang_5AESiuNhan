package com.example.chronovaultwms.outbound

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Contract values are snapshotted per order; changing a dealer policy never rewrites old invoices. */
data class OutboundTradeTerms(
    val netDays: Int = 30,
    val depositPercent: Double = 0.0,
    val depositMinimum: Double = 0.0,
    val packagingCost: Double = 0.0,
    val shippingCost: Double = 0.0,
    val feePayer: String = "WAREHOUSE",
    val warranty: String = "Bảo hành theo chính sách của hãng và phiếu bảo hành đi kèm từng Serial. Khi tiếp nhận, hai bên đối chiếu Serial, tình trạng hàng và chứng từ gốc."
) {
    fun validate(): OutboundTradeTerms {
        require(netDays in setOf(15, 30, 45)) { "Hạn thanh toán phải là Net 15, 30 hoặc 45 ngày." }
        require(depositPercent.isFinite() && depositPercent in 0.0..100.0) { "Tỷ lệ cọc phải từ 0 đến 100%." }
        listOf(depositMinimum, packagingCost, shippingCost).forEach(OutboundMoney::requireAmount)
        OutboundMoney.requireAmount(packagingCost + shippingCost)
        require(feePayer in setOf("WAREHOUSE", "DEALER")) { "Bên chịu phí không hợp lệ." }
        require(warranty.isNotBlank() && warranty.length <= 4000) { "Cần điều khoản bảo hành, tối đa 4000 ký tự." }
        return this
    }

    fun requiredDeposit(goodsValue: Double): Double {
        validate()
        OutboundMoney.requireAmount(goodsValue)
        return minOf(goodsValue, maxOf(depositMinimum, goodsValue * (depositPercent / 100.0)))
    }

    fun dealerFees(): Double = if (validate().feePayer == "DEALER") packagingCost + shippingCost else 0.0

    fun invoiceTotal(goodsValue: Double): Double = (goodsValue + dealerFees()).also(OutboundMoney::requireAmount)

    fun dueDate(dispatchDay: LocalDate): LocalDate = dispatchDay.plusDays(validate().netDays.toLong())
}

data class OutboundDebtStatus(val orderCode: String, val outstanding: Double, val dueDate: LocalDate?) {
    fun overdueDays(today: LocalDate): Long = if (outstanding > 0 && dueDate != null)
        ChronoUnit.DAYS.between(dueDate, today).coerceAtLeast(0) else 0
}

data class OutboundHistoryEntry(
    val code: String, val date: String, val type: String, val amount: Double?,
    val reference: String, val details: String,
    val refundRemaining: Double = 0.0,
    val receiptDraft: OutboundReceiptDraft? = null
)

data class OutboundDealerHistory(val dealerName: String, val entries: List<OutboundHistoryEntry>, val dealerId: String = "")

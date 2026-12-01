package com.example.chronovaultwms.inbound.tv2

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

data class Supplier(val id: String, val name: String, val tax: String, val contact: String,
    val phone: String, val email: String, val address: String, val bank: String,
    val account: String, val holder: String, val status: String = "ACTIVE")
data class InboundLine(val sku: String, val name: String, val boxes: Int, val loose: Int,
    val factor: Int, val price: Long, val bin: String, val serials: List<String>) {
    val quantity: Int get() = InboundRules.quantity(boxes, factor, loose)
}
data class Receipt(val id: String, val supplier: String, val invoice: String, val date: String,
    val note: String, val shipping: Long, val customs: Long, val insurance: Long, val other: Long,
    val discount: Long, val vat: Long, val supplierFees: Long, val lines: List<InboundLine>,
    val status: String = "DRAFT", val creator: String = "", val approver: String = "",
    val approvedAt: String = "", val revision: Int = 0,
    val checkedBy: String = "", val checkedAt: String = "")
data class ReceiptTotals(val pieces: Int, val goods: Long, val logistics: Long,
    val assets: Long, val payable: Long)
data class Voucher(val id: String, val supplier: String, val amount: Long, val method: String,
    val reference: String, val note: String, val status: String, val creator: String,
    val approver: String, val date: String)
data class SupplierReturn(val id: String, val supplier: String, val serials: List<String>,
    val reason: String, val evidence: String, val credit: Long, val status: String,
    val creator: String, val approver: String, val date: String)

object InboundRules {
    const val OWNER_APPROVAL_LIMIT = 5_000_000_000L // 50 million VND, stored in cents
    fun money(text: String): Long {
        val v = text.trim().ifEmpty { "0" }
        require(v.matches(Regex("\\d+(\\.\\d{1,2})?"))) { "Tiền: nhập số không phân cách hàng nghìn, tối đa 2 số lẻ." }
        return BigDecimal(v).movePointRight(2).longValueExact().also { require(it >= 0) }
    }
    fun amount(cents: Long): String = NumberFormat.getNumberInstance(Locale("vi","VN"))
        .apply { minimumFractionDigits = 0; maximumFractionDigits = 2 }
        .format(BigDecimal.valueOf(cents, 2)) + " đồng"
    fun input(cents: Long): String = BigDecimal.valueOf(cents, 2).stripTrailingZeros().toPlainString()
    fun quantity(boxes: Int, factor: Int, loose: Int): Int {
        require(boxes >= 0 && loose >= 0 && factor > 0) { "Số lượng không âm; hệ số quy đổi phải lớn hơn 0." }
        return Math.addExact(Math.multiplyExact(boxes, factor), loose)
    }
    fun serials(text: String): List<String> = text.split(Regex("[\\s,;]+"))
        .filter { it.isNotBlank() }.map { it.trim().uppercase(Locale.ROOT) }
    fun totals(r: Receipt): ReceiptTotals {
        val n = r.lines.fold(0) { a,l -> Math.addExact(a,l.quantity) }
        val goods = r.lines.fold(0L) { a,l -> Math.addExact(a,Math.multiplyExact(l.price,l.quantity.toLong())) }
        val fees = listOf(r.shipping,r.customs,r.insurance,r.other).fold(0L,Math::addExact)
        require(listOf(r.shipping,r.customs,r.insurance,r.other,r.discount,r.vat,r.supplierFees).all { it >= 0 })
        require(r.discount <= goods) { "Chiết khấu không được vượt tiền hàng." }
        require(r.supplierFees <= fees) { "Phí phải trả nhà cung cấp không được vượt tổng phí nhập hàng." }
        return ReceiptTotals(n,goods,fees,Math.addExact(goods-r.discount,fees),
            Math.addExact(Math.addExact(goods-r.discount,r.vat),r.supplierFees))
    }
    /** Exact cents: proportional discount by line; deterministic remainders by line/Serial order. */
    fun costs(r: Receipt): Map<String,Long> {
        val t = totals(r)
        require(t.pieces > 0 && t.goods > 0) { "Phiếu phải có hàng và giá mua lớn hơn 0." }
        val result = linkedMapOf<String,Long>()
        var discountedBefore = 0L
        var grossBefore = 0L
        var pieceOffset = 0
        r.lines.forEach { l ->
            require(l.price > 0 && l.quantity > 0 && l.serials.size == l.quantity) { "Số lượng số sê-ri phải khớp số chiếc của từng mã sản phẩm." }
            val lineGross = Math.multiplyExact(l.price,l.quantity.toLong())
            grossBefore = Math.addExact(grossBefore,lineGross)
            val discountThrough = BigInteger.valueOf(r.discount).multiply(BigInteger.valueOf(grossBefore))
                .divide(BigInteger.valueOf(t.goods)).longValueExact()
            val net = lineGross - (discountThrough - discountedBefore)
            discountedBefore = discountThrough
            l.serials.forEachIndexed { i, s ->
                require(s.isNotBlank() && !result.containsKey(s)) { "số sê-ri trùng trong phiếu: $s" }
                val base = net / l.quantity + if (i.toLong() < net % l.quantity) 1 else 0
                val fee = t.logistics / t.pieces + if ((pieceOffset+i).toLong() < t.logistics % t.pieces) 1 else 0
                result[s] = Math.addExact(base,fee)
            }
            pieceOffset += l.quantity
        }
        check(result.values.fold(0L,Math::addExact) == t.assets)
        return result
    }
    fun allowed(role: String, action: String): Boolean = when(action) {
        "SUPPLIER" -> role in setOf("ACCOUNTANT","STORE_OWNER")
        "STATUS", "RETURN_APPROVE" -> role == "STORE_OWNER"
        "DRAFT" -> role in setOf("OPERATIONS_STAFF","WAREHOUSE_MANAGER","STORE_OWNER","ACCOUNTANT")
        "RECEIVE" -> role in setOf("WAREHOUSE_MANAGER","STORE_OWNER")
        "PAYMENT" -> role in setOf("ACCOUNTANT","STORE_OWNER")
        else -> false
    }
    fun paymentApproval(role: String, amount: Long): Boolean =
        role == "STORE_OWNER" || (role == "ACCOUNTANT" && amount <= OWNER_APPROVAL_LIMIT)
}

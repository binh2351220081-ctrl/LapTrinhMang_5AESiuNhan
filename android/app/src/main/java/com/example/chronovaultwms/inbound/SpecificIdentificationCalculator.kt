package com.example.chronovaultwms.inbound

/** Cost each serialized watch at purchase price plus its allocated import logistics. */
object SpecificIdentificationCalculator {
    fun unitCost(purchaseUnitCost: Double, shippingFee: Double, customsTax: Double, insuranceFee: Double, pieces: Int): Double {
        require(purchaseUnitCost >= 0 && shippingFee >= 0 && customsTax >= 0 && insuranceFee >= 0) { "Chi phí không được âm" }
        require(pieces > 0) { "Số lượng phải lớn hơn 0" }
        return purchaseUnitCost + (shippingFee + customsTax + insuranceFee) / pieces
    }
}

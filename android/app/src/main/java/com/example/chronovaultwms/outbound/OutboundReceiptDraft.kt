package com.example.chronovaultwms.outbound

/** A proposal is not a cash receipt; only the approved receipt participates in cash/debt totals. */
data class OutboundReceiptDraft(
    val code: String,
    val dealerId: String,
    val dealerName: String,
    val amount: Double,
    val method: String,
    val reference: String,
    val note: String,
    val createdBy: String,
    val createdAt: String,
    val status: String = "DRAFT",
    val receiptId: String? = null
)

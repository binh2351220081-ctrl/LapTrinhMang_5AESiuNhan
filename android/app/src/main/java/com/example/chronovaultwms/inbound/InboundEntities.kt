package com.example.chronovaultwms.inbound

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "inbound_suppliers", indices = [Index(value = ["taxCode"], unique = true)])
data class InboundSupplierEntity(
    @PrimaryKey val supplierCode: String,
    val legalName: String,
    val taxCode: String,
    val representative: String,
    val email: String,
    val phone: String,
    val bankAccount: String,
    val beneficiaryBank: String,
    val payableBalance: Double = 0.0
)

@Entity(tableName = "inbound_receipts", indices = [Index(value = ["supplierCode"])])
data class InboundReceiptEntity(
    @PrimaryKey val receiptCode: String,
    val supplierCode: String,
    val supplierName: String,
    val invoiceNumber: String,
    @ColumnInfo(defaultValue = "''") val purchaseOrderNumber: String = "",
    val productCode: String,
    val boxes: Int,
    val conversionRate: Int,
    val loosePieces: Int,
    val expectedPieces: Int,
    val purchaseUnitCost: Double,
    val shippingFee: Double,
    val customsTax: Double,
    val insuranceFee: Double,
    val warehouseLocation: String,
    val status: String = "DRAFT",
    @ColumnInfo(defaultValue = "''") val createdBy: String = "",
    val createdAt: String,
    val approvedAt: String? = null
)

@Entity(tableName = "inbound_scans", primaryKeys = ["receiptCode", "serialNumber"], indices = [Index(value = ["serialNumber"], unique = true)])
data class InboundScanEntity(val receiptCode: String, val serialNumber: String, val scannedAt: String)

@Entity(tableName = "inbound_supplier_payments", indices = [Index(value = ["supplierCode"])])
data class InboundSupplierPaymentEntity(@PrimaryKey val paymentCode: String, val supplierCode: String, val amount: Double, val method: String, val reference: String, val paidAt: String, val actor: String)

@Entity(tableName = "inbound_supplier_returns", indices = [Index(value = ["serialNumber"], unique = true), Index(value = ["supplierCode"])])
data class InboundSupplierReturnEntity(@PrimaryKey val returnCode: String, val supplierCode: String, val serialNumber: String, val productCode: String, val creditAmount: Double, val reference: String, val returnedAt: String, val actor: String)

@Entity(tableName = "inbound_purchase_orders", indices = [Index(value = ["supplierCode"]), Index(value = ["productCode"])])
data class InboundPurchaseOrderEntity(
    @PrimaryKey val purchaseOrderCode: String,
    val supplierCode: String,
    val supplierName: String,
    val productCode: String,
    val productName: String,
    val boxes: Int,
    val conversionRate: Int,
    val loosePieces: Int,
    val expectedPieces: Int,
    val purchaseUnitCost: Double,
    val estimatedShippingFee: Double,
    val estimatedCustomsTax: Double,
    val estimatedInsuranceFee: Double,
    val status: String = "OPEN",
    val createdBy: String,
    val createdAt: String,
    val note: String = ""
)

package com.example.chronovaultwms.inbound

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
abstract class InboundDao {
    @Query("SELECT * FROM inbound_suppliers ORDER BY legalName COLLATE NOCASE") abstract suspend fun getSuppliers(): List<InboundSupplierEntity>
    @Query("SELECT * FROM inbound_suppliers WHERE supplierCode = :code LIMIT 1") abstract suspend fun getSupplier(code: String): InboundSupplierEntity?
    @Query("SELECT * FROM inbound_suppliers WHERE taxCode = :taxCode LIMIT 1") abstract suspend fun getSupplierByTaxCode(taxCode: String): InboundSupplierEntity?
    @Insert(onConflict = OnConflictStrategy.ABORT) abstract suspend fun insertSupplier(supplier: InboundSupplierEntity)
    @Query("SELECT * FROM inbound_purchase_orders ORDER BY createdAt DESC") abstract suspend fun getPurchaseOrders(): List<InboundPurchaseOrderEntity>
    @Query("SELECT * FROM inbound_purchase_orders WHERE purchaseOrderCode = :code LIMIT 1") abstract suspend fun getPurchaseOrder(code: String): InboundPurchaseOrderEntity?
    @Insert(onConflict = OnConflictStrategy.ABORT) abstract suspend fun insertPurchaseOrder(order: InboundPurchaseOrderEntity)
    @Query("UPDATE inbound_purchase_orders SET status = :status WHERE purchaseOrderCode = :code") abstract suspend fun updatePurchaseOrderStatus(code: String, status: String)
    @Query("SELECT COALESCE(SUM(expectedPieces), 0) FROM inbound_receipts WHERE purchaseOrderNumber = :code") abstract suspend fun receiptPiecesForPurchaseOrder(code: String): Int
    @Query("SELECT COALESCE(SUM(expectedPieces), 0) FROM inbound_receipts WHERE purchaseOrderNumber = :code AND status = 'APPROVED'") abstract suspend fun approvedReceiptPiecesForPurchaseOrder(code: String): Int

    @Query("SELECT * FROM inbound_receipts ORDER BY createdAt DESC") abstract suspend fun getReceipts(): List<InboundReceiptEntity>
    @Query("SELECT * FROM inbound_receipts WHERE receiptCode = :code LIMIT 1") abstract suspend fun getReceipt(code: String): InboundReceiptEntity?
    @Insert(onConflict = OnConflictStrategy.ABORT) abstract suspend fun insertReceipt(receipt: InboundReceiptEntity)
    @Query("SELECT * FROM inbound_scans WHERE receiptCode = :receiptCode ORDER BY scannedAt, serialNumber") abstract suspend fun getScans(receiptCode: String): List<InboundScanEntity>
    @Insert(onConflict = OnConflictStrategy.ABORT) abstract suspend fun insertScan(scan: InboundScanEntity)
    @Query("SELECT COUNT(*) FROM inbound_scans WHERE receiptCode = :receiptCode") abstract suspend fun scanCount(receiptCode: String): Int
    @Query("SELECT COUNT(*) FROM inbound_scans WHERE serialNumber = :serialNumber") abstract suspend fun scanExists(serialNumber: String): Int
    @Insert(onConflict = OnConflictStrategy.ABORT) abstract suspend fun insertPayment(payment: InboundSupplierPaymentEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT) abstract suspend fun insertReturn(record: InboundSupplierReturnEntity)
    @Query("SELECT COUNT(*) FROM inbound_supplier_returns WHERE serialNumber = :serialNumber") abstract suspend fun returnExists(serialNumber: String): Int
    @Query("UPDATE inbound_suppliers SET payableBalance = MAX(0, payableBalance - :amount) WHERE supplierCode = :supplierCode") abstract suspend fun decreasePayable(supplierCode: String, amount: Double)
    @Query("DELETE FROM inbound_receipts WHERE receiptCode = :receiptCode AND status = 'DRAFT'") abstract suspend fun deleteDraft(receiptCode: String): Int
    @Query("UPDATE inbound_suppliers SET payableBalance = payableBalance + :amount WHERE supplierCode = :supplierCode") abstract suspend fun increasePayable(supplierCode: String, amount: Double)
    @Query("UPDATE inbound_receipts SET status = 'APPROVED', approvedAt = :approvedAt WHERE receiptCode = :receiptCode AND status = 'DRAFT'") abstract suspend fun markApproved(receiptCode: String, approvedAt: String): Int
}

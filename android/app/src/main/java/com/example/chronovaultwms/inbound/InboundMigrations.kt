package com.example.chronovaultwms.inbound

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Adds inbound procurement tables while preserving the shared Room v6 data. */
object InboundMigrations {
    val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS inbound_purchase_orders (purchaseOrderCode TEXT NOT NULL, supplierCode TEXT NOT NULL, supplierName TEXT NOT NULL, productCode TEXT NOT NULL, productName TEXT NOT NULL, boxes INTEGER NOT NULL, conversionRate INTEGER NOT NULL, loosePieces INTEGER NOT NULL, expectedPieces INTEGER NOT NULL, purchaseUnitCost REAL NOT NULL, estimatedShippingFee REAL NOT NULL, estimatedCustomsTax REAL NOT NULL, estimatedInsuranceFee REAL NOT NULL, status TEXT NOT NULL, createdBy TEXT NOT NULL, createdAt TEXT NOT NULL, note TEXT NOT NULL, PRIMARY KEY(purchaseOrderCode))")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_inbound_purchase_orders_supplierCode ON inbound_purchase_orders(supplierCode)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_inbound_purchase_orders_productCode ON inbound_purchase_orders(productCode)")
        }
    }

    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS inbound_suppliers (supplierCode TEXT NOT NULL, legalName TEXT NOT NULL, taxCode TEXT NOT NULL, representative TEXT NOT NULL, email TEXT NOT NULL, phone TEXT NOT NULL, bankAccount TEXT NOT NULL, beneficiaryBank TEXT NOT NULL, payableBalance REAL NOT NULL, PRIMARY KEY(supplierCode))")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_inbound_suppliers_taxCode ON inbound_suppliers(taxCode)")
            db.execSQL("CREATE TABLE IF NOT EXISTS inbound_receipts (receiptCode TEXT NOT NULL, supplierCode TEXT NOT NULL, supplierName TEXT NOT NULL, invoiceNumber TEXT NOT NULL, purchaseOrderNumber TEXT NOT NULL DEFAULT '', productCode TEXT NOT NULL, boxes INTEGER NOT NULL, conversionRate INTEGER NOT NULL, loosePieces INTEGER NOT NULL, expectedPieces INTEGER NOT NULL, purchaseUnitCost REAL NOT NULL, shippingFee REAL NOT NULL, customsTax REAL NOT NULL, insuranceFee REAL NOT NULL, warehouseLocation TEXT NOT NULL, status TEXT NOT NULL, createdBy TEXT NOT NULL DEFAULT '', createdAt TEXT NOT NULL, approvedAt TEXT, PRIMARY KEY(receiptCode))")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_inbound_receipts_supplierCode ON inbound_receipts(supplierCode)")
            db.execSQL("CREATE TABLE IF NOT EXISTS inbound_scans (receiptCode TEXT NOT NULL, serialNumber TEXT NOT NULL, scannedAt TEXT NOT NULL, PRIMARY KEY(receiptCode, serialNumber))")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_inbound_scans_serialNumber ON inbound_scans(serialNumber)")
            db.execSQL("CREATE TABLE IF NOT EXISTS inbound_supplier_payments (paymentCode TEXT NOT NULL, supplierCode TEXT NOT NULL, amount REAL NOT NULL, method TEXT NOT NULL, reference TEXT NOT NULL, paidAt TEXT NOT NULL, actor TEXT NOT NULL, PRIMARY KEY(paymentCode))")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_inbound_supplier_payments_supplierCode ON inbound_supplier_payments(supplierCode)")
            db.execSQL("CREATE TABLE IF NOT EXISTS inbound_supplier_returns (returnCode TEXT NOT NULL, supplierCode TEXT NOT NULL, serialNumber TEXT NOT NULL, productCode TEXT NOT NULL, creditAmount REAL NOT NULL, reference TEXT NOT NULL, returnedAt TEXT NOT NULL, actor TEXT NOT NULL, PRIMARY KEY(returnCode))")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_inbound_supplier_returns_serialNumber ON inbound_supplier_returns(serialNumber)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_inbound_supplier_returns_supplierCode ON inbound_supplier_returns(supplierCode)")
        }
    }
}

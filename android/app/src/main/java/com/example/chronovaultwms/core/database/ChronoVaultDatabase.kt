package com.example.chronovaultwms.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.chronovaultwms.admin.AdminDao
import com.example.chronovaultwms.admin.AdminMigrations
import com.example.chronovaultwms.admin.MasterCatalogItemEntity
import com.example.chronovaultwms.admin.RolePermissionEntity
import com.example.chronovaultwms.admin.SystemSettingEntity
import com.example.chronovaultwms.admin.UserSessionEntity
import com.example.chronovaultwms.inbound.InboundDao
import com.example.chronovaultwms.inbound.InboundReceiptEntity
import com.example.chronovaultwms.inbound.InboundScanEntity
import com.example.chronovaultwms.inbound.InboundSupplierEntity
import com.example.chronovaultwms.inbound.InboundSupplierPaymentEntity
import com.example.chronovaultwms.inbound.InboundSupplierReturnEntity
import com.example.chronovaultwms.inbound.InboundPurchaseOrderEntity
import com.example.chronovaultwms.inbound.InboundMigrations

@Database(
    entities = [
        ProductEntity::class,
        SerialEntity::class,
        UserEntity::class,
        AuditLogEntity::class,
        DealerEntity::class,
        OutboundOrderEntity::class,
        DealerReceiptEntity::class,
        OutboundLineEntity::class,
        OutboundAllocationEntity::class,
        OutboundDispatchEntity::class,
        OutboundReturnEntity::class,
        OutboundOtherDispatchEntity::class,
        StockMovementEntity::class,
        OutboundSyncEventEntity::class,
        InboundSupplierEntity::class,
        InboundReceiptEntity::class,
        InboundScanEntity::class,
        InboundSupplierPaymentEntity::class,
        InboundSupplierReturnEntity::class,
        InboundPurchaseOrderEntity::class,
        RolePermissionEntity::class,
        UserSessionEntity::class,
        SystemSettingEntity::class,
        MasterCatalogItemEntity::class
    ],
    version = 9,
    exportSchema = false
)
abstract class ChronoVaultDatabase : RoomDatabase() {
    abstract fun productDao(): ProductDao
    abstract fun serialDao(): SerialDao
    abstract fun userDao(): UserDao
    abstract fun auditLogDao(): AuditLogDao
    abstract fun dealerDao(): DealerDao
    abstract fun outboundOrderDao(): OutboundOrderDao
    abstract fun dealerReceiptDao(): DealerReceiptDao
    abstract fun outboundWorkflowDao(): OutboundWorkflowDao
    abstract fun inboundDao(): InboundDao
    abstract fun adminDao(): AdminDao

    companion object {
        @Volatile
        private var INSTANCE: ChronoVaultDatabase? = null

        fun getInstance(context: Context): ChronoVaultDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    ChronoVaultDatabase::class.java,
                    "chronovault_wms.db"
                )
                .addMigrations(
                    OutboundMigrations.MIGRATION_5_6,
                    InboundMigrations.MIGRATION_6_7,
                    InboundMigrations.MIGRATION_7_8,
                    AdminMigrations.MIGRATION_8_9
                )
                .fallbackToDestructiveMigrationFrom(true, 1, 2, 3, 4)
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}

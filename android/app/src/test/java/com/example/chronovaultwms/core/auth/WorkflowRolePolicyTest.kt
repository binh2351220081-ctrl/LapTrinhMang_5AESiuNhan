package com.example.chronovaultwms.core.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowRolePolicyTest {

    @Test
    fun inboundAndOutboundSpecialistsHaveClearNonOverlappingBoundaries() {
        // NV Nhập kho (@quan_inbound) chỉ tác nghiệp Nhập kho, không làm Xuất kho
        assertTrue(WorkflowRolePolicy.canOperateInbound("OPERATIONS_STAFF", "quan_inbound"))
        assertFalse(WorkflowRolePolicy.canApproveInbound("OPERATIONS_STAFF"))
        assertFalse(WorkflowRolePolicy.canCreateOutboundDraft("OPERATIONS_STAFF", "quan_inbound"))
        assertFalse(WorkflowRolePolicy.canPickAndDispatchOutbound("OPERATIONS_STAFF", "quan_inbound"))

        // NV Xuất kho (@thao_outbound) chỉ tác nghiệp Xuất kho, không làm Nhập kho
        assertTrue(WorkflowRolePolicy.canCreateOutboundDraft("OPERATIONS_STAFF", "thao_outbound"))
        assertTrue(WorkflowRolePolicy.canPickAndDispatchOutbound("OPERATIONS_STAFF", "thao_outbound"))
        assertFalse(WorkflowRolePolicy.canOperateInbound("OPERATIONS_STAFF", "thao_outbound"))
        assertFalse(WorkflowRolePolicy.canApproveOutboundFinance("OPERATIONS_STAFF"))
    }

    @Test
    fun warehouseManagerOwnsPhysicalApprovalsAndInventoryNotDraftsOrCash() {
        assertTrue(WorkflowRolePolicy.canApproveInbound("WAREHOUSE_MANAGER"))
        assertTrue(WorkflowRolePolicy.canManageWarehouseInventory("WAREHOUSE_MANAGER"))
        assertTrue(WorkflowRolePolicy.canManageOutboundWarehouseControl("WAREHOUSE_MANAGER"))
        assertTrue(WorkflowRolePolicy.canReceiveCustomerReturn("WAREHOUSE_MANAGER"))

        assertFalse(WorkflowRolePolicy.canOperateInbound("WAREHOUSE_MANAGER", "tam_manager"))
        assertFalse(WorkflowRolePolicy.canCreateOutboundDraft("WAREHOUSE_MANAGER", "tam_manager"))
        assertFalse(WorkflowRolePolicy.canPaySupplier("WAREHOUSE_MANAGER"))
        assertFalse(WorkflowRolePolicy.canApproveOutboundFinance("WAREHOUSE_MANAGER"))
    }

    @Test
    fun accountantOwnsFinancialApprovalsAndSupplierPaymentsNotPhysicalWarehouse() {
        assertTrue(WorkflowRolePolicy.canViewSuppliers("ACCOUNTANT"))
        assertTrue(WorkflowRolePolicy.canPaySupplier("ACCOUNTANT"))
        assertTrue(WorkflowRolePolicy.canApproveOutboundFinance("ACCOUNTANT"))
        assertTrue(WorkflowRolePolicy.canManageDealerFinance("ACCOUNTANT"))

        assertFalse(WorkflowRolePolicy.canOperateInbound("ACCOUNTANT", "tu_accountant"))
        assertFalse(WorkflowRolePolicy.canApproveInbound("ACCOUNTANT"))
        assertFalse(WorkflowRolePolicy.canPickAndDispatchOutbound("ACCOUNTANT", "tu_accountant"))
        assertFalse(WorkflowRolePolicy.canReceiveCustomerReturn("ACCOUNTANT"))
        assertFalse(WorkflowRolePolicy.canManageWarehouseInventory("ACCOUNTANT"))
    }

    @Test
    fun storeOwnerActsAsExecutiveApproverNotFloorDrafterOrScanner() {
        assertTrue(WorkflowRolePolicy.canApproveInbound("STORE_OWNER"))
        assertTrue(WorkflowRolePolicy.canPaySupplier("STORE_OWNER"))
        assertTrue(WorkflowRolePolicy.canApproveOutboundFinance("STORE_OWNER"))
        assertTrue(WorkflowRolePolicy.canManageWarehouseInventory("STORE_OWNER"))

        assertFalse(WorkflowRolePolicy.canOperateInbound("STORE_OWNER", "owner_boss"))
        assertFalse(WorkflowRolePolicy.canCreateOutboundDraft("STORE_OWNER", "owner_boss"))
        assertFalse(WorkflowRolePolicy.canPickAndDispatchOutbound("STORE_OWNER", "owner_boss"))
    }

    @Test
    fun systemAdminIsStrictlyIsolatedFromWarehouseAndFinanceOperations() {
        assertFalse(WorkflowRolePolicy.canOperateInbound("SYSTEM_ADMIN", "binh_admin"))
        assertFalse(WorkflowRolePolicy.canApproveInbound("SYSTEM_ADMIN"))
        assertFalse(WorkflowRolePolicy.canPaySupplier("SYSTEM_ADMIN"))
        assertFalse(WorkflowRolePolicy.canCreateOutboundDraft("SYSTEM_ADMIN", "binh_admin"))
        assertFalse(WorkflowRolePolicy.canApproveOutboundFinance("SYSTEM_ADMIN"))
        assertFalse(WorkflowRolePolicy.canManageWarehouseInventory("SYSTEM_ADMIN"))
    }
}

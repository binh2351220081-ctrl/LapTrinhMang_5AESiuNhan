package com.example.chronovaultwms.admin

import com.example.chronovaultwms.core.security.PasswordHasher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminSecurityAndRbacTest {

    @Test
    fun passwordHasher_hashesWithUniqueSaltAndVerifiesCorrectly() {
        val h1 = PasswordHasher.hash("Admin2026")
        val h2 = PasswordHasher.hash("Admin2026")

        assertTrue(PasswordHasher.isHashed(h1))
        assertNotEquals(h1, h2)
        assertTrue(PasswordHasher.verify("Admin2026", h1))
        assertTrue(PasswordHasher.verify("Admin2026", h2))
        assertFalse(PasswordHasher.verify("WrongPass1", h1))
    }

    @Test
    fun passwordHasher_supportsLegacyPlaintextVerification() {
        assertFalse(PasswordHasher.isHashed("admin123"))
        assertTrue(PasswordHasher.verify("admin123", "admin123"))
        assertFalse(PasswordHasher.verify("admin124", "admin123"))
    }

    @Test
    fun passwordPolicy_enforcesLengthDigitAndNoSpaces() {
        assertNotNull(PasswordHasher.validatePolicy("ab1", minLength = 6, requireDigit = true))
        assertNotNull(PasswordHasher.validatePolicy("abcdef", minLength = 6, requireDigit = true))
        assertNotNull(PasswordHasher.validatePolicy("abc 123", minLength = 6, requireDigit = true))
        assertNull(PasswordHasher.validatePolicy("Chrono2026", minLength = 6, requireDigit = true))
    }

    @Test
    fun permissionGuard_defaultMatrixEnforcesSegregationOfDuties() {
        val matrix = PermissionGuard.defaultMatrix("16/12/2026 20:00:00")
        assertEquals(PermissionGuard.allRoles.size * PermissionGuard.allPermissionDefs.size, matrix.size)

        val adminFinance = matrix.first { it.role == "SYSTEM_ADMIN" && it.permissionKey == PermissionGuard.FINANCE_APPROVE }
        assertFalse(adminFinance.granted)
        assertTrue(adminFinance.lockedBySoD)

        val adminUsers = matrix.first { it.role == "SYSTEM_ADMIN" && it.permissionKey == PermissionGuard.ADMIN_USERS }
        assertTrue(adminUsers.granted)
        assertTrue(adminUsers.lockedBySoD)

        val ownerRbac = matrix.first { it.role == "STORE_OWNER" && it.permissionKey == PermissionGuard.ADMIN_RBAC }
        assertFalse(ownerRbac.granted)
        assertTrue(ownerRbac.lockedBySoD)

        val opsOutboundApprove = matrix.first { it.role == "OPERATIONS_STAFF" && it.permissionKey == PermissionGuard.OUTBOUND_APPROVE }
        assertFalse(opsOutboundApprove.granted)
        assertTrue(opsOutboundApprove.lockedBySoD)
    }
}

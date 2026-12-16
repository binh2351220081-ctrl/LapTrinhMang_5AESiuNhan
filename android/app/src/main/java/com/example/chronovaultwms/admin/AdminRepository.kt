package com.example.chronovaultwms.admin

import android.content.Context
import com.example.chronovaultwms.core.database.AuditLogEntity
import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.database.UserEntity
import com.example.chronovaultwms.core.network.ChronoVaultSocketClient
import com.example.chronovaultwms.core.network.WarehouseEventSyncManager
import com.example.chronovaultwms.core.security.DeviceNetworkUtils
import com.example.chronovaultwms.core.security.PasswordHasher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

sealed class AuthResult {
    data class Success(
        val user: UserEntity,
        val sessionId: String,
        val mustChangePassword: Boolean
    ) : AuthResult()

    data class Failure(
        val message: String,
        val isSecurityAlert: Boolean = false
    ) : AuthResult()
}

data class AdminOpResult<T>(
    val success: Boolean,
    val message: String,
    val data: T? = null
)

/**
 * Kho nghiệp vụ trung tâm cho Phân hệ Quản trị Hệ thống (SYSTEM_ADMIN - Cấp 1 & Cấp 2).
 */
class AdminRepository(
    private val context: Context,
    private val db: ChronoVaultDatabase
) {
    private val userDao = db.userDao()
    private val auditLogDao = db.auditLogDao()
    private val adminDao = db.adminDao()

    companion object {
        const val SETTING_MIN_PASSWORD_LEN = "security.min_password_length"
        const val SETTING_REQUIRE_DIGIT = "security.require_digit"
        const val SETTING_MAX_LOGIN_ATTEMPTS = "security.max_login_attempts"
        const val SETTING_LOCKOUT_MINUTES = "security.lockout_minutes"
        const val SETTING_SESSION_TIMEOUT_MINUTES = "security.session_timeout_minutes"
        const val SETTING_MAINTENANCE_MODE = "system.maintenance_mode"
        const val SETTING_DEFAULT_MOQ = "warehouse.default_moq"
        const val SETTING_MIN_STOCK_ALERT = "warehouse.min_stock_threshold"
        const val SETTING_TIMEZONE = "system.timezone"

        const val CATALOG_BRAND = "BRAND"
        const val CATALOG_CATEGORY = "CATEGORY"
        const val CATALOG_MOVEMENT = "MOVEMENT"
        const val CATALOG_UNIT = "UNIT"
    }

    private fun nowFormatted(): String =
        SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date())

    private fun nowShort(): String =
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())

    /**
     * Đảm bảo toàn bộ bảng quản trị có dữ liệu chuẩn ban đầu và nâng cấp mật khẩu cũ sang SHA-256 + salt.
     */
    suspend fun ensureInitialized() = withContext(Dispatchers.IO) {
        val now = nowFormatted()

        if (adminDao.countPermissions() == 0) {
            adminDao.insertPermissions(PermissionGuard.defaultMatrix(now))
        }

        if (adminDao.countSettings() == 0) {
            adminDao.insertSettings(defaultSettings(now))
        }

        if (adminDao.countCatalogItems() == 0) {
            adminDao.insertCatalogItems(defaultCatalogItems(now))
        }

        // Nâng cấp phân loại severity cho nhật ký kiểm toán trên CSDL đã tồn tại
        auditLogDao.upgradeLegacyRbacLogSeverity()
        if (auditLogDao.countLogsBySeverity("WARNING") == 0) {
            auditLogDao.insertLog(
                AuditLogEntity(
                    timestamp = now,
                    actorName = "Võ Công Tâm",
                    role = "WAREHOUSE_MANAGER",
                    action = "CẢNH_BÁO_TỒN_THẤP",
                    details = "Mẫu Patek Philippe Nautilus 5711/1R (PP-57111R001) còn 2 chiếc — chạm ngưỡng cảnh báo tồn tối thiểu.",
                    ipAddress = DeviceNetworkUtils.getTerminalSignature(),
                    severity = "WARNING",
                    module = "TV4_INVENTORY"
                )
            )
        }
        if (auditLogDao.countLogsBySeverity("SECURITY") == 0) {
            auditLogDao.insertLog(
                AuditLogEntity(
                    timestamp = now,
                    actorName = "Hệ thống Bảo mật",
                    role = "SYSTEM_ADMIN",
                    action = "KÍCH_HOẠT_BẢO_MẬT_SOD",
                    details = "Đã kích hoạt băm mật khẩu SHA-256 + salt, chính sách chống dò mật khẩu và rào chắn Bất kiêm nhiệm vụ (SoD).",
                    ipAddress = DeviceNetworkUtils.getTerminalSignature(),
                    severity = "SECURITY",
                    module = "TV1_ADMIN"
                )
            )
        }

        // Nâng cấp tự động các mật khẩu plaintext từ bản seed cũ sang SHA-256 + salt
        val users = userDao.getAllUsers()
        for (u in users) {
            if (!PasswordHasher.isHashed(u.password)) {
                userDao.updateUser(
                    u.copy(
                        password = PasswordHasher.hash(u.password),
                        createdAt = u.createdAt.ifBlank { now },
                        updatedAt = now
                    )
                )
            }
        }
    }

    private fun defaultSettings(now: String): List<SystemSettingEntity> = listOf(
        SystemSettingEntity(
            settingKey = SETTING_MIN_PASSWORD_LEN,
            settingValue = "6",
            groupName = "SECURITY",
            label = "Độ dài mật khẩu tối thiểu",
            description = "Áp dụng khi tạo mới, reset hoặc đổi mật khẩu tài khoản.",
            valueType = "INT",
            updatedAt = now
        ),
        SystemSettingEntity(
            settingKey = SETTING_REQUIRE_DIGIT,
            settingValue = "true",
            groupName = "SECURITY",
            label = "Bắt buộc có chữ số trong mật khẩu",
            description = "Yêu cầu mật khẩu có ít nhất 1 ký tự số (0-9).",
            valueType = "BOOL",
            updatedAt = now
        ),
        SystemSettingEntity(
            settingKey = SETTING_MAX_LOGIN_ATTEMPTS,
            settingValue = "5",
            groupName = "SECURITY",
            label = "Số lần đăng nhập sai tối đa",
            description = "Khóa tạm tài khoản nếu đăng nhập sai liên tiếp vượt ngưỡng.",
            valueType = "INT",
            updatedAt = now
        ),
        SystemSettingEntity(
            settingKey = SETTING_LOCKOUT_MINUTES,
            settingValue = "5",
            groupName = "SECURITY",
            label = "Thời gian khóa tạm (phút)",
            description = "Thời gian khóa tự động khi nhập sai mật khẩu quá giới hạn.",
            valueType = "INT",
            updatedAt = now
        ),
        SystemSettingEntity(
            settingKey = SETTING_SESSION_TIMEOUT_MINUTES,
            settingValue = "30",
            groupName = "SECURITY",
            label = "Hết hạn phiên khi không thao tác (phút)",
            description = "Tự động đăng xuất khi người dùng không hoạt động vượt ngưỡng.",
            valueType = "INT",
            updatedAt = now
        ),
        SystemSettingEntity(
            settingKey = SETTING_MAINTENANCE_MODE,
            settingValue = "false",
            groupName = "SYSTEM",
            label = "Chế độ bảo trì hệ thống",
            description = "Khi bật, chỉ Quản trị hệ thống (SYSTEM_ADMIN) mới được đăng nhập.",
            valueType = "BOOL",
            updatedAt = now
        ),
        SystemSettingEntity(
            settingKey = SETTING_TIMEZONE,
            settingValue = "GMT+7 (Asia/Ho_Chi_Minh)",
            groupName = "SYSTEM",
            label = "Múi giờ chuẩn hệ thống",
            description = "Dùng đồng bộ dấu thời gian chứng từ và Nhật ký kiểm toán.",
            valueType = "STRING",
            updatedAt = now
        ),
        SystemSettingEntity(
            settingKey = SETTING_DEFAULT_MOQ,
            settingValue = "2",
            groupName = "WAREHOUSE",
            label = "Số lượng đặt sỉ tối thiểu mặc định (MOQ)",
            description = "Áp dụng mặc định khi khai báo mẫu đồng hồ mới.",
            valueType = "INT",
            updatedAt = now
        ),
        SystemSettingEntity(
            settingKey = SETTING_MIN_STOCK_ALERT,
            settingValue = "5",
            groupName = "WAREHOUSE",
            label = "Ngưỡng cảnh báo tồn kho tối thiểu",
            description = "Cảnh báo cần nhập hàng khi tồn khả dụng thấp hơn ngưỡng.",
            valueType = "INT",
            updatedAt = now
        )
    )

    private fun defaultCatalogItems(now: String): List<MasterCatalogItemEntity> = listOf(
        // Thương hiệu
        MasterCatalogItemEntity(catalogType = CATALOG_BRAND, code = "RLX", name = "Rolex", extraInfo = "Thụy Sĩ", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_BRAND, code = "OMG", name = "Omega", extraInfo = "Thụy Sĩ", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_BRAND, code = "PP", name = "Patek Philippe", extraInfo = "Thụy Sĩ", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_BRAND, code = "AP", name = "Audemars Piguet", extraInfo = "Thụy Sĩ", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_BRAND, code = "CAR", name = "Cartier", extraInfo = "Pháp / Thụy Sĩ", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_BRAND, code = "GS", name = "Grand Seiko", extraInfo = "Nhật Bản", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_BRAND, code = "TUD", name = "Tudor", extraInfo = "Thụy Sĩ", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_BRAND, code = "IWC", name = "IWC Schaffhausen", extraInfo = "Thụy Sĩ", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_BRAND, code = "HUB", name = "Hublot", extraInfo = "Thụy Sĩ", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_BRAND, code = "BRT", name = "Breitling", extraInfo = "Thụy Sĩ", updatedAt = now),
        // Phân loại
        MasterCatalogItemEntity(catalogType = CATALOG_CATEGORY, code = "DIVER", name = "Diver", extraInfo = "Đồng hồ lặn chuyên dụng", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_CATEGORY, code = "CHRONO", name = "Chronograph", extraInfo = "Bấm giờ thể thao", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_CATEGORY, code = "DRESS", name = "Dress", extraInfo = "Lịch lãm cổ điển", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_CATEGORY, code = "SPORT", name = "Luxury Sports", extraInfo = "Thể thao xa xỉ", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_CATEGORY, code = "COMP", name = "Complications", extraInfo = "Cơ khí phức tạp", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_CATEGORY, code = "PILOT", name = "Pilot", extraInfo = "Hàng không", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_CATEGORY, code = "GMT", name = "GMT", extraInfo = "Đa múi giờ", updatedAt = now),
        // Bộ máy
        MasterCatalogItemEntity(catalogType = CATALOG_MOVEMENT, code = "AUTO", name = "Automatic", extraInfo = "Cơ tự động", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_MOVEMENT, code = "QUARTZ", name = "Quartz", extraInfo = "Pin thạch anh", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_MOVEMENT, code = "SPRING", name = "Spring Drive", extraInfo = "Lai cơ - điện tử", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_MOVEMENT, code = "SOLAR", name = "Solar", extraInfo = "Năng lượng ánh sáng", updatedAt = now),
        // Đơn vị tính & quy đổi
        MasterCatalogItemEntity(catalogType = CATALOG_UNIT, code = "PCS", name = "Chiếc", extraInfo = "ĐVT cơ sở (1)", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_UNIT, code = "BOX", name = "Hộp nguyên", extraInfo = "1 Hộp = 5 Chiếc", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_UNIT, code = "CASE", name = "Thùng carton", extraInfo = "1 Thùng = 10 Chiếc", updatedAt = now),
        MasterCatalogItemEntity(catalogType = CATALOG_UNIT, code = "LOT", name = "Lô phân phối", extraInfo = "1 Lô = 20 Chiếc", updatedAt = now)
    )

    suspend fun getSettingInt(key: String, defaultValue: Int): Int = withContext(Dispatchers.IO) {
        adminDao.getSetting(key)?.settingValue?.toIntOrNull() ?: defaultValue
    }

    suspend fun getSettingBool(key: String, defaultValue: Boolean): Boolean = withContext(Dispatchers.IO) {
        adminDao.getSetting(key)?.settingValue?.lowercase(Locale.ROOT)?.let {
            it == "true" || it == "1" || it == "yes"
        } ?: defaultValue
    }

    suspend fun recordAudit(
        actorName: String,
        role: String,
        action: String,
        details: String,
        severity: String = "INFO",
        module: String = "TV1_ADMIN",
        beforeValue: String = "",
        afterValue: String = ""
    ) = withContext(Dispatchers.IO) {
        auditLogDao.insertLog(
            AuditLogEntity(
                timestamp = nowFormatted(),
                actorName = actorName,
                role = role,
                action = action,
                details = details,
                ipAddress = DeviceNetworkUtils.getTerminalSignature(),
                severity = severity,
                module = module,
                beforeValue = beforeValue,
                afterValue = afterValue
            )
        )
    }

    /**
     * Xác thực đăng nhập chuẩn Cấp 2:
     * - Kiểm tra Chế độ bảo trì (chỉ SYSTEM_ADMIN vào được)
     * - Kiểm tra trạng thái LOCKED & khóa tạm thời do nhập sai
     * - Xác minh mật khẩu SHA-256 + salt (tự nâng cấp nếu còn plaintext)
     * - Ghi Audit Log với IP/thiết bị thực, tạo UserSessionEntity & đẩy sự kiện Socket
     */
    suspend fun authenticate(usernameInput: String, passwordInput: String): AuthResult = withContext(Dispatchers.IO) {
        ensureInitialized()
        val cleanUser = usernameInput.trim()
        val cleanPass = passwordInput.trim()

        if (cleanUser.isEmpty() || cleanPass.isEmpty()) {
            return@withContext AuthResult.Failure("Vui lòng nhập đầy đủ tên đăng nhập và mật khẩu.")
        }

        val user = userDao.getUserByUsername(cleanUser)
        if (user == null) {
            recordAudit(
                actorName = cleanUser,
                role = "GUEST",
                action = "ĐĂNG_NHẬP_THẤT_BẠI",
                details = "Tài khoản @$cleanUser không tồn tại trong hệ thống.",
                severity = "WARNING"
            )
            WarehouseEventSyncManager.recordClientError(
                context = context,
                module = WarehouseEventSyncManager.MODULE_TV1,
                eventType = "TV1_LOGIN_FAILED",
                aggregateId = cleanUser,
                actorName = cleanUser,
                errorMessage = "Đăng nhập thất bại: Tài khoản @$cleanUser không tồn tại",
                severity = "WARN",
                persistAuditLog = false
            )
            return@withContext AuthResult.Failure("Sai tên đăng nhập hoặc mật khẩu!")
        }

        // Kiểm tra Chế độ bảo trì
        val maintenanceOn = getSettingBool(SETTING_MAINTENANCE_MODE, false)
        if (maintenanceOn && user.role != "SYSTEM_ADMIN") {
            recordAudit(
                actorName = user.fullName,
                role = user.role,
                action = "CHẶN_BẢO_TRÌ",
                details = "Từ chối đăng nhập @${user.username} do hệ thống đang bật Chế độ bảo trì.",
                severity = "WARNING"
            )
            return@withContext AuthResult.Failure(
                "Hệ thống đang trong Chế độ bảo trì. Chỉ Quản trị hệ thống (SYSTEM_ADMIN) mới được phép đăng nhập."
            )
        }

        // Kiểm tra trạng thái khóa cứng bởi Admin
        if (user.status.equals("LOCKED", ignoreCase = true)) {
            recordAudit(
                actorName = user.fullName,
                role = user.role,
                action = "ĐĂNG_NHẬP_TÀI_KHOẢN_BỊ_KHÓA",
                details = "Tài khoản @${user.username} đang ở trạng thái LOCKED, chặn truy cập.",
                severity = "SECURITY"
            )
            WarehouseEventSyncManager.recordClientError(
                context = context,
                module = WarehouseEventSyncManager.MODULE_TV1,
                eventType = "TV1_LOGIN_BLOCKED_LOCKED",
                aggregateId = user.username,
                actorName = user.fullName,
                errorMessage = "Chặn đăng nhập tài khoản bị khóa: @${user.username}",
                severity = "ERROR",
                persistAuditLog = false
            )
            return@withContext AuthResult.Failure(
                "Tài khoản @${user.username} đã bị Quản trị hệ thống khóa. Vui lòng liên hệ Admin.",
                isSecurityAlert = true
            )
        }

        // Kiểm tra khóa tạm do nhập sai nhiều lần
        val nowMillis = System.currentTimeMillis()
        if (user.lockedUntilMillis > nowMillis) {
            val remainMin = ((user.lockedUntilMillis - nowMillis) / 60_000L).coerceAtLeast(1L)
            return@withContext AuthResult.Failure(
                "Tài khoản đang bị khóa tạm do nhập sai mật khẩu quá số lần cho phép. Thử lại sau khoảng $remainMin phút.",
                isSecurityAlert = true
            )
        }

        // Xác minh mật khẩu
        if (!PasswordHasher.verify(cleanPass, user.password)) {
            val maxAttempts = getSettingInt(SETTING_MAX_LOGIN_ATTEMPTS, 5).coerceAtLeast(2)
            val lockMinutes = getSettingInt(SETTING_LOCKOUT_MINUTES, 5).coerceAtLeast(1)
            val newAttempts = user.failedLoginAttempts + 1
            val lockUntil = if (newAttempts >= maxAttempts) {
                nowMillis + lockMinutes * 60_000L
            } else {
                0L
            }
            userDao.updateUser(
                user.copy(
                    failedLoginAttempts = newAttempts,
                    lockedUntilMillis = lockUntil,
                    updatedAt = nowFormatted()
                )
            )
            val isLockedNow = lockUntil > 0L
            val sev = if (isLockedNow) "SECURITY" else "WARNING"
            val msg = if (isLockedNow) {
                "Sai mật khẩu $newAttempts/$maxAttempts lần. Tài khoản @${user.username} đã bị khóa tạm $lockMinutes phút!"
            } else {
                "Sai mật khẩu! (Lần $newAttempts/$maxAttempts)"
            }
            recordAudit(
                actorName = user.fullName,
                role = user.role,
                action = if (isLockedNow) "KHÓA_TẠM_BRUTE_FORCE" else "ĐĂNG_NHẬP_SAI_MẬT_KHẨU",
                details = msg,
                severity = sev
            )
            WarehouseEventSyncManager.recordClientError(
                context = context,
                module = WarehouseEventSyncManager.MODULE_TV1,
                eventType = if (isLockedNow) "TV1_ACCOUNT_TEMP_LOCKED" else "TV1_LOGIN_FAILED",
                aggregateId = user.username,
                actorName = user.fullName,
                errorMessage = msg,
                severity = if (isLockedNow) "ERROR" else "WARN",
                persistAuditLog = false
            )
            return@withContext AuthResult.Failure(msg, isSecurityAlert = isLockedNow)
        }

        // Đăng nhập thành công -> nâng cấp hash nếu cần, reset bộ đếm sai, tạo phiên mới
        val hashedPassword = if (PasswordHasher.isHashed(user.password)) user.password else PasswordHasher.hash(cleanPass)
        val nowStr = nowFormatted()
        val updatedUser = user.copy(
            password = hashedPassword,
            failedLoginAttempts = 0,
            lockedUntilMillis = 0L,
            lastLoginAt = nowStr,
            updatedAt = nowStr
        )
        userDao.updateUser(updatedUser)

        val sessionId = "SES-${UUID.randomUUID().toString().take(8).uppercase(Locale.ROOT)}"
        val sessionEntity = UserSessionEntity(
            sessionId = sessionId,
            userId = updatedUser.userId,
            username = updatedUser.username,
            fullName = updatedUser.fullName,
            role = updatedUser.role,
            deviceInfo = DeviceNetworkUtils.getDeviceLabel(),
            ipAddress = DeviceNetworkUtils.getLocalIpAddress(),
            startedAt = nowShort(),
            lastActiveAtMillis = nowMillis,
            status = "ACTIVE"
        )
        adminDao.insertSession(sessionEntity)

        recordAudit(
            actorName = updatedUser.fullName,
            role = updatedUser.role,
            action = "ĐĂNG_NHẬP",
            details = "Đăng nhập thành công (@${updatedUser.username}, phiên $sessionId).",
            severity = "INFO"
        )

        WarehouseEventSyncManager.recordAndSync(
            context = context,
            module = WarehouseEventSyncManager.MODULE_TV1,
            eventType = "TV1_USER_LOGIN",
            aggregateId = updatedUser.username,
            actorName = updatedUser.fullName,
            summary = "Đăng nhập hệ thống (${updatedUser.role}) · phiên $sessionId",
            extras = mapOf(
                "role" to updatedUser.role,
                "userId" to updatedUser.userId,
                "sessionId" to sessionId
            )
        )

        AuthResult.Success(
            user = updatedUser,
            sessionId = sessionId,
            mustChangePassword = updatedUser.mustChangePassword
        )
    }

    private fun <T> failOp(
        eventType: String,
        aggregateId: String,
        actorName: String,
        message: String,
        isSecurity: Boolean = false
    ): AdminOpResult<T> {
        WarehouseEventSyncManager.recordClientError(
            context = context,
            module = WarehouseEventSyncManager.MODULE_TV1,
            eventType = eventType,
            aggregateId = aggregateId.ifBlank { "TV1_ADMIN" },
            actorName = actorName,
            errorMessage = message,
            severity = if (isSecurity) "ERROR" else "WARN",
            persistAuditLog = true
        )
        return AdminOpResult(false, message)
    }

    suspend fun changeOwnPassword(
        userId: String,
        newPlainPassword: String,
        actorName: String,
        actorRole: String
    ): AdminOpResult<Unit> = withContext(Dispatchers.IO) {
        val minLen = getSettingInt(SETTING_MIN_PASSWORD_LEN, 6)
        val reqDigit = getSettingBool(SETTING_REQUIRE_DIGIT, true)
        PasswordHasher.validatePolicy(newPlainPassword, minLen, reqDigit)?.let {
            return@withContext failOp("TV1_PASSWORD_INVALID", userId, actorName, "Đổi mật khẩu thất bại: $it")
        }
        val user = userDao.getUserById(userId)
            ?: return@withContext failOp("TV1_USER_NOT_FOUND", userId, actorName, "Không tìm thấy tài khoản.")
        userDao.updateUser(
            user.copy(
                password = PasswordHasher.hash(newPlainPassword),
                mustChangePassword = false,
                updatedAt = nowFormatted()
            )
        )
        recordAudit(
            actorName = actorName,
            role = actorRole,
            action = "ĐỔI_MẬT_KHẨU",
            details = "Người dùng @${user.username} đã cập nhật mật khẩu mới.",
            severity = "INFO"
        )
        AdminOpResult(true, "Đã cập nhật mật khẩu mới thành công.")
    }

    // ==================== 1. QUẢN TRỊ TÀI KHOẢN (IAM) ====================

    suspend fun createUser(
        username: String,
        fullName: String,
        email: String,
        department: String,
        role: String,
        initialPassword: String,
        mustChangePassword: Boolean,
        actorName: String,
        actorRole: String
    ): AdminOpResult<UserEntity> = withContext(Dispatchers.IO) {
        val cleanUser = username.trim().lowercase(Locale.ROOT)
        val cleanName = fullName.trim()
        val cleanEmail = email.trim()
        val cleanDept = department.trim().ifBlank { PermissionGuard.roleDisplayNames[role] ?: role }

        if (!cleanUser.matches(Regex("^[a-z0-9_.-]{3,32}$"))) {
            return@withContext failOp("TV1_USER_CREATE_INVALID", cleanUser, actorName, "Username chỉ gồm chữ thường, số, dấu _ . - (3-32 ký tự).")
        }
        if (cleanName.isEmpty()) {
            return@withContext failOp("TV1_USER_CREATE_INVALID", cleanUser, actorName, "Họ và tên không được để trống.")
        }
        if (!cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            return@withContext failOp("TV1_USER_CREATE_INVALID", cleanUser, actorName, "Địa chỉ email không hợp lệ.")
        }
        if (role !in PermissionGuard.allRoles) {
            return@withContext failOp("TV1_USER_CREATE_INVALID", cleanUser, actorName, "Vai trò không hợp lệ.")
        }
        val minLen = getSettingInt(SETTING_MIN_PASSWORD_LEN, 6)
        val reqDigit = getSettingBool(SETTING_REQUIRE_DIGIT, true)
        PasswordHasher.validatePolicy(initialPassword, minLen, reqDigit)?.let {
            return@withContext failOp("TV1_USER_CREATE_INVALID", cleanUser, actorName, "Tạo tài khoản @$cleanUser thất bại: $it")
        }
        if (userDao.getUserByUsername(cleanUser) != null) {
            return@withContext failOp("TV1_USER_DUPLICATE", cleanUser, actorName, "Tên đăng nhập @$cleanUser đã tồn tại!")
        }

        val existing = userDao.getAllUsers()
        val nextNum = existing
            .mapNotNull { it.userId.removePrefix("USR-").toIntOrNull() }
            .maxOrNull()?.plus(1) ?: (existing.size + 1)
        val newId = "USR-${nextNum.toString().padStart(3, '0')}"
        val now = nowFormatted()

        val created = UserEntity(
            userId = newId,
            username = cleanUser,
            password = PasswordHasher.hash(initialPassword),
            fullName = cleanName,
            role = role,
            department = cleanDept,
            email = cleanEmail,
            status = "ACTIVE",
            mustChangePassword = mustChangePassword,
            createdAt = now,
            updatedAt = now
        )
        userDao.insert(created)

        recordAudit(
            actorName = actorName,
            role = actorRole,
            action = "TẠO_TÀI_KHOẢN",
            details = "Tạo tài khoản @$cleanUser ($cleanName) với vai trò $role.",
            severity = "INFO",
            afterValue = "userId=$newId, role=$role, status=ACTIVE, email=$cleanEmail"
        )
        WarehouseEventSyncManager.recordAndSync(
            context = context,
            module = WarehouseEventSyncManager.MODULE_TV1,
            eventType = "TV1_USER_CREATED",
            aggregateId = newId,
            actorName = actorName,
            summary = "Tạo tài khoản @$cleanUser ($role)",
            extras = mapOf("username" to cleanUser, "role" to role, "email" to cleanEmail)
        )
        AdminOpResult(true, "Đã tạo tài khoản @$cleanUser ($newId).", created)
    }

    suspend fun updateUserProfileAndRole(
        targetUserId: String,
        currentActorUserId: String,
        newFullName: String,
        newEmail: String,
        newDepartment: String,
        newRole: String,
        actorName: String,
        actorRole: String
    ): AdminOpResult<UserEntity> = withContext(Dispatchers.IO) {
        val target = userDao.getUserById(targetUserId)
            ?: return@withContext AdminOpResult(false, "Không tìm thấy tài khoản.")
        if (newFullName.trim().isEmpty()) {
            return@withContext failOp("TV1_USER_UPDATE_INVALID", targetUserId, actorName, "Họ và tên không được để trống.")
        }
        if (!newEmail.contains("@")) {
            return@withContext failOp("TV1_USER_UPDATE_INVALID", targetUserId, actorName, "Email không hợp lệ.")
        }
        if (newRole !in PermissionGuard.allRoles) {
            return@withContext failOp("TV1_USER_UPDATE_INVALID", targetUserId, actorName, "Vai trò không hợp lệ.")
        }

        // Bảo vệ Admin cuối cùng và chống tự hạ quyền chính mình
        if (target.role == "SYSTEM_ADMIN" && newRole != "SYSTEM_ADMIN") {
            if (target.userId == currentActorUserId) {
                return@withContext failOp("TV1_ADMIN_GUARD_DENIED", targetUserId, actorName, "Không thể tự hạ vai trò Quản trị của chính mình.", isSecurity = true)
            }
            val activeAdmins = userDao.countActiveUsersByRole("SYSTEM_ADMIN")
            if (activeAdmins <= 1) {
                return@withContext failOp("TV1_ADMIN_GUARD_DENIED", targetUserId, actorName, "Hệ thống phải duy trì ít nhất 1 Quản trị hệ thống đang hoạt động.", isSecurity = true)
            }
        }

        val beforeStr = "name=${target.fullName}, role=${target.role}, email=${target.email}, dept=${target.department}"
        val updated = target.copy(
            fullName = newFullName.trim(),
            email = newEmail.trim(),
            department = newDepartment.trim().ifBlank { target.department },
            role = newRole,
            updatedAt = nowFormatted()
        )
        userDao.updateUser(updated)

        val afterStr = "name=${updated.fullName}, role=${updated.role}, email=${updated.email}, dept=${updated.department}"
        recordAudit(
            actorName = actorName,
            role = actorRole,
            action = if (target.role != newRole) "ĐỔI_VAI_TRÒ_TÀI_KHOẢN" else "CẬP_NHẬT_TÀI_KHOẢN",
            details = "Cập nhật hồ sơ @${updated.username} (vai trò: ${updated.role}).",
            severity = if (target.role != newRole) "SECURITY" else "INFO",
            beforeValue = beforeStr,
            afterValue = afterStr
        )
        WarehouseEventSyncManager.recordAndSync(
            context = context,
            module = WarehouseEventSyncManager.MODULE_TV1,
            eventType = "TV1_USER_UPDATED",
            aggregateId = updated.userId,
            actorName = actorName,
            summary = "Cập nhật @${updated.username} (${updated.role})",
            extras = mapOf("username" to updated.username, "role" to updated.role, "email" to updated.email)
        )
        AdminOpResult(true, "Đã cập nhật thông tin tài khoản @${updated.username}.", updated)
    }

    suspend fun toggleUserLock(
        targetUserId: String,
        currentActorUserId: String,
        actorName: String,
        actorRole: String
    ): AdminOpResult<UserEntity> = withContext(Dispatchers.IO) {
        val target = userDao.getUserById(targetUserId)
            ?: return@withContext AdminOpResult(false, "Không tìm thấy tài khoản.")
        val willLock = !target.status.equals("LOCKED", ignoreCase = true)

        if (willLock) {
            if (target.userId == currentActorUserId) {
                return@withContext failOp("TV1_ADMIN_LOCK_DENIED", targetUserId, actorName, "Không thể tự khóa tài khoản Quản trị đang đăng nhập.", isSecurity = true)
            }
            if (target.role == "SYSTEM_ADMIN" && userDao.countActiveUsersByRole("SYSTEM_ADMIN") <= 1) {
                return@withContext failOp("TV1_ADMIN_LOCK_DENIED", targetUserId, actorName, "Không thể khóa tài khoản SYSTEM_ADMIN hoạt động cuối cùng.", isSecurity = true)
            }
        }

        val newStatus = if (willLock) "LOCKED" else "ACTIVE"
        val updated = target.copy(
            status = newStatus,
            failedLoginAttempts = if (!willLock) 0 else target.failedLoginAttempts,
            lockedUntilMillis = if (!willLock) 0L else target.lockedUntilMillis,
            updatedAt = nowFormatted()
        )
        userDao.updateUser(updated)

        if (willLock) {
            adminDao.revokeActiveSessionsForUser(
                userId = target.userId,
                revokedBy = actorName,
                reason = "Tài khoản bị Quản trị hệ thống khóa."
            )
        }

        recordAudit(
            actorName = actorName,
            role = actorRole,
            action = if (willLock) "KHÓA_TÀI_KHOẢN" else "MỞ_KHÓA_TÀI_KHOẢN",
            details = "${if (willLock) "Khóa" else "Mở khóa"} tài khoản @${target.username} (${target.fullName}).",
            severity = "SECURITY",
            beforeValue = "status=${target.status}",
            afterValue = "status=$newStatus"
        )

        // Gửi lệnh khóa/mở khóa qua TCP Socket để đá phiên đang chạy trên máy khác
        val socketNote = sendAdminSocketCommand(
            command = if (willLock) "ADMIN_LOCK_USER ${target.username}" else "ADMIN_UNLOCK_USER ${target.username}",
            actorName = actorName
        )

        WarehouseEventSyncManager.recordAndSync(
            context = context,
            module = WarehouseEventSyncManager.MODULE_TV1,
            eventType = if (willLock) "TV1_USER_LOCKED" else "TV1_USER_UNLOCKED",
            aggregateId = target.userId,
            actorName = actorName,
            summary = "${if (willLock) "Khóa" else "Mở khóa"} @${target.username}",
            extras = mapOf("username" to target.username, "status" to newStatus)
        )

        val suffix = if (socketNote.isNotBlank()) " ($socketNote)" else ""
        AdminOpResult(
            true,
            "Đã ${if (willLock) "khóa" else "mở khóa"} tài khoản @${target.username}$suffix.",
            updated
        )
    }

    suspend fun resetUserPassword(
        targetUserId: String,
        tempPassword: String,
        requireChangeNextLogin: Boolean,
        actorName: String,
        actorRole: String
    ): AdminOpResult<Unit> = withContext(Dispatchers.IO) {
        val target = userDao.getUserById(targetUserId)
            ?: return@withContext AdminOpResult(false, "Không tìm thấy tài khoản.")
        val minLen = getSettingInt(SETTING_MIN_PASSWORD_LEN, 6)
        val reqDigit = getSettingBool(SETTING_REQUIRE_DIGIT, true)
        PasswordHasher.validatePolicy(tempPassword, minLen, reqDigit)?.let {
            return@withContext failOp("TV1_RESET_PW_INVALID", targetUserId, actorName, "Reset mật khẩu @${target.username} thất bại: $it")
        }

        userDao.updateUser(
            target.copy(
                password = PasswordHasher.hash(tempPassword),
                mustChangePassword = requireChangeNextLogin,
                failedLoginAttempts = 0,
                lockedUntilMillis = 0L,
                updatedAt = nowFormatted()
            )
        )
        recordAudit(
            actorName = actorName,
            role = actorRole,
            action = "RESET_MẬT_KHẨU",
            details = "Đặt lại mật khẩu cho @${target.username} (bắt buộc đổi lần sau: $requireChangeNextLogin).",
            severity = "SECURITY"
        )
        WarehouseEventSyncManager.recordAndSync(
            context = context,
            module = WarehouseEventSyncManager.MODULE_TV1,
            eventType = "TV1_USER_PASSWORD_RESET",
            aggregateId = target.userId,
            actorName = actorName,
            summary = "Reset mật khẩu tài khoản @${target.username}"
        )
        AdminOpResult(true, "Đã đặt lại mật khẩu cho @${target.username}.")
    }

    // ==================== 2. MA TRẬN PHÂN QUYỀN ĐỘNG (RBAC) ====================

    suspend fun toggleRolePermission(
        role: String,
        permissionKey: String,
        grant: Boolean,
        actorName: String,
        actorRole: String
    ): AdminOpResult<RolePermissionEntity> = withContext(Dispatchers.IO) {
        val current = adminDao.getPermission(role, permissionKey)
            ?: return@withContext AdminOpResult(false, "Không tìm thấy mục quyền $permissionKey.")
        if (current.lockedBySoD) {
            val sodMsg = current.sodReason.ifBlank { "Quyền này bị khóa theo nguyên tắc Bất kiêm nhiệm vụ (SoD)." }
            return@withContext failOp("RBAC_SOD_BLOCKED", "$role:$permissionKey", actorName, sodMsg, isSecurity = true)
        }
        val updated = current.copy(
            granted = grant,
            updatedBy = actorName,
            updatedAt = nowFormatted()
        )
        adminDao.updatePermission(updated)
        recordAudit(
            actorName = actorName,
            role = actorRole,
            action = "CẬP_NHẬT_RBAC",
            details = "${if (grant) "Cấp" else "Thu hồi"} quyền [${current.label}] cho vai trò $role.",
            severity = "SECURITY",
            beforeValue = "$role.$permissionKey=${current.granted}",
            afterValue = "$role.$permissionKey=$grant"
        )
        WarehouseEventSyncManager.recordAndSync(
            context = context,
            module = WarehouseEventSyncManager.MODULE_TV1,
            eventType = "RBAC_PERMISSION_UPDATED",
            aggregateId = "$role:$permissionKey",
            actorName = actorName,
            summary = "${if (grant) "Bật" else "Tắt"} $permissionKey cho $role",
            extras = mapOf("role" to role, "permissionKey" to permissionKey, "granted" to grant)
        )
        AdminOpResult(true, "Đã cập nhật quyền [${current.label}] cho $role.", updated)
    }

    // ==================== 3. QUẢN LÝ PHIÊN & THU HỒI TỪ XA ====================

    suspend fun markSessionLoggedOut(sessionId: String?, actorName: String) = withContext(Dispatchers.IO) {
        if (sessionId.isNullOrBlank()) return@withContext
        adminDao.updateSessionStatus(sessionId, "LOGGED_OUT", actorName, "Người dùng tự đăng xuất")
    }

    suspend fun revokeSession(
        sessionId: String,
        targetUsername: String,
        reason: String,
        actorName: String,
        actorRole: String
    ): AdminOpResult<Unit> = withContext(Dispatchers.IO) {
        val cleanReason = reason.trim().ifBlank { "Quản trị hệ thống thu hồi phiên" }
        adminDao.updateSessionStatus(sessionId, "REVOKED", actorName, cleanReason)

        recordAudit(
            actorName = actorName,
            role = actorRole,
            action = "THU_HỒI_PHIÊN",
            details = "Thu hồi phiên $sessionId của @$targetUsername. Lý do: $cleanReason",
            severity = "SECURITY",
            beforeValue = "status=ACTIVE",
            afterValue = "status=REVOKED"
        )

        val socketNote = sendAdminSocketCommand(
            command = "ADMIN_REVOKE_SESSION $sessionId",
            actorName = actorName
        )

        WarehouseEventSyncManager.recordAndSync(
            context = context,
            module = WarehouseEventSyncManager.MODULE_TV1,
            eventType = "TV1_SESSION_REVOKED",
            aggregateId = sessionId,
            actorName = actorName,
            summary = "Thu hồi phiên $sessionId (@$targetUsername)",
            extras = mapOf("sessionId" to sessionId, "username" to targetUsername, "reason" to cleanReason)
        )
        val suffix = if (socketNote.isNotBlank()) " ($socketNote)" else ""
        AdminOpResult(true, "Đã thu hồi phiên $sessionId$suffix.")
    }

    suspend fun revokeAllOtherSessions(
        keepSessionId: String,
        actorName: String,
        actorRole: String
    ): AdminOpResult<Int> = withContext(Dispatchers.IO) {
        val count = adminDao.revokeAllOtherActiveSessions(
            keepSessionId = keepSessionId,
            revokedBy = actorName,
            reason = "Thu hồi hàng loạt bởi Quản trị hệ thống"
        )
        recordAudit(
            actorName = actorName,
            role = actorRole,
            action = "THU_HỒI_TOÀN_BỘ_PHIÊN",
            details = "Đã thu hồi $count phiên hoạt động khác trên hệ thống.",
            severity = "SECURITY"
        )
        sendAdminSocketCommand(
            command = "ADMIN_REVOKE_ALL_EXCEPT $keepSessionId",
            actorName = actorName
        )
        AdminOpResult(true, "Đã thu hồi $count phiên khác.", count)
    }

    suspend fun queryRemoteSocketSessions(actorName: String): AdminOpResult<List<RemoteSocketSession>> =
        withContext(Dispatchers.IO) {
            val cfg = WarehouseEventSyncManager.loadConfig(context)
                ?: return@withContext AdminOpResult(false, "Chưa cấu hình IP/Port TCP Socket Server.")
            return@withContext try {
                val res = ChronoVaultSocketClient.sendStringPacket(
                    host = cfg.host,
                    port = cfg.port,
                    token = cfg.token,
                    text = "ADMIN_LIST_SESSIONS",
                    actorName = actorName,
                    module = WarehouseEventSyncManager.MODULE_TV1
                )
                if (!res.success) {
                    return@withContext AdminOpResult(false, res.message)
                }
                val arr = res.data?.getAsJsonArray("sessions")
                val list = mutableListOf<RemoteSocketSession>()
                if (arr != null) {
                    for (el in arr) {
                        val obj = el.asJsonObject
                        list.add(
                            RemoteSocketSession(
                                clientEndpoint = obj.get("clientEndpoint")?.asString.orEmpty(),
                                sessionId = obj.get("sessionId")?.asString.orEmpty(),
                                username = obj.get("username")?.asString.orEmpty(),
                                actorName = obj.get("actorName")?.asString.orEmpty(),
                                role = obj.get("role")?.asString.orEmpty(),
                                deviceInfo = obj.get("deviceInfo")?.asString.orEmpty(),
                                lastSeen = obj.get("lastSeen")?.asString.orEmpty()
                            )
                        )
                    }
                }
                AdminOpResult(true, "Đang có ${list.size} kết nối trực tuyến trên Socket Server.", list)
            } catch (e: Exception) {
                AdminOpResult(false, "Không kết nối được Socket Server: ${e.message}")
            }
        }

    // ==================== 4. CẤU HÌNH HỆ THỐNG & DANH MỤC NỀN ====================

    suspend fun updateSetting(
        key: String,
        newValue: String,
        actorName: String,
        actorRole: String
    ): AdminOpResult<SystemSettingEntity> = withContext(Dispatchers.IO) {
        val current = adminDao.getSetting(key)
            ?: return@withContext AdminOpResult(false, "Không tìm thấy tham số $key.")
        val cleanVal = newValue.trim()
        when (current.valueType) {
            "INT" -> {
                val parsed = cleanVal.toIntOrNull()
                if (parsed == null || parsed < 1) {
                    return@withContext failOp("TV1_SETTING_INVALID", key, actorName, "Giá trị của [${current.label}] phải là số nguyên dương.")
                }
            }
            "BOOL" -> {
                if (cleanVal !in setOf("true", "false")) {
                    return@withContext failOp("TV1_SETTING_INVALID", key, actorName, "Giá trị boolean không hợp lệ.")
                }
            }
            else -> {
                if (cleanVal.isEmpty()) {
                    return@withContext failOp("TV1_SETTING_INVALID", key, actorName, "Giá trị của [${current.label}] không được để trống.")
                }
            }
        }

        val updated = current.copy(
            settingValue = cleanVal,
            updatedBy = actorName,
            updatedAt = nowFormatted()
        )
        adminDao.upsertSetting(updated)

        recordAudit(
            actorName = actorName,
            role = actorRole,
            action = "CẬP_NHẬT_CẤU_HÌNH",
            details = "Thay đổi tham số [${current.label}]: '${current.settingValue}' → '$cleanVal'.",
            severity = if (key == SETTING_MAINTENANCE_MODE || current.groupName == "SECURITY") "SECURITY" else "INFO",
            beforeValue = "${current.settingKey}=${current.settingValue}",
            afterValue = "${current.settingKey}=$cleanVal"
        )

        if (key == SETTING_MAINTENANCE_MODE) {
            val modeFlag = if (cleanVal == "true") "ON" else "OFF"
            sendAdminSocketCommand("ADMIN_MAINTENANCE $modeFlag", actorName)
        }

        WarehouseEventSyncManager.recordAndSync(
            context = context,
            module = WarehouseEventSyncManager.MODULE_TV1,
            eventType = "TV1_SETTING_UPDATED",
            aggregateId = key,
            actorName = actorName,
            summary = "${current.label} = $cleanVal",
            extras = mapOf("settingKey" to key, "settingValue" to cleanVal)
        )
        AdminOpResult(true, "Đã lưu cấu hình [${current.label}].", updated)
    }

    suspend fun addMasterCatalogItem(
        catalogType: String,
        code: String,
        name: String,
        extraInfo: String,
        actorName: String,
        actorRole: String
    ): AdminOpResult<Unit> = withContext(Dispatchers.IO) {
        val cleanCode = code.trim().uppercase(Locale.ROOT)
        val cleanName = name.trim()
        if (cleanCode.isEmpty() || cleanName.isEmpty()) {
            return@withContext failOp("TV1_CATALOG_INVALID", catalogType, actorName, "Vui lòng nhập đầy đủ Mã và Tên danh mục.")
        }
        adminDao.upsertCatalogItem(
            MasterCatalogItemEntity(
                catalogType = catalogType,
                code = cleanCode,
                name = cleanName,
                extraInfo = extraInfo.trim(),
                active = true,
                updatedAt = nowFormatted()
            )
        )
        recordAudit(
            actorName = actorName,
            role = actorRole,
            action = "THÊM_DANH_MỤC_NỀN",
            details = "Thêm mục [$catalogType] $cleanCode - $cleanName (${extraInfo.trim()}).",
            severity = "INFO"
        )
        AdminOpResult(true, "Đã thêm danh mục $cleanName.")
    }

    suspend fun toggleCatalogItemActive(
        item: MasterCatalogItemEntity,
        actorName: String,
        actorRole: String
    ): AdminOpResult<Unit> = withContext(Dispatchers.IO) {
        val updated = item.copy(active = !item.active, updatedAt = nowFormatted())
        adminDao.updateCatalogItem(updated)
        recordAudit(
            actorName = actorName,
            role = actorRole,
            action = "CẬP_NHẬT_DANH_MỤC_NỀN",
            details = "${if (updated.active) "Kích hoạt" else "Ẩn"} danh mục [${item.catalogType}] ${item.name}.",
            severity = "INFO",
            beforeValue = "active=${item.active}",
            afterValue = "active=${updated.active}"
        )
        AdminOpResult(true, "Đã ${if (updated.active) "kích hoạt" else "ẩn"} ${item.name}.")
    }

    // ==================== 5. XUẤT AUDIT LOG CSV & GỬI SOCKET ====================

    suspend fun exportAuditLogsCsv(
        logs: List<AuditLogEntity>,
        actorName: String,
        actorRole: String,
        uploadToSocket: Boolean
    ): AdminOpResult<File> = withContext(Dispatchers.IO) {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "ChronoVault_AuditLog_$ts.csv"
        val dir = File(context.filesDir, "audit_exports").apply { mkdirs() }
        val file = File(dir, fileName)

        fun csvCell(v: String): String = "\"${v.replace("\"", "\"\"").replace("\n", " ")}\""

        val sb = StringBuilder()
        sb.appendLine("LogId,Timestamp,Severity,Module,Actor,Role,Action,Details,BeforeValue,AfterValue,Terminal")
        for (l in logs) {
            sb.append(l.logId).append(',')
                .append(csvCell(l.timestamp)).append(',')
                .append(csvCell(l.severity)).append(',')
                .append(csvCell(l.module)).append(',')
                .append(csvCell(l.actorName)).append(',')
                .append(csvCell(l.role)).append(',')
                .append(csvCell(l.action)).append(',')
                .append(csvCell(l.details)).append(',')
                .append(csvCell(l.beforeValue)).append(',')
                .append(csvCell(l.afterValue)).append(',')
                .appendLine(csvCell(l.ipAddress))
        }
        val bytes = sb.toString().toByteArray(Charsets.UTF_8)
        file.writeBytes(bytes)

        var uploadMsg = "Đã lưu file cục bộ: ${file.name}"
        if (uploadToSocket) {
            val cfg = WarehouseEventSyncManager.loadConfig(context)
            if (cfg == null) {
                uploadMsg += " (Chưa cấu hình Socket Server để gửi file)."
            } else {
                val res = runCatching {
                    ChronoVaultSocketClient.sendFilePacket(
                        host = cfg.host,
                        port = cfg.port,
                        token = cfg.token,
                        fileName = file.name,
                        fileBytes = bytes,
                        actorName = actorName,
                        module = WarehouseEventSyncManager.MODULE_TV1
                    )
                }.getOrNull()
                uploadMsg = if (res != null && res.success) {
                    "Đã xuất ${logs.size} dòng log & tải lên Socket Server (SHA-256 hợp lệ): ${file.name}"
                } else {
                    "Đã lưu cục bộ ${file.name}, nhưng gửi Socket Server thất bại: ${res?.message ?: "Mất kết nối"}"
                }
            }
        }

        recordAudit(
            actorName = actorName,
            role = actorRole,
            action = "XUẤT_AUDIT_LOG",
            details = "Xuất ${logs.size} dòng nhật ký kiểm toán ra file $fileName (uploadSocket=$uploadToSocket).",
            severity = "INFO"
        )
        AdminOpResult(true, uploadMsg, file)
    }

    private fun sendAdminSocketCommand(command: String, actorName: String): String {
        val cfg = WarehouseEventSyncManager.loadConfig(context) ?: return ""
        return runCatching {
            val res = ChronoVaultSocketClient.sendStringPacket(
                host = cfg.host,
                port = cfg.port,
                token = cfg.token,
                text = command,
                actorName = actorName,
                module = WarehouseEventSyncManager.MODULE_TV1
            )
            if (res.success) "đã đồng bộ Socket Server" else "Socket: ${res.message}"
        }.getOrElse { "lưu cục bộ (Server offline)" }
    }
}

data class RemoteSocketSession(
    val clientEndpoint: String,
    val sessionId: String,
    val username: String,
    val actorName: String,
    val role: String,
    val deviceInfo: String,
    val lastSeen: String
)

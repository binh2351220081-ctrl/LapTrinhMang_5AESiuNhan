package com.example.chronovaultwms.admin

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.chronovaultwms.MainActivity
import com.example.chronovaultwms.R
import com.example.chronovaultwms.core.auth.SessionManager
import com.example.chronovaultwms.core.database.AuditLogEntity
import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.database.DatabaseSeeder
import com.example.chronovaultwms.core.database.UserEntity
import com.example.chronovaultwms.databinding.DialogAdminCatalogAddBinding
import com.example.chronovaultwms.databinding.DialogAdminChangePasswordBinding
import com.example.chronovaultwms.databinding.DialogAdminResetPasswordBinding
import com.example.chronovaultwms.databinding.DialogAdminUserFormBinding
import com.example.chronovaultwms.databinding.FragmentAdminConsoleBinding
import com.example.chronovaultwms.databinding.ItemAdminAuditBinding
import com.example.chronovaultwms.databinding.ItemAdminCatalogBinding
import com.example.chronovaultwms.databinding.ItemAdminPermissionBinding
import com.example.chronovaultwms.databinding.ItemAdminSessionBinding
import com.example.chronovaultwms.databinding.ItemAdminSettingBinding
import com.example.chronovaultwms.databinding.ItemAdminUserBinding
import com.example.chronovaultwms.outbound.OutboundActor
import com.example.chronovaultwms.outbound.OutboundSyncSettings
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Trung tâm Quản trị Hệ thống (SYSTEM_ADMIN Console — Cấp 1 & Cấp 2):
 *  1. Tài khoản & Xác thực (IAM): Tạo/Sửa/Đổi vai trò/Khóa-Mở khóa/Reset mật khẩu
 *  2. Ma trận Phân quyền Động (Dynamic RBAC + Khóa SoD)
 *  3. Giám sát & Thu hồi Phiên đăng nhập (Local + TCP Socket Server Force Logout)
 *  4. Cấu hình Tham số Hệ thống & Danh mục nền (Master Data)
 *  5. Nhật ký Kiểm toán (Audit Trail): Lọc, tìm kiếm, xem Trước/Sau, xuất CSV + gửi Socket SHA-256
 */
class AdminConsoleFragment : Fragment() {

    private var _binding: FragmentAdminConsoleBinding? = null
    private val binding get() = _binding!!

    private lateinit var db: ChronoVaultDatabase
    private lateinit var sessionManager: SessionManager
    private lateinit var repo: AdminRepository

    private var activeTab = "users"
    private var userStatusFilter = "ALL" // ALL, ACTIVE, LOCKED
    private var selectedRbacRole = "SYSTEM_ADMIN"
    private var selectedCatalogType = AdminRepository.CATALOG_BRAND
    private var auditSeverityFilter = "ALL" // ALL, SECURITY, WARNING, INFO

    private var cachedUsers: List<UserEntity> = emptyList()
    private var cachedLogs: List<AuditLogEntity> = emptyList()
    private var filteredLogs: List<AuditLogEntity> = emptyList()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAdminConsoleBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = ChronoVaultDatabase.getInstance(requireContext())
        sessionManager = SessionManager(requireContext())
        repo = AdminRepository(requireContext(), db)

        // Rào chắn quyền: chỉ SYSTEM_ADMIN mới được thao tác Admin Console
        if (sessionManager.getRole() != "SYSTEM_ADMIN") {
            Toast.makeText(
                requireContext(),
                "Chỉ Quản trị hệ thống (SYSTEM_ADMIN) mới có quyền truy cập Admin Console!",
                Toast.LENGTH_LONG
            ).show()
            (activity as? MainActivity)?.navigateToTab(R.id.nav_products)
            return
        }

        setupHeader()
        setupTabs()
        setupUsersSectionListeners()
        setupSessionsSectionListeners()
        setupSettingsSectionListeners()
        setupAuditSectionListeners()

        viewLifecycleOwner.lifecycleScope.launch {
            DatabaseSeeder.checkAndSeed(
                db.productDao(),
                db.serialDao(),
                db.userDao(),
                db.auditLogDao(),
                db.dealerDao(),
                db.outboundOrderDao(),
                db.dealerReceiptDao(),
                db.inboundDao()
            )
            repo.ensureInitialized()
            refreshAllData()
        }
    }

    private fun currentActorName(): String =
        sessionManager.getFullName().orEmpty().ifBlank { "Quản trị hệ thống" }

    private fun currentActorRole(): String =
        sessionManager.getRole().orEmpty().ifBlank { "SYSTEM_ADMIN" }

    private fun currentActorUserId(): String =
        sessionManager.getUserId().orEmpty()

    private fun setupHeader() {
        val name = currentActorName()
        binding.tvAdminHeaderUser.text = "$name · SYSTEM_ADMIN"

        binding.btnAdminSocket.setOnClickListener {
            val actor = OutboundActor(name, currentActorRole(), sessionManager.getUsername().orEmpty())
            OutboundSyncSettings.show(
                context = requireContext(),
                database = db,
                actor = actor,
                module = com.example.chronovaultwms.core.network.WarehouseEventSyncManager.MODULE_TV1
            ) {
                if (activeTab == "sessions") refreshRemoteSocketSessions()
            }
        }

        binding.btnAdminChangePass.setOnClickListener {
            showChangeOwnPasswordDialog()
        }

        binding.btnAdminLogout.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                repo.markSessionLoggedOut(sessionManager.getSessionId(), currentActorName())
                (activity as? MainActivity)?.logoutAndReturnToLogin()
            }
        }
    }

    private fun setupTabs() {
        val tabButtons = listOf(
            "users" to binding.tabAdminUsers,
            "rbac" to binding.tabAdminRbac,
            "sessions" to binding.tabAdminSessions,
            "settings" to binding.tabAdminSettings,
            "audit" to binding.tabAdminAudit
        )
        tabButtons.forEach { (key, button) ->
            button.setOnClickListener { selectTab(key) }
        }
        selectTab("users")
    }

    private fun selectTab(tabKey: String) {
        activeTab = tabKey
        binding.sectionAdminUsers.visibility = if (tabKey == "users") View.VISIBLE else View.GONE
        binding.sectionAdminRbac.visibility = if (tabKey == "rbac") View.VISIBLE else View.GONE
        binding.sectionAdminSessions.visibility = if (tabKey == "sessions") View.VISIBLE else View.GONE
        binding.sectionAdminSettings.visibility = if (tabKey == "settings") View.VISIBLE else View.GONE
        binding.sectionAdminAudit.visibility = if (tabKey == "audit") View.VISIBLE else View.GONE

        stylePill(binding.tabAdminUsers, tabKey == "users")
        stylePill(binding.tabAdminRbac, tabKey == "rbac")
        stylePill(binding.tabAdminSessions, tabKey == "sessions")
        stylePill(binding.tabAdminSettings, tabKey == "settings")
        stylePill(binding.tabAdminAudit, tabKey == "audit")

        when (tabKey) {
            "users" -> loadUsers()
            "rbac" -> loadRbacMatrix()
            "sessions" -> loadLocalSessions()
            "settings" -> {
                loadSystemSettings()
                loadCatalogItems()
            }
            "audit" -> loadAuditLogs()
        }
    }

    private fun stylePill(button: MaterialButton, active: Boolean) {
        val activeBg = ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.accent_gold))
        val inactiveBg = ColorStateList.valueOf(Color.TRANSPARENT)
        val activeText = ContextCompat.getColor(requireContext(), R.color.primary)
        val inactiveText = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        button.backgroundTintList = if (active) activeBg else inactiveBg
        button.setTextColor(if (active) activeText else inactiveText)
        button.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun refreshAllData() {
        refreshKpis()
        when (activeTab) {
            "users" -> loadUsers()
            "rbac" -> loadRbacMatrix()
            "sessions" -> loadLocalSessions()
            "settings" -> {
                loadSystemSettings()
                loadCatalogItems()
            }
            "audit" -> loadAuditLogs()
        }
    }

    private fun refreshKpis() {
        viewLifecycleOwner.lifecycleScope.launch {
            val (activeUsers, lockedUsers, activeSessions, securityLogs, maintenanceOn) = withContext(Dispatchers.IO) {
                val users = db.userDao().getAllUsers()
                val sessions = db.adminDao().getActiveSessions()
                val logs = db.auditLogDao().getRecentLogs(300)
                val maint = repo.getSettingBool(AdminRepository.SETTING_MAINTENANCE_MODE, false)
                KpiTuple(
                    users.count { !it.status.equals("LOCKED", ignoreCase = true) },
                    users.count { it.status.equals("LOCKED", ignoreCase = true) },
                    sessions.size,
                    logs.count { it.severity == "SECURITY" || it.severity == "WARNING" },
                    maint
                )
            }
            if (_binding == null) return@launch
            binding.tvKpiActiveUsers.text = activeUsers.toString()
            binding.tvKpiLockedUsers.text = lockedUsers.toString()
            binding.tvKpiActiveSessions.text = activeSessions.toString()
            binding.tvKpiSecurityLogs.text = securityLogs.toString()
            binding.tvMaintenanceBanner.visibility = if (maintenanceOn) View.VISIBLE else View.GONE
        }
    }

    private data class KpiTuple(
        val activeUsers: Int,
        val lockedUsers: Int,
        val activeSessions: Int,
        val securityLogs: Int,
        val maintenanceOn: Boolean
    )

    // ==================== 1. QUẢN TRỊ TÀI KHOẢN (IAM) ====================

    private fun setupUsersSectionListeners() {
        binding.btnCreateUser.setOnClickListener { showUserFormDialog(null) }

        binding.chipUserAll.setOnClickListener { setUserStatusFilter("ALL") }
        binding.chipUserActive.setOnClickListener { setUserStatusFilter("ACTIVE") }
        binding.chipUserLocked.setOnClickListener { setUserStatusFilter("LOCKED") }
        setUserStatusFilter("ALL")

        binding.etSearchUsers.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderUsersList()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun setUserStatusFilter(filter: String) {
        userStatusFilter = filter
        stylePill(binding.chipUserAll, filter == "ALL")
        stylePill(binding.chipUserActive, filter == "ACTIVE")
        stylePill(binding.chipUserLocked, filter == "LOCKED")
        renderUsersList()
    }

    private fun loadUsers() {
        viewLifecycleOwner.lifecycleScope.launch {
            cachedUsers = withContext(Dispatchers.IO) { db.userDao().getAllUsers() }
            if (_binding == null) return@launch
            renderUsersList()
        }
    }

    private fun renderUsersList() {
        val query = binding.etSearchUsers.text?.toString()?.trim().orEmpty()
        val filtered = cachedUsers.filter { u ->
            val matchesStatus = when (userStatusFilter) {
                "ACTIVE" -> !u.status.equals("LOCKED", ignoreCase = true)
                "LOCKED" -> u.status.equals("LOCKED", ignoreCase = true)
                else -> true
            }
            val matchesQuery = query.isEmpty() ||
                u.fullName.contains(query, ignoreCase = true) ||
                u.username.contains(query, ignoreCase = true) ||
                u.role.contains(query, ignoreCase = true) ||
                u.email.contains(query, ignoreCase = true)
            matchesStatus && matchesQuery
        }

        binding.containerUsersList.removeAllViews()
        filtered.forEach { user ->
            val item = ItemAdminUserBinding.inflate(layoutInflater, binding.containerUsersList, false)
            val isLocked = user.status.equals("LOCKED", ignoreCase = true)
            val roleLabel = PermissionGuard.roleDisplayNames[user.role] ?: user.role

            item.tvItemUserName.text = user.fullName
            item.tvItemUserHandle.text = "@${user.username} · ${user.userId}"
            item.tvItemUserStatus.text = if (isLocked) "LOCKED" else "ACTIVE"
            item.tvItemUserStatus.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(
                    requireContext(),
                    if (isLocked) R.color.badge_low_bg else R.color.badge_stock_bg
                )
            )
            item.tvItemUserStatus.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (isLocked) R.color.dashboard_danger else R.color.badge_stock_text
                )
            )

            val lastLoginPart = if (user.lastLoginAt.isNotBlank()) " · Đăng nhập gần nhất: ${user.lastLoginAt}" else ""
            item.tvItemUserMeta.text = "Vai trò: $roleLabel (${user.role})\nEmail: ${user.email}$lastLoginPart"

            val secNotes = mutableListOf<String>()
            if (user.mustChangePassword) secNotes.add("Bắt buộc đổi mật khẩu ở lần đăng nhập sau")
            if (user.lockedUntilMillis > System.currentTimeMillis()) secNotes.add("Đang bị khóa tạm do nhập sai nhiều lần")
            if (user.failedLoginAttempts > 0) secNotes.add("Số lần sai gần nhất: ${user.failedLoginAttempts}")
            if (secNotes.isNotEmpty()) {
                item.tvItemUserSecurityNote.visibility = View.VISIBLE
                item.tvItemUserSecurityNote.text = secNotes.joinToString(" · ")
            } else {
                item.tvItemUserSecurityNote.visibility = View.GONE
            }

            item.btnItemUserLock.text = if (isLocked) "Mở khóa" else "Khóa TK"
            item.btnItemUserEdit.setOnClickListener { showUserFormDialog(user) }
            item.btnItemUserLock.setOnClickListener { confirmToggleUserLock(user) }
            item.btnItemUserResetPw.setOnClickListener { showResetPasswordDialog(user) }

            binding.containerUsersList.addView(item.root)
        }
    }

    private fun showUserFormDialog(existingUser: UserEntity?) {
        val form = DialogAdminUserFormBinding.inflate(layoutInflater)
        val isEdit = existingUser != null

        form.tvUserFormTitle.text = if (isEdit) "Chỉnh sửa tài khoản @${existingUser!!.username}" else "Tạo tài khoản nhân viên mới"
        val roleLabels = PermissionGuard.allRoles.map { "$it — ${PermissionGuard.roleDisplayNames[it] ?: it}" }
        form.spFormRole.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, roleLabels)

        if (isEdit) {
            form.etFormUsername.setText(existingUser!!.username)
            form.etFormUsername.isEnabled = false
            form.etFormFullName.setText(existingUser.fullName)
            form.etFormEmail.setText(existingUser.email)
            form.etFormDepartment.setText(existingUser.department)
            val roleIdx = PermissionGuard.allRoles.indexOf(existingUser.role).coerceAtLeast(0)
            form.spFormRole.setSelection(roleIdx)
            form.layoutFormPasswordSection.visibility = View.GONE
        } else {
            form.layoutFormPasswordSection.visibility = View.VISIBLE
            form.spFormRole.setSelection(PermissionGuard.allRoles.indexOf("OPERATIONS_STAFF").coerceAtLeast(0))
        }

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setView(form.root)
            .setNegativeButton("Hủy", null)
            .setPositiveButton(if (isEdit) "Lưu thay đổi" else "Tạo tài khoản", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val chosenRole = PermissionGuard.allRoles[form.spFormRole.selectedItemPosition]
                val fullName = form.etFormFullName.text.toString()
                val email = form.etFormEmail.text.toString()
                val dept = form.etFormDepartment.text.toString()

                viewLifecycleOwner.lifecycleScope.launch {
                    val result = if (isEdit) {
                        repo.updateUserProfileAndRole(
                            targetUserId = existingUser!!.userId,
                            currentActorUserId = currentActorUserId(),
                            newFullName = fullName,
                            newEmail = email,
                            newDepartment = dept,
                            newRole = chosenRole,
                            actorName = currentActorName(),
                            actorRole = currentActorRole()
                        )
                    } else {
                        repo.createUser(
                            username = form.etFormUsername.text.toString(),
                            fullName = fullName,
                            email = email,
                            department = dept,
                            role = chosenRole,
                            initialPassword = form.etFormPassword.text.toString(),
                            mustChangePassword = form.cbFormMustChangePw.isChecked,
                            actorName = currentActorName(),
                            actorRole = currentActorRole()
                        )
                    }
                    Toast.makeText(requireContext(), result.message, Toast.LENGTH_LONG).show()
                    if (result.success) {
                        dialog.dismiss()
                        refreshAllData()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun confirmToggleUserLock(user: UserEntity) {
        val isLocked = user.status.equals("LOCKED", ignoreCase = true)
        val actionWord = if (isLocked) "Mở khóa" else "Khóa"
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("$actionWord tài khoản @${user.username}?")
            .setMessage(
                if (isLocked) {
                    "Tài khoản @${user.username} sẽ được phép đăng nhập trở lại."
                } else {
                    "Tài khoản @${user.username} sẽ bị chặn đăng nhập và toàn bộ phiên đang mở (kể cả qua TCP Socket) sẽ bị thu hồi."
                }
            )
            .setNegativeButton("Hủy", null)
            .setPositiveButton(actionWord) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = repo.toggleUserLock(
                        targetUserId = user.userId,
                        currentActorUserId = currentActorUserId(),
                        actorName = currentActorName(),
                        actorRole = currentActorRole()
                    )
                    Toast.makeText(requireContext(), res.message, Toast.LENGTH_LONG).show()
                    refreshAllData()
                }
            }
            .show()
    }

    private fun showResetPasswordDialog(user: UserEntity) {
        val form = DialogAdminResetPasswordBinding.inflate(layoutInflater)
        form.tvResetPwTitle.text = "Đặt lại mật khẩu cho @${user.username}"
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setView(form.root)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Xác nhận Reset", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val tempPw = form.etResetTempPassword.text.toString()
                val reqChange = form.cbResetRequireChange.isChecked
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = repo.resetUserPassword(
                        targetUserId = user.userId,
                        tempPassword = tempPw,
                        requireChangeNextLogin = reqChange,
                        actorName = currentActorName(),
                        actorRole = currentActorRole()
                    )
                    Toast.makeText(requireContext(), res.message, Toast.LENGTH_LONG).show()
                    if (res.success) {
                        dialog.dismiss()
                        refreshAllData()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun showChangeOwnPasswordDialog() {
        val form = DialogAdminChangePasswordBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setView(form.root)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Đổi mật khẩu", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val p1 = form.etNewPassword.text.toString()
                val p2 = form.etConfirmNewPassword.text.toString()
                if (p1 != p2) {
                    Toast.makeText(requireContext(), "Mật khẩu nhập lại không khớp.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = repo.changeOwnPassword(
                        userId = currentActorUserId(),
                        newPlainPassword = p1,
                        actorName = currentActorName(),
                        actorRole = currentActorRole()
                    )
                    Toast.makeText(requireContext(), res.message, Toast.LENGTH_LONG).show()
                    if (res.success) {
                        dialog.dismiss()
                        refreshKpis()
                    }
                }
            }
        }
        dialog.show()
    }

    // ==================== 2. MA TRẬN PHÂN QUYỀN ĐỘNG (RBAC) ====================

    private fun loadRbacMatrix() {
        renderRbacRoleTabs()
        viewLifecycleOwner.lifecycleScope.launch {
            val perms = withContext(Dispatchers.IO) {
                db.adminDao().getPermissionsByRole(selectedRbacRole)
            }
            if (_binding == null) return@launch
            binding.containerRbacPermissions.removeAllViews()
            perms.forEach { perm ->
                val row = ItemAdminPermissionBinding.inflate(layoutInflater, binding.containerRbacPermissions, false)
                row.tvPermGroup.text = perm.groupName
                row.tvPermLabel.text = perm.label
                row.swPermGranted.setOnCheckedChangeListener(null)
                row.swPermGranted.isChecked = perm.granted
                row.swPermGranted.isEnabled = !perm.lockedBySoD

                if (perm.lockedBySoD) {
                    row.tvPermSodTag.visibility = View.VISIBLE
                    row.tvPermSodTag.text = if (perm.granted) {
                        "[Bắt buộc cốt lõi] Chạm để xem giải thích"
                    } else {
                        "[Khóa bởi SoD] Chạm để xem lý do"
                    }
                    row.root.setOnClickListener {
                        MaterialAlertDialogBuilder(requireContext())
                            .setTitle("Rào chắn Bất kiêm nhiệm vụ (SoD)")
                            .setMessage(perm.sodReason.ifBlank { "Quyền này được khóa cứng theo chính sách kiểm soát nội bộ." })
                            .setPositiveButton("Đã hiểu", null)
                            .show()
                    }
                } else {
                    row.tvPermSodTag.visibility = View.GONE
                    row.swPermGranted.setOnCheckedChangeListener { _, isChecked ->
                        viewLifecycleOwner.lifecycleScope.launch {
                            val res = repo.toggleRolePermission(
                                role = perm.role,
                                permissionKey = perm.permissionKey,
                                grant = isChecked,
                                actorName = currentActorName(),
                                actorRole = currentActorRole()
                            )
                            Toast.makeText(requireContext(), res.message, Toast.LENGTH_SHORT).show()
                            if (!res.success) {
                                loadRbacMatrix()
                            } else {
                                refreshKpis()
                            }
                        }
                    }
                }
                binding.containerRbacPermissions.addView(row.root)
            }
        }
    }

    private fun renderRbacRoleTabs() {
        binding.containerRbacRoleTabs.removeAllViews()
        PermissionGuard.allRoles.forEach { role ->
            val btn = MaterialButton(requireContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
            btn.text = PermissionGuard.roleDisplayNames[role] ?: role
            btn.isAllCaps = false
            btn.textSize = 11f
            btn.minWidth = 0
            btn.insetTop = 0
            btn.insetBottom = 0
            val lp = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34))
            lp.marginEnd = dp(6)
            btn.layoutParams = lp
            stylePill(btn, role == selectedRbacRole)
            btn.setOnClickListener {
                selectedRbacRole = role
                loadRbacMatrix()
            }
            binding.containerRbacRoleTabs.addView(btn)
        }
    }

    // ==================== 3. QUẢN LÝ PHIÊN & THU HỒI TỪ XA ====================

    private fun setupSessionsSectionListeners() {
        binding.btnRefreshSocketSessions.setOnClickListener { refreshRemoteSocketSessions() }
        binding.btnRevokeAllOtherSessions.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Thu hồi toàn bộ phiên khác?")
                .setMessage("Tất cả các phiên đăng nhập khác (ngoại trừ phiên Admin hiện tại của bạn) sẽ bị thu hồi ngay lập tức.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Thu hồi tất cả") { _, _ ->
                    viewLifecycleOwner.lifecycleScope.launch {
                        val keepSid = sessionManager.getSessionId().orEmpty()
                        val res = repo.revokeAllOtherSessions(keepSid, currentActorName(), currentActorRole())
                        Toast.makeText(requireContext(), res.message, Toast.LENGTH_LONG).show()
                        loadLocalSessions()
                        refreshRemoteSocketSessions()
                        refreshKpis()
                    }
                }
                .show()
        }
    }

    private fun refreshRemoteSocketSessions() {
        binding.tvRemoteSocketStatus.text = "Đang truy vấn TCP Socket Server..."
        viewLifecycleOwner.lifecycleScope.launch {
            val res = repo.queryRemoteSocketSessions(currentActorName())
            if (_binding == null) return@launch
            binding.tvRemoteSocketStatus.text = res.message
            binding.containerRemoteSessions.removeAllViews()
            val currentSid = sessionManager.getSessionId().orEmpty()
            res.data.orEmpty().forEach { remote ->
                val item = ItemAdminSessionBinding.inflate(layoutInflater, binding.containerRemoteSessions, false)
                val isCurrent = remote.sessionId.isNotBlank() && remote.sessionId == currentSid
                item.tvSessionTitle.text = "${remote.actorName.ifBlank { remote.username }} (${remote.role.ifBlank { "CLIENT" }})"
                item.tvSessionStatus.text = if (isCurrent) "PHIÊN HIỆN TẠI" else "ONLINE"
                item.tvSessionMeta.text =
                    "Endpoint: ${remote.clientEndpoint}\nPhiên: ${remote.sessionId.ifBlank { "N/A" }} · Thiết bị: ${remote.deviceInfo.ifBlank { "Android" }} · Nhịp cuối: ${remote.lastSeen}"
                if (isCurrent || remote.sessionId.isBlank()) {
                    item.btnRevokeSession.visibility = View.GONE
                } else {
                    item.btnRevokeSession.visibility = View.VISIBLE
                    item.btnRevokeSession.setOnClickListener {
                        confirmRevokeSession(remote.sessionId, remote.username.ifBlank { remote.actorName })
                    }
                }
                binding.containerRemoteSessions.addView(item.root)
            }
        }
    }

    private fun loadLocalSessions() {
        viewLifecycleOwner.lifecycleScope.launch {
            val sessions = withContext(Dispatchers.IO) { db.adminDao().getAllSessions() }
            if (_binding == null) return@launch
            binding.containerLocalSessions.removeAllViews()
            val currentSid = sessionManager.getSessionId().orEmpty()
            sessions.forEach { s ->
                val item = ItemAdminSessionBinding.inflate(layoutInflater, binding.containerLocalSessions, false)
                val isCurrent = s.sessionId == currentSid
                val isActive = s.status == "ACTIVE"
                item.tvSessionTitle.text = "${s.fullName} (@${s.username}) · ${s.role}"
                item.tvSessionStatus.text = if (isCurrent && isActive) "PHIÊN NÀY" else s.status
                item.tvSessionStatus.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(
                        requireContext(),
                        if (isActive) R.color.badge_stock_bg else R.color.badge_low_bg
                    )
                )
                item.tvSessionStatus.setTextColor(
                    ContextCompat.getColor(
                        requireContext(),
                        if (isActive) R.color.badge_stock_text else R.color.dashboard_danger
                    )
                )
                val revokeInfo = if (s.revokeReason.isNotBlank()) "\nGhi chú: ${s.revokeReason}" else ""
                item.tvSessionMeta.text =
                    "Mã: ${s.sessionId} · Bắt đầu: ${s.startedAt}\nIP: ${s.ipAddress} · Thiết bị: ${s.deviceInfo}$revokeInfo"
                if (isActive && !isCurrent) {
                    item.btnRevokeSession.visibility = View.VISIBLE
                    item.btnRevokeSession.setOnClickListener {
                        confirmRevokeSession(s.sessionId, s.username)
                    }
                } else {
                    item.btnRevokeSession.visibility = View.GONE
                }
                binding.containerLocalSessions.addView(item.root)
            }
        }
    }

    private fun confirmRevokeSession(sessionId: String, targetUsername: String) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Thu hồi phiên $sessionId?")
            .setMessage("Phiên của @$targetUsername sẽ bị đăng xuất cưỡng bức (Force Logout) ngay khi nhận tín hiệu.")
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Thu hồi ngay") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = repo.revokeSession(
                        sessionId = sessionId,
                        targetUsername = targetUsername,
                        reason = "Thu hồi phiên từ xa bởi ${currentActorName()}",
                        actorName = currentActorName(),
                        actorRole = currentActorRole()
                    )
                    Toast.makeText(requireContext(), res.message, Toast.LENGTH_LONG).show()
                    loadLocalSessions()
                    refreshRemoteSocketSessions()
                    refreshKpis()
                }
            }
            .show()
    }

    // ==================== 4. CẤU HÌNH HỆ THỐNG & DANH MỤC NỀN ====================

    private fun setupSettingsSectionListeners() {
        binding.btnAddCatalogItem.setOnClickListener { showAddCatalogDialog() }
    }

    private fun loadSystemSettings() {
        viewLifecycleOwner.lifecycleScope.launch {
            val settings = withContext(Dispatchers.IO) { db.adminDao().getAllSettings() }
            if (_binding == null) return@launch
            binding.containerSystemSettings.removeAllViews()
            settings.forEach { setting ->
                val item = ItemAdminSettingBinding.inflate(layoutInflater, binding.containerSystemSettings, false)
                item.tvSettingLabel.text = setting.label
                item.tvSettingDesc.text = setting.description

                if (setting.valueType == "BOOL") {
                    item.swSettingBool.visibility = View.VISIBLE
                    item.layoutSettingValueEdit.visibility = View.GONE
                    item.swSettingBool.setOnCheckedChangeListener(null)
                    item.swSettingBool.isChecked = setting.settingValue.equals("true", ignoreCase = true)
                    item.swSettingBool.setOnCheckedChangeListener { _, isChecked ->
                        viewLifecycleOwner.lifecycleScope.launch {
                            val res = repo.updateSetting(
                                key = setting.settingKey,
                                newValue = isChecked.toString(),
                                actorName = currentActorName(),
                                actorRole = currentActorRole()
                            )
                            Toast.makeText(requireContext(), res.message, Toast.LENGTH_SHORT).show()
                            refreshKpis()
                        }
                    }
                } else {
                    item.swSettingBool.visibility = View.GONE
                    item.layoutSettingValueEdit.visibility = View.VISIBLE
                    item.etSettingValue.setText(setting.settingValue)
                    item.etSettingValue.inputType = if (setting.valueType == "INT") {
                        InputType.TYPE_CLASS_NUMBER
                    } else {
                        InputType.TYPE_CLASS_TEXT
                    }
                    item.btnSaveSetting.setOnClickListener {
                        val newVal = item.etSettingValue.text.toString()
                        viewLifecycleOwner.lifecycleScope.launch {
                            val res = repo.updateSetting(
                                key = setting.settingKey,
                                newValue = newVal,
                                actorName = currentActorName(),
                                actorRole = currentActorRole()
                            )
                            Toast.makeText(requireContext(), res.message, Toast.LENGTH_SHORT).show()
                            refreshKpis()
                        }
                    }
                }
                binding.containerSystemSettings.addView(item.root)
            }
        }
    }

    private fun loadCatalogItems() {
        renderCatalogTypeTabs()
        viewLifecycleOwner.lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) {
                db.adminDao().getCatalogItemsByType(selectedCatalogType)
            }
            if (_binding == null) return@launch
            binding.containerCatalogItems.removeAllViews()
            items.forEach { cat ->
                val row = ItemAdminCatalogBinding.inflate(layoutInflater, binding.containerCatalogItems, false)
                row.tvCatalogName.text = "${cat.name} (${cat.code})"
                row.tvCatalogExtra.text = cat.extraInfo.ifBlank { "Không có ghi chú" }
                row.btnToggleCatalogActive.text = if (cat.active) "Đang bật" else "Đã ẩn"
                row.btnToggleCatalogActive.setTextColor(
                    ContextCompat.getColor(
                        requireContext(),
                        if (cat.active) R.color.badge_stock_text else R.color.text_secondary
                    )
                )
                row.btnToggleCatalogActive.setOnClickListener {
                    viewLifecycleOwner.lifecycleScope.launch {
                        val res = repo.toggleCatalogItemActive(cat, currentActorName(), currentActorRole())
                        Toast.makeText(requireContext(), res.message, Toast.LENGTH_SHORT).show()
                        loadCatalogItems()
                    }
                }
                binding.containerCatalogItems.addView(row.root)
            }
        }
    }

    private fun renderCatalogTypeTabs() {
        val types = listOf(
            AdminRepository.CATALOG_BRAND to "Thương hiệu",
            AdminRepository.CATALOG_CATEGORY to "Phân loại",
            AdminRepository.CATALOG_MOVEMENT to "Bộ máy",
            AdminRepository.CATALOG_UNIT to "Đơn vị tính"
        )
        binding.containerCatalogTypeTabs.removeAllViews()
        types.forEach { (key, label) ->
            val btn = MaterialButton(requireContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
            btn.text = label
            btn.isAllCaps = false
            btn.textSize = 11f
            btn.minWidth = 0
            btn.insetTop = 0
            btn.insetBottom = 0
            val lp = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32))
            lp.marginEnd = dp(6)
            btn.layoutParams = lp
            stylePill(btn, key == selectedCatalogType)
            btn.setOnClickListener {
                selectedCatalogType = key
                loadCatalogItems()
            }
            binding.containerCatalogTypeTabs.addView(btn)
        }
    }

    private fun showAddCatalogDialog() {
        val form = DialogAdminCatalogAddBinding.inflate(layoutInflater)
        form.tvCatalogDialogTitle.text = "Thêm danh mục [$selectedCatalogType]"
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setView(form.root)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Thêm mới", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = repo.addMasterCatalogItem(
                        catalogType = selectedCatalogType,
                        code = form.etCatalogCode.text.toString(),
                        name = form.etCatalogName.text.toString(),
                        extraInfo = form.etCatalogExtra.text.toString(),
                        actorName = currentActorName(),
                        actorRole = currentActorRole()
                    )
                    Toast.makeText(requireContext(), res.message, Toast.LENGTH_SHORT).show()
                    if (res.success) {
                        dialog.dismiss()
                        loadCatalogItems()
                    }
                }
            }
        }
        dialog.show()
    }

    // ==================== 5. NHẬT KÝ KIỂM TOÁN (AUDIT TRAIL) ====================

    private fun setupAuditSectionListeners() {
        binding.chipAuditAll.setOnClickListener { setAuditSeverityFilter("ALL") }
        binding.chipAuditSecurity.setOnClickListener { setAuditSeverityFilter("SECURITY") }
        binding.chipAuditWarning.setOnClickListener { setAuditSeverityFilter("WARNING") }
        binding.chipAuditInfo.setOnClickListener { setAuditSeverityFilter("INFO") }
        setAuditSeverityFilter("ALL")

        binding.etSearchAudit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderAuditLogs()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.btnExportAuditLocal.setOnClickListener { exportAudit(uploadToSocket = false) }
        binding.btnExportAuditSocket.setOnClickListener { exportAudit(uploadToSocket = true) }
    }

    private fun setAuditSeverityFilter(sev: String) {
        auditSeverityFilter = sev
        stylePill(binding.chipAuditAll, sev == "ALL")
        stylePill(binding.chipAuditSecurity, sev == "SECURITY")
        stylePill(binding.chipAuditWarning, sev == "WARNING")
        stylePill(binding.chipAuditInfo, sev == "INFO")
        renderAuditLogs()
    }

    private fun loadAuditLogs() {
        viewLifecycleOwner.lifecycleScope.launch {
            cachedLogs = withContext(Dispatchers.IO) { db.auditLogDao().getRecentLogs(300) }
            if (_binding == null) return@launch
            renderAuditLogs()
        }
    }

    private fun renderAuditLogs() {
        val secCount = cachedLogs.count { it.severity.equals("SECURITY", ignoreCase = true) }
        val warnCount = cachedLogs.count { it.severity.equals("WARNING", ignoreCase = true) }
        val infoCount = cachedLogs.count { it.severity.equals("INFO", ignoreCase = true) }
        binding.chipAuditAll.text = "Tất cả (${cachedLogs.size})"
        binding.chipAuditSecurity.text = "SECURITY ($secCount)"
        binding.chipAuditWarning.text = "WARNING ($warnCount)"
        binding.chipAuditInfo.text = "INFO ($infoCount)"

        val query = binding.etSearchAudit.text?.toString()?.trim().orEmpty()
        filteredLogs = cachedLogs.filter { l ->
            val matchesSev = auditSeverityFilter == "ALL" || l.severity.equals(auditSeverityFilter, ignoreCase = true)
            val matchesQuery = query.isEmpty() ||
                l.action.contains(query, ignoreCase = true) ||
                l.actorName.contains(query, ignoreCase = true) ||
                l.role.contains(query, ignoreCase = true) ||
                l.details.contains(query, ignoreCase = true)
            matchesSev && matchesQuery
        }

        binding.tvAuditCount.text = "Hiển thị ${filteredLogs.size} / ${cachedLogs.size} bản ghi kiểm toán (bất biến)"
        binding.containerAuditLogs.removeAllViews()
        if (filteredLogs.isEmpty()) {
            val emptyView = android.widget.TextView(requireContext()).apply {
                text = "Không có bản ghi kiểm toán nào khớp bộ lọc [$auditSeverityFilter]."
                setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
                textSize = 13f
                setPadding(dp(8), dp(20), dp(8), dp(20))
            }
            binding.containerAuditLogs.addView(emptyView)
            return
        }
        filteredLogs.forEach { log ->
            val row = ItemAdminAuditBinding.inflate(layoutInflater, binding.containerAuditLogs, false)
            row.tvAuditSeverity.text = log.severity
            val (bgRes, textRes) = when (log.severity.uppercase()) {
                "SECURITY" -> R.color.badge_low_bg to R.color.dashboard_danger
                "WARNING" -> R.color.badge_low_bg to R.color.badge_low_text
                else -> R.color.badge_stock_bg to R.color.badge_stock_text
            }
            row.tvAuditSeverity.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(requireContext(), bgRes))
            row.tvAuditSeverity.setTextColor(ContextCompat.getColor(requireContext(), textRes))
            row.tvAuditAction.text = log.action
            row.tvAuditTime.text = log.timestamp
            row.tvAuditDetails.text = log.details
            row.tvAuditMeta.text = "${log.actorName} (${log.role}) · ${log.ipAddress}"

            row.root.setOnClickListener { showAuditDetailDialog(log) }
            binding.containerAuditLogs.addView(row.root)
        }
    }

    private fun showAuditDetailDialog(log: AuditLogEntity) {
        val diffBlock = buildString {
            appendLine("• Thời gian: ${log.timestamp}")
            appendLine("• Mức độ: ${log.severity} · Phân hệ: ${log.module}")
            appendLine("• Tác nhân: ${log.actorName} (${log.role})")
            appendLine("• Thiết bị / IP: ${log.ipAddress}")
            appendLine("• Hành động: ${log.action}")
            appendLine("• Chi tiết: ${log.details}")
            if (log.beforeValue.isNotBlank()) {
                appendLine("\n— Trước thay đổi:\n${log.beforeValue}")
            }
            if (log.afterValue.isNotBlank()) {
                appendLine("\n— Sau thay đổi:\n${log.afterValue}")
            }
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Chi tiết Nhật ký Kiểm toán #${log.logId}")
            .setMessage(diffBlock.trim())
            .setPositiveButton("Đóng", null)
            .show()
    }

    private fun exportAudit(uploadToSocket: Boolean) {
        viewLifecycleOwner.lifecycleScope.launch {
            val res = repo.exportAuditLogsCsv(
                logs = filteredLogs,
                actorName = currentActorName(),
                actorRole = currentActorRole(),
                uploadToSocket = uploadToSocket
            )
            Toast.makeText(requireContext(), res.message, Toast.LENGTH_LONG).show()
            loadAuditLogs()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

package com.example.chronovaultwms.product

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SearchView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.chronovaultwms.R
import com.example.chronovaultwms.admin.AdminRepository
import com.example.chronovaultwms.admin.AuthResult
import com.example.chronovaultwms.admin.PermissionGuard
import com.example.chronovaultwms.core.auth.SessionManager
import com.example.chronovaultwms.core.network.WarehouseEventSyncManager
import com.example.chronovaultwms.core.security.DeviceNetworkUtils
import com.example.chronovaultwms.core.security.PasswordHasher
import com.example.chronovaultwms.core.database.AuditLogDao
import com.example.chronovaultwms.core.database.AuditLogEntity
import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.database.DatabaseSeeder
import com.example.chronovaultwms.core.database.ProductDao
import com.example.chronovaultwms.core.database.ProductEntity
import com.example.chronovaultwms.core.database.SerialDao
import com.example.chronovaultwms.core.database.SerialEntity
import com.example.chronovaultwms.core.database.UserDao
import com.example.chronovaultwms.core.database.UserEntity
import com.example.chronovaultwms.databinding.DialogAdminChangePasswordBinding
import com.example.chronovaultwms.databinding.DialogLoginBinding
import com.example.chronovaultwms.databinding.DialogProductAddBinding
import com.example.chronovaultwms.databinding.DialogProductSerialTimelineBinding
import com.example.chronovaultwms.databinding.DialogSystemManagementBinding
import com.example.chronovaultwms.databinding.DialogUserEditBinding
import com.example.chronovaultwms.databinding.FragmentProductListBinding
import com.example.chronovaultwms.databinding.ItemAuditLogBinding
import com.example.chronovaultwms.databinding.ItemProductTimelineStepBinding
import com.example.chronovaultwms.databinding.ItemUserAccountBinding
import com.example.chronovaultwms.dashboard.DashboardOverviewFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Phân hệ 1: Quản trị Hàng hóa, Hệ thống & Serial Number
 * Phụ trách: TV1 - Phan Bá Hải Bình
 * Chức năng: 
 *   - Phần A: F1.1 (Thêm sản phẩm), F1.2 & F1.3 (Timeline Serial Lifecycle)
 *   - Phần B: F1.6 (Xác thực đăng nhập), F1.7 (Phân quyền RBAC), F1.8 (Audit Log Trail), F1.9 (Đổi Gmail / Sửa hồ sơ)
 */
class ProductListFragment : Fragment() {

    private var _binding: FragmentProductListBinding? = null
    private val binding get() = _binding!!
    private var loginDialog: AlertDialog? = null
    private var loginInProgress = false

    private lateinit var database: ChronoVaultDatabase
    private lateinit var productDao: ProductDao
    private lateinit var serialDao: SerialDao
    private lateinit var userDao: UserDao
    private lateinit var auditLogDao: AuditLogDao
    private lateinit var sessionManager: SessionManager
    private lateinit var adminRepo: AdminRepository

    private lateinit var adapter: ProductAdapter
    private var allProducts: List<ProductEntity> = emptyList()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentProductListBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Khởi tạo Database DAO & Session
        database = ChronoVaultDatabase.getInstance(requireContext())
        productDao = database.productDao()
        serialDao = database.serialDao()
        userDao = database.userDao()
        auditLogDao = database.auditLogDao()
        sessionManager = SessionManager(requireContext())
        adminRepo = AdminRepository(requireContext(), database)

        setupRecyclerView()
        setupSearch()
        setupListeners()

        // Nạp CSDL và kiểm tra phiên đăng nhập
        loadProductsAndCheckAuth()
    }

    private fun setupRecyclerView() {
        adapter = ProductAdapter(emptyList()) { product ->
            showProductDetailDialog(product)
        }
        binding.rvProducts.layoutManager = LinearLayoutManager(requireContext())
        binding.rvProducts.adapter = adapter
    }

    private fun setupSearch() {
        binding.searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                filterProducts(query)
                return true
            }

            override fun onQueryTextChange(newText: String?): Boolean {
                filterProducts(newText)
                return true
            }
        })
    }

    private fun setupListeners() {
        binding.btnBackDashboard.setOnClickListener { returnToDashboard() }

        binding.tvFilterReset.setOnClickListener {
            binding.searchView.setQuery("", false)
            adapter.updateList(allProducts)
            binding.tvTotalCount.text = resources.getQuantityString(R.plurals.code_product_total_count, allProducts.size, allProducts.size)
        }

        binding.fabAddProduct.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                val role = sessionManager.getRole()
                val allowed = withContext(Dispatchers.IO) {
                    PermissionGuard.hasPermission(database, role, PermissionGuard.PRODUCT_MANAGE)
                }
                if (!allowed) {
                    Toast.makeText(
                        requireContext(),
                        "⛔ Vai trò hiện tại chưa được cấp quyền khai báo mẫu đồng hồ mới (PRODUCT_MANAGE)!",
                        Toast.LENGTH_LONG
                    ).show()
                    return@launch
                }
                showAddProductDialog()
            }
        }

        binding.btnSystemSettings.setOnClickListener {
            val role = sessionManager.getRole().orEmpty()
            if (role == "SYSTEM_ADMIN") {
                val main = activity as? com.example.chronovaultwms.MainActivity
                if (main != null) {
                    main.navigateToTab(R.id.nav_admin)
                }
                return@setOnClickListener
            }
            if (role == "STORE_OWNER") {
                showSystemManagementDialog()
                return@setOnClickListener
            }
            Toast.makeText(
                requireContext(),
                "⛔ Chỉ Quản trị hệ thống mới có quyền truy cập Trung tâm Quản trị!",
                Toast.LENGTH_SHORT
            ).show()
        }

        binding.btnNavSocket.setOnClickListener {
            val actor = com.example.chronovaultwms.outbound.OutboundActor(
                sessionManager.getFullName().orEmpty().ifBlank { "System" },
                sessionManager.getRole().orEmpty(),
                sessionManager.getUsername().orEmpty()
            )
            com.example.chronovaultwms.outbound.OutboundSyncSettings.show(
                context = requireContext(),
                database = database,
                actor = actor,
                module = WarehouseEventSyncManager.MODULE_TV1
            ) {}
        }

        binding.btnNavOutbound.setOnClickListener {
            val main = activity as? com.example.chronovaultwms.MainActivity
            if (main != null) {
                main.navigateToTab(R.id.nav_outbound)
            } else {
                parentFragmentManager.beginTransaction()
                    .replace(R.id.fragmentContainer, com.example.chronovaultwms.outbound.OutboundOrderFragment())
                    .addToBackStack(null)
                    .commit()
            }
        }

        // Bấm vào tên người dùng ở Header để đổi ngay Gmail / Hồ sơ cá nhân
        binding.tvLoggedInUser.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                val currentUserId = sessionManager.getUserId() ?: "USR-001"
                val currentUser = withContext(Dispatchers.IO) { userDao.getUserById(currentUserId) }
                if (currentUser != null) {
                    showEditUserDialog(currentUser)
                }
            }
        }

        binding.btnLogout.setOnClickListener {
            Toast.makeText(requireContext(), "Đã đăng xuất khỏi hệ thống", Toast.LENGTH_SHORT).show()
            val main = activity as? com.example.chronovaultwms.MainActivity
            if (main != null) {
                main.logoutAndReturnToLogin()
            } else {
                sessionManager.clearSession()
                val manager = parentFragmentManager
                manager.popBackStackImmediate(null, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
                manager.beginTransaction()
                    .replace(R.id.fragmentContainer, ProductListFragment())
                    .commit()
            }
        }
    }

    private fun returnToDashboard() {
        val role = sessionManager.getRole()
        if (!sessionManager.isLoggedIn() || (role != "ACCOUNTANT" && role != "STORE_OWNER")) return
        val main = activity as? com.example.chronovaultwms.MainActivity
        if (main != null) {
            main.navigateToTab(R.id.nav_dashboard)
        } else if (!parentFragmentManager.popBackStackImmediate()) {
            parentFragmentManager.beginTransaction()
                .replace(R.id.fragmentContainer, DashboardOverviewFragment())
                .commit()
        }
    }

    private fun loadProductsAndCheckAuth() {
        viewLifecycleOwner.lifecycleScope.launch {
            // Nạp dữ liệu mẫu ban đầu gồm Sản phẩm, Serials, 5 Tài khoản, Đại lý, Đơn sỉ và Nhật ký nếu CSDL rỗng
            DatabaseSeeder.checkAndSeed(
                productDao,
                serialDao,
                userDao,
                auditLogDao,
                database.dealerDao(),
                database.outboundOrderDao(),
                database.dealerReceiptDao(),
                database.inboundDao()
            )
            adminRepo.ensureInitialized()

            // Lấy danh sách sản phẩm từ Room
            allProducts = withContext(Dispatchers.IO) {
                productDao.getAllProducts()
            }

            adapter.updateList(allProducts)
            binding.tvTotalCount.text = resources.getQuantityString(R.plurals.code_product_total_count, allProducts.size, allProducts.size)

            // Kiểm tra trạng thái phiên đăng nhập
            val currentRole = sessionManager.getRole()
            if (!sessionManager.isLoggedIn() || currentRole == "DIRECTOR") {
                sessionManager.clearSession()
                updateUserHeader()
                showLoginDialog()
                return@launch
            }
            updateUserHeader()
        }
    }

    private fun updateUserHeader() {
        val name = sessionManager.getFullName() ?: "Phan Bá Hải Bình"
        val role = sessionManager.getRole() ?: "SYSTEM_ADMIN"
        val roleTitle = com.example.chronovaultwms.core.auth.WorkflowRolePolicy.roleTitle(role, sessionManager.getUsername())
        binding.tvLoggedInUser.text = getString(R.string.code_product_logged_in_user, name, roleTitle)

        // Phân quyền RBAC cho chức năng Khai báo Mẫu đồng hồ mới (F1.1) & Quản trị hệ thống:
        // Chỉ Quản trị hệ thống (SYSTEM_ADMIN) hoặc Chủ cửa hàng (STORE_OWNER) mới có quyền tạo mã SKU mới và vào Cài đặt.
        // Nhân viên kho (OPERATIONS_STAFF), Kế toán (ACCOUNTANT) và Thủ kho (WAREHOUSE_MANAGER) sẽ bị ẩn hoàn toàn để bảo vệ Master Data.
        binding.btnBackDashboard.visibility = if (sessionManager.isLoggedIn() && (role == "ACCOUNTANT" || role == "STORE_OWNER")) View.VISIBLE else View.GONE
        binding.btnSystemSettings.visibility = if (sessionManager.isLoggedIn() && role == "SYSTEM_ADMIN") View.VISIBLE else View.GONE
        val canSyncSocket = sessionManager.isLoggedIn() && role in setOf("SYSTEM_ADMIN", "STORE_OWNER", "WAREHOUSE_MANAGER", "OPERATIONS_STAFF")
        binding.btnNavSocket.visibility = if (canSyncSocket) View.VISIBLE else View.GONE

        if (sessionManager.isLoggedIn()) {
            viewLifecycleOwner.lifecycleScope.launch {
                val canManageProduct = withContext(Dispatchers.IO) {
                    PermissionGuard.hasPermission(database, role, PermissionGuard.PRODUCT_MANAGE)
                }
                if (_binding != null) {
                    binding.fabAddProduct.visibility = if (canManageProduct) View.VISIBLE else View.GONE
                }
            }
        } else {
            binding.fabAddProduct.visibility = View.GONE
        }
    }

    private fun filterProducts(query: String?) {
        if (query.isNullOrBlank()) {
            adapter.updateList(allProducts)
            binding.tvTotalCount.text = resources.getQuantityString(R.plurals.code_product_total_count, allProducts.size, allProducts.size)
        } else {
            val filtered = allProducts.filter {
                it.name.contains(query, ignoreCase = true) ||
                it.productCode.contains(query, ignoreCase = true) ||
                it.brand.contains(query, ignoreCase = true)
            }
            adapter.updateList(filtered)
            binding.tvTotalCount.text = getString(R.string.code_product_search_count, filtered.size)
        }
    }

    /**
     * F1.6: Hộp thoại Đăng Nhập & Đăng Nhập Nhanh 1-Chạm Demo
     */
    private fun showLoginDialog() {
        if (_binding == null || sessionManager.isLoggedIn() || loginDialog?.isShowing == true) return
        val dialogBinding = DialogLoginBinding.inflate(layoutInflater)
        val dialog = AlertDialog.Builder(requireContext())
            .setView(dialogBinding.root)
            .setCancelable(false)
            .create()

        loginDialog = dialog
        dialog.setOnDismissListener {
            if (loginDialog === dialog) loginDialog = null
        }
        val loginButtons = listOf(dialogBinding.btnLoginSubmit, dialogBinding.btnQuickBinh,
            dialogBinding.btnQuickOwner, dialogBinding.btnQuickTam, dialogBinding.btnQuickInbound,
            dialogBinding.btnQuickOps, dialogBinding.btnQuickTu)

        fun completeLoginNavigation(user: UserEntity, sessionId: String) {
            sessionManager.saveSession(
                token = "jwt_${user.userId}",
                userId = user.userId,
                fullName = user.fullName,
                role = user.role,
                username = user.username,
                sessionId = sessionId
            )
            updateUserHeader()
            loginDialog?.dismiss()
            dialog.dismiss()
            Toast.makeText(
                requireContext(),
                "Xin chào ${user.fullName} (${user.role})!",
                Toast.LENGTH_LONG
            ).show()
            val main = activity as? com.example.chronovaultwms.MainActivity
            if (main != null) {
                main.onUserAuthenticated(user.role, user.username)
            } else if (user.role == "ACCOUNTANT" || user.role == "STORE_OWNER") {
                val manager = parentFragmentManager
                manager.popBackStackImmediate(null, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
                manager.beginTransaction()
                    .replace(R.id.fragmentContainer, DashboardOverviewFragment())
                    .commit()
            }
        }

        fun showMandatoryPasswordChangeDialog(user: UserEntity, sessionId: String) {
            val form = DialogAdminChangePasswordBinding.inflate(layoutInflater)
            form.tvChangePwTitle.text = "Yêu cầu đổi mật khẩu bắt buộc"
            form.tvChangePwSubtitle.text = "Tài khoản @${user.username} cần đặt mật khẩu mới trước khi vào hệ thống."
            val pwDialog = MaterialAlertDialogBuilder(requireContext())
                .setView(form.root)
                .setCancelable(false)
                .setPositiveButton("Xác nhận đổi mật khẩu", null)
                .create()
            pwDialog.setOnShowListener {
                pwDialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val p1 = form.etNewPassword.text.toString()
                    val p2 = form.etConfirmNewPassword.text.toString()
                    if (p1 != p2) {
                        Toast.makeText(requireContext(), "Mật khẩu nhập lại không khớp.", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    viewLifecycleOwner.lifecycleScope.launch {
                        val res = adminRepo.changeOwnPassword(user.userId, p1, user.fullName, user.role)
                        Toast.makeText(requireContext(), res.message, Toast.LENGTH_LONG).show()
                        if (res.success) {
                            pwDialog.dismiss()
                            completeLoginNavigation(user.copy(mustChangePassword = false), sessionId)
                        }
                    }
                }
            }
            pwDialog.show()
        }

        fun performLogin(usernameInput: String, passwordInput: String) {
            if (loginInProgress) return
            loginInProgress = true
            loginButtons.forEach { it.isEnabled = false }
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    when (val authResult = adminRepo.authenticate(usernameInput, passwordInput)) {
                        is AuthResult.Success -> {
                            if (authResult.mustChangePassword) {
                                showMandatoryPasswordChangeDialog(authResult.user, authResult.sessionId)
                            } else {
                                completeLoginNavigation(authResult.user, authResult.sessionId)
                            }
                        }
                        is AuthResult.Failure -> {
                            Toast.makeText(requireContext(), authResult.message, Toast.LENGTH_LONG).show()
                        }
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (isAdded) Toast.makeText(requireContext(), "Không thể đăng nhập. Vui lòng thử lại.", Toast.LENGTH_LONG).show()
                } finally {
                    loginInProgress = false
                    loginButtons.forEach { it.isEnabled = true }
                }
            }
        }

        dialogBinding.btnLoginSubmit.setOnClickListener {
            val u = dialogBinding.etLoginUsername.text.toString().trim()
            val p = dialogBinding.etLoginPassword.text.toString().trim()
            if (u.isNotEmpty() && p.isNotEmpty()) {
                performLogin(u, p)
            } else {
                WarehouseEventSyncManager.recordClientError(
                    context = requireContext(),
                    module = WarehouseEventSyncManager.MODULE_TV1,
                    eventType = "TV1_LOGIN_FAILED",
                    aggregateId = u.ifBlank { "empty" },
                    actorName = u.ifBlank { "Khách chưa đăng nhập" },
                    errorMessage = "Đăng nhập thất bại: Chưa nhập đủ tên đăng nhập hoặc mật khẩu"
                )
                Toast.makeText(requireContext(), "Vui lòng nhập đầy đủ tên đăng nhập và mật khẩu!", Toast.LENGTH_SHORT).show()
            }
        }

        // Các nút Đăng Nhập Nhanh 1-Chạm cho 5 Tác Nhân (tách rõ NV Nhập kho & NV Xuất kho)
        dialogBinding.btnQuickBinh.setOnClickListener {
            performLogin("binh_admin", "admin123")
        }
        dialogBinding.btnQuickOwner.setOnClickListener {
            performLogin("owner_boss", "admin123")
        }
        dialogBinding.btnQuickTam.setOnClickListener {
            performLogin("tam_manager", "123")
        }
        dialogBinding.btnQuickInbound.setOnClickListener {
            performLogin("quan_inbound", "123")
        }
        dialogBinding.btnQuickOps.setOnClickListener {
            performLogin("thao_outbound", "123")
        }
        dialogBinding.btnQuickTu.setOnClickListener {
            performLogin("tu_accountant", "123")
        }

        dialog.show()
    }

    /**
     * F1.7 & F1.8: Hộp thoại Quản trị Hệ Thống: 3 Tab (Tài khoản, Ma trận RBAC, Audit Log Trail)
     */
    private fun showSystemManagementDialog() {
        val dialogBinding = DialogSystemManagementBinding.inflate(layoutInflater)
        val dialog = AlertDialog.Builder(requireContext())
            .setView(dialogBinding.root)
            .create()

        fun loadAccountsList() {
            viewLifecycleOwner.lifecycleScope.launch {
                val users = withContext(Dispatchers.IO) { userDao.getAllUsers() }
                dialogBinding.containerAccountsList.removeAllViews()
                users.forEach { user ->
                    val userItemBinding = ItemUserAccountBinding.inflate(layoutInflater, dialogBinding.containerAccountsList, false)
                    userItemBinding.tvUserFullName.text = user.fullName
                    userItemBinding.tvUserUsername.text = getString(R.string.code_user_handle_id, user.username, user.userId)
                    userItemBinding.tvUserRoleBadge.text = user.role
                    userItemBinding.tvUserDepartment.text = getString(R.string.code_with_building, user.department)
                    userItemBinding.tvUserEmail.text = getString(R.string.code_with_mail, user.email)
                    userItemBinding.tvUserIcon.text = when (user.role) {
                        "SYSTEM_ADMIN" -> "🛡️"
                        "STORE_OWNER" -> "👑"
                        "WAREHOUSE_MANAGER" -> "🏢"
                        "OPERATIONS_STAFF" -> "📦"
                        "ACCOUNTANT" -> "💰"
                        else -> "👤"
                    }

                    // Phân quyền RBAC: Quản trị hệ thống (SYSTEM_ADMIN) hoặc Chủ cửa hàng (STORE_OWNER) hoặc chính chủ tài khoản mới có quyền sửa
                    val currentRole = sessionManager.getRole() ?: "SYSTEM_ADMIN"
                    val currentUserId = sessionManager.getUserId() ?: "USR-001"
                    val isAdmin = (currentRole == "SYSTEM_ADMIN" || currentRole == "STORE_OWNER")
                    val canEdit = isAdmin || (currentUserId == user.userId)

                    if (canEdit) {
                        userItemBinding.btnEditAccount.visibility = View.VISIBLE
                        userItemBinding.btnEditAccount.setOnClickListener {
                            showEditUserDialog(user) {
                                loadAccountsList()
                            }
                        }
                    } else {
                        userItemBinding.btnEditAccount.visibility = View.GONE
                    }

                    dialogBinding.containerAccountsList.addView(userItemBinding.root)
                }
            }
        }

        // Tab Switching Logic
        fun switchTab(selectedTab: String) {
            dialogBinding.layoutSectionAccounts.visibility = if (selectedTab == "accounts") View.VISIBLE else View.GONE
            dialogBinding.layoutSectionRoles.visibility = if (selectedTab == "roles") View.VISIBLE else View.GONE
            dialogBinding.layoutSectionLogs.visibility = if (selectedTab == "logs") View.VISIBLE else View.GONE

            val activeBg = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(requireContext(), R.color.accent_gold)
            )
            val inactiveBg = android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
            val activeText = ContextCompat.getColor(requireContext(), R.color.primary)
            val inactiveText = ContextCompat.getColor(requireContext(), R.color.text_secondary)

            fun styleTab(button: com.google.android.material.button.MaterialButton, active: Boolean) {
                button.backgroundTintList = if (active) activeBg else inactiveBg
                button.setTextColor(if (active) activeText else inactiveText)
                button.setTypeface(null, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            }

            styleTab(dialogBinding.btnTabAccounts, selectedTab == "accounts")
            styleTab(dialogBinding.btnTabRoles, selectedTab == "roles")
            styleTab(dialogBinding.btnTabLogs, selectedTab == "logs")
        }

        switchTab("accounts")
        dialogBinding.btnTabAccounts.setOnClickListener { switchTab("accounts") }
        dialogBinding.btnTabRoles.setOnClickListener { switchTab("roles") }
        dialogBinding.btnTabLogs.setOnClickListener { switchTab("logs") }

        // Load Dữ liệu Người Dùng & Audit Logs từ Room Database
        viewLifecycleOwner.lifecycleScope.launch {
            loadAccountsList()

            val logs = withContext(Dispatchers.IO) { auditLogDao.getAllLogs() }
            dialogBinding.containerLogsList.removeAllViews()
            logs.forEach { logItem ->
                val logBinding = ItemAuditLogBinding.inflate(layoutInflater, dialogBinding.containerLogsList, false)
                logBinding.tvLogAction.text = logItem.action
                logBinding.tvLogTimestamp.text = logItem.timestamp
                logBinding.tvLogActor.text = logItem.actorName
                logBinding.tvLogDetails.text = logItem.details
                logBinding.tvLogTerminal.text = getString(R.string.code_log_address, logItem.ipAddress)
                dialogBinding.containerLogsList.addView(logBinding.root)
            }
        }

        dialogBinding.btnCloseSystemMgmt.setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
    }

    /**
     * F1.9: Hộp thoại Chỉnh Sửa Hồ Sơ, Đổi Gmail, Họ Tên, Mật Khẩu trực tiếp trong app
     */
    private fun showEditUserDialog(user: UserEntity, onUpdated: (() -> Unit)? = null) {
        val currentRole = sessionManager.getRole().orEmpty()
        val currentUserId = sessionManager.getUserId().orEmpty()
        val isAdmin = (currentRole == "SYSTEM_ADMIN")
        if (!isAdmin && currentUserId != user.userId) {
            Toast.makeText(
                requireContext(),
                "⛔ Chỉ Quản trị hệ thống mới có quyền sửa tài khoản của người khác!",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val editBinding = DialogUserEditBinding.inflate(layoutInflater)
        val editDialog = AlertDialog.Builder(requireContext())
            .setView(editBinding.root)
            .create()

        editBinding.tvEditSubtitle.text = getString(R.string.code_edit_user_subtitle, user.username, user.role, user.userId)
        editBinding.etEditFullName.setText(user.fullName)
        editBinding.etEditEmail.setText(user.email)
        editBinding.etEditDepartment.setText(user.department)

        editBinding.btnCancelEdit.setOnClickListener {
            editDialog.dismiss()
        }

        editBinding.btnSaveUserEdit.setOnClickListener {
            val newFullName = editBinding.etEditFullName.text.toString().trim()
            val newEmail = editBinding.etEditEmail.text.toString().trim()
            val newDept = editBinding.etEditDepartment.text.toString().trim()
            val newPass = editBinding.etEditPassword.text.toString().trim()

            if (newFullName.isEmpty()) {
                editBinding.tilEditFullName.error = "Vui lòng nhập họ và tên"
                return@setOnClickListener
            }
            if (newEmail.isEmpty() || !newEmail.contains("@")) {
                editBinding.tilEditEmail.error = "Địa chỉ Gmail không hợp lệ (cần có @)"
                return@setOnClickListener
            }

            viewLifecycleOwner.lifecycleScope.launch {
                if (newPass.isNotEmpty()) {
                    val minLen = adminRepo.getSettingInt(AdminRepository.SETTING_MIN_PASSWORD_LEN, 6)
                    val reqDigit = adminRepo.getSettingBool(AdminRepository.SETTING_REQUIRE_DIGIT, true)
                    val policyErr = PasswordHasher.validatePolicy(newPass, minLen, reqDigit)
                    if (policyErr != null) {
                        Toast.makeText(requireContext(), policyErr, Toast.LENGTH_LONG).show()
                        return@launch
                    }
                }
                val updatedUser = user.copy(
                    fullName = newFullName,
                    email = newEmail,
                    department = newDept.ifEmpty { user.department },
                    password = if (newPass.isNotEmpty()) PasswordHasher.hash(newPass) else user.password
                )

                withContext(Dispatchers.IO) {
                    userDao.updateUser(updatedUser)

                    // Ghi nhận Audit Log
                    val currentTime = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date())
                    val log = AuditLogEntity(
                        timestamp = currentTime,
                        actorName = sessionManager.getFullName() ?: user.fullName,
                        role = sessionManager.getRole() ?: user.role,
                        action = "CẬP_NHẬT_HỒ_SƠ",
                        details = "Cập nhật Gmail thành '$newEmail', Họ tên: '$newFullName' cho tài khoản @${user.username}.",
                        ipAddress = DeviceNetworkUtils.getTerminalSignature(),
                        beforeValue = "name=${user.fullName}, email=${user.email}",
                        afterValue = "name=$newFullName, email=$newEmail"
                    )
                    auditLogDao.insertLog(log)
                }
                WarehouseEventSyncManager.recordAndSync(
                    context = requireContext(),
                    module = WarehouseEventSyncManager.MODULE_TV1,
                    eventType = "TV1_USER_UPDATED",
                    aggregateId = user.userId,
                    actorName = sessionManager.getFullName() ?: user.fullName,
                    summary = "Cập nhật hồ sơ @${user.username} -> $newEmail",
                    extras = mapOf("username" to user.username, "email" to newEmail)
                )

                // Nếu đang chỉnh sửa tài khoản hiện tại, cập nhật lại Session & Header
                if (sessionManager.getUserId() == user.userId) {
                    sessionManager.saveSession(
                        token = sessionManager.getToken() ?: "jwt_${user.userId}",
                        userId = user.userId,
                        fullName = newFullName,
                        role = user.role,
                        username = user.username,
                        sessionId = sessionManager.getSessionId().orEmpty()
                    )
                    updateUserHeader()
                }

                editDialog.dismiss()
                Toast.makeText(requireContext(), "✅ Đã cập nhật hồ sơ thành công: $newEmail", Toast.LENGTH_LONG).show()
                onUpdated?.invoke()
            }
        }

        editDialog.show()
    }

    private fun showProductDetailDialog(product: ProductEntity) {
        val details = """
            • Thương hiệu: ${product.brand}
            • Phân loại: ${product.category}
            • Mã SKU: ${product.productCode}
            • Đường kính mặt: ${product.caseDiameter}
            • Màu mặt số: ${product.dialColor}
            • Bộ máy: ${product.movementType}
            • Chống nước: ${product.waterResistance}
            • Tồn kho: ${product.stockQuantity} chiếc
            • Giá sỉ B2B: %,.0f ₫
            • Giá niêm yết hãng: %,.0f ₫
        """.trimIndent().format(product.wholesalePrice, product.retailPrice)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(product.name)
            .setMessage(details)
            .setPositiveButton("Xem Serial Timeline (F1.3)") { _, _ ->
                showSerialTimelineDialog(product)
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    /**
     * F1.1: Biểu mẫu thêm mới mẫu đồng hồ Luxury vào cơ sở dữ liệu Room
     */
    private fun showAddProductDialog() {
        val dialogBinding = DialogProductAddBinding.inflate(layoutInflater)
        val dialog = AlertDialog.Builder(requireContext())
            .setView(dialogBinding.root)
            .create()

        val defaultBrands = listOf(
            "Rolex", "Omega", "Patek Philippe", "Audemars Piguet",
            "Cartier", "Grand Seiko", "Tudor", "IWC Schaffhausen", "Hublot", "Breitling"
        )
        val defaultCategories = listOf("Diver", "Chronograph", "Dress", "Luxury Sports", "Complications", "Pilot", "GMT")

        viewLifecycleOwner.lifecycleScope.launch {
            val (brands, categories) = withContext(Dispatchers.IO) {
                val b = database.adminDao().getActiveCatalogItemsByType(AdminRepository.CATALOG_BRAND).map { it.name }
                val c = database.adminDao().getActiveCatalogItemsByType(AdminRepository.CATALOG_CATEGORY).map { it.name }
                (b.ifEmpty { defaultBrands }) to (c.ifEmpty { defaultCategories })
            }
            val brandAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, brands)
            dialogBinding.actvBrand.setAdapter(brandAdapter)
            dialogBinding.actvBrand.setText(brands[0], false)

            val categoryAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, categories)
            dialogBinding.actvCategory.setAdapter(categoryAdapter)
            dialogBinding.actvCategory.setText(categories[0], false)
        }

        dialogBinding.btnCancel.setOnClickListener {
            dialog.dismiss()
        }

        dialogBinding.btnSaveProduct.setOnClickListener {
            val currentRole = sessionManager.getRole().orEmpty()
            val sku = dialogBinding.etSku.text.toString().trim()
            val name = dialogBinding.etName.text.toString().trim()
            val brand = dialogBinding.actvBrand.text.toString().trim()
            val category = dialogBinding.actvCategory.text.toString().trim()
            val wholesalePriceStr = dialogBinding.etWholesalePrice.text.toString().trim()
            val retailPriceStr = dialogBinding.etRetailPrice.text.toString().trim()
            val stockStr = dialogBinding.etStockQuantity.text.toString().trim()
            val caseDiameter = dialogBinding.etCaseDiameter.text.toString().trim()
            val dialColor = dialogBinding.etDialColor.text.toString().trim()
            val movement = dialogBinding.etMovement.text.toString().trim()
            val waterResistance = dialogBinding.etWaterResistance.text.toString().trim()

            if (sku.isEmpty()) {
                dialogBinding.tilSku.error = "Vui lòng nhập mã SKU"
                WarehouseEventSyncManager.recordClientError(requireContext(), WarehouseEventSyncManager.MODULE_TV1, "TV1_PRODUCT_INVALID", "SKU_EMPTY", sessionManager.getFullName() ?: "Admin", "Lỗi khai báo sản phẩm: Thiếu mã SKU")
                return@setOnClickListener
            }
            if (name.isEmpty()) {
                dialogBinding.tilName.error = "Vui lòng nhập tên mẫu đồng hồ"
                WarehouseEventSyncManager.recordClientError(requireContext(), WarehouseEventSyncManager.MODULE_TV1, "TV1_PRODUCT_INVALID", sku, sessionManager.getFullName() ?: "Admin", "Lỗi khai báo sản phẩm ($sku): Thiếu tên mẫu đồng hồ")
                return@setOnClickListener
            }
            val wholesalePrice = wholesalePriceStr.toDoubleOrNull()
            if (wholesalePrice == null || wholesalePrice <= 0) {
                dialogBinding.tilWholesalePrice.error = "Giá sỉ không hợp lệ"
                WarehouseEventSyncManager.recordClientError(requireContext(), WarehouseEventSyncManager.MODULE_TV1, "TV1_PRODUCT_INVALID", sku, sessionManager.getFullName() ?: "Admin", "Lỗi khai báo sản phẩm ($sku): Giá sỉ không hợp lệ ($wholesalePriceStr)")
                return@setOnClickListener
            }
            val retailPrice = retailPriceStr.toDoubleOrNull() ?: (wholesalePrice * 1.15)
            val stock = stockStr.toIntOrNull() ?: 1

            val newProduct = ProductEntity(
                productCode = sku,
                name = name,
                brand = brand,
                category = category,
                wholesalePrice = wholesalePrice,
                retailPrice = retailPrice,
                stockQuantity = stock,
                caseDiameter = caseDiameter.ifEmpty { "40mm" },
                dialColor = dialColor.ifEmpty { "Đen" },
                movementType = movement.ifEmpty { "Automatic" },
                waterResistance = waterResistance.ifEmpty { "100m" }
            )

            val currentTime = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
            val cleanSku = sku.replace(Regex("[^A-Za-z0-9]"), "")
            val newSerials = if (stock > 0) {
                (1..stock).map { idx ->
                    SerialEntity(
                        serialNumber = "${cleanSku}-2026-${idx.toString().padStart(3, '0')}",
                        productCode = sku,
                        status = "IN_STOCK",
                        currentLocation = "K1-A01",
                        importDate = currentTime,
                        unitCost = wholesalePrice * 0.85,
                        supplierName = "$brand International Official",
                        dealerName = null,
                        qcNotes = "Nhập mới nguyên hộp, thẻ bảo hành điện tử chính hãng"
                    )
                }
            } else {
                emptyList()
            }

            val actorName = sessionManager.getFullName() ?: "Phan Bá Hải Bình"
            val actorRole = sessionManager.getRole() ?: "SYSTEM_ADMIN"
            val auditLog = AuditLogEntity(
                timestamp = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date()),
                actorName = actorName,
                role = actorRole,
                action = "THÊM_ĐỒNG_HỒ",
                details = "Thêm mới mẫu $name (SKU: $sku) với số lượng $stock chiếc vào kho.",
                ipAddress = DeviceNetworkUtils.getTerminalSignature(),
                module = "TV1_PRODUCT"
            )

            viewLifecycleOwner.lifecycleScope.launch {
                val allowed = withContext(Dispatchers.IO) {
                    PermissionGuard.hasPermission(database, currentRole, PermissionGuard.PRODUCT_MANAGE)
                }
                if (!allowed) {
                    Toast.makeText(requireContext(), "⛔ Bạn không có quyền khai báo mẫu đồng hồ mới!", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                    return@launch
                }
                val defaultMoq = adminRepo.getSettingInt(AdminRepository.SETTING_DEFAULT_MOQ, 2)
                val productWithMoq = newProduct.copy(minDispatchQuantity = defaultMoq)
                withContext(Dispatchers.IO) {
                    productDao.insertProduct(productWithMoq)
                    if (newSerials.isNotEmpty()) {
                        serialDao.insertAll(newSerials)
                    }
                    auditLogDao.insertLog(auditLog)
                    allProducts = productDao.getAllProducts()
                }
                WarehouseEventSyncManager.recordAndSync(
                    context = requireContext(),
                    module = WarehouseEventSyncManager.MODULE_TV1,
                    eventType = "TV1_PRODUCT_CREATED",
                    aggregateId = sku,
                    actorName = actorName,
                    summary = "Khai báo mẫu $name ($stock chiếc)",
                    extras = mapOf("productCode" to sku, "brand" to brand, "quantity" to stock)
                )

                adapter.updateList(allProducts)
                binding.tvTotalCount.text = resources.getQuantityString(R.plurals.code_product_total_count, allProducts.size, allProducts.size)
                dialog.dismiss()
                Toast.makeText(requireContext(), "✅ Đã thêm thành công: $name", Toast.LENGTH_LONG).show()
            }
        }

        dialog.show()
    }

    /**
     * F1.2 & F1.3: Hộp thoại Tra cứu Timeline Vòng đời Serial Number
     */
    private fun showSerialTimelineDialog(product: ProductEntity) {
        viewLifecycleOwner.lifecycleScope.launch {
            val serialList = withContext(Dispatchers.IO) {
                serialDao.getSerialsByProduct(product.productCode)
            }

            if (serialList.isEmpty()) {
                Toast.makeText(
                    requireContext(),
                    "Chưa có số Serial nào cho mẫu đồng hồ này!",
                    Toast.LENGTH_SHORT
                ).show()
                return@launch
            }

            val dialogBinding = DialogProductSerialTimelineBinding.inflate(layoutInflater)
            val dialog = AlertDialog.Builder(requireContext())
                .setView(dialogBinding.root)
                .create()

            dialogBinding.tvTimelineWatchName.text = product.name
            dialogBinding.tvTimelineSku.text = getString(R.string.code_timeline_sku, product.productCode, product.brand)

            val serialDisplayList = serialList.map { "${it.serialNumber} (${it.status})" }
            val serialDropdownAdapter = ArrayAdapter(
                requireContext(),
                android.R.layout.simple_dropdown_item_1line,
                serialDisplayList
            )
            dialogBinding.actvSerialSelector.setAdapter(serialDropdownAdapter)
            dialogBinding.actvSerialSelector.setText(serialDisplayList[0], false)

            fun renderTimelineForSerial(serial: SerialEntity) {
                when (serial.status) {
                    "IN_STOCK" -> {
                        dialogBinding.tvSerialStatusBadge.text = getString(R.string.code_serial_in_stock)
                        dialogBinding.tvSerialStatusBadge.backgroundTintList =
                            ContextCompat.getColorStateList(requireContext(), R.color.badge_stock_bg)
                        dialogBinding.tvSerialStatusBadge.setTextColor(
                            ContextCompat.getColor(requireContext(), R.color.badge_stock_text)
                        )
                    }
                    "ALLOCATED" -> {
                        dialogBinding.tvSerialStatusBadge.text = getString(R.string.code_serial_allocated)
                        dialogBinding.tvSerialStatusBadge.backgroundTintList =
                            ContextCompat.getColorStateList(requireContext(), R.color.badge_low_bg)
                        dialogBinding.tvSerialStatusBadge.setTextColor(
                            ContextCompat.getColor(requireContext(), R.color.badge_low_text)
                        )
                    }
                    else -> {
                        dialogBinding.tvSerialStatusBadge.text = getString(R.string.code_serial_other_status, serial.status)
                        dialogBinding.tvSerialStatusBadge.backgroundTintList =
                            ContextCompat.getColorStateList(requireContext(), R.color.primary)
                        dialogBinding.tvSerialStatusBadge.setTextColor(
                            ContextCompat.getColor(requireContext(), R.color.white)
                        )
                    }
                }

                dialogBinding.tvSerialLocation.text = getString(R.string.code_serial_location, serial.currentLocation)
                dialogBinding.tvSerialCost.text = getString(
                    R.string.code_serial_cost,
                    String.format(Locale.getDefault(), "%,.0f", serial.unitCost)
                )
                dialogBinding.tvSerialQc.text = getString(R.string.code_serial_qc, serial.qcNotes)

                dialogBinding.layoutTimelineSteps.removeAllViews()

                val steps = listOf(
                    Triple(
                        "1. 📦 Nhập Khẩu Quốc Tế & Thông Quan",
                        serial.importDate,
                        "Vận chuyển đường hàng không chuyên dụng từ ${serial.supplierName}. Kiểm tra niêm phong hải quan hợp lệ."
                    ),
                    Triple(
                        "2. 🔍 Thẩm Định Kỹ Thuật & Giám Định Máy",
                        serial.importDate,
                        "${serial.qcNotes}. Đo sai số máy điện tử, kiểm tra áp suất chống nước đạt chuẩn."
                    ),
                    Triple(
                        "3. 📍 Nhập Kho & Phân Bổ Ngăn Kệ Vật Lý",
                        serial.importDate,
                        "Đã lưu trữ an toàn tại vị trí ${serial.currentLocation}. Kích hoạt mã định danh RFID/Barcode theo dõi."
                    ),
                    Triple(
                        "4. 🔒 Khóa Giữ Chỗ Lệnh Điều Phối (Allocation)",
                        if (serial.status == "ALLOCATED" || serial.status == "DELIVERED" || serial.status == "DISPATCHED") "Đã xác nhận" else "Sẵn sàng",
                        if (serial.dealerName != null) "Đã khóa tự động giữ chỗ cho: ${serial.dealerName}." else "Hàng khả dụng sẵn sàng phân bổ theo lệnh điều phối kho."
                    ),
                    Triple(
                        "5. 🚚 Quét Barcode Xuất Bến & Bàn Giao Vận Chuyển",
                        if (serial.status == "DELIVERED" || serial.status == "DISPATCHED") "Hoàn thành" else "Chờ xuất bến",
                        if (serial.status == "DELIVERED" || serial.status == "DISPATCHED") "Đã quét xuất kho Serial ${serial.serialNumber}, bàn giao xe vận tải có niêm phong bảo mật." else "Đang chờ lệnh điều phối và phiếu xuất kho được duyệt."
                    ),
                    Triple(
                        "6. 🛡️ Bàn Giao Đơn Vị Nhận & Kích Hoạt Bảo Hành Điện Tử",
                        if (serial.status == "DELIVERED" || serial.status == "DISPATCHED") "Đã kích hoạt" else "Chưa kích hoạt",
                        if (serial.status == "DELIVERED" || serial.status == "DISPATCHED") "Đơn vị tiếp nhận đã ký biên bản bàn giao. Đã kích hoạt bảo hành chính hãng toàn cầu 5 năm." else "Bảo hành sẽ được tự động kích hoạt ngay khi hoàn tất bàn giao xuất kho."
                    )
                )

                steps.forEachIndexed { index, (title, time, desc) ->
                    val stepBinding = ItemProductTimelineStepBinding.inflate(
                        layoutInflater,
                        dialogBinding.layoutTimelineSteps,
                        false
                    )
                    stepBinding.tvStepTitle.text = title
                    stepBinding.tvStepTime.text = time
                    stepBinding.tvStepDesc.text = desc

                    if (index == steps.size - 1) {
                        stepBinding.viewTimelineLine.visibility = View.INVISIBLE
                    }

                    val isDeliveredOrDispatched = serial.status == "DELIVERED" || serial.status == "DISPATCHED"
                    val isCompleted = when (index) {
                        0, 1, 2 -> true
                        3 -> serial.status == "ALLOCATED" || isDeliveredOrDispatched
                        4, 5 -> isDeliveredOrDispatched
                        else -> false
                    }

                    if (isCompleted) {
                        stepBinding.viewTimelineDot.backgroundTintList =
                            ContextCompat.getColorStateList(requireContext(), R.color.accent_gold)
                        stepBinding.tvStepTitle.setTextColor(
                            ContextCompat.getColor(requireContext(), R.color.primary)
                        )
                    } else {
                        stepBinding.viewTimelineDot.backgroundTintList =
                            ContextCompat.getColorStateList(requireContext(), R.color.border_color)
                        stepBinding.tvStepTitle.setTextColor(
                            ContextCompat.getColor(requireContext(), R.color.text_secondary)
                        )
                    }

                    dialogBinding.layoutTimelineSteps.addView(stepBinding.root)
                }
            }

            renderTimelineForSerial(serialList[0])

            dialogBinding.actvSerialSelector.setOnItemClickListener { _, _, position, _ ->
                renderTimelineForSerial(serialList[position])
            }

            dialogBinding.btnCloseTimeline.setOnClickListener {
                dialog.dismiss()
            }

            dialog.show()
        }
    }

    override fun onDestroyView() {
        loginDialog?.dismiss()
        loginDialog = null
        loginInProgress = false
        super.onDestroyView()
        _binding = null
    }
}

package com.example.chronovaultwms

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.get
import androidx.core.view.size
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.lifecycleScope
import com.example.chronovaultwms.admin.AdminConsoleFragment
import com.example.chronovaultwms.admin.AdminRepository
import com.example.chronovaultwms.core.auth.SessionManager
import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.network.WarehouseEventSyncManager
import com.example.chronovaultwms.dashboard.DashboardOverviewFragment
import com.example.chronovaultwms.inbound.InboundReceiptFragment
import com.example.chronovaultwms.inventory.WarehouseMapFragment
import com.example.chronovaultwms.outbound.OutboundOrderFragment
import com.example.chronovaultwms.product.ProductListFragment
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var bottomNav: BottomNavigationView
    private var suppressNavListener = false
    private var handlingRevocation = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val root = findViewById<View>(R.id.mainRoot)
        bottomNav = findViewById(R.id.bottomNavigation)

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        findViewById<View>(R.id.fragmentContainer).doOnPreDraw { view ->
            view.postInvalidateOnAnimation()
        }

        bottomNav.setOnItemSelectedListener { item ->
            if (suppressNavListener) return@setOnItemSelectedListener true
            openFragmentForTab(item.itemId)
            true
        }

        // Lắng nghe lệnh Thu hồi phiên / Khóa tài khoản từ xa qua TCP Socket Server
        WarehouseEventSyncManager.setSessionRevokedListener { reason ->
            runOnUiThread {
                handleRemoteSessionRevoked(reason)
            }
        }

        val session = SessionManager(this)
        if (savedInstanceState == null || supportFragmentManager.findFragmentById(R.id.fragmentContainer) == null) {
            session.clearSession()
            bottomNav.visibility = View.GONE
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragmentContainer, ProductListFragment())
                .commitNow()
        } else if (session.isLoggedIn()) {
            configureNavigationForRole(
                role = session.getRole().orEmpty(),
                username = session.getUsername().orEmpty()
            )
            WarehouseEventSyncManager.startKeepAliveSession(
                context = this,
                actorName = session.getFullName().orEmpty().ifBlank { session.getUsername().orEmpty() },
                role = session.getRole().orEmpty(),
                username = session.getUsername().orEmpty(),
                sessionId = session.getSessionId().orEmpty()
            )
        } else {
            bottomNav.visibility = View.GONE
        }
    }

    override fun onResume() {
        super.onResume()
        checkSessionValidity()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        val session = SessionManager(this)
        if (session.isLoggedIn()) {
            session.touchLastActive()
        }
    }

    /**
     * Kiểm tra hết hạn phiên (Session Timeout) và trạng thái thu hồi cục bộ.
     */
    private fun checkSessionValidity() {
        val session = SessionManager(this)
        if (!session.isLoggedIn()) return
        val sessionId = session.getSessionId().orEmpty()
        val lastActive = session.getLastActiveMillis()
        val actorName = session.getFullName().orEmpty().ifBlank { session.getUsername().orEmpty() }
        val role = session.getRole().orEmpty()

        lifecycleScope.launch {
            val db = ChronoVaultDatabase.getInstance(this@MainActivity)
            val repo = AdminRepository(this@MainActivity, db)
            val invalidReason = withContext(Dispatchers.IO) {
                val timeoutMinutes = repo.getSettingInt(AdminRepository.SETTING_SESSION_TIMEOUT_MINUTES, 30)
                if (lastActive > 0L && System.currentTimeMillis() - lastActive > timeoutMinutes * 60_000L) {
                    if (sessionId.isNotBlank()) {
                        db.adminDao().updateSessionStatus(sessionId, "EXPIRED", "SYSTEM", "Hết thời gian chờ ($timeoutMinutes phút)")
                    }
                    repo.recordAudit(
                        actorName = actorName,
                        role = role,
                        action = "HẾT_HẠN_PHIÊN",
                        details = "Phiên $sessionId tự động đăng xuất do không thao tác quá $timeoutMinutes phút.",
                        severity = "WARNING"
                    )
                    return@withContext "Phiên làm việc đã hết hạn do không thao tác quá $timeoutMinutes phút. Vui lòng đăng nhập lại."
                }
                if (sessionId.isNotBlank()) {
                    val row = db.adminDao().getSessionById(sessionId)
                    if (row != null && row.status != "ACTIVE") {
                        return@withContext row.revokeReason.ifBlank { "Phiên làm việc đã bị thu hồi." }
                    }
                }
                null
            }
            if (invalidReason != null && !isFinishing) {
                handleRemoteSessionRevoked(invalidReason)
            }
        }
    }

    private fun handleRemoteSessionRevoked(reason: String) {
        if (handlingRevocation || isFinishing) return
        val session = SessionManager(this)
        if (!session.isLoggedIn()) return
        handlingRevocation = true
        val sessionId = session.getSessionId()
        val actorName = session.getFullName().orEmpty()
        lifecycleScope.launch(Dispatchers.IO) {
            if (!sessionId.isNullOrBlank()) {
                runCatching {
                    ChronoVaultDatabase.getInstance(this@MainActivity)
                        .adminDao()
                        .updateSessionStatus(sessionId, "REVOKED", "SYSTEM_ADMIN", reason)
                }
            }
        }
        logoutAndReturnToLogin()
        MaterialAlertDialogBuilder(this)
            .setTitle("Phiên làm việc đã kết thúc")
            .setMessage(reason)
            .setCancelable(false)
            .setPositiveButton("Đăng nhập lại") { _, _ ->
                handlingRevocation = false
            }
            .show()
    }

    /**
     * Điều hướng người dùng ngay sau khi đăng nhập thành công theo đúng Vai trò (RBAC)
     * và hiển thị thanh BottomNavigation với các phân hệ được cấp phép.
     */
    fun onUserAuthenticated(role: String, username: String) {
        handlingRevocation = false
        configureNavigationForRole(role, username)
        val session = SessionManager(this)
        WarehouseEventSyncManager.startKeepAliveSession(
            context = this,
            actorName = session.getFullName().orEmpty().ifBlank { username },
            role = role,
            username = username,
            sessionId = session.getSessionId().orEmpty()
        )
        val landingTab = defaultTabForActor(role, username)
        navigateToTab(landingTab)
    }

    fun navigateToTab(tabId: Int) {
        val menuItem = bottomNav.menu.findItem(tabId)
        if (menuItem != null && menuItem.isVisible) {
            suppressNavListener = true
            bottomNav.selectedItemId = tabId
            suppressNavListener = false
        }
        openFragmentForTab(tabId)
    }

    fun logoutAndReturnToLogin() {
        val session = SessionManager(this)
        val sid = session.getSessionId()
        val actorName = session.getFullName().orEmpty().ifBlank { session.getUsername().orEmpty() }
        if (!sid.isNullOrBlank()) {
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching {
                    AdminRepository(this@MainActivity, ChronoVaultDatabase.getInstance(this@MainActivity))
                        .markSessionLoggedOut(sid, actorName)
                }
            }
        }
        WarehouseEventSyncManager.stopKeepAliveSession()
        session.clearSession()
        bottomNav.visibility = View.GONE
        supportFragmentManager.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, ProductListFragment())
            .commit()
    }

    override fun onDestroy() {
        WarehouseEventSyncManager.setSessionRevokedListener(null)
        if (isFinishing) {
            WarehouseEventSyncManager.stopKeepAliveSession()
        }
        super.onDestroy()
    }

    private fun configureNavigationForRole(role: String, username: String) {
        bottomNav.menu.clear()
        if (role == "SYSTEM_ADMIN") {
            // Đúng chuẩn Bất kiêm nhiệm vụ (SoD): Quản trị hệ thống chỉ mở 2 tab Quản trị + Sản phẩm (Master Data)
            bottomNav.inflateMenu(R.menu.bottom_nav_admin_menu)
            bottomNav.visibility = View.VISIBLE
            return
        }

        bottomNav.inflateMenu(R.menu.bottom_nav_menu)
        val allowedTabs = when (role) {
            "STORE_OWNER" -> setOf(
                R.id.nav_products,
                R.id.nav_inbound,
                R.id.nav_outbound,
                R.id.nav_inventory,
                R.id.nav_dashboard
            )
            "WAREHOUSE_MANAGER" -> setOf(
                R.id.nav_inventory,
                R.id.nav_outbound,
                R.id.nav_inbound,
                R.id.nav_products
            )
            "OPERATIONS_STAFF" -> when (username) {
                "quan_inbound" -> setOf(R.id.nav_inbound, R.id.nav_inventory, R.id.nav_products)
                "thao_outbound" -> setOf(R.id.nav_outbound, R.id.nav_inventory, R.id.nav_products)
                else -> setOf(R.id.nav_outbound, R.id.nav_inbound, R.id.nav_inventory, R.id.nav_products)
            }
            "ACCOUNTANT" -> setOf(
                R.id.nav_dashboard,
                R.id.nav_inbound,
                R.id.nav_outbound,
                R.id.nav_products
            )
            else -> setOf(R.id.nav_products)
        }

        val menu = bottomNav.menu
        for (i in 0 until menu.size) {
            val item = menu[i]
            item.isVisible = item.itemId in allowedTabs
        }
        bottomNav.visibility = View.VISIBLE
    }

    private fun defaultTabForActor(role: String, username: String): Int = when (role) {
        "SYSTEM_ADMIN" -> R.id.nav_admin
        "STORE_OWNER" -> R.id.nav_dashboard
        "WAREHOUSE_MANAGER" -> R.id.nav_inventory
        "OPERATIONS_STAFF" -> when (username) {
            "quan_inbound" -> R.id.nav_inbound
            else -> R.id.nav_outbound
        }
        "ACCOUNTANT" -> R.id.nav_dashboard
        else -> R.id.nav_products
    }

    private fun openFragmentForTab(tabId: Int) {
        val fragment: Fragment = when (tabId) {
            R.id.nav_admin -> AdminConsoleFragment()
            R.id.nav_inbound -> InboundReceiptFragment()
            R.id.nav_outbound -> OutboundOrderFragment()
            R.id.nav_inventory -> WarehouseMapFragment()
            R.id.nav_dashboard -> DashboardOverviewFragment()
            else -> ProductListFragment()
        }
        supportFragmentManager.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, fragment)
            .commit()
    }
}

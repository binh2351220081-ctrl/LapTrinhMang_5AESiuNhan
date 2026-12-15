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
import com.example.chronovaultwms.core.auth.SessionManager
import com.example.chronovaultwms.core.network.WarehouseEventSyncManager
import com.example.chronovaultwms.dashboard.DashboardOverviewFragment
import com.example.chronovaultwms.inbound.InboundReceiptFragment
import com.example.chronovaultwms.inventory.WarehouseMapFragment
import com.example.chronovaultwms.outbound.OutboundOrderFragment
import com.example.chronovaultwms.product.ProductListFragment
import com.google.android.material.bottomnavigation.BottomNavigationView

class MainActivity : AppCompatActivity() {

    private lateinit var bottomNav: BottomNavigationView
    private var suppressNavListener = false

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
                role = session.getRole().orEmpty()
            )
        } else {
            bottomNav.visibility = View.GONE
        }
    }

    /**
     * Điều hướng người dùng ngay sau khi đăng nhập thành công theo đúng Vai trò (RBAC)
     * và hiển thị thanh BottomNavigation với các phân hệ được cấp phép.
     */
    fun onUserAuthenticated(role: String, username: String) {
        configureNavigationForRole(role, username)
        val session = SessionManager(this)
        WarehouseEventSyncManager.startKeepAliveSession(
            context = this,
            actorName = session.getFullName().orEmpty().ifBlank { username },
            role = role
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
        WarehouseEventSyncManager.stopKeepAliveSession()
        SessionManager(this).clearSession()
        bottomNav.visibility = View.GONE
        supportFragmentManager.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, ProductListFragment())
            .commit()
    }

    override fun onDestroy() {
        if (isFinishing) {
            WarehouseEventSyncManager.stopKeepAliveSession()
        }
        super.onDestroy()
    }

    private fun configureNavigationForRole(role: String, username: String) {
        val allowedTabs = when (role) {
            "SYSTEM_ADMIN", "STORE_OWNER" -> setOf(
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
        "SYSTEM_ADMIN" -> R.id.nav_products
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

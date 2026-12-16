package com.example.chronovaultwms.inventory

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.example.chronovaultwms.MainActivity
import com.example.chronovaultwms.R
import com.example.chronovaultwms.core.auth.SessionManager
import com.google.android.material.tabs.TabLayout

/**
 * Phân hệ 4: Quản lý Tồn Kho, Vị Trí Kệ Bin/Rack & Kiểm Kê
 * Phụ trách: TV4 - Võ Công Tâm
 * Tích hợp 3 màn hình con: Sơ đồ Kệ (LocationMatrixFragment), Chất lượng (InventoryStatusFragment),
 * Thẻ kho (StockCardFragment) và màn hình Kiểm kê mù (StockAuditActivity).
 */
class WarehouseMapFragment : Fragment(R.layout.fragment_warehouse_map) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val session = SessionManager(requireContext())
        val tvSession = view.findViewById<TextView>(R.id.tvInventorySession)
        val btnAudit = view.findViewById<TextView>(R.id.btnOpenStockAudit)
        val btnLogout = view.findViewById<TextView>(R.id.btnInventoryLogout)
        val tabLayout = view.findViewById<TabLayout>(R.id.tabInventoryHub)

        val role = session.getRole().orEmpty()
        val roleTitle = com.example.chronovaultwms.core.auth.WorkflowRolePolicy.roleTitle(role, session.getUsername())
        val hint = com.example.chronovaultwms.core.auth.WorkflowRolePolicy.inventoryWorkflowHint(role)
        tvSession.text = "${session.getFullName() ?: "Võ Công Tâm"} · $roleTitle\n$hint"

        val canLeadAudit = com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canManageWarehouseInventory(role)
        btnAudit.visibility = if (canLeadAudit) View.VISIBLE else View.GONE
        btnAudit.setOnClickListener {
            if (!canLeadAudit) return@setOnClickListener
            startActivity(Intent(requireContext(), StockAuditActivity::class.java))
        }

        btnLogout.setOnClickListener {
            (activity as? MainActivity)?.logoutAndReturnToLogin()
        }

        tabLayout.removeAllTabs()
        tabLayout.addTab(tabLayout.newTab().setText("Sơ đồ Kệ"))
        tabLayout.addTab(tabLayout.newTab().setText("Chất lượng"))
        tabLayout.addTab(tabLayout.newTab().setText("Thẻ kho"))

        fun showChild(index: Int) {
            val child: Fragment = when (index) {
                1 -> InventoryStatusFragment()
                2 -> StockCardFragment()
                else -> LocationMatrixFragment()
            }
            childFragmentManager.beginTransaction()
                .replace(R.id.inventoryChildContainer, child)
                .commit()
        }

        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                showChild(tab?.position ?: 0)
            }
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        if (savedInstanceState == null) {
            showChild(0)
        }
    }
}

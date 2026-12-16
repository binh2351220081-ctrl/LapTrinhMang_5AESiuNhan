package com.example.chronovaultwms.dashboard

import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.chronovaultwms.R
import com.example.chronovaultwms.core.auth.WorkflowRolePolicy
import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.database.DatabaseSeeder
import com.example.chronovaultwms.core.network.WarehouseEventSyncManager
import com.example.chronovaultwms.dashboard.model.DashboardSnapshot
import com.example.chronovaultwms.dashboard.ui.DashboardViewModel
import com.example.chronovaultwms.dashboard.ui.ReportContainerFragment
import com.example.chronovaultwms.dashboard.ui.adapter.ActivityAdapter
import com.example.chronovaultwms.dashboard.ui.adapter.TopProductAdapter
import com.example.chronovaultwms.databinding.FragmentDashboardOverviewBinding
import com.example.chronovaultwms.inbound.InboundRepository
import com.example.chronovaultwms.product.ProductListFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

/** TV5 - Trần Công Tú: Dashboard và báo cáo, đọc dữ liệu liên phân hệ qua Room DAO dùng chung. */
class DashboardOverviewFragment : Fragment() {
    private var _binding: FragmentDashboardOverviewBinding? = null
    private val binding get() = _binding!!
    private val viewModel: DashboardViewModel by viewModels()
    private val topProductAdapter = TopProductAdapter()
    private val activityAdapter = ActivityAdapter()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        _binding = FragmentDashboardOverviewBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, state: Bundle?) {
        val session = com.example.chronovaultwms.core.auth.SessionManager(requireContext())
        binding.tvDashboardUser.text = session.getFullName() ?: "Trần Công Tú"
        binding.tvDashboardRoleSubtitle.text = when (session.getRole()) {
            "STORE_OWNER" -> "Chủ cửa hàng · Giám sát KPI, Dòng tiền & Phê duyệt ngoại lệ"
            "SYSTEM_ADMIN" -> "Quản trị hệ thống · TV5"
            else -> "Kế toán kho · Giá vốn đích danh, Công nợ 2 chiều & Báo cáo"
        }
        binding.rvTopProducts.apply { layoutManager = LinearLayoutManager(requireContext()); adapter = topProductAdapter }
        binding.rvActivities.apply { layoutManager = LinearLayoutManager(requireContext()); adapter = activityAdapter }
        binding.btnDashboardLogout.setOnClickListener {
            val main = activity as? com.example.chronovaultwms.MainActivity
            if (main != null) {
                main.logoutAndReturnToLogin()
            } else {
                com.example.chronovaultwms.core.auth.SessionManager(requireContext()).clearSession()
                val manager = parentFragmentManager
                manager.popBackStackImmediate(null, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
                manager.beginTransaction()
                    .replace(R.id.fragmentContainer, ProductListFragment())
                    .commit()
            }
        }
        binding.btnDashboardReports.setOnClickListener { open(ReportContainerFragment()) }
        val canPaySupplier = WorkflowRolePolicy.canPaySupplier(session.getRole())
        binding.btnDashboardPaySupplier.visibility = if (canPaySupplier) View.VISIBLE else View.GONE
        binding.btnDashboardPaySupplier.setOnClickListener { showSupplierPaymentDialog(session) }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.dashboard.collect { it?.let(::render) }
            }
        }
    }

    private fun open(fragment: Fragment) {
        parentFragmentManager.beginTransaction().replace(R.id.fragmentContainer, fragment).addToBackStack(null).commit()
    }

    private fun render(snapshot: DashboardSnapshot) = with(binding) {
        tvPeriod.text = getString(R.string.code_dashboard_period)
        tvInventoryValue.text = money(snapshot.kpis.inventoryAssetValue)
        tvRevenue.text = money(snapshot.kpis.wholesaleRevenue)
        tvNewOrders.text = String.format(Locale.getDefault(), "%d", snapshot.kpis.newWholesaleOrders)
        tvAvailableStock.text = resources.getQuantityString(R.plurals.code_stock_pieces, snapshot.kpis.availableStock, snapshot.kpis.availableStock)
        tvReturnRate.text = String.format(Locale.forLanguageTag("vi-VN"), "%.2f%%", snapshot.kpis.returnRatePercent)
        tvReturnRate.setTextColor(ContextCompat.getColor(requireContext(), if (snapshot.kpis.returnRatePercent > 2) R.color.dashboard_danger else R.color.dashboard_success))
        revenueChart.submitData(snapshot.monthlyRevenue)
        costChart.submitData(snapshot.costStructure)
        topProductAdapter.submitList(snapshot.topProducts)
        activityAdapter.submitList(snapshot.recentActivities)
    }

    private fun showSupplierPaymentDialog(session: com.example.chronovaultwms.core.auth.SessionManager) {
        val role = session.getRole().orEmpty()
        val actorName = session.getFullName().orEmpty().ifBlank { session.getUsername().orEmpty() }.ifBlank { "Kế toán kho" }
        if (!WorkflowRolePolicy.canPaySupplier(role)) {
            Toast.makeText(requireContext(), "Chỉ Kế toán (TV5) hoặc Chủ cửa hàng mới có quyền thanh toán công nợ NCC.", Toast.LENGTH_LONG).show()
            return
        }
        val db = ChronoVaultDatabase.getInstance(requireContext())
        val inboundRepo = InboundRepository(db)
        val vnNumber = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"))
        fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

        viewLifecycleOwner.lifecycleScope.launch {
            runCatching { DatabaseSeeder.seedInboundIfEmpty(db.inboundDao()) }
            val suppliers = runCatching { inboundRepo.suppliers() }.getOrElse {
                Toast.makeText(requireContext(), it.message ?: "Không tải được danh sách NCC", Toast.LENGTH_LONG).show()
                return@launch
            }
            if (suppliers.isEmpty()) {
                Toast.makeText(requireContext(), "Chưa có hồ sơ nhà cung cấp nào.", Toast.LENGTH_SHORT).show()
                return@launch
            }

            val body = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), dp(8))
            }
            fun label(t: String) = TextView(requireContext()).apply {
                text = t
                setTextColor(0xff526477.toInt())
                textSize = 12f
                setPadding(0, dp(8), 0, dp(4))
            }
            val supplierSpinner = Spinner(requireContext()).apply {
                adapter = ArrayAdapter(
                    requireContext(),
                    android.R.layout.simple_spinner_dropdown_item,
                    suppliers.map { "${it.supplierCode} · ${it.legalName} · nợ ${vnNumber.format(it.payableBalance)} đ" }
                )
            }
            val amountInput = EditText(requireContext()).apply {
                hint = "Số tiền chi thanh toán (VNĐ)"
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setTextColor(Color.DKGRAY)
            }
            val methodSpinner = Spinner(requireContext()).apply {
                adapter = ArrayAdapter(
                    requireContext(),
                    android.R.layout.simple_spinner_dropdown_item,
                    listOf("Chuyển khoản", "Tiền mặt", "Khác")
                )
            }
            val refInput = EditText(requireContext()).apply {
                hint = "Mã tham chiếu / Số UNC chứng từ chi"
                inputType = InputType.TYPE_CLASS_TEXT
                setTextColor(Color.DKGRAY)
            }
            body.addView(label("Nhà cung cấp & số dư công nợ phải trả"))
            body.addView(supplierSpinner)
            body.addView(label("Số tiền thanh toán"))
            body.addView(amountInput)
            body.addView(label("Phương thức thanh toán"))
            body.addView(methodSpinner)
            body.addView(label("Chứng từ tham chiếu"))
            body.addView(refInput)

            val dialog = MaterialAlertDialogBuilder(requireContext())
                .setTitle("Phiếu chi thanh toán NCC (TV5)")
                .setView(body)
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Ghi nhận chi", null)
                .create()
            dialog.setOnShowListener {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val supplier = suppliers[supplierSpinner.selectedItemPosition]
                    val amount = amountInput.text.toString().trim().replace(",", "").toDoubleOrNull() ?: 0.0
                    val method = methodSpinner.selectedItem.toString()
                    val reference = refInput.text.toString().trim()
                    viewLifecycleOwner.lifecycleScope.launch {
                        runCatching {
                            inboundRepo.paySupplier(supplier.supplierCode, amount, method, reference, actorName, role)
                        }.onSuccess {
                            WarehouseEventSyncManager.recordAndSync(
                                context = requireContext(),
                                module = WarehouseEventSyncManager.MODULE_TV5,
                                eventType = "TV5_SUPPLIER_PAID",
                                aggregateId = supplier.supplierCode,
                                actorName = actorName,
                                summary = "Thanh toán NCC ${supplier.legalName}: ${vnNumber.format(amount)} VNĐ ($method)",
                                extras = mapOf("amount" to amount, "method" to method, "supplierCode" to supplier.supplierCode)
                            )
                            dialog.dismiss()
                            Toast.makeText(requireContext(), "Đã ghi nhận phiếu chi ${vnNumber.format(amount)} VNĐ cho ${supplier.legalName}", Toast.LENGTH_LONG).show()
                        }.onFailure { err ->
                            val msg = err.message ?: "Không thể ghi nhận thanh toán NCC"
                            WarehouseEventSyncManager.recordClientError(
                                context = requireContext(),
                                module = WarehouseEventSyncManager.MODULE_TV5,
                                eventType = "TV5_SUPPLIER_PAYMENT_FAILED",
                                aggregateId = supplier.supplierCode,
                                actorName = actorName,
                                errorMessage = msg
                            )
                            Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            dialog.show()
        }
    }

    private fun money(value: Double) = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("vi-VN")).format(value)
    override fun onDestroyView() { super.onDestroyView(); _binding = null }
}

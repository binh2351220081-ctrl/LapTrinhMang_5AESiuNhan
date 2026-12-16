package com.example.chronovaultwms.outbound

import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.addTextChangedListener
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.chronovaultwms.R
import com.example.chronovaultwms.core.auth.SessionManager
import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.database.DealerEntity
import com.example.chronovaultwms.core.database.OutboundOrderEntity
import com.example.chronovaultwms.core.network.WarehouseEventSyncManager
import com.example.chronovaultwms.databinding.FragmentOutboundOrderBinding
import com.example.chronovaultwms.product.ProductListFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.text.NumberFormat
import java.text.Normalizer
import java.util.Locale
import java.util.logging.Level
import java.util.logging.Logger

/** TV3 warehouse operations. The repository owns persistence and permission checks. */
class OutboundOrderFragment : Fragment() {
    private val logger = Logger.getLogger("OutboundOrderFragment")
    private var _binding: FragmentOutboundOrderBinding? = null
    private val binding get() = _binding!!
    private lateinit var model: OutboundViewModel
    private lateinit var session: SessionManager
    private lateinit var orderAdapter: OutboundOrderAdapter
    private lateinit var dealerAdapter: DealerAdapter
    private var state: OutboundState? = null
    private var showingUnits = false
    private var statusCodes = listOf("")
    private val dialogs = mutableSetOf<AlertDialog>()
    private val pending = mutableMapOf<Int, (OutboundUiResult) -> Unit>()
    private val pendingErrors = mutableMapOf<Int, (String) -> Unit>()
    private val money = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"))

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentOutboundOrderBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        session = SessionManager(requireContext())
        model = ViewModelProvider(this)[OutboundViewModel::class.java]
        orderAdapter = OutboundOrderAdapter(emptyList(), ::showOrder)
        dealerAdapter = DealerAdapter(emptyList(), ::showDealer)
        binding.rvOutboundContent.layoutManager = LinearLayoutManager(requireContext())
        binding.rvOutboundContent.adapter = orderAdapter
        binding.btnBackToProducts.setOnClickListener {
            val main = activity as? com.example.chronovaultwms.MainActivity
            if (main != null) {
                main.navigateToTab(R.id.nav_products)
            } else if (!parentFragmentManager.popBackStackImmediate()) {
                parentFragmentManager.beginTransaction().replace(R.id.fragmentContainer, ProductListFragment()).commit()
            }
        }
        binding.btnRefreshOutbound.setOnClickListener {
            if (!session.isLoggedIn()) { notify("Vui lòng đăng nhập để xem điều phối xuất kho.", true); return@setOnClickListener }
            model.refresh()
        }
        binding.btnOutboundLogout.setOnClickListener {
            (activity as? com.example.chronovaultwms.MainActivity)?.logoutAndReturnToLogin()
        }
        binding.btnSyncOutbound.setOnClickListener {
            if (!canSyncSocket()) { notify("Chỉ bộ phận kho mới được phép cấu hình và đồng bộ Socket.", true); return@setOnClickListener }
            trackDialog(
                OutboundSyncSettings.show(
                    context = requireContext(),
                    database = ChronoVaultDatabase.getInstance(requireContext()),
                    actor = actor(),
                    module = WarehouseEventSyncManager.MODULE_TV3
                ) { model.refresh() }
            )
        }
        binding.tabOrders.setOnClickListener { selectTab(false) }
        binding.tabDealers.setOnClickListener { selectTab(true) }
        binding.btnNewOutbound.setOnClickListener { if (showingUnits) editDealer(null) else createDraft() }
        binding.btnCustomerReturn.setOnClickListener { showReturn() }
        binding.btnOtherDispatch.setOnClickListener { showOtherDispatch() }
        binding.btnOutboundBinLocks.setOnClickListener { showBinLocks() }
        binding.etOutboundSearch.addTextChangedListener { renderList() }
        binding.spOutboundStatus.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, child: View?, position: Int, id: Long) = renderList()
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        model.state.observe(viewLifecycleOwner) { data ->
            state = data
            binding.tvKpiTotalOrders.text = getString(R.string.code_outbound_kpi_total, data.orders.size)
            binding.tvKpiCompletedOrders.text = getString(R.string.code_outbound_kpi_completed, data.orders.count { it.status == "COMPLETED" })
            val reservedCount = data.orders.filter { it.status in setOf("RESERVED", "PACKING") }.sumOf { it.convertedQuantity }
            binding.tvKpiReservedItems.text = resources.getQuantityString(R.plurals.code_outbound_kpi_reserved, reservedCount, reservedCount)
            renderList()
        }
        model.busy.observe(viewLifecycleOwner) { busy ->
            binding.progressOutbound.visibility = if (busy) View.VISIBLE else View.GONE
            binding.btnRefreshOutbound.isEnabled = !busy
            binding.btnNewOutbound.isEnabled = !busy && canAddCurrent()
            binding.btnCustomerReturn.isEnabled = !busy && canReceiveReturn()
            binding.btnOtherDispatch.isEnabled = !busy && canManageStock()
            dialogs.forEach { dialog -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = !busy && dialog.window?.decorView?.tag != "NO_SUBMIT" }
        }
        model.results.observe(viewLifecycleOwner) { event ->
            if (!event.consume()) return@observe
            if (event.error != null) {
                pending.remove(event.requestId)
                pendingErrors.remove(event.requestId)?.invoke(event.error)
                notify(event.error, error = true)
            } else {
                pendingErrors.remove(event.requestId)
                val result = event.result
                if (result == null) {
                    pending.remove(event.requestId)
                    return@observe
                }
                pending.remove(event.requestId)?.invoke(result)
                result.message?.let { notify(it) }
                result.warning?.let { notify(it, error = true) }
            }
        }
        selectTab(false)
        if (session.isLoggedIn()) {
            model.refresh()
            viewLifecycleOwner.lifecycleScope.launch {
                viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watchChanges() }
            }
        } else {
            notify("Vui lòng đăng nhập tài khoản để truy cập phân hệ xuất kho.", true)
        }
    }

    private fun actor() = OutboundActor(session.getFullName().orEmpty(), session.getRole().orEmpty(), session.getUsername().orEmpty())
    private fun canOperate() = session.isLoggedIn() && com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canPickAndDispatchOutbound(session.getRole(), session.getUsername())
    private fun canConfirm() = canCollectFinance()
    private fun canManageStock() = session.isLoggedIn() && com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canManageOutboundWarehouseControl(session.getRole())
    private fun canReceiveReturn() = session.isLoggedIn() && com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canReceiveCustomerReturn(session.getRole())
    private fun canCancelOrder() = session.isLoggedIn() && com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canCancelOutboundOrder(session.getRole(), session.getUsername())
    private fun canEditDealer() = session.isLoggedIn() && com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canEditDealerProfile(session.getRole(), session.getUsername())
    private fun canCreateDraft() = session.isLoggedIn() && com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canCreateOutboundDraft(session.getRole(), session.getUsername())
    private fun canAddCurrent() = if (showingUnits) canEditDealer() else canCreateDraft()
    private fun canCollectFinance() = session.isLoggedIn() && com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canApproveOutboundFinance(session.getRole())
    private fun canSyncSocket() = session.isLoggedIn() && session.getRole() in setOf("OPERATIONS_STAFF", "WAREHOUSE_MANAGER", "STORE_OWNER", "SYSTEM_ADMIN")

    private fun selectTab(units: Boolean) {
        showingUnits = units
        binding.btnNewOutbound.text = if (units) "Thêm đơn vị" else "Lập lệnh"
        binding.etOutboundSearch.hint = if (units) "Tìm mã, tên, địa chỉ đơn vị…" else "Tìm mã lệnh, đơn vị, SKU…"
        binding.rvOutboundContent.adapter = if (units) dealerAdapter else orderAdapter
        statusCodes = if (units) listOf("", "ACTIVE", "LOCKED", "SUSPENDED") else listOf("", "DRAFT", "RESERVED", "PACKING", "COMPLETED", "CANCELLED")
        val labels = statusCodes.map { if (it.isEmpty()) "Tất cả trạng thái" else if (units) outboundUnitStatus(it) else outboundOrderStatus(it) }
        binding.spOutboundStatus.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, labels)
        renderList()
    }

    private fun renderList() {
        val ui = _binding ?: return
        val data = state ?: return
        val roleTitle = com.example.chronovaultwms.core.auth.WorkflowRolePolicy.roleTitle(session.getRole(), session.getUsername())
        val workflowHint = com.example.chronovaultwms.core.auth.WorkflowRolePolicy.outboundWorkflowHint(session.getRole(), session.getUsername())
        ui.tvSessionOutbound.text = "${session.getFullName().orEmpty().ifBlank { getString(R.string.code_outbound_not_logged_in) }} · $roleTitle\n$workflowHint"
        val query = normalizeSearch(ui.etOutboundSearch.text.toString())
        val status = statusCodes.getOrNull(ui.spOutboundStatus.selectedItemPosition).orEmpty()
        val size = if (showingUnits) {
            val filtered = data.dealers.filter { (status.isEmpty() || it.status == status) && normalizeSearch("${it.dealerId} ${it.name} ${it.address} ${it.taxCode} ${it.phone}").contains(query) }
            dealerAdapter.updateData(filtered); filtered.size
        } else {
            val filtered = data.orders.filter { (status.isEmpty() || it.status == status) && normalizeSearch("${it.orderCode} ${it.dealerName} ${it.productCode} ${it.productName}").contains(query) }
            orderAdapter.updateData(filtered); filtered.size
        }
        ui.tvEmptyOutbound.visibility = if (size == 0) View.VISIBLE else View.GONE
        ui.btnNewOutbound.visibility = if (canAddCurrent()) View.VISIBLE else View.GONE
        ui.btnNewOutbound.isEnabled = canAddCurrent() && model.busy.value != true
        ui.btnCustomerReturn.visibility = if (canReceiveReturn()) View.VISIBLE else View.GONE
        ui.btnOtherDispatch.visibility = if (canManageStock()) View.VISIBLE else View.GONE
        ui.btnSyncOutbound.visibility = if (canSyncSocket()) View.VISIBLE else View.GONE
        ui.btnOutboundBinLocks.visibility = if (canManageStock()) View.VISIBLE else View.GONE
    }

    private fun showDealer(dealer: DealerEntity) {
        if (!session.isLoggedIn()) { notify("Vui lòng đăng nhập để xem hồ sơ đơn vị.", true); return }
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (canEditDealer()) actions += "Sửa hồ sơ" to { editDealer(dealer) }
        if (dealer.currentDebt > 0 && canCollectFinance()) actions += "Lập phiếu thu / Giải phóng bảo lãnh" to { showReceiptDialog(dealer) }
        if (dealer.currentDebt > 0 && canEditDealer()) actions += "Lập phiếu thu nháp" to { showReceiptDialog(dealer, draft = true) }
        actions += "Lịch sử giao dịch / Công nợ" to { submit { id -> model.history(id, dealer.dealerId) } }
        if (canConfirm()) actions += "Điều khoản cọc / Net / Bảo hành" to { showTradeTerms(dealer.dealerId, null) }
        val policy = state?.dealerTerms?.get(dealer.dealerId) ?: OutboundTradeTerms()
        val today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"))
        val codes = state?.orders.orEmpty().filter { it.dealerId == dealer.dealerId }.map { it.orderCode }.toSet()
        val overdue = state?.debts.orEmpty().filter { it.orderCode in codes && it.overdueDays(today) > 0 }
        val msg = "Mã: ${dealer.dealerId}\n${outboundUnitStatus(dealer.status)}\nĐịa chỉ nhận: ${dealer.address}\nNgười liên hệ: ${dealer.representative}\nĐiện thoại: ${dealer.phone}\nEmail: ${dealer.email}\nMã số đơn vị: ${dealer.taxCode}\nDư nợ hiện tại: ${money.format(dealer.currentDebt)} đ / Hạn mức: ${money.format(dealer.creditLimit)} đ\nNet ${policy.netDays} · Cọc tối thiểu ${policy.depositPercent}% hoặc ${money.format(policy.depositMinimum)} đ\nNợ quá hạn có chứng từ: ${overdue.size} lệnh, ${money.format(overdue.sumOf { it.outstanding })} đ"
        val positiveTitle = when {
            dealer.currentDebt > 0 && canCollectFinance() -> "Thu nợ / Bảo lãnh"
            canEditDealer() -> "Sửa hồ sơ"
            else -> "Đóng"
        }
        val d = MaterialAlertDialogBuilder(requireContext()).setTitle(dealer.name)
            .setMessage(msg)
            .setPositiveButton(positiveTitle) { _, _ ->
                if (dealer.currentDebt > 0 && canCollectFinance()) showReceiptDialog(dealer)
                else if (canEditDealer()) editDealer(dealer)
            }
            .also { builder ->
                if (positiveTitle != "Đóng") builder.setNegativeButton("Đóng", null)
                if (actions.isNotEmpty()) {
                    builder.setNeutralButton("Thao tác") { _, _ ->
                        trackDialog(
                            MaterialAlertDialogBuilder(requireContext()).setTitle(dealer.name)
                                .setItems(actions.map { it.first }.toTypedArray()) { _, index -> actions[index].second() }.show()
                        )
                    }
                }
            }.show()
        trackDialog(d)
    }

    private fun showReceiptDialog(dealer: DealerEntity, draft: Boolean = false) {
        if (!(canCollectFinance() || draft && canEditDealer())) { notify("Bạn không có quyền thực hiện thao tác thu này.", true); return }
        val form = Form()
        form.label("${dealer.dealerId} · ${dealer.name}", bold = true)
        form.label("Dư nợ hiện tại: ${money.format(dealer.currentDebt)} đ · Hạn mức: ${money.format(dealer.creditLimit)} đ")
        val amount = form.edit("Số tiền thu / giải phóng bảo lãnh *", inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val method = form.spinner("Hình thức thanh toán", listOf("Chuyển khoản (UNC)", "Tiền mặt"))
        val refDoc = form.edit("Chứng từ tham chiếu / Số UNC *")
        val note = form.edit("Ghi chú thu hồi công nợ")
        if (draft) form.label("Phiếu nháp không ghi nhận tiền và không giảm dư nợ. Kế toán/Chủ kho phải kiểm tra và duyệt.")
        formDialog(if (draft) "Lập phiếu thu nháp" else "Phiếu thu tiền sỉ / Giải phóng bảo lãnh", form, if (draft) "Lưu nháp" else "Tạo phiếu thu") { dialog ->
            val amtVal = amount.text.toString().toDoubleOrNull()
            if (amtVal == null || !amtVal.isFinite() || amtVal <= 0.0) { amount.error = "Số tiền phải là số dương hợp lệ"; return@formDialog }
            if (amtVal > dealer.currentDebt) { amount.error = "Không vượt quá dư nợ (${money.format(dealer.currentDebt)} đ)"; return@formDialog }
            if (required(refDoc)) {
                submit(dialog) { id ->
                    val paymentMethod = if (method.selectedItemPosition == 0) "CHUYEN_KHOAN" else "TIEN_MAT"
                    if (draft) model.receiptDraft(id, dealer.dealerId, amtVal, paymentMethod, refDoc.text.toString().trim(), note.text.toString().trim(), actor())
                    else model.recordReceipt(id, dealer.dealerId, amtVal, paymentMethod, refDoc.text.toString().trim(), note.text.toString().trim(), actor())
                }
            }
        }
    }

    private fun editDealer(existing: DealerEntity?) {
        val form = Form()
        val code = form.edit("Mã đơn vị *", existing?.dealerId.orEmpty()).apply { isEnabled = existing == null }
        val name = form.edit("Tên đơn vị *", existing?.name.orEmpty())
        val address = form.edit("Địa chỉ nhận hàng *", existing?.address.orEmpty(), multiline = true)
        val representative = form.edit("Người liên hệ / nhận hàng *", existing?.representative.orEmpty())
        val phone = form.edit("Điện thoại *", existing?.phone.orEmpty(), inputType = InputType.TYPE_CLASS_PHONE)
        val email = form.edit("Email", existing?.email.orEmpty(), inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val tax = form.edit("Mã số doanh nghiệp / chi nhánh", existing?.taxCode.orEmpty())
        val limitValue = existing?.creditLimit?.takeIf { it.isFinite() && it >= 0.0 }?.toLong()?.toString() ?: "0"
        val creditLimitInput = form.edit("Hạn mức bảo lãnh / tín dụng (VNĐ)", limitValue, inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL).apply {
            isEnabled = canConfirm()
        }
        val tiers = listOf("BRONZE", "SILVER", "VIP")
        val tierInput = form.spinner("Hạng đại lý", tiers).apply {
            setSelection(tiers.indexOf(existing?.tier ?: "BRONZE").coerceAtLeast(0))
            isEnabled = canConfirm()
        }
        val discountInput = form.edit("Chiết khấu hợp đồng (0–50%)", ((existing?.discountPercent ?: 0.0) * 100).toString(),
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL).apply { isEnabled = canConfirm() }
        val statuses = listOf("ACTIVE", "LOCKED", "SUSPENDED")
        val status = form.spinner("Trạng thái tiếp nhận", statuses.map(::outboundUnitStatus)).apply {
            setSelection(statuses.indexOf(existing?.status ?: "ACTIVE").coerceAtLeast(0)); isEnabled = canConfirm()
        }
        if (!canConfirm()) form.label("Kế toán hoặc Chủ kho quyết định hạn mức và trạng thái tiếp nhận (hạn mức 0 đ yêu cầu cọc đủ).")
        formDialog(if (existing == null) "Thêm đơn vị nhận hàng" else "Sửa đơn vị nhận hàng", form, "Lưu hồ sơ") { dialog ->
            if (required(code, name, address, representative, phone)) {
                val parsedLimit = creditLimitInput.text.toString().trim().ifEmpty { "0" }.toDoubleOrNull()
                val discount = discountInput.text.toString().trim().toDoubleOrNull()
                if (discount == null || !discount.isFinite() || discount !in 0.0..50.0) {
                    discountInput.error = "Chiết khấu phải từ 0 đến 50%"
                    return@formDialog
                }
                if (parsedLimit == null || !parsedLimit.isFinite() || parsedLimit < 0.0) {
                    creditLimitInput.error = "Hạn mức phải là số >= 0 hợp lệ"
                    return@formDialog
                }
                val dealer = (existing ?: DealerEntity(code.text.toString().trim().uppercase(Locale.ROOT), "", "BRONZE", 0.0, 0.0, 0.0, "", "", "")).copy(
                    name = name.text.toString().trim(), address = address.text.toString().trim(), phone = phone.text.toString().trim(),
                    representative = representative.text.toString().trim(), email = email.text.toString().trim(), taxCode = tax.text.toString().trim(),
                    creditLimit = if (canConfirm()) parsedLimit else (existing?.creditLimit ?: 0.0),
                    tier = if (canConfirm()) tiers[tierInput.selectedItemPosition] else (existing?.tier ?: "BRONZE"),
                    discountPercent = if (canConfirm()) discount / 100.0 else (existing?.discountPercent ?: 0.0),
                    status = statuses[status.selectedItemPosition]
                )
                submit(dialog) { id -> model.saveDealer(id, dealer, actor()) }
            }
        }
    }

    private fun createDraft() {
        val data = state ?: return
        val units = data.dealers.filter { it.status == "ACTIVE" }
        val products = data.products.filter { it.status != "DISCONTINUED" }
        if (units.isEmpty() || products.isEmpty()) { notify("Cần có đơn vị nhận đang hoạt động và danh mục hàng."); return }
        val form = Form()
        val dealer = form.spinner("Đơn vị nhận hàng *", units.map { "${it.dealerId} · ${it.name}" })
        val creditStatus = form.label("")
        val product = form.spinner("Mẫu đồng hồ", products.map { item -> "${item.productCode} · ${item.name}" })
        val productHint = form.label("")
        fun updateProductHint() {
            val selected = products[product.selectedItemPosition.coerceAtLeast(0)]
            val item = (state ?: data).products.firstOrNull { it.productCode == selected.productCode } ?: selected
            val available = (state ?: data).serials.count { it.productCode == item.productCode && it.status == "IN_STOCK" && it.allocatedOrderCode == null }
            productHint.text = resources.getQuantityString(R.plurals.outbound_trade_available, available, available, item.conversionRate, item.minDispatchQuantity)
        }
        product.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, child: View?, position: Int, id: Long) = updateProductHint()
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        updateProductHint()
        val unit = form.spinner("Đơn vị tính", listOf("Chiếc", "Thùng / kiện"))
        val quantity = form.edit("Số lượng *", "1", inputType = InputType.TYPE_CLASS_NUMBER)
        val basket = form.label("Chưa có mặt hàng. Thêm ít nhất một dòng để lưu lệnh.")
        val creditAlert = form.label("", bold = true)
        val lines = mutableListOf<OutboundLineRequest>()
        val titles = mutableListOf<String>()

        fun redraw() {
            val selectedDealer = units[dealer.selectedItemPosition.coerceAtLeast(0)]
            val live = state ?: data
            val d = live.dealers.firstOrNull { it.dealerId == selectedDealer.dealerId } ?: selectedDealer
            val committed = live.orders
                .filter { it.dealerId == d.dealerId && it.status in setOf("RESERVED", "PACKING") }
                .sumOf { it.remainingDebt.takeIf { v -> v.isFinite() && v >= 0.0 } ?: 0.0 }
            val safeDebt = d.currentDebt.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val safeLimit = d.creditLimit.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val rawDiscount = d.discountPercent.takeIf { it.isFinite() }?.coerceIn(0.0, 0.5) ?: 0.0
            creditStatus.text = getString(
                R.string.code_outbound_credit_status,
                money.format(safeLimit),
                money.format(safeDebt),
                money.format(committed),
                d.tier,
                (rawDiscount * 100).toInt()
            )
            basket.text = titles.mapIndexed { index, value -> "${index + 1}. $value" }.joinToString("\n").ifBlank { "Chưa có mặt hàng." }
            val totalOrderEst = lines.sumOf { line ->
                val p = live.products.find { it.productCode == line.productCode } ?: return@sumOf 0.0
                val base = p.wholesalePrice.takeIf { it.isFinite() && it > 0.0 }
                    ?: p.retailPrice.takeIf { it.isFinite() && it > 0.0 }
                    ?: 0.0
                val pieces = line.quantity.toLong() * (if (line.isBox) p.conversionRate else 1)
                pieces * base * (1.0 - rawDiscount)
            }
            val safeDealer = d.copy(currentDebt = safeDebt, creditLimit = safeLimit, discountPercent = rawDiscount)
            val custody = OutboundLogisticsManager.evaluateDealerCustody(safeDealer, totalOrderEst, 0.0, committed)
            if (lines.isNotEmpty() && custody.isOverCustodyLimit) {
                creditAlert.visibility = View.VISIBLE
                creditAlert.setTextColor(Color.RED)
                creditAlert.text = getString(
                    R.string.code_outbound_credit_alert,
                    money.format(custody.projectedCustody),
                    money.format(safeLimit),
                    money.format(custody.excessCustodyAmount)
                )
            } else if (lines.isNotEmpty()) {
                creditAlert.visibility = View.VISIBLE
                creditAlert.setTextColor(Color.rgb(22, 163, 74))
                creditAlert.text = getString(
                    R.string.code_outbound_credit_ok,
                    money.format(custody.projectedCustody),
                    money.format(safeLimit)
                )
            } else {
                creditAlert.visibility = View.GONE
            }
        }

        dealer.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, child: View?, position: Int, id: Long) = redraw()
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        redraw()

        form.button("+ Thêm mặt hàng vào lệnh") {
            val selectedIdx = product.selectedItemPosition
            if (selectedIdx !in products.indices) { notify("Vui lòng chọn mẫu đồng hồ hợp lệ."); return@button }
            val selected = (state ?: data).products.firstOrNull { it.productCode == products[selectedIdx].productCode } ?: products[selectedIdx]
            if (selected.conversionRate <= 0) {
                quantity.error = "Quy cách quy đổi của mẫu hàng không hợp lệ"
                return@button
            }
            val count = quantity.text.toString().toIntOrNull() ?: 0
            val avail = (state ?: data).serials.count { it.productCode == selected.productCode && it.status == "IN_STOCK" && it.allocatedOrderCode == null }
            val box = unit.selectedItemPosition == 1
            val pieces = count.toLong() * if (box) selected.conversionRate else 1
            if (count <= 0) {
                quantity.error = "Nhập số nguyên lớn hơn 0"
            } else if (pieces > avail) {
                quantity.error = "Vượt quá tồn khả dụng ($avail chiếc)"
            } else if (lines.any { it.productCode == selected.productCode }) {
                notify("Mẫu hàng đã có. Xóa dòng cũ trước khi đổi số lượng.")
            } else if (pieces > Int.MAX_VALUE) {
                quantity.error = "Số lượng quy đổi không hợp lệ"
            } else {
                quantity.error = null
                lines.add(OutboundLineRequest(selected.productCode, box, count))
                titles.add("${selected.productCode}: $count ${if (box) "thùng × ${selected.conversionRate}" else "chiếc"} = $pieces chiếc")
                redraw()
            }
        }
        form.button("Xóa một dòng đã thêm") {
            if (lines.isNotEmpty()) {
                trackDialog(
                    MaterialAlertDialogBuilder(requireContext()).setTitle("Chọn dòng cần xóa")
                        .setItems(titles.toTypedArray()) { _, index -> lines.removeAt(index); titles.removeAt(index); redraw() }.show()
                )
            }
        }
        val note = form.edit("Lý do / yêu cầu xuất *", multiline = true)
        form.label("Lệnh nháp chưa giữ hàng. Kế toán/Chủ kho duyệt mới phân bổ Serial và khóa giữ chỗ.")
        val dialog = formDialog("Lập lệnh xuất kho", form, "Lưu nháp") { dialog ->
            val dealerIdx = dealer.selectedItemPosition
            if (dealerIdx !in units.indices) notify("Vui lòng chọn đơn vị nhận hợp lệ.")
            else if (lines.isEmpty()) notify("Thêm ít nhất một mặt hàng.")
            else if (required(note)) submit(dialog) { id -> model.createDraft(id, units[dealerIdx].dealerId, lines.toList(), note.text.toString().trim(), actor()) }
        }
        val observer = androidx.lifecycle.Observer<OutboundState> { updateProductHint(); redraw() }
        model.state.observe(viewLifecycleOwner, observer)
        dialog.setOnDismissListener { dialogs.remove(dialog); model.state.removeObserver(observer) }
    }

    private fun showOrder(order: OutboundOrderEntity) {
        if (!session.isLoggedIn()) { notify("Vui lòng đăng nhập để xem chi tiết lệnh xuất.", true); return }
        if (order.status == "COMPLETED") {
            val options = mutableListOf<Pair<String, () -> Unit>>("Xem / in phiếu xuất" to { submit { id -> model.document(id, order.orderCode) } })
            if (canConfirm()) options += "Đối soát giá gốc phiếu cũ" to { submit { id -> model.billingReview(id, order.orderCode) } }
            trackDialog(MaterialAlertDialogBuilder(requireContext()).setTitle(order.orderCode)
                .setItems(options.map { it.first }.toTypedArray()) { _, index -> options[index].second() }.show())
            return
        }
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (order.status == "DRAFT" && (canOperate() || canConfirm())) actions += "Điều khoản / Chi phí logistics" to { showTradeTerms(order.dealerId, order) }
        if (order.status == "DRAFT" && canCollectFinance()) actions += "Thu tiền cọc" to { showDeposit(order, false) }
        if (order.status in setOf("DRAFT", "RESERVED", "PACKING") && order.depositAmount > 0 && canCollectFinance())
            actions += "Hoàn tiền cọc" to { showDeposit(order, true) }
        if (order.status in setOf("RESERVED", "PACKING") && canConfirm())
            actions += "Đối soát giá gốc phiếu cũ" to { submit { id -> model.billingReview(id, order.orderCode) } }
        if (order.status in setOf("RESERVED", "PACKING") && canOperate()) actions += "Soạn hàng và quét Serial" to { submit { id -> model.openPicking(id, order, actor()) } }
        if (order.status in setOf("DRAFT", "RESERVED", "PACKING") && canCancelOrder()) actions += "Hủy lệnh / giải phóng giữ chỗ" to { cancel(order) }
        val terms = state?.orderTerms?.get(order.orderCode) ?: OutboundTradeTerms()
        val goods = (order.totalAmount - terms.dealerFees()).coerceAtLeast(0.0)
        val nextStepHint = when (order.status) {
            "DRAFT" -> "Bước tiếp theo: Kế toán (@tu_accountant) kiểm tra cọc/hạn mức & bấm 'Duyệt và giữ chỗ'."
            "RESERVED", "PACKING" -> "Bước tiếp theo: NV Xuất kho (@thao_outbound) soạn hàng, quét Serial & xác nhận xuất bến."
            else -> "Trạng thái: ${outboundOrderStatus(order.status)}"
        }
        val info = "${order.dealerName}\n${order.productName}\nSố lượng: ${order.convertedQuantity} chiếc\nTổng giá trị: ${money.format(order.totalAmount)} đ\nĐã cọc: ${money.format(order.depositAmount)} đ\nCọc bắt buộc: ${money.format(terms.requiredDeposit(goods))} đ · Net ${terms.netDays}\nĐóng gói: ${money.format(terms.packagingCost)} đ · Cước: ${money.format(terms.shippingCost)} đ\nBên chịu phí: ${if (terms.feePayer == "DEALER") "Đại lý" else "Kho tổng"}\nNợ phát sinh: ${money.format(order.remainingDebt)} đ\n${outboundOrderStatus(order.status)}\n$nextStepHint\nNgười lập: ${order.createdBy.ifBlank { "Chưa ghi nhận" }}\nNgười duyệt: ${order.approvedBy.ifBlank { "Chưa duyệt" }}\nGhi chú: ${order.note.ifBlank { "Không có ghi chú" }}" + if (order.cancelReason.isNotBlank()) "\nLý do hủy: ${order.cancelReason}" else ""
        val canPick = order.status in setOf("RESERVED", "PACKING") && canOperate()
        val canApprove = order.status == "DRAFT" && canConfirm()
        val d = MaterialAlertDialogBuilder(requireContext()).setTitle(order.orderCode).setMessage(info)
            .setPositiveButton(if (canApprove) "Duyệt và giữ chỗ" else if (canPick) "Soạn hàng & Quét" else "Đóng") { _, _ ->
                if (canApprove) confirm("Duyệt ${order.orderCode}?", "Kiểm tra hạn mức, cọc, tồn và khóa ô trước khi giữ chỗ.") { dialog -> submit(dialog) { id -> model.approve(id, order.orderCode, actor()) } }
                if (canPick) submit { id -> model.openPicking(id, order, actor()) }
            }
            .also { builder ->
                if (canApprove || canPick) builder.setNegativeButton("Đóng", null)
                if (actions.isNotEmpty()) {
                    builder.setNeutralButton("Thao tác") { _, _ ->
                        trackDialog(
                            MaterialAlertDialogBuilder(requireContext()).setTitle(order.orderCode)
                                .setItems(actions.map { it.first }.toTypedArray()) { _, index -> actions[index].second() }.show()
                        )
                    }
                }
            }.show()
        trackDialog(d)
        if (canApprove) {
            val observer = androidx.lifecycle.Observer<OutboundState> { data ->
                val issue = data.approvalIssues[order.orderCode]
                val current = data.orders.firstOrNull { it.orderCode == order.orderCode }
                val blocked = issue != null || current?.status != "DRAFT"
                d.window?.decorView?.tag = if (blocked) "NO_SUBMIT" else null
                d.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = !blocked && model.busy.value != true
                d.setMessage(info + if (issue != null) "\n\nKHÔNG THỂ DUYỆT: $issue" else "")
                d.findViewById<TextView>(android.R.id.message)?.setTextColor(if (blocked) Color.RED else Color.DKGRAY)
            }
            model.state.observe(viewLifecycleOwner, observer)
            d.setOnDismissListener { dialogs.remove(d); model.state.removeObserver(observer) }
        }
    }

    private fun showBinLocks() {
        if (!canManageStock()) return
        val form = Form()
        form.label("Thủ kho khóa ô tại đây trước khi bắt đầu kiểm kê và mở lại sau đối soát. TV3 chặn giữ chỗ, quét và thực xuất tại ô đang khóa.")
        val bins = state?.serials.orEmpty().map { it.currentLocation }.distinct().sorted()
        val picker = if (bins.isNotEmpty()) form.spinner("Chọn vị trí hiện có", bins) else null
        val location = form.edit("Ô kệ cần khóa / mở *", bins.firstOrNull().orEmpty())
        picker?.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, child: View?, position: Int, id: Long) { location.setText(bins[position]) }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        form.label(state?.lockedBins.orEmpty().entries.joinToString("\n") { "Đang khóa: ${it.key} — ${it.value}" }.ifBlank { "Chưa có ô đang khóa." })
        val action = form.spinner("Thao tác", listOf("Khóa xuất để kiểm kê", "Mở lại sau kiểm kê"))
        val reason = form.edit("Lý do / mã đợt kiểm kê *")
        formDialog("Khóa / mở ô kiểm kê", form, "Xác nhận") { dialog ->
            if (required(location, reason)) submit(dialog) { id -> model.binLock(id, location.text.toString().trim(), action.selectedItemPosition == 0, reason.text.toString().trim(), actor()) }
        }
    }

    private fun cancel(order: OutboundOrderEntity) {
        val form = Form(); val reason = form.edit("Lý do hủy *", multiline = true)
        formDialog("Hủy ${order.orderCode}", form, "Xác nhận hủy") { dialog -> if (required(reason)) submit(dialog) { id -> model.cancel(id, order.orderCode, reason.text.toString().trim(), actor()) } }
    }

    private fun showTradeTerms(dealerId: String, order: OutboundOrderEntity?) {
        val terms = if (order == null) state?.dealerTerms?.get(dealerId) ?: OutboundTradeTerms()
            else state?.orderTerms?.get(order.orderCode) ?: OutboundTradeTerms()
        val form = Form()
        form.label(if (order == null) "Chính sách áp dụng cho lệnh mới; không thay đổi chứng từ đã lập." else "Chỉ sửa khi lệnh còn nháp. Phí đại lý chịu cộng vào tổng tiền và nợ phát sinh.")
        val days = listOf(15, 30, 45)
        val net = form.spinner("Hạn thanh toán từ ngày xuất", days.map { "Net $it" }).apply {
            setSelection(days.indexOf(terms.netDays).coerceAtLeast(0)); isEnabled = canConfirm()
        }
        val numberType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val percent = form.edit("Cọc bắt buộc (%)", terms.depositPercent.toString(), numberType).apply { isEnabled = canConfirm() }
        val minimum = form.edit("Số cọc tối thiểu (đ)", terms.depositMinimum.toString(), numberType).apply { isEnabled = canConfirm() }
        form.label("Cọc bắt buộc = số lớn hơn giữa tỷ lệ và mức tối thiểu, tối đa bằng giá trị hàng sau chiết khấu.")
        val warranty = form.edit("Cam kết / điều khoản bảo hành *", terms.warranty, multiline = true).apply { isEnabled = canConfirm() }
        val packaging = if (order != null) form.edit("Phí đóng gói (đ)", terms.packagingCost.toString(), numberType) else null
        val shipping = if (order != null) form.edit("Cước vận chuyển (đ)", terms.shippingCost.toString(), numberType) else null
        val payer = if (order != null) form.spinner("Bên chịu phí", listOf("Kho tổng", "Đại lý")).apply { setSelection(if (terms.feePayer == "DEALER") 1 else 0) } else null
        formDialog(if (order == null) "Điều khoản hợp đồng đại lý" else "Điều khoản và logistics", form, "Lưu") { dialog ->
            fun amount(field: EditText?): Double? {
                if (field == null) return 0.0
                val value = field.text.toString().toDoubleOrNull()
                if (value == null || !value.isFinite() || value < 0) { field.error = "Nhập số không âm hợp lệ"; return null }
                return value
            }
            val pct = amount(percent); val min = amount(minimum); val pack = amount(packaging); val ship = amount(shipping)
            if (pct == null || min == null || pack == null || ship == null || !required(warranty)) return@formDialog
            val updated = OutboundTradeTerms(days[net.selectedItemPosition], pct, min, pack, ship,
                if (payer?.selectedItemPosition == 1) "DEALER" else "WAREHOUSE", warranty.text.toString().trim())
            try { updated.validate() } catch (e: IllegalArgumentException) { notify(e.message.orEmpty(), true); return@formDialog }
            submit(dialog) { id -> if (order == null) model.saveDealerTerms(id, dealerId, updated, actor())
                else model.saveOrderTerms(id, order.orderCode, updated, actor()) }
        }
    }

    private fun showHistory(history: OutboundDealerHistory) {
        val form = Form()
        val from = form.edit("Từ ngày (yyyy-MM-dd, bỏ trống = tất cả)")
        val to = form.edit("Đến ngày (yyyy-MM-dd, bỏ trống = tất cả)")
        val kinds = listOf("Tất cả", "Phiếu thu nháp", "Thu nợ", "Thu cọc", "Hoàn cọc", "Hoàn tiền hàng trả", "Trả hàng", "Xuất hàng")
        val kind = form.spinner("Loại giao dịch", kinds)
        val summary = form.label("")
        val rows = form.group()
        fun redraw() {
            fun date(field: EditText): LocalDate? = field.text.toString().trim().takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) }
            val start: LocalDate?; val end: LocalDate?
            try { start = date(from); end = date(to) } catch (_: Exception) { summary.setText(R.string.outbound_trade_invalid_date); rows.removeAllViews(); return }
            if (start != null && end != null && start > end) { summary.setText(R.string.outbound_trade_reversed_dates); rows.removeAllViews(); return }
            val entries = history.entries.filter { entry ->
                val day = runCatching { java.time.Instant.ofEpochSecond(OutboundLogisticsManager.parseImportDateKey(entry.date)).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate() }.getOrNull()
                (kind.selectedItemPosition <= 0 || entry.type == kinds[kind.selectedItemPosition]) &&
                    (start == null || day != null && day >= start) && (end == null || day != null && day <= end)
            }
            summary.text = getString(R.string.outbound_trade_history_count, entries.size)
            rows.removeAllViews()
            entries.forEach { entry ->
                rows.addView(Button(requireContext()).apply {
                    isAllCaps = false
                    text = getString(R.string.outbound_trade_history_row, entry.type, entry.code, entry.date,
                        entry.amount?.let { getString(R.string.outbound_trade_amount, money.format(it)) } ?: getString(R.string.outbound_trade_unreconciled))
                    setOnClickListener { trackDialog(MaterialAlertDialogBuilder(requireContext()).setTitle(entry.code)
                        .setMessage("${entry.type}\nNgày: ${entry.date}\nGiá trị: ${entry.amount?.let { money.format(it) + " đ" } ?: "Chưa đối soát"}\nTham chiếu: ${entry.reference}\n${entry.details}")
                        .setPositiveButton("Đóng", null).also { builder ->
                            val draft = entry.receiptDraft
                            if (draft?.status == "DRAFT" && canCollectFinance()) builder.setNeutralButton("Duyệt / Từ chối") { _, _ -> showReceiptDecision(draft) }
                            if (entry.refundRemaining > 0 && canCollectFinance()) builder.setNeutralButton("Hoàn tiền hàng trả") { _, _ -> showReturnRefund(history.dealerId, entry) }
                        }.show()) }
                })
            }
        }
        from.addTextChangedListener { redraw() }; to.addTextChangedListener { redraw() }
        kind.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, child: View?, position: Int, id: Long) = redraw()
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        redraw()
        trackDialog(MaterialAlertDialogBuilder(requireContext()).setTitle("Lịch sử · ${history.dealerName}").setView(form.root).setPositiveButton("Đóng", null).show())
    }

    private fun showReceiptDecision(draft: OutboundReceiptDraft) {
        if (!canCollectFinance()) return
        trackDialog(MaterialAlertDialogBuilder(requireContext()).setTitle(draft.code)
            .setMessage("${draft.dealerName}\nĐề nghị thu ${money.format(draft.amount)} đ\n${draft.method} · ${draft.reference}\nNgười lập: ${draft.createdBy}\n${draft.note}\nChỉ duyệt sau khi đối chiếu tiền thực nhận.")
            .setPositiveButton("Duyệt ghi sổ") { _, _ -> confirm("Duyệt phiếu thu?", "Ghi nhận tiền và giảm nợ ${money.format(draft.amount)} đ.") { dialog ->
                submit(dialog) { id -> model.approveReceipt(id, draft.code, draft.dealerId, actor()) }
            } }
            .setNeutralButton("Từ chối") { _, _ ->
                val form = Form(); val reason = form.edit("Lý do từ chối *")
                formDialog("Từ chối phiếu thu", form, "Xác nhận") { dialog -> if (required(reason)) submit(dialog) { id -> model.rejectReceipt(id, draft.code, draft.dealerId, reason.text.toString().trim(), actor()) } }
            }.setNegativeButton("Đóng", null).show())
    }

    private fun showReturnRefund(dealerId: String, entry: OutboundHistoryEntry) {
        if (!canCollectFinance()) return
        val form = Form()
        form.label("Phiếu ${entry.code}: còn phải hoàn ${money.format(entry.refundRemaining)} đ. Khoản này không trừ dư nợ đại lý lần nữa.")
        val amount = form.edit("Số tiền thực hoàn *", entry.refundRemaining.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val method = form.spinner("Hình thức", listOf("CHUYEN_KHOAN", "TIEN_MAT"))
        val reference = form.edit("Chứng từ chi / UNC *")
        formDialog("Hoàn tiền hàng trả", form, "Ghi chứng từ hoàn") { dialog ->
            val value = amount.text.toString().toDoubleOrNull()
            if (value == null || !value.isFinite() || value <= 0 || value > entry.refundRemaining) { amount.error = "Số tiền phải lớn hơn 0 và không vượt khoản còn phải hoàn"; return@formDialog }
            if (required(reference)) submit(dialog) { id -> model.refundReturn(id, dealerId, entry.code, value, method.selectedItem.toString(), reference.text.toString().trim(), actor()) }
        }
    }

    private fun showDeposit(order: OutboundOrderEntity, refund: Boolean) {
        if (!canCollectFinance()) return
        val form = Form()
        form.label("${order.orderCode}: tổng ${money.format(order.totalAmount)} đ, đã cọc ${money.format(order.depositAmount)} đ")
        if (refund && order.status != "DRAFT") form.label("Hoàn toàn bộ cọc đồng thời hủy lệnh và giải phóng giữ chỗ.")
        val amount = form.edit("Số tiền *", inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val method = form.spinner("Hình thức", listOf("CHUYEN_KHOAN", "TIEN_MAT"))
        val reference = form.edit("Số chứng từ / UNC *")
        formDialog(if (refund) "Hoàn cọc" else "Thu cọc", form, "Ghi chứng từ") { dialog ->
            val value = amount.text.toString().toDoubleOrNull()
            if (value == null || !value.isFinite() || value <= 0) { amount.error = "Nhập số tiền dương hợp lệ"; return@formDialog }
            if (required(reference)) submit(dialog) { id -> model.deposit(id, order.orderCode, value, refund,
                method.selectedItem.toString(), reference.text.toString().trim(), actor()) }
        }
    }

    private fun showBillingReview(review: OutboundBillingReview) {
        if (!canConfirm()) return
        val form = Form()
        form.label("Nhập theo chứng từ gốc ${review.order.orderCode}. Tổng sau chiết khấu phải bằng ${money.format(review.order.totalAmount)} đ. Bản giá chỉ chốt một lần.")
        val prices = review.lines.associate { it.productCode to form.edit("${it.productCode}: đơn giá sau chiết khấu × ${it.convertedQuantity} chiếc *",
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL) }
        val credits = review.returnCodes.associateWith { form.edit("$it: số tiền THỰC TẾ đã giảm nợ trước đây *",
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL) }
        formDialog("Đối soát chứng từ lịch sử", form, "Chốt giá gốc") { dialog ->
            fun read(fields: Map<String, EditText>): Map<String, Double>? {
                val values = fields.mapValues { it.value.text.toString().toDoubleOrNull() }
                fields.forEach { (key, field) -> if (values[key]?.let { it.isFinite() && it >= 0 } != true) field.error = "Nhập số tiền không âm" }
                return if (values.values.all { it != null && it.isFinite() && it >= 0 }) values.mapValues { it.value!! } else null
            }
            val parsedPrices = read(prices)
            val parsedCredits = read(credits)
            if (parsedPrices != null && parsedCredits != null) submit(dialog) { id -> model.reconcile(id, review.order.orderCode, parsedPrices, parsedCredits, actor()) }
        }
    }

    private fun showPicking(order: OutboundOrderEntity, picks: List<OutboundPick>, previousScans: List<String>) {
        if (picks.isEmpty()) { notify("Không có Serial được phân bổ cho lệnh này.", true); return }
        val form = Form()
        form.label("${order.orderCode} · ${order.dealerName}", bold = true)
        form.label("Tuyến lấy hàng: " + picks.map { it.currentLocation }.distinct().joinToString(" → "))
        picks.groupBy { it.currentLocation }.forEach { (bin, rows) ->
            form.label("Ô kệ: $bin (${rows.size} chiếc)", bold = true)
            form.label(rows.joinToString("\n\n") { "${it.productCode} · ${it.serialNumber}\nLô ${it.lotNumber} · Nhập ${it.importDate}\nGiá vốn ${money.format(it.unitCost)} đ" })
        }
        val input = form.edit("Quét / nhập Serial", inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)
        val originalInputTint = input.backgroundTintList
        input.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE
        fun scanError(message: String) {
            input.error = message
            input.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.RED)
            feedback(error = true)
            if (isAdded) {
                WarehouseEventSyncManager.recordClientError(
                    context = requireContext(),
                    module = WarehouseEventSyncManager.MODULE_TV3,
                    eventType = "TV3_SERIAL_SCAN_FAILED",
                    aggregateId = order.orderCode,
                    actorName = actor().name,
                    errorMessage = "Quét đối soát Serial lỗi (${order.orderCode}): $message"
                )
            }
        }
        val progress = form.label("")
        val scanned = previousScans.toMutableSet()
        val scanQueue = ArrayDeque<String>()
        val activeScanRequestIds = mutableSetOf<Int>()
        var scanInFlight = false
        val carrier = form.edit("Đơn vị / người vận chuyển")
        val tracking = form.edit("Mã vận đơn / tham chiếu bàn giao")
        if (!canOperate()) form.label("Kết quả quét được lưu. Nhân viên kho/Thủ kho xác nhận thực xuất theo phân quyền.")
        lateinit var dialog: AlertDialog
        fun update() {
            progress.text = resources.getQuantityString(
                R.plurals.code_outbound_scan_progress,
                scanned.size,
                scanned.size,
                picks.size,
                scanned.joinToString("\n") { "✓ $it" }
            )
            val ready = canOperate() && scanned.size == picks.size && scanned.containsAll(picks.map { it.serialNumber })
            dialog.window?.decorView?.tag = if (ready) null else "NO_SUBMIT"
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = ready && model.busy.value != true
        }
        fun drainScanQueue() {
            if (!dialog.isShowing || scanInFlight || model.busy.value == true) return
            val next = scanQueue.removeFirstOrNull() ?: return
            scanInFlight = true
            val id = model.requestId()
            activeScanRequestIds.add(id)
            pendingErrors[id] = { message ->
                activeScanRequestIds.remove(id)
                scanInFlight = false
                if (dialog.isShowing) scanError(message)
            }
            pending[id] = { result ->
                activeScanRequestIds.remove(id)
                scanInFlight = false
                if (dialog.isShowing) {
                    result.scannedSerials?.let { scanned.clear(); scanned.addAll(it); input.error = null; input.backgroundTintList = originalInputTint; input.setText(""); feedback(); update() }
                    drainScanQueue()
                }
            }
            model.recordScan(id, order.orderCode, next, actor())
        }
        fun scan(code: String) {
            if (!dialog.isShowing) return
            val normalized = code.trim()
            if (normalized.isEmpty()) {
                scanError("Vui lòng nhập hoặc quét mã Serial.")
                notify("Vui lòng nhập hoặc quét mã Serial.", true)
                return
            }
            scanQueue.addLast(normalized)
            drainScanQueue()
        }
        form.button("Thêm mã Serial") { scan(input.text.toString()) }
        form.button("Mở camera quét mã") { camera { scan(it) } }
        input.setOnEditorActionListener { _, _, _ -> scan(input.text.toString()); true }
        dialog = formDialog("Soạn hàng và đối soát", form, "Xác nhận xuất") { current ->
            if (scanned.size != picks.size) notify("Cần quét đủ Serial trong Picking List.")
            else submit(current) { id -> model.complete(id, order.orderCode, scanned.toList(), carrier.text.toString().trim(), tracking.text.toString().trim(), actor()) }
        }
        val busyObserver = androidx.lifecycle.Observer<Boolean> { busy ->
            if (!busy && scanInFlight) {
                scanInFlight = false
            }
            if (!busy) drainScanQueue()
        }
        model.busy.observe(viewLifecycleOwner, busyObserver)
        dialog.setOnDismissListener {
            dialogs.remove(dialog)
            model.busy.removeObserver(busyObserver)
            scanQueue.clear()
            activeScanRequestIds.forEach { pending.remove(it); pendingErrors.remove(it) }
            activeScanRequestIds.clear()
        }
        update()
    }

    private fun showDocument(document: OutboundDocument) {
        val serialListText = if (document.serials.isNotEmpty()) {
            document.serials.mapIndexed { idx, s ->
                "  ${idx + 1}. ${s.serialNumber} (${s.productCode})\n     Vị trí: ${s.currentLocation}"
            }.joinToString("\n")
        } else {
            "  (Chưa có danh sách Serial)"
        }
        val details = """
Số phiếu: ${document.code}
Lệnh xuất: ${document.orderCode}
Đơn vị nhận: ${document.dealerName}
Địa chỉ nhận: ${document.address}

Ngày giờ xuất: ${document.createdAt}
Người lập lệnh: ${document.createdBy}
Người duyệt: ${document.approvedBy}
Người xuất kho: ${document.dispatchedBy}

Đơn vị vận chuyển: ${document.carrier}
Mã vận đơn: ${document.trackingNumber}
Đóng gói: ${money.format(document.terms.packagingCost)} đ · Cước: ${money.format(document.terms.shippingCost)} đ
Bên chịu phí: ${if (document.terms.feePayer == "DEALER") "Đại lý" else "Kho tổng"}
Tổng tiền: ${money.format(document.totalAmount)} đ · Đã cọc: ${money.format(document.depositAmount)} đ
Hạn thanh toán: ${document.dueDate} (Net ${document.terms.netDays})
Cam kết bảo hành: ${document.terms.warranty}
Ghi chú: ${document.note}

BẢNG KÊ SERIAL XUẤT (${document.serials.size} chiếc):
$serialListText
        """.trimIndent()
        val canPrint = WarehouseOutboundRules.canPrint(actor())
        trackDialog(
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Phiếu xuất kiêm biên bản bàn giao")
                .setMessage(details)
                .setPositiveButton(if (canPrint) "In / Lưu PDF" else "Đóng") { _, _ -> if (canPrint) OutboundPrintManager.print(requireContext(), document, actor()) }
                .also { if (canPrint) it.setNegativeButton("Đóng", null) }
                .show()
        )
    }

    private fun showReturn() {
        val data = state ?: return
        val units = data.dealers
        val candidates = data.serials.filter { it.status in setOf("DISPATCHED", "DELIVERED", "SOLD") }
        if (units.isEmpty() || candidates.isEmpty()) { notify("Chưa có Serial đã xuất để nhận hoàn trả."); return }
        val form = Form()
        val dealer = form.spinner("Đơn vị gửi trả *", units.map { "${it.dealerId} · ${it.name}" })
        val serial = form.edit("Serial hoàn trả *", inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)
        form.button("Camera quét Serial trả") { camera { serial.setText(it) } }
        form.button("Tra danh sách đã xuất") {
            trackDialog(
                MaterialAlertDialogBuilder(requireContext()).setTitle("Serial đã xuất")
                    .setItems(candidates.map { "${it.serialNumber} · ${it.dealerName.orEmpty()}" }.toTypedArray()) { _, index -> serial.setText(candidates[index].serialNumber) }.show()
            )
        }
        val condition = form.spinner("Kết quả kiểm định *", listOf("Hàng mới nguyên seal → Kho Mới", "Hàng lỗi/trầy xước → Kho Lỗi"))
        val reason = form.edit("Lý do / biên bản kiểm định *", multiline = true)
        form.label("Đối chiếu đơn vị nhận và chứng từ xuất gốc. Không nhận trả trùng cho cùng lần xuất.")
        formDialog("Tiếp nhận hoàn trả", form, "Xác nhận nhận trả") { dialog ->
            val dealerIdx = dealer.selectedItemPosition
            if (dealerIdx !in units.indices) notify("Vui lòng chọn đơn vị gửi trả hợp lệ.")
            else if (required(serial, reason)) submit(dialog) { id -> model.receiveReturn(id, units[dealerIdx].dealerId, serial.text.toString().trim().uppercase(Locale.ROOT), if (condition.selectedItemPosition == 0) "HANG_MOI" else "DEFECTIVE", reason.text.toString().trim(), actor()) }
        }
    }

    private fun showOtherDispatch() {
        val serials = state?.serials.orEmpty().filter { it.status in setOf("DEFECTIVE", "DEFECT", "DISPLAY") }
        if (serials.isEmpty()) { notify("Không có hàng lỗi hoặc trưng bày phù hợp để xuất bảo hành/tiêu hủy."); return }
        val form = Form()
        val serial = form.spinner("Serial cần xuất *", serials.map { "${it.serialNumber} · ${it.status} · ${it.currentLocation}" })
        val purpose = form.spinner("Mục đích *", listOf("Gửi bảo hành hãng", "Tiêu hủy — cần chủ kho phê duyệt", "Xuất bán thanh lý (Hàng trưng bày)"))
        val reason = form.edit("Lý do / biên bản kỹ thuật *", multiline = true)
        form.label("Chỉ chủ kho được xác nhận tiêu hủy. Phiếu xuất khác lưu Serial, người thực hiện và biến động kho.")
        formDialog("Xuất kho khác", form, "Xác nhận xuất") { dialog ->
            val serialIdx = serial.selectedItemPosition
            if (serialIdx !in serials.indices) notify("Vui lòng chọn Serial hợp lệ.")
            else if (required(reason)) {
                if (purpose.selectedItemPosition == 1 && session.getRole() != "STORE_OWNER") notify("Cần tài khoản chủ kho để phê duyệt tiêu hủy.", true)
                else {
                    val purCode = when (purpose.selectedItemPosition) {
                        0 -> "BAO_HANH_HANG"
                        1 -> "TIEU_HUY"
                        else -> "THANH_LY"
                    }
                    submit(dialog) { id -> model.otherDispatch(id, serials[serialIdx].serialNumber, purCode, reason.text.toString().trim(), actor()) }
                }
            }
        }
    }

    private fun camera(onCode: (String) -> Unit) {
        if (!isAdded) return
        if (model.busy.value == true) {
            notify("Đang xử lý thao tác trước, vui lòng đợi rồi mở lại camera.")
            return
        }
        GmsBarcodeScanning.getClient(requireActivity()).startScan()
            .addOnSuccessListener { barcode ->
                if (_binding == null) return@addOnSuccessListener
                val raw = barcode.rawValue?.takeIf { it.isNotBlank() }
                if (raw != null) onCode(raw)
                else notify("Không đọc được mã Serial từ mã vạch. Vui lòng thử lại hoặc nhập tay.", true)
            }
            .addOnCanceledListener { if (_binding != null) notify("Đã đóng camera. Bạn vẫn có thể nhập hoặc dùng máy quét mã.") }
            .addOnFailureListener { err ->
                logger.log(Level.WARNING, "ML Kit barcode scan failed", err)
                if (_binding != null) notify("Camera chưa sẵn sàng. Kiểm tra Google Play Services/kết nối lần đầu hoặc nhập mã Serial.", true)
            }
    }

    private fun feedback(error: Boolean = false) {
        view?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        var tone: ToneGenerator? = null
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60)
            tone = tg
            tg.startTone(if (error) ToneGenerator.TONE_PROP_NACK else ToneGenerator.TONE_PROP_ACK, 100)
            Handler(Looper.getMainLooper()).postDelayed({ runCatching { tg.release() } }, 150)
        }.onFailure { err ->
            logger.log(Level.FINE, "Audio scan feedback unavailable", err)
            runCatching { tone?.release() }
        }
    }

    private fun submit(dialog: AlertDialog? = null, operation: (Int) -> Unit) {
        if (model.busy.value == true) {
            notify("Hệ thống đang xử lý tác vụ trước, vui lòng chờ giây lát.")
            return
        }
        val id = model.requestId()
        pending[id] = { result ->
            dialog?.dismiss()
            result.billingReview?.let(::showBillingReview)
            result.history?.let(::showHistory)
            if (_binding != null) { result.picking?.let { picks -> result.order?.let { showPicking(it, picks, result.scannedSerials.orEmpty()) } }; result.document?.let(::showDocument) }
        }
        operation(id)
    }

    private fun trackDialog(dialog: AlertDialog): AlertDialog {
        dialogs.add(dialog)
        dialog.setOnDismissListener { dialogs.remove(dialog) }
        return dialog
    }

    private fun confirm(title: String, message: String, action: (AlertDialog) -> Unit) { val form = Form(); form.label(message); formDialog(title, form, "Xác nhận", action) }
    private fun formDialog(title: String, form: Form, positive: String, action: (AlertDialog) -> Unit): AlertDialog {
        val dialog = trackDialog(
            MaterialAlertDialogBuilder(requireContext()).setTitle(title).setView(form.root).setPositiveButton(positive, null).setNegativeButton("Đóng", null).create()
        )
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (model.busy.value == true) notify("Đang xử lý tác vụ trước, vui lòng chờ giây lát.")
                else action(dialog)
            }
        }
        dialog.show()
        return dialog
    }
    private fun required(vararg fields: EditText): Boolean {
        var valid = true
        fields.forEach { if (it.text.toString().isBlank()) { it.error = "Thông tin bắt buộc"; valid = false } }
        return valid
    }
    private fun notify(message: String, error: Boolean = false) {
        if (isAdded) {
            if (error) {
                view?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                WarehouseEventSyncManager.recordClientError(
                    context = requireContext(),
                    module = WarehouseEventSyncManager.MODULE_TV3,
                    eventType = "TV3_OPERATION_FAILED",
                    aggregateId = "TV3_OUTBOUND",
                    actorName = actor().name,
                    errorMessage = message
                )
            }
            Toast.makeText(requireContext(), message, if (error) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        }
    }
    private fun roleLabel(role: String) = when (role) { "OPERATIONS_STAFF" -> "Nhân viên kho"; "WAREHOUSE_MANAGER" -> "Thủ kho"; "STORE_OWNER" -> "Chủ kho"; "SYSTEM_ADMIN" -> "Quản trị hệ thống — xem"; "ACCOUNTANT" -> "Kế toán"; else -> "Chưa xác thực" }

    private inner class Form {
        val root: View = layoutInflater.inflate(R.layout.dialog_outbound_form, view as? ViewGroup, false)
        private val fields = root.findViewById<LinearLayout>(R.id.outboundFormFields)
        fun group(): LinearLayout = LinearLayout(requireContext()).also { it.orientation = LinearLayout.VERTICAL; fields.addView(it) }
        fun label(text: String, bold: Boolean = false): TextView = TextView(requireContext()).also { it.text = text; it.textSize = 13f; it.setPadding(0, dp(8), 0, dp(5)); if (bold) it.setTypeface(it.typeface, Typeface.BOLD); fields.addView(it) }
        fun edit(title: String, value: String = "", inputType: Int = InputType.TYPE_CLASS_TEXT, multiline: Boolean = false): EditText {
            label(title)
            return EditText(requireContext()).also { it.inputType = inputType or if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0; it.setText(value); it.textSize = 14f; it.setSingleLine(!multiline); it.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO; fields.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        }
        fun spinner(title: String, choices: List<String>): Spinner { label(title); return Spinner(requireContext()).also { it.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, choices); fields.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48))) } }
        fun button(title: String, action: () -> Unit): Button = Button(requireContext()).also {
            it.text = title
            it.isAllCaps = false
            it.setOnClickListener {
                if (model.busy.value == true) notify("Đang xử lý tác vụ trước, vui lòng chờ giây lát.")
                else action()
            }
            fields.addView(it)
        }
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun normalizeSearch(value: String) = Normalizer.normalize(value.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace('đ', 'd')
    override fun onDestroyView() { dialogs.toList().forEach { it.dismiss() }; dialogs.clear(); pending.clear(); pendingErrors.clear(); _binding = null; super.onDestroyView() }
}

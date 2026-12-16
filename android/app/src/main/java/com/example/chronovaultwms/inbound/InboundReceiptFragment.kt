package com.example.chronovaultwms.inbound

import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.chronovaultwms.R
import com.example.chronovaultwms.core.auth.SessionManager
import com.example.chronovaultwms.core.database.ChronoVaultDatabase
import com.example.chronovaultwms.core.database.ProductEntity
import com.example.chronovaultwms.core.network.WarehouseEventSyncManager
import com.example.chronovaultwms.databinding.FragmentInboundReceiptBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.math.BigDecimal
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

/** TV2 Nguyễn Đắc Quân: nhà cung cấp, nhập hàng, serial và công nợ phải trả. */
class InboundReceiptFragment : Fragment() {
    private var _binding: FragmentInboundReceiptBinding? = null
    private val binding get() = _binding!!
    private lateinit var repository: InboundRepository
    private lateinit var session: SessionManager
    private lateinit var adapter: InboundReceiptAdapter
    private val money = NumberFormat.getNumberInstance(Locale("vi", "VN"))
    private val canOperate: Boolean get() = com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canOperateInbound(session.getRole(), session.getUsername())
    private val canApprove: Boolean get() = com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canApproveInbound(session.getRole())
    private val canPaySupplier: Boolean get() = com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canPaySupplier(session.getRole())
    private val canViewSuppliers: Boolean get() = com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canViewSuppliers(session.getRole())

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentInboundReceiptBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        session = SessionManager(requireContext())
        repository = InboundRepository(ChronoVaultDatabase.getInstance(requireContext()))
        adapter = InboundReceiptAdapter(
            emptyList(),
            emptyMap(),
            ::scanSerial,
            ::approveReceipt,
            ::deleteReceipt,
            actor(),
            canOperate,
            canApprove
        )
        binding.rvInboundReceipts.layoutManager = LinearLayoutManager(requireContext())
        binding.rvInboundReceipts.adapter = adapter
        val roleTitle = com.example.chronovaultwms.core.auth.WorkflowRolePolicy.roleTitle(session.getRole(), session.getUsername())
        val hint = com.example.chronovaultwms.core.auth.WorkflowRolePolicy.inboundWorkflowHint(session.getRole(), session.getUsername())
        binding.tvInboundSession.text = "${session.getFullName().orEmpty()} · $roleTitle\n$hint"
        binding.btnInboundSupplier.isEnabled = canViewSuppliers
        binding.btnInboundSupplier.alpha = if (canViewSuppliers) 1f else 0.4f
        binding.btnInboundNewReceipt.isEnabled = canOperate
        binding.btnInboundNewReceipt.alpha = if (canOperate) 1f else 0.4f
        binding.btnInboundPO.isEnabled = canViewSuppliers
        binding.btnInboundPO.alpha = if (canViewSuppliers) 1f else 0.4f
        binding.btnInboundPO.setOnClickListener { showPurchaseOrderMenu() }
        binding.btnInboundRefresh.setOnClickListener { refresh() }
        binding.btnInboundLogout.setOnClickListener {
            (activity as? com.example.chronovaultwms.MainActivity)?.logoutAndReturnToLogin()
        }
        binding.btnInboundSupplier.setOnClickListener { showSupplierMenu() }
        binding.btnInboundNewReceipt.setOnClickListener { showReceiptDialog() }
        binding.btnInboundPayment.isEnabled = canPaySupplier
        binding.btnInboundPayment.alpha = if (canPaySupplier) 1f else 0.4f
        binding.btnInboundReturn.isEnabled = canOperate
        binding.btnInboundReturn.alpha = if (canOperate) 1f else 0.4f
        binding.btnInboundEmptyCreate.isEnabled = canOperate
        binding.btnInboundEmptyCreate.setOnClickListener { showReceiptDialog() }
        binding.btnInboundPayment.setOnClickListener { showPaymentDialog() }
        binding.btnInboundReturn.setOnClickListener { showReturnDialog() }
        refresh()
    }

    private fun refresh() {
        viewLifecycleOwner.lifecycleScope.launch {
            runCatching {
                com.example.chronovaultwms.core.database.DatabaseSeeder.seedInboundIfEmpty(
                    ChronoVaultDatabase.getInstance(requireContext()).inboundDao()
                )
                val suppliers = repository.suppliers()
                val receipts = repository.receipts()
                val counts = receipts.associate { it.receiptCode to repository.scans(it.receiptCode).size }
                binding.tvInboundSupplierCount.text = String.format(Locale.getDefault(), "%d", suppliers.size)
                binding.tvInboundDraftCount.text = String.format(Locale.getDefault(), "%d", receipts.count { it.status == "DRAFT" })
                binding.tvInboundApprovedCount.text = String.format(Locale.getDefault(), "%d", receipts.count { it.status == "APPROVED" })
                binding.inboundEmptyState.visibility = if (receipts.isEmpty()) View.VISIBLE else View.GONE
                binding.rvInboundReceipts.visibility = if (receipts.isEmpty()) View.GONE else View.VISIBLE
                adapter.submit(receipts, counts)
            }.onFailure { toast(it.message ?: "Không tải được dữ liệu nhập kho") }
        }
    }

    private fun showSupplierMenu() {
        val options = mutableListOf<Pair<String, () -> Unit>>()
        options += "Danh sách & công nợ NCC" to { showSupplierList() }
        if (canOperate) options += "Thêm nhà cung cấp mới" to { showSupplierDialog() }
        if (canPaySupplier) options += "Thanh toán công nợ NCC" to { showPaymentDialog() }
        MaterialAlertDialogBuilder(requireContext()).setTitle("Nhà cung cấp")
            .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                options[which].second()
            }.show()
    }

    private fun showSupplierList() {
        viewLifecycleOwner.lifecycleScope.launch {
            val suppliers = runCatching { repository.suppliers() }.getOrElse { toast(it.message ?: "Lỗi tải nhà cung cấp"); return@launch }
            if (suppliers.isEmpty()) { toast("Chưa có nhà cung cấp"); return@launch }
            val text = suppliers.joinToString("\n\n") { "${it.supplierCode} · ${it.legalName}\nMST: ${it.taxCode} · Đại diện: ${it.representative.ifBlank { "—" }}\nLiên hệ: ${it.phone.ifBlank { it.email.ifBlank { "—" } }}\nTài khoản: ${it.bankAccount.ifBlank { "—" }} · ${it.beneficiaryBank.ifBlank { "" }}\nCông nợ hàng hóa: ${money.format(it.payableBalance)} VNĐ" }
            val builder = MaterialAlertDialogBuilder(requireContext()).setTitle("Danh sách & công nợ NCC").setMessage(text)
                .setPositiveButton("Đóng", null)
            if (canOperate) builder.setNeutralButton("Thêm NCC") { _, _ -> showSupplierDialog() }
            else if (canPaySupplier) builder.setNeutralButton("Thanh toán NCC") { _, _ -> showPaymentDialog() }
            builder.show()
        }
    }

    private fun showSupplierDialog() {
        val fields = listOf("Mã nhà cung cấp *", "Tên pháp nhân *", "Mã số thuế *", "Người đại diện", "Email", "Hotline", "Số tài khoản", "Ngân hàng thụ hưởng")
        val form = form(fields)
        MaterialAlertDialogBuilder(requireContext()).setTitle("Hồ sơ nhà cung cấp")
            .setView(form.container).setNegativeButton("Hủy", null).setPositiveButton("Lưu", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val values = form.values.map { it.text.toString().trim() }
                        val supplier = InboundSupplierEntity(values[0], values[1], values[2], values[3], values[4], values[5], values[6], values[7])
                        viewLifecycleOwner.lifecycleScope.launch {
                            runCatching { repository.addSupplier(supplier, actor(), role(), username()) }
                                .onSuccess {
                                    syncTv2("TV2_SUPPLIER_CREATED", supplier.supplierCode, "Thêm NCC ${supplier.legalName} (MST: ${supplier.taxCode})", mapOf("supplierCode" to supplier.supplierCode))
                                    dialog.dismiss(); toast("Đã lưu nhà cung cấp"); refresh()
                                }
                                .onFailure { val m = it.message ?: "Không lưu được nhà cung cấp"; syncTv2Error("TV2_SUPPLIER_FAILED", supplier.supplierCode.ifBlank { "SUPPLIER" }, m); toast(m) }
                        }
                    }
                }
                dialog.show()
            }
    }

    private fun showPurchaseOrderMenu() {
        if (!canOperate) {
            showPurchaseOrderList()
            return
        }
        MaterialAlertDialogBuilder(requireContext()).setTitle("Đơn mua nhà cung cấp")
            .setItems(arrayOf("Danh sách đơn mua", "Lập đơn mua mới")) { _, which ->
                if (which == 0) showPurchaseOrderList() else showPurchaseOrderDialog()
            }.show()
    }

    private fun showPurchaseOrderList() {
        viewLifecycleOwner.lifecycleScope.launch {
            val orders = runCatching { repository.purchaseOrders() }.getOrElse { toast(it.message ?: "Lỗi tải đơn mua"); return@launch }
            if (orders.isEmpty()) { toast("Chưa có đơn mua PO"); return@launch }
            val text = orders.joinToString("\n\n") { order ->
                val status = when (order.status) { "OPEN" -> "Đang mở"; "PARTIAL" -> "Nhận một phần"; "RECEIVED" -> "Đã nhận đủ"; else -> order.status }
                "${order.purchaseOrderCode} · $status\n${order.supplierName}\n${order.productCode} · ${order.expectedPieces} chiếc (${order.boxes} thùng × ${order.conversionRate} + ${order.loosePieces} lẻ)\nLập: ${order.createdBy} · ${order.createdAt}"
            }
            val builder = MaterialAlertDialogBuilder(requireContext()).setTitle("Danh sách đơn mua PO").setMessage(text)
                .setPositiveButton("Đóng", null)
            if (canOperate) builder.setNeutralButton("Lập PO") { _, _ -> showPurchaseOrderDialog() }
            builder.show()
        }
    }

    private data class PurchaseOrderForm(val root: View, val supplierSpinner: Spinner, val productSpinner: Spinner, val fields: List<EditText>)

    private fun showPurchaseOrderDialog() {
        viewLifecycleOwner.lifecycleScope.launch {
            val suppliers = runCatching { repository.suppliers() }.getOrElse { toast(it.message ?: "Lỗi tải nhà cung cấp"); return@launch }
            val products = runCatching { ChronoVaultDatabase.getInstance(requireContext()).productDao().getAllProducts() }.getOrElse { toast(it.message ?: "Lỗi tải SKU"); return@launch }
            if (suppliers.isEmpty()) { toast("Hãy tạo hồ sơ nhà cung cấp trước"); return@launch }
            if (products.isEmpty()) { toast("Danh mục SKU đang trống"); return@launch }
            val form = purchaseOrderForm(suppliers, products)
            val dialog = MaterialAlertDialogBuilder(requireContext()).setTitle("Lập đơn mua PO")
                .setView(form.root).setNegativeButton("Hủy", null).setPositiveButton("Tạo PO", null).create()
            dialog.setOnShowListener {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val supplier = suppliers[form.supplierSpinner.selectedItemPosition]
                    val product = products[form.productSpinner.selectedItemPosition]
                    val boxes = form.fields[0].number(); val loose = form.fields[1].number(); val rate = form.fields[2].number()
                    val pieces = boxes * rate + loose
                    val order = InboundPurchaseOrderEntity(
                        purchaseOrderCode="PO-${System.currentTimeMillis()}", supplierCode=supplier.supplierCode, supplierName=supplier.legalName,
                        productCode=product.productCode, productName=product.name, boxes=boxes, conversionRate=rate, loosePieces=loose, expectedPieces=pieces,
                        purchaseUnitCost=form.fields[3].decimal(), estimatedShippingFee=form.fields[4].decimal(), estimatedCustomsTax=form.fields[5].decimal(), estimatedInsuranceFee=form.fields[6].decimal(),
                        createdBy=actor(), createdAt=java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(java.util.Date()), note=form.fields[7].text.toString().trim()
                    )
                    viewLifecycleOwner.lifecycleScope.launch {
                        runCatching { repository.createPurchaseOrder(order, actor(), role(), username()) }
                            .onSuccess {
                                syncTv2("TV2_PO_CREATED", order.purchaseOrderCode, "Lập đơn mua ${order.productCode} (${pieces} chiếc) - ${order.supplierName}", mapOf("productCode" to order.productCode, "quantity" to pieces))
                                dialog.dismiss(); toast("Đã tạo ${order.purchaseOrderCode} · ${pieces} chiếc"); refresh()
                            }
                            .onFailure { val m = it.message ?: "Không thể tạo đơn mua"; syncTv2Error("TV2_PO_FAILED", order.purchaseOrderCode, m); toast(m) }
                    }
                }
            }
            dialog.show()
        }
    }

    private fun purchaseOrderForm(suppliers: List<InboundSupplierEntity>, products: List<ProductEntity>): PurchaseOrderForm {
        val body = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
        val scroll = ScrollView(requireContext()).apply { addView(body) }
        fun spinner(items: List<String>) = Spinner(requireContext()).also { sp ->
            sp.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, items)
            body.addView(sp, LinearLayout.LayoutParams(-1, dp(48)))
        }
        body.addView(label("Nhà cung cấp")); val supplierSpinner=spinner(suppliers.map { "${it.supplierCode} · ${it.legalName}" })
        body.addView(label("SKU / sản phẩm")); val productSpinner=spinner(products.map { "${it.productCode} · ${it.name}" })
        val hints=listOf("Số thùng", "Số chiếc lẻ", "Hệ số chiếc / thùng", "Giá mua dự kiến / chiếc (VNĐ)", "Cước vận chuyển dự kiến (VNĐ)", "Thuế nhập khẩu dự kiến (VNĐ)", "Bảo hiểm dự kiến (VNĐ)", "Ghi chú")
        val fields=hints.mapIndexed { i,h -> input(h, if(i in 0..2) InputType.TYPE_CLASS_NUMBER else if(i in 3..6) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL else InputType.TYPE_CLASS_TEXT).also(body::addView) }
        fields[0].setText(String.format(Locale.US, "%d", 1)); fields[1].setText(String.format(Locale.US, "%d", 0)); fields[2].setText(String.format(Locale.US, "%d", products.first().conversionRate))
        productSpinner.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent:android.widget.AdapterView<*>?)=Unit
            override fun onItemSelected(parent:android.widget.AdapterView<*>?, view:View?, position:Int, id:Long) { fields[2].setText(String.format(Locale.US, "%d", products[position].conversionRate)) }
        }
        return PurchaseOrderForm(scroll,supplierSpinner,productSpinner,fields)
    }

    private fun showReceiptDialog() {
        viewLifecycleOwner.lifecycleScope.launch {
            val orders = runCatching { repository.purchaseOrders().filter { it.status in setOf("OPEN", "PARTIAL") } }.getOrElse { toast(it.message ?: "Lỗi tải PO"); return@launch }
            if (orders.isEmpty()) { toast("Cần lập đơn mua PO trước khi tạo phiếu nhập"); return@launch }
            val form = receiptForm(orders)
            val dialog = MaterialAlertDialogBuilder(requireContext()).setTitle("Lập phiếu nhập theo PO")
                .setView(form.root).setNegativeButton("Hủy", null).setPositiveButton("Tạo phiếu", null).create()
            dialog.setOnShowListener {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val order=orders[form.orderSpinner.selectedItemPosition]
                    val boxes=form.fields[1].number(); val loose=form.fields[2].number(); val rate=form.fields[3].number()
                    val pieces=boxes*rate+loose
                    val record=InboundReceiptEntity(
                        receiptCode="GRN-${System.currentTimeMillis()}", supplierCode=order.supplierCode, supplierName=order.supplierName,
                        invoiceNumber=form.fields[0].text.toString().trim(), purchaseOrderNumber=order.purchaseOrderCode, productCode=order.productCode,
                        boxes=boxes, conversionRate=rate, loosePieces=loose, expectedPieces=pieces,
                        purchaseUnitCost=form.fields[4].decimal(), shippingFee=form.fields[5].decimal(), customsTax=form.fields[6].decimal(), insuranceFee=form.fields[7].decimal(),
                        warehouseLocation=form.fields[8].text.toString().trim(), createdBy=actor(), createdAt=java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.US).format(java.util.Date())
                    )
                    viewLifecycleOwner.lifecycleScope.launch {
                        runCatching { repository.createReceipt(record, actor(), role(), username()) }
                            .onSuccess {
                                syncTv2("TV2_RECEIPT_CREATED", record.receiptCode, "Lập phiếu nhập ${record.productCode} (${pieces} chiếc) theo ${order.purchaseOrderCode}", mapOf("productCode" to record.productCode, "quantity" to pieces, "poCode" to order.purchaseOrderCode))
                                dialog.dismiss(); toast("Đã tạo phiếu ${record.receiptCode} theo ${order.purchaseOrderCode}. Quét đủ $pieces serial để duyệt."); refresh()
                            }
                            .onFailure { val m = it.message ?: "Thông tin phiếu nhập không hợp lệ"; syncTv2Error("TV2_RECEIPT_FAILED", record.receiptCode, m); toast(m) }
                    }
                }
            }
            dialog.show()
        }
    }

    private data class ReceiptForm(val root: View, val orderSpinner: Spinner, val fields: List<EditText>)
    private fun receiptForm(orders: List<InboundPurchaseOrderEntity>): ReceiptForm {
        val body=LinearLayout(requireContext()).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(8),dp(20),dp(8)) }
        val scroll=ScrollView(requireContext()).apply { addView(body) }
        body.addView(label("Đơn mua PO · nhà cung cấp · SKU"))
        val orderSpinner=Spinner(requireContext()).apply {
            adapter=ArrayAdapter(requireContext(),android.R.layout.simple_spinner_dropdown_item,orders.map { "${it.purchaseOrderCode} · ${it.supplierName} · ${it.productCode} (${it.expectedPieces} chiếc)" })
            body.addView(this,LinearLayout.LayoutParams(-1,dp(48)))
        }
        val hints=listOf("Số hóa đơn *","Số thùng nhận","Số chiếc lẻ nhận","Hệ số chiếc / thùng","Giá mua thực tế / chiếc (VNĐ)","Cước vận chuyển thực tế (VNĐ)","Thuế nhập khẩu thực tế (VNĐ)","Bảo hiểm thực tế (VNĐ)","Vị trí lưu kho *")
        val fields=hints.mapIndexed { i,h -> input(h, if(i in 1..3) InputType.TYPE_CLASS_NUMBER else if(i in 4..7) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL else InputType.TYPE_CLASS_TEXT).also(body::addView) }
        fun fill(order:InboundPurchaseOrderEntity) {
            fun plainDecimal(v: Double) = BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()
            fields[1].setText(String.format(Locale.US, "%d", order.boxes))
            fields[2].setText(String.format(Locale.US, "%d", order.loosePieces))
            fields[3].setText(String.format(Locale.US, "%d", order.conversionRate))
            fields[4].setText(plainDecimal(order.purchaseUnitCost))
            fields[5].setText(plainDecimal(order.estimatedShippingFee))
            fields[6].setText(plainDecimal(order.estimatedCustomsTax))
            fields[7].setText(plainDecimal(order.estimatedInsuranceFee))
            fields[8].setText(getString(R.string.code_inbound_default_bin))
        }
        orderSpinner.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent:android.widget.AdapterView<*>?)=Unit
            override fun onItemSelected(parent:android.widget.AdapterView<*>?, view:View?, position:Int, id:Long) { fill(orders[position]) }
        }
        return ReceiptForm(scroll,orderSpinner,fields)
    }

    private fun showPaymentDialog() {
        if (!canPaySupplier) {
            toast("Chỉ Kế toán hoặc Chủ cửa hàng mới được quyền thanh toán NCC")
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val suppliers = runCatching { repository.suppliers() }.getOrElse { toast(it.message ?: "Lỗi tải nhà cung cấp"); return@launch }
            if (suppliers.isEmpty()) { toast("Chưa có nhà cung cấp"); return@launch }
            val body = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), dp(8)) }
            val supplierSpinner = Spinner(requireContext()).apply { adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, suppliers.map { "${it.supplierCode} · ${it.legalName} · nợ ${money.format(it.payableBalance)}" }) }
            val amount = input("Số tiền chi (VNĐ)", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
            val method = Spinner(requireContext()).apply { adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, listOf("Chuyển khoản", "Tiền mặt", "Khác")) }
            val reference = input("Mã tham chiếu / chứng từ chi", InputType.TYPE_CLASS_TEXT)
            body.addView(label("Nhà cung cấp")); body.addView(supplierSpinner); body.addView(amount); body.addView(label("Phương thức thanh toán")); body.addView(method); body.addView(reference)
            val dialog = MaterialAlertDialogBuilder(requireContext()).setTitle("Thanh toán nhà cung cấp").setView(body).setNegativeButton("Hủy", null).setPositiveButton("Ghi nhận", null).create()
            dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = amount.decimal(); val supplier = suppliers[supplierSpinner.selectedItemPosition]
                viewLifecycleOwner.lifecycleScope.launch {
                    runCatching { repository.paySupplier(supplier.supplierCode, value, method.selectedItem.toString(), reference.text.toString().trim(), actor(), role()) }
                        .onSuccess {
                            WarehouseEventSyncManager.recordAndSync(
                                context = requireContext(),
                                module = WarehouseEventSyncManager.MODULE_TV5,
                                eventType = "TV5_SUPPLIER_PAID",
                                aggregateId = supplier.supplierCode,
                                actorName = actor(),
                                summary = "Thanh toán NCC ${supplier.legalName}: ${money.format(value)} VNĐ",
                                extras = mapOf("amount" to value, "method" to method.selectedItem.toString(), "supplierCode" to supplier.supplierCode)
                            )
                            dialog.dismiss(); toast("Đã ghi nhận thanh toán ${money.format(value)} VNĐ"); refresh()
                        }
                        .onFailure {
                            val m = it.message ?: "Không thể ghi nhận thanh toán"
                            WarehouseEventSyncManager.recordClientError(
                                context = requireContext(),
                                module = WarehouseEventSyncManager.MODULE_TV5,
                                eventType = "TV5_SUPPLIER_PAYMENT_FAILED",
                                aggregateId = supplier.supplierCode,
                                actorName = actor(),
                                errorMessage = m
                            )
                            toast(m)
                        }
                }
            } }
            dialog.show()
        }
    }

    private fun showReturnDialog() {
        viewLifecycleOwner.lifecycleScope.launch {
            val suppliers = runCatching { repository.suppliers() }.getOrElse { toast(it.message ?: "Lỗi tải nhà cung cấp"); return@launch }
            if (suppliers.isEmpty()) { toast("Chưa có nhà cung cấp"); return@launch }
            val body = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), dp(8)) }
            val supplierSpinner = Spinner(requireContext()).apply { adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, suppliers.map { "${it.supplierCode} · ${it.legalName}" }) }
            val serial = input("Serial hàng lỗi đã cách ly", InputType.TYPE_CLASS_TEXT)
            val credit = input("Số tiền NCC chấp nhận giảm trừ (VNĐ)", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
            val reference = input("Credit note / biên bản trả hàng", InputType.TYPE_CLASS_TEXT)
            body.addView(label("Nhà cung cấp")); body.addView(supplierSpinner); body.addView(serial); body.addView(credit); body.addView(reference)
            MaterialAlertDialogBuilder(requireContext()).setTitle("Trả hàng lỗi cho NCC")
                .setMessage("Serial phải được thủ kho chuyển sang trạng thái DEFECTIVE trước khi trả.")
                .setView(body).setNegativeButton("Hủy", null).setPositiveButton("Lập & xác nhận trả") { _, _ ->
                    viewLifecycleOwner.lifecycleScope.launch {
                        val chosenSupplier = suppliers[supplierSpinner.selectedItemPosition]
                        val serialCode = serial.text.toString().trim()
                        val creditVal = credit.decimal()
                        runCatching { repository.returnDefective(chosenSupplier, serialCode, creditVal, reference.text.toString().trim(), actor(), role(), username()) }
                            .onSuccess {
                                syncTv2("TV2_SUPPLIER_RETURNED", serialCode, "Trả hàng lỗi $serialCode cho ${chosenSupplier.legalName} (giảm trừ ${money.format(creditVal)} VNĐ)", mapOf("serialNumber" to serialCode, "supplierCode" to chosenSupplier.supplierCode))
                                toast("Đã ghi nhận trả hàng và cập nhật tồn/công nợ"); refresh()
                            }
                            .onFailure { val m = it.message ?: "Không thể lập phiếu trả"; syncTv2Error("TV2_RETURN_FAILED", serialCode.ifBlank { chosenSupplier.supplierCode }, m); toast(m) }
                    }
                }.show()
        }
    }

    private fun scanSerial(receipt: InboundReceiptEntity) {
        if (!canOperate) {
            toast("Tài khoản này không có quyền quét Serial nhập kho")
            return
        }
        MaterialAlertDialogBuilder(requireContext()).setTitle("Đối soát serial · ${receipt.receiptCode}")
            .setItems(arrayOf("Quét bằng camera", "Nhập serial thủ công")) { _, which ->
                if (which == 0) startCameraScan(receipt) else showManualSerialDialog(receipt)
            }.show()
    }

    private fun startCameraScan(receipt: InboundReceiptEntity) {
        GmsBarcodeScanning.getClient(requireActivity()).startScan()
            .addOnSuccessListener { barcode ->
                val value = barcode.rawValue.orEmpty()
                if (value.isBlank()) { toast("Mã quét không có nội dung"); return@addOnSuccessListener }
                saveScannedSerial(receipt, value)
            }
            .addOnCanceledListener { }
            .addOnFailureListener { error ->
                MaterialAlertDialogBuilder(requireContext()).setTitle("Không mở được máy quét")
                    .setMessage(error.localizedMessage ?: "Thử nhập serial thủ công.")
                    .setNegativeButton("Đóng", null).setPositiveButton("Nhập thủ công") { _, _ -> showManualSerialDialog(receipt) }.show()
            }
    }

    private fun showManualSerialDialog(receipt: InboundReceiptEntity) {
        val serialInput = input("Serial Number", InputType.TYPE_CLASS_TEXT)
        val dialog = MaterialAlertDialogBuilder(requireContext()).setTitle("Nhập serial")
            .setView(serialInput).setNegativeButton("Hủy", null).setPositiveButton("Lưu", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val serial = serialInput.text.toString().trim()
                if (serial.isBlank()) { serialInput.error = "Bắt buộc nhập serial"; syncTv2Error("TV2_SERIAL_SCAN_FAILED", receipt.receiptCode, "Lỗi quét nhập kho (${receipt.receiptCode}): Để trống mã Serial"); return@setOnClickListener }
                saveScannedSerial(receipt, serial)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun saveScannedSerial(receipt: InboundReceiptEntity, serial: String) {
        viewLifecycleOwner.lifecycleScope.launch {
            runCatching { repository.addSerial(receipt.receiptCode, serial, actor(), role(), username()) }
                .onSuccess {
                    syncTv2("TV2_SERIAL_SCANNED", serial, "Quét Serial $serial vào phiếu ${receipt.receiptCode} (${receipt.productCode})", mapOf("serialNumber" to serial, "receiptCode" to receipt.receiptCode, "productCode" to receipt.productCode))
                    toast("Đã nhận serial $serial"); refresh()
                }
                .onFailure { val m = it.message ?: "Không thể thêm serial"; syncTv2Error("TV2_SERIAL_SCAN_FAILED", serial.ifBlank { receipt.receiptCode }, "Quét Serial lỗi (${receipt.receiptCode}): $m"); toast(m) }
        }
    }

    private fun approveReceipt(receipt: InboundReceiptEntity) {
        MaterialAlertDialogBuilder(requireContext()).setTitle("Duyệt phiếu ${receipt.receiptCode}?")
            .setMessage("Chỉ duyệt khi đủ ${receipt.expectedPieces} serial. Tồn kho sẽ tăng và công nợ hàng hóa được ghi nhận.")
            .setNegativeButton("Hủy", null).setPositiveButton("Duyệt") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    runCatching { repository.approve(receipt.receiptCode, actor(), role()) }
                        .onSuccess { cost ->
                            syncTv2("TV2_RECEIPT_APPROVED", receipt.receiptCode, "Duyệt nhập ${receipt.expectedPieces} chiếc ${receipt.productCode} · vốn ${money.format(cost)} VNĐ/chiếc", mapOf("productCode" to receipt.productCode, "quantity" to receipt.expectedPieces, "unitCost" to cost))
                            toast("Đã duyệt · giá vốn đích danh ${money.format(cost)} VNĐ/chiếc"); refresh()
                        }
                        .onFailure { val m = it.message ?: "Không thể duyệt phiếu"; syncTv2Error("TV2_RECEIPT_APPROVE_FAILED", receipt.receiptCode, "Duyệt phiếu lỗi (${receipt.receiptCode}): $m"); toast(m) }
                }
            }.show()
    }

    private fun deleteReceipt(receipt: InboundReceiptEntity) {
        if (!canOperate) {
            toast("Tài khoản này không có quyền xóa phiếu nhập nháp")
            return
        }
        MaterialAlertDialogBuilder(requireContext()).setMessage("Xóa phiếu nháp ${receipt.receiptCode}?")
            .setNegativeButton("Hủy", null).setPositiveButton("Xóa") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    runCatching { repository.deleteDraft(receipt.receiptCode, actor(), role(), username()) }
                        .onSuccess { toast("Đã xóa phiếu nháp"); refresh() }
                        .onFailure { val m = it.message ?: "Không xóa được phiếu"; syncTv2Error("TV2_RECEIPT_DELETE_FAILED", receipt.receiptCode, m); toast(m) }
                }
            }.show()
    }

    private data class Form(val container: LinearLayout, val values: List<EditText>)
    private fun form(hints: List<String>): Form {
        val box = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), dp(8)) }
        val fields = hints.map { hint -> input(hint, if (hint.contains("Email")) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS else InputType.TYPE_CLASS_TEXT).also(box::addView) }
        return Form(box, fields)
    }
    private fun input(hint: String, type: Int) = EditText(requireContext()).apply { this.hint = hint; inputType = type; setSingleLine(true); setTextColor(Color.DKGRAY); textSize = 15f; importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO; setPadding(dp(8), dp(6), dp(8), dp(6)) }
    private fun label(text: String) = TextView(requireContext()).apply { this.text = text; setTextColor(0xff526477.toInt()); textSize = 12f; setPadding(0, dp(8), 0, 0) }
    private fun EditText.number() = text.toString().trim().toIntOrNull() ?: 0
    private fun EditText.decimal() = text.toString().trim().replace(",", "").toDoubleOrNull() ?: 0.0
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun actor() = session.getFullName().orEmpty().ifBlank { session.getUsername().orEmpty() }.ifBlank { "Nguyễn Đắc Quân" }
    private fun role() = session.getRole().orEmpty()
    private fun username() = session.getUsername().orEmpty()
    private fun toast(message: String) = Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
    private fun syncTv2Error(eventType: String, aggregateId: String, message: String) {
        WarehouseEventSyncManager.recordClientError(
            context = requireContext(),
            module = WarehouseEventSyncManager.MODULE_TV2,
            eventType = eventType,
            aggregateId = aggregateId,
            actorName = actor(),
            errorMessage = message
        )
    }

    private fun syncTv2(eventType: String, aggregateId: String, summary: String, extras: Map<String, Any?> = emptyMap()) {
        WarehouseEventSyncManager.recordAndSync(
            context = requireContext(),
            module = WarehouseEventSyncManager.MODULE_TV2,
            eventType = eventType,
            aggregateId = aggregateId,
            actorName = actor(),
            summary = summary,
            extras = extras
        )
    }

    override fun onDestroyView() { super.onDestroyView(); _binding = null }
}

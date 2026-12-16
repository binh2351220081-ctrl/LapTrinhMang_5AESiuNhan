package com.example.chronovaultwms.inventory

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.chronovaultwms.R
import com.example.chronovaultwms.core.auth.SessionManager
import com.example.chronovaultwms.core.database.SerialEntity
import com.example.chronovaultwms.core.network.WarehouseEventSyncManager
import com.google.android.material.tabs.TabLayout

class InventoryStatusFragment : Fragment(R.layout.fragment_inventory_status) {

    private val viewModel: InventoryViewModel by viewModels()
    private var currentGroup = "HANG_MOI"
    private lateinit var adapter: InventorySerialAdapter

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val tabLayout = view.findViewById<TabLayout>(R.id.tabLayoutQuality)
        val recyclerView = view.findViewById<RecyclerView>(R.id.recyclerViewInventory)
        val tvEmpty = view.findViewById<TextView>(R.id.tvInventoryEmpty)

        val canManageQuality = com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canManageWarehouseInventory(SessionManager(requireContext()).getRole())
        adapter = InventorySerialAdapter(canManageQuality) { serial ->
            if (canManageQuality) {
                showChangeQualityDialog(serial)
            } else {
                val s = SessionManager(requireContext())
                WarehouseEventSyncManager.recordClientError(
                    context = requireContext(),
                    module = WarehouseEventSyncManager.MODULE_TV4,
                    eventType = "TV4_QC_DENIED",
                    aggregateId = serial.serialNumber,
                    actorName = s.getFullName() ?: s.getUsername() ?: "Nhân viên kho",
                    errorMessage = "Từ chối đổi trạng thái QC ${serial.serialNumber} (vai trò ${s.getRole()} không có quyền)"
                )
                Toast.makeText(requireContext(), "Chỉ Thủ kho hoặc Quản lý mới có quyền đổi trạng thái QC / cách ly hàng lỗi.", Toast.LENGTH_SHORT).show()
            }
        }
        recyclerView.layoutManager = LinearLayoutManager(requireContext())
        recyclerView.adapter = adapter

        tabLayout.removeAllTabs()
        tabLayout.addTab(tabLayout.newTab().setText("Mới Chuẩn"))
        tabLayout.addTab(tabLayout.newTab().setText("Trưng Bày"))
        tabLayout.addTab(tabLayout.newTab().setText("Lỗi / Xử Lý"))

        viewModel.serialList.observe(viewLifecycleOwner) { list ->
            adapter.submit(list)
            tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        }

        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                currentGroup = when (tab?.position) {
                    1 -> "TRUNG_BAY"
                    2 -> "HANG_LOI"
                    else -> "HANG_MOI"
                }
                viewModel.loadSerialsByQuality(currentGroup)
            }
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        viewModel.loadSerialsByQuality(currentGroup)
    }

    private fun showChangeQualityDialog(serial: SerialEntity) {
        val role = SessionManager(requireContext()).getRole().orEmpty()
        if (!com.example.chronovaultwms.core.auth.WorkflowRolePolicy.canManageWarehouseInventory(role)) {
            Toast.makeText(requireContext(), "Chỉ Thủ kho (@tam_manager) hoặc Chủ cửa hàng mới có quyền đổi trạng thái QC / cách ly hàng lỗi.", Toast.LENGTH_SHORT).show()
            return
        }
        val dialogView = layoutInflater.inflate(R.layout.dialog_inventory_change_quality, view as? ViewGroup, false)
        val dialog = AlertDialog.Builder(requireContext()).setView(dialogView).create()

        val tvInfo = dialogView.findViewById<TextView>(R.id.tvQualitySerialInfo)
        val spinner = dialogView.findViewById<Spinner>(R.id.spinnerQualityStatus)
        val edtReason = dialogView.findViewById<EditText>(R.id.edtReason)
        val btnConfirm = dialogView.findViewById<Button>(R.id.btnConfirmQuality)

        tvInfo.text = getString(R.string.code_inv_serial_info, serial.serialNumber, serial.productCode, serial.currentLocation)
        val options = listOf(
            "IN_STOCK" to "Mới Chuẩn (IN_STOCK)",
            "DISPLAY" to "Trưng Bày (DISPLAY)",
            "DEFECTIVE" to "Hàng Lỗi / Cách Ly (DEFECTIVE)"
        )
        spinner.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            options.map { it.second }
        )
        val currentIdx = options.indexOfFirst { it.first == serial.status }.coerceAtLeast(0)
        spinner.setSelection(currentIdx)

        btnConfirm.setOnClickListener {
            val newStatus = options[spinner.selectedItemPosition].first
            val reason = edtReason.text.toString().trim()
            val session = SessionManager(requireContext())
            viewModel.changeSerialQuality(
                serialNumber = serial.serialNumber,
                newStatus = newStatus,
                reason = reason,
                actorName = session.getFullName() ?: "Võ Công Tâm",
                role = session.getRole() ?: "WAREHOUSE_MANAGER",
                currentGroup = currentGroup
            )
            Toast.makeText(requireContext(), "Đã cập nhật trạng thái ${serial.serialNumber}", Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        }
        dialog.show()
    }

    private class InventorySerialAdapter(
        private val canManageQuality: Boolean,
        private val onClick: (SerialEntity) -> Unit
    ) : RecyclerView.Adapter<InventorySerialAdapter.VH>() {
        private var items: List<SerialEntity> = emptyList()

        fun submit(list: List<SerialEntity>) {
            val oldSize = items.size
            items = list
            if (oldSize > 0) notifyItemRangeRemoved(0, oldSize)
            if (items.isNotEmpty()) notifyItemRangeInserted(0, items.size)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_audit_log, parent, false)
            return VH(v)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val s = items[position]
            holder.tvAction.text = s.serialNumber
            holder.tvTimestamp.text = s.status
            holder.tvActor.text = holder.itemView.context.getString(R.string.code_inv_sku_location, s.productCode, s.currentLocation)
            holder.tvDetails.text = s.qcNotes.ifBlank { "Nhà cung cấp: ${s.supplierName}" }
            holder.tvTerminal.text = if (canManageQuality) {
                holder.itemView.context.getString(R.string.code_inv_tap_quality)
            } else {
                "Chỉ xem · Thủ kho cập nhật trạng thái QC"
            }
            holder.itemView.setOnClickListener { onClick(s) }
        }

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val tvAction: TextView = v.findViewById(R.id.tvLogAction)
            val tvTimestamp: TextView = v.findViewById(R.id.tvLogTimestamp)
            val tvActor: TextView = v.findViewById(R.id.tvLogActor)
            val tvDetails: TextView = v.findViewById(R.id.tvLogDetails)
            val tvTerminal: TextView = v.findViewById(R.id.tvLogTerminal)
        }
    }
}


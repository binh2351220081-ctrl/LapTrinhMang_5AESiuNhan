package com.example.chronovaultwms.inventory

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.GridLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.toColorInt
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.example.chronovaultwms.R
import com.example.chronovaultwms.core.auth.SessionManager
import com.example.chronovaultwms.core.database.SerialEntity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class LocationMatrixFragment : Fragment(R.layout.fragment_inventory_location_matrix) {

    private val viewModel: InventoryViewModel by viewModels()
    private val k1Bins = listOf("K1-A01", "K1-A02", "K1-A03", "K1-B01", "K1-B02", "K1-C01")
    private val k2Bins = listOf("VIP-01", "VIP-02", "K2-A01", "K2-A02", "K2-B01", "K2-C01")

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val gridK1 = view.findViewById<GridLayout>(R.id.gridK1)
        val gridK2 = view.findViewById<GridLayout>(R.id.gridK2)

        viewModel.allSerials.observe(viewLifecycleOwner) { allSerials ->
            val inWarehouse = allSerials.filter {
                it.status in setOf("IN_STOCK", "ALLOCATED", "DISPLAY", "DEFECTIVE", "DEFECT")
            }
            setupBinGrid(gridK1, k1Bins, inWarehouse)
            setupBinGrid(gridK2, k2Bins, inWarehouse)
        }

        viewModel.loadAllSerials()
    }

    private fun setupBinGrid(grid: GridLayout, bins: List<String>, serials: List<SerialEntity>) {
        grid.removeAllViews()
        val density = resources.displayMetrics.density
        for (bin in bins) {
            val matching = serials.filter { it.currentLocation.contains(bin, ignoreCase = true) }
            val count = matching.size
            val bgColor = when {
                count == 0 -> "#2E7D32".toColorInt()     // Xanh: Trống
                count < 4 -> "#D97706".toColorInt()      // Vàng/Cam: Đang chứa hàng
                else -> "#B91C1C".toColorInt()           // Đỏ: Gần đầy / Đầy
            }

            val cellView = TextView(requireContext()).apply {
                text = resources.getQuantityString(R.plurals.code_bin_cell_label, count, bin, count)
                setTextColor(Color.WHITE)
                textSize = 13f
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(bgColor)
                    cornerRadius = 10f * density
                }
                setPadding(12, 20, 12, 20)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = (78 * density).toInt()
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(8, 8, 8, 8)
                }
                setOnClickListener { showBinDetailDialog(bin, matching) }
            }
            grid.addView(cellView)
        }
    }

    private fun showBinDetailDialog(bin: String, serials: List<SerialEntity>) {
        if (serials.isEmpty()) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Ngăn kệ $bin")
                .setMessage("Ngăn kệ hiện đang trống (0 chiếc). Sẵn sàng tiếp nhận lô đồng hồ mới.")
                .setPositiveButton("Đóng", null)
                .show()
            return
        }

        val labels = serials.map { "${it.serialNumber} (${it.productCode}) - ${it.status}" }.toTypedArray()
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Ngăn kệ $bin (${serials.size} chiếc) — Chạm để điều chuyển")
            .setItems(labels) { _, idx ->
                showRelocateDialog(serials[idx])
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun showRelocateDialog(serial: SerialEntity) {
        val input = EditText(requireContext()).apply {
            hint = "Nhập vị trí kệ mới (VD: Kệ K2-A01 hoặc Két VIP-01)"
            setText(serial.currentLocation)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Điều chuyển Serial ${serial.serialNumber}")
            .setView(input)
            .setPositiveButton("Lưu vị trí mới") { _, _ ->
                val newLoc = input.text.toString().trim()
                if (newLoc.isNotEmpty()) {
                    val session = SessionManager(requireContext())
                    viewModel.relocateSerialBin(
                        serialNumber = serial.serialNumber,
                        newBin = newLoc,
                        actorName = session.getFullName() ?: "Võ Công Tâm",
                        role = session.getRole() ?: "WAREHOUSE_MANAGER"
                    )
                    Toast.makeText(requireContext(), "Đã chuyển ${serial.serialNumber} -> $newLoc", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }
}


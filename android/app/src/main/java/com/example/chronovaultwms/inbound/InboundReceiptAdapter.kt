package com.example.chronovaultwms.inbound

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.chronovaultwms.R
import com.example.chronovaultwms.databinding.ItemInboundReceiptBinding

class InboundReceiptAdapter(
    private var items: List<InboundReceiptEntity>,
    private var scanCounts: Map<String, Int>,
    private val onScan: (InboundReceiptEntity) -> Unit,
    private val onApprove: (InboundReceiptEntity) -> Unit,
    private val onDelete: (InboundReceiptEntity) -> Unit,
    private val approverName: String,
    private val canOperate: Boolean,
    private val canApprove: Boolean
) : RecyclerView.Adapter<InboundReceiptAdapter.Holder>() {
    class Holder(val binding: ItemInboundReceiptBinding) : RecyclerView.ViewHolder(binding.root)
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(ItemInboundReceiptBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val count = scanCounts[item.receiptCode] ?: 0
        with(holder.binding) {
            tvInboundReceiptCode.text = root.context.getString(R.string.code_inbound_receipt_code, item.receiptCode, item.invoiceNumber)
            val scannedAll = count >= item.expectedPieces
            tvInboundReceiptStatus.text = when {
                item.status == "APPROVED" -> "ĐÃ DUYỆT NHẬP"
                scannedAll -> "CHỜ THỦ KHO DUYỆT"
                else -> "NHÁP · ĐANG QUÉT"
            }
            tvInboundReceiptStatus.setTextColor(
                when {
                    item.status == "APPROVED" -> 0xff137a55.toInt()
                    scannedAll -> 0xff1d4ed8.toInt()
                    else -> 0xffa56800.toInt()
                }
            )
            tvInboundReceiptDetails.text = listOf(
                item.supplierName,
                "Lập bởi: ${item.createdBy.ifBlank { "—" }}",
                "PO: ${item.purchaseOrderNumber.ifBlank { "—" }} · SKU ${item.productCode} · ${item.expectedPieces} chiếc (${item.boxes} thùng × ${item.conversionRate} + ${item.loosePieces} lẻ)",
                "Vị trí dự kiến: ${item.warehouseLocation}"
            ).joinToString("\n")
            tvInboundReceiptScans.text = root.context.getString(R.string.code_inbound_scanned_serials, count, item.expectedPieces)
            btnInboundScan.visibility = if (item.status == "DRAFT" && canOperate && !scannedAll) View.VISIBLE else View.GONE
            btnInboundScan.isEnabled = canOperate && !scannedAll
            btnInboundApprove.visibility = if (item.status == "DRAFT") View.VISIBLE else View.GONE
            val sameMaker = item.createdBy.isNotBlank() && item.createdBy.equals(approverName, ignoreCase = true)
            btnInboundApprove.isEnabled = canApprove && !sameMaker && scannedAll
            btnInboundApprove.text = when {
                !scannedAll && canApprove -> "Chờ quét đủ ($count/${item.expectedPieces})"
                !scannedAll -> "Thiếu ${item.expectedPieces - count} Serial"
                !canApprove -> "Đủ Serial · Chờ Thủ kho"
                sameMaker -> "Người lập không tự duyệt"
                else -> "Ký duyệt nhập kho"
            }
            btnInboundDelete.visibility = if (item.status == "DRAFT" && canOperate) View.VISIBLE else View.GONE
            btnInboundDelete.isEnabled = canOperate
            btnInboundScan.setOnClickListener { onScan(item) }
            btnInboundApprove.setOnClickListener { onApprove(item) }
            btnInboundDelete.setOnClickListener { onDelete(item) }
        }
    }

    fun submit(newItems: List<InboundReceiptEntity>, counts: Map<String, Int>) {
        val oldSize = items.size
        items = newItems
        scanCounts = counts
        if (oldSize > 0) notifyItemRangeRemoved(0, oldSize)
        if (items.isNotEmpty()) notifyItemRangeInserted(0, items.size)
    }
}

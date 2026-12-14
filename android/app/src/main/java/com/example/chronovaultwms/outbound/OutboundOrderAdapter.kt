package com.example.chronovaultwms.outbound

import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.chronovaultwms.R
import com.example.chronovaultwms.core.database.OutboundOrderEntity

class OutboundOrderAdapter(
    initialOrders: List<OutboundOrderEntity>,
    private val onClick: (OutboundOrderEntity) -> Unit
) : ListAdapter<OutboundOrderEntity, OutboundOrderAdapter.Holder>(DIFF_CALLBACK) {
    init {
        submitList(initialOrders.toList())
    }

    fun updateData(items: List<OutboundOrderEntity>) = submitList(items.toList())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(outboundRow(parent)) { pos ->
            if (pos != RecyclerView.NO_POSITION) onClick(getItem(pos))
        }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val order = getItem(position)
        holder.title.text = holder.itemView.context.getString(R.string.code_outbound_order_title, order.orderCode, outboundOrderStatus(order.status))
        val creator = order.createdBy.ifBlank { "Chưa ghi nhận" }
        holder.detail.text = holder.itemView.context.resources.getQuantityString(
            R.plurals.code_outbound_order_detail,
            order.convertedQuantity,
            order.dealerName,
            order.productName,
            order.convertedQuantity,
            order.createdDate,
            creator
        )
    }

    class Holder(row: LinearLayout, onTap: (Int) -> Unit) : RecyclerView.ViewHolder(row) {
        val title: TextView = row.getChildAt(0) as TextView
        val detail: TextView = row.getChildAt(1) as TextView

        init {
            row.setOnClickListener { onTap(bindingAdapterPosition) }
        }
    }

    private companion object {
        val DIFF_CALLBACK = object : DiffUtil.ItemCallback<OutboundOrderEntity>() {
            override fun areItemsTheSame(oldItem: OutboundOrderEntity, newItem: OutboundOrderEntity) =
                oldItem.orderCode == newItem.orderCode

            override fun areContentsTheSame(oldItem: OutboundOrderEntity, newItem: OutboundOrderEntity) =
                oldItem == newItem
        }
    }
}

internal fun outboundOrderStatus(status: String) = when (status) {
    "DRAFT" -> "Nháp / Chờ duyệt"
    "RESERVED" -> "Đã giữ chỗ"
    "PACKING" -> "Đang soạn hàng"
    "COMPLETED" -> "Đã xuất bàn giao"
    "CANCELLED" -> "Đã hủy"
    else -> status
}

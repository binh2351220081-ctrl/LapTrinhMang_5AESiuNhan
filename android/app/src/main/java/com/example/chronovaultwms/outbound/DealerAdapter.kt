package com.example.chronovaultwms.outbound

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.chronovaultwms.R
import com.example.chronovaultwms.core.database.DealerEntity

class DealerAdapter(
    initialDealers: List<DealerEntity>,
    private val onClick: (DealerEntity) -> Unit
) : ListAdapter<DealerEntity, DealerAdapter.Holder>(DIFF_CALLBACK) {
    init {
        submitList(initialDealers.toList())
    }

    fun updateData(items: List<DealerEntity>) = submitList(items.toList())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(outboundRow(parent)) { pos ->
            if (pos != RecyclerView.NO_POSITION) onClick(getItem(pos))
        }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val dealer = getItem(position)
        holder.title.text = dealer.name
        val rep = dealer.representative.ifBlank { "Chưa cập nhật" }
        holder.detail.text = holder.itemView.context.getString(
            R.string.code_dealer_detail,
            dealer.dealerId,
            outboundUnitStatus(dealer.status),
            dealer.address,
            rep,
            dealer.phone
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
        val DIFF_CALLBACK = object : DiffUtil.ItemCallback<DealerEntity>() {
            override fun areItemsTheSame(oldItem: DealerEntity, newItem: DealerEntity) =
                oldItem.dealerId == newItem.dealerId

            override fun areContentsTheSame(oldItem: DealerEntity, newItem: DealerEntity) =
                oldItem == newItem
        }
    }
}

internal fun outboundUnitStatus(status: String) = when (status) { "ACTIVE" -> "Đang nhận hàng"; "LOCKED" -> "Tạm khóa"; "SUSPENDED" -> "Ngừng tiếp nhận"; else -> status }

internal fun outboundRow(parent: ViewGroup): LinearLayout {
    val context = parent.context
    fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(10).toFloat(); setStroke(dp(1), Color.rgb(220, 226, 232)) }
        addView(TextView(context).apply { textSize = 15f; setTextColor(Color.rgb(19, 36, 52)); setTypeface(typeface, Typeface.BOLD) })
        addView(TextView(context).apply { textSize = 12f; setTextColor(Color.rgb(75, 89, 101)); setPadding(0, dp(7), 0, 0); setLineSpacing(dp(3).toFloat(), 1f) })
        isClickable = true
        isFocusable = true
    }
}

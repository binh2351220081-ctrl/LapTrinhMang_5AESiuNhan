package com.example.chronovaultwms.inventory

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.chronovaultwms.R

class StockCardFragment : Fragment(R.layout.fragment_inventory_stock_card) {

    private val viewModel: InventoryViewModel by viewModels()
    private lateinit var adapter: StockCardAdapter

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val rv = view.findViewById<RecyclerView>(R.id.recyclerViewStockCard)
        val tvEmpty = view.findViewById<TextView>(R.id.tvStockCardEmpty)

        adapter = StockCardAdapter()
        rv.layoutManager = LinearLayoutManager(requireContext())
        rv.adapter = adapter

        fun refreshCombined() {
            val rows = mutableListOf<CardEntry>()
            viewModel.movements.value.orEmpty().forEach { m ->
                rows += CardEntry(
                    title = "${m.movementType} • ${m.referenceCode}",
                    time = m.timestamp,
                    subtitle = "SKU: ${m.productCode} • Biến động: ${m.changeQuantity} • Tồn sau: ${m.balanceAfter}",
                    details = "Serial: ${m.serialNumber} (${m.fromLocation} → ${m.toLocation})",
                    footer = "Người thao tác: ${m.actorName}"
                )
            }
            viewModel.auditLogs.value.orEmpty().forEach { log ->
                rows += CardEntry(
                    title = log.action,
                    time = log.timestamp,
                    subtitle = "${log.actorName} (${log.role})",
                    details = log.details,
                    footer = log.ipAddress
                )
            }
            adapter.submit(rows)
            tvEmpty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        }

        viewModel.movements.observe(viewLifecycleOwner) { refreshCombined() }
        viewModel.auditLogs.observe(viewLifecycleOwner) { refreshCombined() }

        viewModel.loadStockCardData()
    }

    private data class CardEntry(
        val title: String,
        val time: String,
        val subtitle: String,
        val details: String,
        val footer: String
    )

    private class StockCardAdapter : RecyclerView.Adapter<StockCardAdapter.VH>() {
        private var items: List<CardEntry> = emptyList()

        fun submit(list: List<CardEntry>) {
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
            val e = items[position]
            holder.tvAction.text = e.title
            holder.tvTimestamp.text = e.time
            holder.tvActor.text = e.subtitle
            holder.tvDetails.text = e.details
            holder.tvTerminal.text = e.footer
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


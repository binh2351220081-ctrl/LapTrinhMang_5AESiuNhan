package com.example.chronovaultwms.product

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.chronovaultwms.R
import com.example.chronovaultwms.core.database.ProductEntity
import com.example.chronovaultwms.databinding.ItemProductBinding
import java.text.DecimalFormat

class ProductAdapter(
    private var products: List<ProductEntity>,
    private val onItemClick: (ProductEntity) -> Unit
) : RecyclerView.Adapter<ProductAdapter.ProductViewHolder>() {

    private val currencyFormatter = DecimalFormat("#,###")

    inner class ProductViewHolder(private val binding: ItemProductBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(product: ProductEntity) {
            val ctx = binding.root.context
            binding.tvBrand.text = product.brand.uppercase()
            binding.tvProductName.text = product.name
            binding.tvProductCode.text = ctx.getString(R.string.code_product_sku, product.productCode)
            binding.tvSpecs.text = ctx.getString(R.string.code_product_specs, product.caseDiameter, product.movementType, product.waterResistance)
            binding.tvWholesalePrice.text = ctx.getString(R.string.code_product_price, currencyFormatter.format(product.wholesalePrice))
            binding.tvStockBadge.text = ctx.resources.getQuantityString(R.plurals.code_product_stock_badge, product.stockQuantity, product.stockQuantity)

            binding.root.setOnClickListener {
                onItemClick(product)
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ProductViewHolder {
        val binding = ItemProductBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ProductViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ProductViewHolder, position: Int) {
        holder.bind(products[position])
    }

    override fun getItemCount(): Int = products.size

    fun updateList(newList: List<ProductEntity>) {
        val oldSize = products.size
        products = newList
        if (oldSize > 0) notifyItemRangeRemoved(0, oldSize)
        if (products.isNotEmpty()) notifyItemRangeInserted(0, products.size)
    }
}


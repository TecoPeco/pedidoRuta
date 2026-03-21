package com.tecopeco.pedidoruta.features.orders.list

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.tecopeco.pedidoruta.R
import com.tecopeco.pedidoruta.data.db.OrderEntity
import com.tecopeco.pedidoruta.data.db.OrderStatus
import com.tecopeco.pedidoruta.databinding.ItemOrderRowBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class OrdersAdapter(
    private val onClick: (OrderEntity) -> Unit
) : ListAdapter<OrderEntity, OrdersAdapter.VH>(DIFF) {

    enum class QuickFilter { ALL, DRAFTS, SENT }

    private var full: List<OrderEntity> = emptyList()
    private val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    private val dfDay = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())

    // Colores (badge)
    private val COLOR_SENT = 0xFF2E7D32.toInt()   // verde
    private val COLOR_DRAFT = 0xFFFFA000.toInt()  // ámbar
    private val COLOR_CLOSED = 0xFF616161.toInt() // gris

    private var quickFilter: QuickFilter = QuickFilter.ALL
    private var lastQuery: String = ""

    class VH(val b: ItemOrderRowBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemOrderRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    private fun isSent(status: OrderStatus): Boolean =
        status == OrderStatus.SENT ||
                status == OrderStatus.SENT_WAREHOUSE ||
                status == OrderStatus.SENT_OFFICE ||
                status == OrderStatus.SENT_CLIENT_TEXT ||
                status == OrderStatus.SENT_CLIENT_PDF

    fun setQuickFilter(f: QuickFilter) {
        quickFilter = f
        // reaplica inmediatamente con la última búsqueda
        applyFilters()
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)

        val (iconRes, badgeColor) = when {
            item.status == OrderStatus.DRAFT -> Pair(R.drawable.ic_draft_24, COLOR_DRAFT)
            isSent(item.status) -> Pair(R.drawable.ic_sent_24, COLOR_SENT)
            item.status == OrderStatus.CLOSED -> Pair(R.drawable.ic_closed_24, COLOR_CLOSED)
            else -> Pair(R.drawable.ic_closed_24, COLOR_CLOSED)
        }

        // ✅ Icono
        holder.b.imgStatus.setImageResource(iconRes)
        holder.b.imgStatus.setColorFilter(Color.WHITE)

        // ✅ Badge circular detrás
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(badgeColor)
        }
        holder.b.imgStatus.background = bg

        val pad = (holder.itemView.resources.displayMetrics.density * 6).toInt()
        holder.b.imgStatus.setPadding(pad, pad, pad, pad)

        holder.b.txtOrderNo.text = item.orderNo
        holder.b.txtClient.text = item.clientName

        val updated = if (item.updatedAt > 0) df.format(Date(item.updatedAt)) else "-"
        val created = if (item.createdAt > 0) df.format(Date(item.createdAt)) else "-"
        holder.b.txtMeta.text = "Ruta: ${item.routeName} · Creado: $created · Actualizado: $updated"

        holder.b.root.setOnClickListener { onClick(item) }
    }

    fun submitFullList(list: List<OrderEntity>) {
        full = list
        // cuando llega lista nueva, mantenemos filtros actuales
        applyFilters()
    }

    fun filter(query: String) {
        lastQuery = query
        applyFilters()
    }

    private fun applyFilters() {
        val q = lastQuery.trim().lowercase(Locale.getDefault())

        val filtered = full.filter { o ->
            // 1) filtro rápido por estado
            val passStatus = when (quickFilter) {
                QuickFilter.ALL -> true
                QuickFilter.DRAFTS -> (o.status == OrderStatus.DRAFT)
                QuickFilter.SENT -> isSent(o.status)
            }
            if (!passStatus) return@filter false

            // 2) filtro texto (si está vacío, solo aplica estado)
            if (q.isBlank()) return@filter true

            val orderNo = o.orderNo.lowercase(Locale.getDefault())
            val client = o.clientName.lowercase(Locale.getDefault())
            val route = o.routeName.lowercase(Locale.getDefault())
            val status = o.status.toString().lowercase(Locale.getDefault())
            val dayCreated = if (o.createdAt > 0) dfDay.format(Date(o.createdAt)) else ""
            val dayUpdated = if (o.updatedAt > 0) dfDay.format(Date(o.updatedAt)) else ""

            orderNo.contains(q) ||
                    client.contains(q) ||
                    route.contains(q) ||
                    status.contains(q) ||
                    dayCreated.contains(q) ||
                    dayUpdated.contains(q)
        }

        submitList(filtered)
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<OrderEntity>() {
            override fun areItemsTheSame(old: OrderEntity, new: OrderEntity) = old.orderNo == new.orderNo
            override fun areContentsTheSame(old: OrderEntity, new: OrderEntity) = old == new
        }
    }
}

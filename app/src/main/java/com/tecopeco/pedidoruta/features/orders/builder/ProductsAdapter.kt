package com.tecopeco.pedidoruta.features.orders.builder

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.tecopeco.pedidoruta.R
import com.tecopeco.pedidoruta.databinding.RowProductBinding
import java.util.Locale

data class ProductRow(
    val ref: String,
    val name: String,
    var qty: Int = 0,
    val isFreeLine: Boolean = false,

    // --- NUEVO (opcionales) ---
    val unitType: String? = null,      // "UD" | "KG"
    val pvpCents: Int? = null,         // PVP general
    val priceUnitCents: Int? = null,   // precio por unidad
    val priceKgCents: Int? = null,     // precio por kilo
    val weightKg: Double? = null,      // peso
    val unitsPerBox: Int? = null,      // uds/caja
    val notes: String? = null          // observaciones
)

class ProductsAdapter(
    private val items: MutableList<ProductRow>,
    private val onQtyChanged: () -> Unit
) : RecyclerView.Adapter<ProductsAdapter.VH>() {

    inner class VH(val b: RowProductBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = RowProductBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val b = holder.b

        b.txtRef.text = item.ref
        b.txtName.text = item.name
        b.txtQty.text = item.qty.toString()

        // ✅ Texto extra (si el layout tiene txtMeta)
        val txtMeta: TextView? = b.root.findViewById(R.id.txtMeta)
        txtMeta?.let { metaView ->
            val meta = buildMeta(item)
            if (meta.isNullOrBlank()) {
                metaView.visibility = View.GONE
            } else {
                metaView.visibility = View.VISIBLE
                metaView.text = meta
            }
        }

        // Regla: nunca negativo
        b.btnMinus.isEnabled = item.qty > 0

        b.btnPlus.setOnClickListener {
            item.qty += 1
            notifyItemChanged(position)
            onQtyChanged()
        }

        b.btnMinus.setOnClickListener {
            if (item.qty > 0) {
                item.qty -= 1
                notifyItemChanged(position)
                onQtyChanged()
            }
        }
    }

    private fun buildMeta(p: ProductRow): String? {
        // Si es línea libre, normalmente no mostramos meta
        if (p.isFreeLine) return null

        val parts = ArrayList<String>(6)

        p.pvpCents?.let { parts.add("PVP ${centsToEuro(it)}") }

        // Preferimos mostrar según tipo
        val unit = p.unitType?.trim()?.uppercase(Locale.getDefault())
        when (unit) {
            "KG" -> {
                p.priceKgCents?.let { parts.add("${centsToEuro(it)}/kg") }
                p.weightKg?.let { parts.add("Peso ${formatKg(it)}") }
            }
            "UD" -> {
                p.priceUnitCents?.let { parts.add("${centsToEuro(it)}/ud") }
                p.unitsPerBox?.let { if (it > 0) parts.add("Caja $it") }
            }
            else -> {
                // Si no viene unitType, mostramos lo que haya
                p.priceUnitCents?.let { parts.add("${centsToEuro(it)}/ud") }
                p.priceKgCents?.let { parts.add("${centsToEuro(it)}/kg") }
                p.unitsPerBox?.let { if (it > 0) parts.add("Caja $it") }
                p.weightKg?.let { parts.add("Peso ${formatKg(it)}") }
            }
        }

        // Nota corta si existe
        val note = p.notes?.trim().orEmpty()
        if (note.isNotBlank()) parts.add(note)

        return if (parts.isEmpty()) null else parts.joinToString(" · ")
    }

    private fun centsToEuro(cents: Int): String {
        val v = cents / 100.0
        return String.format(Locale("es", "ES"), "%.2f €", v)
    }

    private fun formatKg(kg: Double): String {
        return String.format(Locale("es", "ES"), "%.2f kg", kg)
    }

    fun selectedLines(): List<ProductRow> = items.filter { it.qty > 0 }
}

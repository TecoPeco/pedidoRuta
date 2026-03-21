package com.tecopeco.pedidoruta.features.orders.builder

import android.app.AlertDialog
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.tecopeco.pedidoruta.R
import com.tecopeco.pedidoruta.data.db.HabitualProductRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HabitualSuggestAdapter(
    private val onAddClick: (HabitualProductRow, Int) -> Unit
) : RecyclerView.Adapter<HabitualSuggestAdapter.VH>() {

    private val data = mutableListOf<HabitualProductRow>()
    private val df = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())

    fun submit(list: List<HabitualProductRow>) {
        data.clear()
        data.addAll(list)
        notifyDataSetChanged()
    }

    fun clear() {
        data.clear()
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_habitual_suggest, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(data[position])
    }

    override fun getItemCount(): Int = data.size

    inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val txtRef: TextView = itemView.findViewById(R.id.txtRef)
        private val txtName: TextView = itemView.findViewById(R.id.txtName)
        private val txtMeta: TextView = itemView.findViewById(R.id.txtMeta)
        private val btnAdd: View = itemView.findViewById(R.id.btnAdd)

        fun bind(row: HabitualProductRow) {
            txtRef.text = row.ref
            txtName.text = row.name

            val last = if (row.lastAt > 0L) df.format(Date(row.lastAt)) else "—"
            txtMeta.text = "Veces: ${row.times} · Último: $last"

            btnAdd.setOnClickListener { showQtyPopup(row) }
        }

        private fun showQtyPopup(row: HabitualProductRow) {
            val ctx = itemView.context

            val edtQty = EditText(ctx).apply {
                hint = "Unidades"
                inputType = InputType.TYPE_CLASS_NUMBER
                setText("1")
                setSelection(text.length)
            }

            AlertDialog.Builder(ctx)
                .setTitle("Añadir unidades")
                .setMessage("${row.ref}  ${row.name}")
                .setView(edtQty)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Añadir") { _, _ ->
                    val qty = edtQty.text?.toString()?.trim()?.toIntOrNull() ?: 0
                    if (qty <= 0) {
                        Toast.makeText(ctx, "Cantidad inválida", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    onAddClick(row, qty)
                }
                .show()
        }
    }
}

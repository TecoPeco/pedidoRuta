package com.tecopeco.pedidoruta.features.catalog

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.tecopeco.pedidoruta.R
import com.tecopeco.pedidoruta.data.db.DbProvider
import com.tecopeco.pedidoruta.data.db.entities.ProductEntity
import com.tecopeco.pedidoruta.databinding.ActivityCatalogBinding
import com.tecopeco.pedidoruta.features.orders.builder.ProductRow
import com.tecopeco.pedidoruta.features.orders.builder.ProductsAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class CatalogActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCatalogBinding

    private val all = mutableListOf<ProductRow>()
    private val shown = mutableListOf<ProductRow>()
    private lateinit var adapter: ProductsAdapter

    private val initialQtyByCode = mutableMapOf<String, Int>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCatalogBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // ✅ Back propio (cancelar)
        binding.btnBack.setOnClickListener {
            setResult(Activity.RESULT_CANCELED)
            finish()
        }

        val bottomBar = findViewById<android.view.View>(R.id.bottomBar)
        ViewCompat.setOnApplyWindowInsetsListener(bottomBar) { v, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            v.updatePadding(bottom = nav.bottom)
            insets
        }

        intent.getStringArrayListExtra(EXTRA_INITIAL_LINES)?.forEach { raw ->
            val parts = raw.split("|")
            val code = parts.getOrNull(0)?.trim().orEmpty()
            val q = parts.getOrNull(2)?.trim()?.toIntOrNull() ?: 0
            if (code.isNotEmpty() && q > 0) initialQtyByCode[code] = q
        }

        adapter = ProductsAdapter(shown) { updateSub() }
        binding.rvProducts.layoutManager = LinearLayoutManager(this)
        binding.rvProducts.adapter = adapter

        binding.edtSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun afterTextChanged(s: Editable?) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyFilter(s?.toString().orEmpty())
            }
        })

        binding.btnClear.setOnClickListener { binding.edtSearch.setText("") }
        binding.btnBackToOrder.setOnClickListener { returnToOrder() }

        attachPopupOnLongPress()
        loadFromDb()
    }

    private fun loadFromDb() {
        lifecycleScope.launch {
            try {
                val rows: List<ProductEntity> = withContext(Dispatchers.IO) {
                    DbProvider.get(applicationContext).productsDao().getAll()
                }

                all.clear()
                all.addAll(rows.map {
                    ProductRow(
                        ref = it.code,
                        name = it.description,
                        qty = initialQtyByCode[it.code] ?: 0
                    )
                })

                applyFilter(binding.edtSearch.text?.toString().orEmpty())
            } catch (e: Exception) {
                Toast.makeText(
                    this@CatalogActivity,
                    "Error cargando catálogo: ${e.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun applyFilter(queryRaw: String) {
        val q = queryRaw.trim().lowercase(Locale.getDefault())

        val filtered = if (q.isEmpty()) all else all.filter { r ->
            r.ref.lowercase(Locale.getDefault()).contains(q) ||
                    r.name.lowercase(Locale.getDefault()).contains(q)
        }

        shown.clear()
        shown.addAll(filtered)
        adapter.notifyDataSetChanged()
        updateSub()
    }

    private fun updateSub() {
        binding.txtSub.text =
            "${shown.size} productos · seleccionados: ${all.count { it.qty > 0 }}"
    }

    private fun attachPopupOnLongPress() {
        binding.rvProducts.addOnChildAttachStateChangeListener(
            object : androidx.recyclerview.widget.RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: android.view.View) {
                    view.setOnLongClickListener {
                        val pos = binding.rvProducts.getChildAdapterPosition(view)
                        if (pos != androidx.recyclerview.widget.RecyclerView.NO_POSITION) {
                            showQtyDialog(shown[pos])
                        }
                        true
                    }
                }
                override fun onChildViewDetachedFromWindow(view: android.view.View) {}
            }
        )
    }

    private fun showQtyDialog(item: ProductRow) {
        val input = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(item.qty.toString())
        }

        AlertDialog.Builder(this)
            .setTitle(item.ref)
            .setMessage(item.name)
            .setView(input)
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Quitar") { _, _ -> setQty(item.ref, 0) }
            .setPositiveButton("Guardar") { _, _ ->
                val v = input.text?.toString()?.trim()?.toIntOrNull() ?: 0
                setQty(item.ref, v.coerceAtLeast(0))
            }
            .show()
    }

    private fun setQty(code: String, q: Int) {
        all.find { it.ref == code }?.qty = q
        shown.find { it.ref == code }?.let {
            it.qty = q
            adapter.notifyDataSetChanged()
        }
        updateSub()
    }

    private fun returnToOrder() {
        val selected = all.filter { it.qty > 0 }
            .map { "${it.ref}|${it.name}|${it.qty}" }

        val result = Intent()
        result.putStringArrayListExtra(EXTRA_SELECTED_LINES, ArrayList(selected))
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    companion object {
        const val EXTRA_SELECTED_LINES = "extra_selected_lines"
        const val EXTRA_INITIAL_LINES = "extra_initial_lines"
    }
}
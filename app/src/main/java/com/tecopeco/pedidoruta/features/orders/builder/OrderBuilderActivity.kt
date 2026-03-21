// OrderBuilderActivity.kt
package com.tecopeco.pedidoruta.features.orders.builder

import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.GestureDetectorCompat
import androidx.core.view.GravityCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar
import com.tecopeco.pedidoruta.R
import com.tecopeco.pedidoruta.data.db.DbProvider
import com.tecopeco.pedidoruta.data.db.HabitualProductRow
import com.tecopeco.pedidoruta.data.db.OrderEntity
import com.tecopeco.pedidoruta.data.db.OrderLineEntity
import com.tecopeco.pedidoruta.data.db.OrderStatus
import com.tecopeco.pedidoruta.data.db.entities.ProductEntity
import com.tecopeco.pedidoruta.databinding.ActivityOrderBuilderBinding
import com.tecopeco.pedidoruta.features.catalog.CatalogActivity
import com.tecopeco.pedidoruta.features.orders.finalize.OrderFinalizeActivity
import com.tecopeco.pedidoruta.ui.applyEdgeToEdgePadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.roundToInt

class OrderBuilderActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOrderBuilderBinding

    private val items: MutableList<ProductRow> = mutableListOf()
    private lateinit var adapter: ProductsAdapter

    private lateinit var orderNo: String
    private lateinit var clientName: String
    private lateinit var routeName: String
    private lateinit var commercialIni: String

    private var autosaveJob: Job? = null

    // Undo delete
    private var lastDeleted: ProductRow? = null
    private var lastDeletedPos: Int = -1

    // Habituales (drawer)
    private lateinit var habitualAdapter: HabitualSuggestAdapter
    private var habitualJob: Job? = null

    // Estimación total
    private var estimateJob: Job? = null
    private val productsDao by lazy { DbProvider.get(applicationContext).productsDao() }
    private var catalogCache: Map<String, ProductEntity> = emptyMap()

    private val dao by lazy { DbProvider.get(applicationContext).ordersDao() }

    private val openCatalog =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            if (res.resultCode != RESULT_OK) return@registerForActivityResult
            val data = res.data ?: return@registerForActivityResult
            val lines = data.getStringArrayListExtra(CatalogActivity.EXTRA_SELECTED_LINES) ?: arrayListOf()

            // NO borrar lo existente: añadir/sumar al borrador actual
            mergeCatalogLines(lines)

            adapter.notifyDataSetChanged()
            updateTotalsAndEstimate()
            scheduleAutosave()
            scheduleHabitualRefresh()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityOrderBuilderBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.rootOrder.applyEdgeToEdgePadding()

        // -------------------------
        // Toolbar (Atrás dentro app)
        // -------------------------
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowHomeEnabled(true)
        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        // ✅ Forzar estilo de botones (evita texto negro en otros móviles/modos)
        applyPrimaryButtonStyle(binding.btnOpenCatalog)
        applyPrimaryButtonStyle(binding.btnAddFreeLine)
        applyPrimaryButtonStyle(binding.btnClearOrder)
        applyPrimaryButtonStyle(binding.btnFinalize)

        adapter = ProductsAdapter(items) {
            updateTotalsAndEstimate()
            scheduleAutosave()
            scheduleHabitualRefresh()
        }

        binding.listProducts.layoutManager = LinearLayoutManager(this)
        binding.listProducts.adapter = adapter
        attachSwipeToDelete(binding.listProducts)

        // Long-press para editar unidades a mano
        attachLongPressQtyEditor(binding.listProducts)

        // Habituales (drawer)
        habitualAdapter = HabitualSuggestAdapter { row, qty -> onHabitualAdd(row, qty) }
        binding.listHabitual.layoutManager = LinearLayoutManager(this)
        binding.listHabitual.adapter = habitualAdapter

        // Botón lateral para abrir drawer
        binding.btnHabituales.setOnClickListener {
            binding.drawerLayout.openDrawer(GravityCompat.END)
        }

        // Autosave cuando cambian observaciones
        binding.edtObsOrder.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun afterTextChanged(s: Editable?) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                scheduleAutosave()
            }
        })

        binding.btnOpenCatalog.setOnClickListener {
            openCatalog.launch(Intent(this, CatalogActivity::class.java))
        }

        binding.btnAddFreeLine.setOnClickListener { showFreeLineDialog() }
        binding.btnClearOrder.setOnClickListener { confirmClearOrder() }

        // ✅ NUEVO FLUJO:
        // DRAFT -> Finalizar -> popup -> guardar como ENVIADO (auto) -> saltar a pantalla SENT
        binding.btnFinalize.setOnClickListener {
            val lines = buildSelectedLines()
            if (lines.isEmpty()) {
                AlertDialog.Builder(this)
                    .setTitle("Pedido vacío")
                    .setMessage("Añade al menos un producto.")
                    .setPositiveButton("OK", null)
                    .show()
                return@setOnClickListener
            }

            AlertDialog.Builder(this)
                .setTitle("Finalizar pedido")
                .setMessage("Vas a finalizar el pedido y quedará marcado como ENVIADO.\n¿Continuar?")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Finalizar") { _, _ ->
                    lifecycleScope.launch {
                        // 1) asegurar borrador guardado
                        saveDraftNow()

                        // 2) ir a OrderFinalize en modo auto-finalize (marcar SENT y navegar a detalle SENT)
                        val i = Intent(this@OrderBuilderActivity, OrderFinalizeActivity::class.java).apply {
                            putExtra(OrderFinalizeActivity.EXTRA_ORDER_NO, orderNo)
                            putExtra(OrderFinalizeActivity.EXTRA_CLIENT_NAME, clientName)
                            putExtra(OrderFinalizeActivity.EXTRA_ROUTE_NAME, routeName)
                            putExtra(OrderFinalizeActivity.EXTRA_COMMERCIAL_INI, commercialIni)
                            putStringArrayListExtra(OrderFinalizeActivity.EXTRA_LINES, ArrayList(lines))
                            putExtra(
                                OrderFinalizeActivity.EXTRA_OBS_INIT,
                                binding.edtObsOrder.text?.toString().orEmpty()
                            )
                            putExtra(OrderFinalizeActivity.EXTRA_AUTO_FINALIZE, true)
                        }
                        startActivity(i)

                        // Para que al volver no se quede en "editar"
                        finish()
                    }
                }
                .show()
        }

        // ----------------------------
        // MODOS DE ENTRADA
        // ----------------------------
        val editOrderNo = intent.getStringExtra(EXTRA_EDIT_ORDER_NO)
        val duplicateFrom = intent.getStringExtra(EXTRA_DUPLICATE_FROM_ORDER_NO)

        when {
            !editOrderNo.isNullOrBlank() -> {
                lifecycleScope.launch { loadOrderIntoBuilder(orderNoToLoad = editOrderNo) }
            }

            !duplicateFrom.isNullOrBlank() -> {
                lifecycleScope.launch { duplicateFromSent(sourceOrderNo = duplicateFrom) }
            }

            else -> {
                orderNo = intent.getStringExtra(EXTRA_ORDER_NO) ?: "PR-???-????"
                clientName = intent.getStringExtra(EXTRA_CLIENT_NAME) ?: "Cliente"
                routeName = intent.getStringExtra(EXTRA_ROUTE_NAME) ?: "Ruta"
                commercialIni = intent.getStringExtra(EXTRA_COMMERCIAL_INI) ?: "INI"

                paintHeader()
                updateTotalsAndEstimate()

                lifecycleScope.launch { loadDraftIfExists(orderNo) }
                scheduleHabitualRefresh()
            }
        }
    }

    private fun applyPrimaryButtonStyle(btn: Button) {
        val bg = ContextCompat.getColor(this, R.color.brand_blue)
        val fg = ContextCompat.getColor(this, R.color.white)
        btn.backgroundTintList = ColorStateList.valueOf(bg)
        btn.setTextColor(fg)
        btn.isAllCaps = false
    }

    override fun onStop() {
        super.onStop()
        lifecycleScope.launch { saveDraftNow() }
    }

    // ✅ Atrás “inteligente”: si el drawer está abierto, lo cierra. Si no, sale.
    override fun onBackPressed() {
        if (binding.drawerLayout.isDrawerOpen(GravityCompat.END)) {
            binding.drawerLayout.closeDrawer(GravityCompat.END)
            return
        }
        finish()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                onBackPressedDispatcher.onBackPressed()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun paintHeader() {
        binding.txtHeader.text = "Pedido $orderNo"
        binding.txtClient.text = "Cliente: $clientName"
        binding.txtRoute.text = "Ruta: $routeName"
        binding.txtCommercial.text = "Comercial: $commercialIni"

        // Opcional: título arriba también
        supportActionBar?.title = "Pedido $orderNo"
    }

    // ----------------------------
    // Totales + Estimación
    // ----------------------------
    private fun updateTotalsAndEstimate() {
        updateTotals()
        scheduleEstimateTotal()
    }

    private fun scheduleEstimateTotal() {
        estimateJob?.cancel()
        estimateJob = lifecycleScope.launch {
            delay(250)
            refreshEstimatedTotal()
        }
    }

    private suspend fun refreshEstimatedTotal() {
        val tv = runCatching { binding.txtEstimatedTotal }.getOrNull() ?: return

        try {
            val codes = items
                .map { it.ref.trim() }
                .filter { it.isNotBlank() && !it.equals("LIBRE", true) }
                .distinct()

            catalogCache = if (codes.isEmpty()) emptyMap() else withContext(Dispatchers.IO) {
                productsDao.byCodes(codes).associateBy { it.code.trim() }
            }

            var totalCents = 0
            var missing = 0

            items.forEach { row ->
                if (row.qty <= 0) return@forEach
                if (row.ref.equals("LIBRE", true) || row.isFreeLine) {
                    missing++
                    return@forEach
                }

                val p = catalogCache[row.ref.trim()]
                val unit = computeUnitPriceCents(p)
                if (unit != null && unit > 0) totalCents += unit * row.qty else missing++
            }

            tv.text = when {
                totalCents > 0 && missing > 0 -> "Total estimado: ${euros(totalCents)} €  (⚠ $missing sin precio)"
                totalCents > 0 -> "Total estimado: ${euros(totalCents)} €"
                missing > 0 -> "Total estimado: —  (⚠ $missing sin precio)"
                else -> "Total estimado: —"
            }
        } catch (_: Exception) {
            tv.text = "Total estimado: —"
        }
    }

    private fun computeUnitPriceCents(p: ProductEntity?): Int? {
        if (p == null) return null
        p.priceUnitCents?.let { if (it > 0) return it }
        p.pvpCents?.let { if (it > 0) return it }

        val kgCents = p.priceKgCents
        val weight = p.weightKg
        if (kgCents != null && kgCents > 0 && weight != null && weight > 0.0) {
            return (kgCents * weight).roundToInt()
        }
        return null
    }

    private fun euros(cents: Int): String {
        val df = DecimalFormat("0.00", DecimalFormatSymbols(Locale("es", "ES")))
        return df.format(cents / 100.0)
    }

    // ----------------------------
    // Merge catálogo
    // ----------------------------
    private fun mergeCatalogLines(selected: List<String>) {
        val index = HashMap<String, Int>(items.size)
        items.forEachIndexed { i, row ->
            index["${row.ref}|${row.name}".lowercase()] = i
        }

        selected.forEach { raw ->
            val p = raw.split("|")
            val ref = p.getOrNull(0)?.trim().orEmpty()
            val name = p.getOrNull(1)?.trim().orEmpty()
            val qty = p.getOrNull(2)?.trim()?.toIntOrNull() ?: 0
            if (ref.isBlank() || qty <= 0) return@forEach

            val key = "$ref|$name".lowercase()
            val existingPos = index[key]

            if (existingPos == null) {
                items.add(ProductRow(ref, name, qty))
                index[key] = items.lastIndex
            } else {
                val cur = items[existingPos]
                items[existingPos] = cur.copy(qty = (cur.qty + qty).coerceIn(0, 99999))
            }
        }
    }

    // ----------------------------
    // Long press qty editor
    // ----------------------------
    private fun attachLongPressQtyEditor(rv: RecyclerView) {
        val detector = GestureDetectorCompat(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onLongPress(e: MotionEvent) {
                val child = rv.findChildViewUnder(e.x, e.y) ?: return
                val pos = rv.getChildAdapterPosition(child)
                if (pos == RecyclerView.NO_POSITION) return
                if (pos !in items.indices) return
                showManualQtyDialog(pos)
            }

            // ✅ debe devolver true para que el detector “arranque” bien
            override fun onDown(e: MotionEvent): Boolean = true
        })

        rv.addOnItemTouchListener(object : RecyclerView.OnItemTouchListener {
            override fun onInterceptTouchEvent(recyclerView: RecyclerView, e: MotionEvent): Boolean {
                detector.onTouchEvent(e)
                return false
            }

            override fun onTouchEvent(recyclerView: RecyclerView, e: MotionEvent) {
                detector.onTouchEvent(e)
            }

            override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {}
        })
    }

    private fun showManualQtyDialog(pos: Int) {
        val row = items.getOrNull(pos) ?: return

        val edtQty = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(row.qty.toString())
            setSelection(text?.length ?: 0)
            hint = "Unidades"
        }

        AlertDialog.Builder(this)
            .setTitle("${row.ref}  ${row.name}")
            .setMessage("Introduce unidades")
            .setView(edtQty)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Aceptar") { _, _ ->
                val v = edtQty.text?.toString()?.trim()?.toIntOrNull()
                if (v == null) {
                    Toast.makeText(this, "Cantidad no válida", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                val newQty = v.coerceIn(0, 99999)
                items[pos] = row.copy(qty = newQty)
                adapter.notifyItemChanged(pos)

                updateTotalsAndEstimate()
                scheduleAutosave()
                scheduleHabitualRefresh()
            }
            .show()
    }

    // ----------------------------
    // Load/Edit/Duplicate
    // ----------------------------
    private suspend fun loadOrderIntoBuilder(orderNoToLoad: String) {
        try {
            val order = withContext(Dispatchers.IO) { dao.getOrder(orderNoToLoad) }
            if (order == null) {
                Toast.makeText(this, "No se encontró el pedido", Toast.LENGTH_LONG).show()
                finish()
                return
            }

            if (order.status != OrderStatus.DRAFT) {
                Toast.makeText(this, "Este pedido ya fue enviado. No se puede editar.", Toast.LENGTH_LONG).show()
                finish()
                return
            }

            orderNo = order.orderNo
            clientName = order.clientName
            routeName = order.routeName
            commercialIni = order.commercialIni

            paintHeader()

            val lines = withContext(Dispatchers.IO) { dao.linesFor(orderNoToLoad) }
            binding.edtObsOrder.setText(order.observations)

            items.clear()
            lines.forEach { l ->
                items.add(ProductRow(ref = l.ref, name = l.name, qty = l.qty, isFreeLine = l.isFreeLine))
            }

            adapter.notifyDataSetChanged()
            updateTotalsAndEstimate()
            scheduleHabitualRefresh()
        } catch (_: Exception) {
            Toast.makeText(this, "Error cargando borrador", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private suspend fun duplicateFromSent(sourceOrderNo: String) {
        try {
            val srcOrder = withContext(Dispatchers.IO) { dao.getOrder(sourceOrderNo) }
            if (srcOrder == null) {
                Toast.makeText(this, "No se encontró el pedido a duplicar", Toast.LENGTH_LONG).show()
                finish()
                return
            }

            if (srcOrder.status != OrderStatus.SENT) {
                Toast.makeText(this, "Solo se pueden duplicar pedidos ENVIADOS", Toast.LENGTH_LONG).show()
                finish()
                return
            }

            val srcLines = withContext(Dispatchers.IO) { dao.linesFor(sourceOrderNo) }

            orderNo = generateNewOrderNoFrom(sourceOrderNo)
            clientName = srcOrder.clientName
            routeName = srcOrder.routeName
            commercialIni = srcOrder.commercialIni

            paintHeader()
            binding.edtObsOrder.setText("")

            items.clear()
            srcLines.forEach { l ->
                items.add(ProductRow(ref = l.ref, name = l.name, qty = l.qty, isFreeLine = l.isFreeLine))
            }

            adapter.notifyDataSetChanged()
            updateTotalsAndEstimate()

            saveDraftNow()
            scheduleHabitualRefresh()

            Toast.makeText(this, "Duplicado creado como borrador", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, "Error duplicando pedido", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun generateNewOrderNoFrom(sourceOrderNo: String): String {
        val now = System.currentTimeMillis()
        val base = sourceOrderNo.take(12).ifBlank { "PR" }
        return "$base-D$now"
    }

    private suspend fun loadDraftIfExists(orderNoToLoad: String) {
        try {
            val order = withContext(Dispatchers.IO) { dao.getOrder(orderNoToLoad) } ?: return
            if (order.status != OrderStatus.DRAFT) return

            val lines = withContext(Dispatchers.IO) { dao.linesFor(orderNoToLoad) }

            binding.edtObsOrder.setText(order.observations)

            items.clear()
            lines.forEach { l ->
                items.add(ProductRow(ref = l.ref, name = l.name, qty = l.qty, isFreeLine = l.isFreeLine))
            }

            adapter.notifyDataSetChanged()
            updateTotalsAndEstimate()
            scheduleHabitualRefresh()
        } catch (_: Exception) {
            // silencioso
        }
    }

    // ----------------------------
    // Autosave + Habituales
    // ----------------------------
    private fun scheduleAutosave() {
        autosaveJob?.cancel()
        autosaveJob = lifecycleScope.launch {
            delay(450)
            saveDraftNow()
        }
    }

    private fun scheduleHabitualRefresh() {
        habitualJob?.cancel()
        habitualJob = lifecycleScope.launch {
            delay(300)
            refreshHabitualPanel()
        }
    }

    private suspend fun refreshHabitualPanel() {
        try {
            val now = System.currentTimeMillis()
            val sinceMs = now - (120L * 24 * 60 * 60 * 1000)

            val excludeRefs = items
                .map { it.ref.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .ifEmpty { listOf("__NONE__") }

            val list = withContext(Dispatchers.IO) {
                dao.habitualProductsForClient(
                    clientName = clientName,
                    sinceMs = sinceMs,
                    excludeRefs = excludeRefs,
                    minTimes = 2,
                    limit = 25
                )
            }

            if (list.isEmpty()) {
                binding.txtHabitualEmpty.visibility = View.VISIBLE
                habitualAdapter.clear()

                binding.btnHabituales.visibility = View.GONE
                binding.txtHabitualesBadge.visibility = View.GONE

                if (binding.drawerLayout.isDrawerOpen(GravityCompat.END)) {
                    binding.drawerLayout.closeDrawer(GravityCompat.END)
                }
            } else {
                binding.txtHabitualEmpty.visibility = View.GONE
                habitualAdapter.submit(list)

                binding.btnHabituales.visibility = View.VISIBLE
                binding.txtHabitualesBadge.visibility = View.VISIBLE

                val n = list.size.coerceAtMost(99)
                binding.txtHabitualesBadge.text = if (list.size > 99) "99" else n.toString()
            }
        } catch (_: Exception) {
            // silencioso
        }
    }

    private fun onHabitualAdd(row: HabitualProductRow, qty: Int) {
        val ref = row.ref.trim()
        val name = row.name.trim()
        if (ref.isBlank()) return

        val addQty = qty.coerceIn(1, 99999)

        val idx = items.indexOfFirst { it.ref.equals(ref, true) && it.name.equals(name, true) }
        if (idx >= 0) {
            val cur = items[idx]
            items[idx] = cur.copy(qty = (cur.qty + addQty).coerceIn(0, 99999))
            adapter.notifyItemChanged(idx)
        } else {
            items.add(ProductRow(ref = ref, name = name, qty = addQty))
            adapter.notifyItemInserted(items.size - 1)
        }

        updateTotalsAndEstimate()
        scheduleAutosave()
        scheduleHabitualRefresh()

        Snackbar.make(binding.rootOrder, "Añadido: $ref (+$addQty)", Snackbar.LENGTH_SHORT).show()
    }

    private suspend fun saveDraftNow() {
        try {
            val now = System.currentTimeMillis()
            val obs = binding.edtObsOrder.text?.toString().orEmpty()

            val existing = withContext(Dispatchers.IO) { dao.getOrder(orderNo) }
            val createdAtFixed = existing?.createdAt ?: now

            val order = OrderEntity(
                orderNo = orderNo,
                createdAt = createdAtFixed,
                updatedAt = now,
                clientName = clientName,
                routeName = routeName,
                commercialIni = commercialIni,
                status = OrderStatus.DRAFT,
                observations = obs,
                msgPlain = existing?.msgPlain ?: "",
                msgWhatsapp = existing?.msgWhatsapp ?: ""
            )

            val lineEntities = items
                .filter { it.qty > 0 }
                .map { row ->
                    OrderLineEntity(
                        orderNo = orderNo,
                        ref = row.ref,
                        name = row.name,
                        qty = row.qty,
                        isFreeLine = row.isFreeLine || row.ref.equals("LIBRE", true)
                    )
                }

            withContext(Dispatchers.IO) { dao.saveOrderWithLines(order, lineEntities) }
        } catch (_: Exception) {
            // silencioso
        }
    }

    // ----------------------------
    // UI actions
    // ----------------------------
    private fun confirmClearOrder() {
        if (items.isEmpty()) return

        AlertDialog.Builder(this)
            .setTitle("Vaciar pedido")
            .setMessage("Se eliminarán todas las líneas del pedido. ¿Continuar?")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Vaciar") { _, _ ->
                items.clear()
                adapter.notifyDataSetChanged()
                updateTotalsAndEstimate()
                scheduleAutosave()
                scheduleHabitualRefresh()
            }
            .show()
    }

    private fun attachSwipeToDelete(rv: RecyclerView) {
        val bgPaint = Paint().apply { isAntiAlias = true }
        val textPaint = Paint().apply {
            isAntiAlias = true
            textSize = 42f
            color = 0xFFFFFFFF.toInt()
        }

        val deleteIcon: Drawable? = ContextCompat.getDrawable(this, R.drawable.ic_delete_24)

        val helper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            0,
            ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val pos = viewHolder.adapterPosition
                if (pos !in 0 until items.size) return

                lastDeleted = items[pos]
                lastDeletedPos = pos

                items.removeAt(pos)
                adapter.notifyItemRemoved(pos)
                updateTotalsAndEstimate()
                scheduleAutosave()
                scheduleHabitualRefresh()

                Snackbar.make(binding.rootOrder, "Línea eliminada", Snackbar.LENGTH_LONG)
                    .setAction("Deshacer") {
                        val row = lastDeleted ?: return@setAction
                        val insertPos = if (lastDeletedPos in 0..items.size) lastDeletedPos else items.size
                        items.add(insertPos, row)
                        adapter.notifyItemInserted(insertPos)
                        updateTotalsAndEstimate()
                        scheduleAutosave()
                        scheduleHabitualRefresh()
                    }
                    .show()
            }

            override fun onChildDraw(
                c: Canvas,
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                dX: Float,
                dY: Float,
                actionState: Int,
                isCurrentlyActive: Boolean
            ) {
                if (actionState != ItemTouchHelper.ACTION_STATE_SWIPE) {
                    super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
                    return
                }

                val itemView = viewHolder.itemView
                val height = itemView.bottom - itemView.top
                val width = itemView.right - itemView.left

                bgPaint.color = 0xFFD32F2F.toInt()

                if (dX > 0) {
                    val left = itemView.left.toFloat()
                    val right = itemView.left + dX
                    c.drawRect(left, itemView.top.toFloat(), right, itemView.bottom.toFloat(), bgPaint)

                    val margin = (height * 0.25f).toInt()
                    val iconSize = height - 2 * margin
                    val iconLeft = itemView.left + margin
                    val iconTop = itemView.top + margin
                    val iconRight = iconLeft + iconSize
                    val iconBottom = iconTop + iconSize

                    deleteIcon?.setBounds(iconLeft, iconTop, iconRight, iconBottom)
                    deleteIcon?.draw(c)

                    val label = "Eliminar"
                    val textX = (iconRight + margin).toFloat()
                    val textY = itemView.top + height / 2f + (textPaint.textSize / 3f)
                    c.drawText(label, textX, textY, textPaint)

                } else if (dX < 0) {
                    val right = itemView.right.toFloat()
                    val left = itemView.right + dX
                    c.drawRect(left, itemView.top.toFloat(), right, itemView.bottom.toFloat(), bgPaint)

                    val margin = (height * 0.25f).toInt()
                    val iconSize = height - 2 * margin
                    val iconRight = itemView.right - margin
                    val iconLeft = iconRight - iconSize
                    val iconTop = itemView.top + margin
                    val iconBottom = iconTop + iconSize

                    deleteIcon?.setBounds(iconLeft, iconTop, iconRight, iconBottom)
                    deleteIcon?.draw(c)

                    val label = "Eliminar"
                    val textWidth = textPaint.measureText(label)
                    val textX = (iconLeft - margin - textWidth)
                    val textY = itemView.top + height / 2f + (textPaint.textSize / 3f)
                    c.drawText(label, textX, textY, textPaint)
                }

                val maxDx = (width * 0.65f)
                val clampedDx = dX.coerceIn(-maxDx, maxDx)

                super.onChildDraw(c, recyclerView, viewHolder, clampedDx, dY, actionState, isCurrentlyActive)
            }
        })

        helper.attachToRecyclerView(rv)
    }

    private fun showFreeLineDialog() {
        val edtName = EditText(this).apply { hint = "Texto (ej: Producto fuera de catálogo)" }
        val edtQty = EditText(this).apply {
            hint = "Cantidad"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
            addView(edtName)
            addView(edtQty)
        }

        AlertDialog.Builder(this)
            .setTitle("Línea libre")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Añadir") { _, _ ->
                val name = edtName.text?.toString()?.trim().orEmpty()
                val qty = edtQty.text?.toString()?.trim()?.toIntOrNull() ?: 0
                if (name.isNotEmpty() && qty > 0) {
                    items.add(ProductRow("LIBRE", name, qty, isFreeLine = true))
                    adapter.notifyItemInserted(items.size - 1)
                    updateTotalsAndEstimate()
                    scheduleAutosave()
                    scheduleHabitualRefresh()
                } else {
                    Toast.makeText(this, "Completa texto y cantidad", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun buildSelectedLines(): List<String> =
        items.filter { it.qty > 0 }.map {
            val isFree = if (it.isFreeLine || it.ref.equals("LIBRE", true)) "1" else "0"
            "${it.ref}|${it.name}|${it.qty}|$isFree"
        }

    private fun updateTotals() {
        val distinct = items.count { it.qty > 0 }
        val totalUds = items.sumOf { it.qty }
        binding.txtTotals.text = "$distinct productos / $totalUds uds"
    }

    companion object {
        const val EXTRA_ORDER_NO = "extra_order_no"
        const val EXTRA_CLIENT_NAME = "extra_client_name"
        const val EXTRA_ROUTE_NAME = "extra_route_name"
        const val EXTRA_COMMERCIAL_INI = "extra_commercial_ini"

        const val EXTRA_EDIT_ORDER_NO = "extra_edit_order_no"
        const val EXTRA_DUPLICATE_FROM_ORDER_NO = "extra_duplicate_from_order_no"
    }
}
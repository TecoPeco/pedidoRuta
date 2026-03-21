package com.tecopeco.pedidoruta.features.orders.list

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.Log
import android.view.MenuItem
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.tecopeco.pedidoruta.data.db.DbProvider
import com.tecopeco.pedidoruta.data.db.OrderEntity
import com.tecopeco.pedidoruta.data.db.OrderStatus
import com.tecopeco.pedidoruta.databinding.ActivityOrdersListBinding
import com.tecopeco.pedidoruta.features.orders.builder.OrderBuilderActivity
import com.tecopeco.pedidoruta.features.orders.detail.OrderDetailActivity
import com.tecopeco.pedidoruta.ui.applyEdgeToEdgePadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class OrdersListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOrdersListBinding
    private val db by lazy { DbProvider.get(applicationContext) }
    private val dao by lazy { db.ordersDao() }
    private val clientsDao by lazy { db.clientsDao() } // ✅ para resolver nombre desde código

    private val vm: OrdersListViewModel by viewModels { OrdersListVmFactory(dao) }
    private val adapter = OrdersAdapter { order -> onOrderClick(order) }

    private val COLOR_DELETE = 0xFFD32F2F.toInt()
    private val COLOR_DUP = 0xFF2E7D32.toInt()

    private enum class QuickFilter { ALL, DRAFTS, SENT }
    private var currentQuickFilter: QuickFilter = QuickFilter.ALL
    private var currentQuery: String = ""

    private val clientNameCache = HashMap<String, String>(512)

    private val dataObserver = object : RecyclerView.AdapterDataObserver() {
        override fun onChanged() = updateEmptyState()
        override fun onItemRangeInserted(positionStart: Int, itemCount: Int) = updateEmptyState()
        override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) = updateEmptyState()
        override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) = updateEmptyState()
        override fun onItemRangeChanged(positionStart: Int, itemCount: Int) = updateEmptyState()
        override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) = updateEmptyState()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityOrdersListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applyEdgeToEdgePadding()

        // ✅ Toolbar estándar (coherente con el resto de pantallas)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowHomeEnabled(true)
        supportActionBar?.title = "Histórico de pedidos"
        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        binding.recyclerOrders.layoutManager = LinearLayoutManager(this)
        binding.recyclerOrders.adapter = adapter

        adapter.registerAdapterDataObserver(dataObserver)
        updateEmptyState()

        setupSearch()
        setupQuickFilter()
        setupSwipes()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.orders.collect { list ->

                    val displayList = withContext(Dispatchers.IO) {
                        resolveClientNames(list)
                    }

                    val first = displayList.firstOrNull()
                    Log.d(
                        "ORDERS_LIST",
                        "orders=${displayList.size} firstOrderNo=${first?.orderNo} firstClient='${first?.clientName}'"
                    )

                    adapter.submitFullList(displayList)
                    applyCombinedFilters()
                    updateEmptyState()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { adapter.unregisterAdapterDataObserver(dataObserver) }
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

    private fun updateEmptyState() {
        val has = adapter.itemCount > 0
        binding.txtEmpty.visibility = if (has) View.GONE else View.VISIBLE
        binding.recyclerOrders.visibility = if (has) View.VISIBLE else View.GONE
    }

    private suspend fun resolveClientNames(list: List<OrderEntity>): List<OrderEntity> {
        if (list.isEmpty()) return list

        return list.map { o ->
            val raw = o.clientName.trim()
            if (!looksLikeClientCode(raw)) return@map o

            val cached = clientNameCache[raw]
            if (!cached.isNullOrBlank()) {
                return@map o.copy(clientName = cached)
            }

            val name = runCatching { clientsDao.nameByIid(raw) }
                .getOrNull()
                .orEmpty()
                .trim()

            if (name.isNotBlank()) {
                clientNameCache[raw] = name
                o.copy(clientName = name)
            } else o
        }
    }

    private fun looksLikeClientCode(s: String): Boolean {
        if (s.isBlank()) return false
        if (!s.all { it.isDigit() }) return false
        return s.length in 3..12
    }

    private fun setupSearch() {
        binding.search.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                currentQuery = query.orEmpty()
                applyCombinedFilters()
                return true
            }

            override fun onQueryTextChange(newText: String?): Boolean {
                currentQuery = newText.orEmpty()
                applyCombinedFilters()
                return true
            }
        })
    }

    private fun setupQuickFilter() {
        binding.rgQuickFilter.setOnCheckedChangeListener { _, checkedId ->
            currentQuickFilter = when (checkedId) {
                binding.rbDrafts.id -> QuickFilter.DRAFTS
                binding.rbSent.id -> QuickFilter.SENT
                else -> QuickFilter.ALL
            }
            applyCombinedFilters()
        }
        currentQuickFilter = QuickFilter.ALL
    }

    private fun applyCombinedFilters() {
        when (currentQuickFilter) {
            QuickFilter.ALL -> adapter.setQuickFilter(OrdersAdapter.QuickFilter.ALL)
            QuickFilter.DRAFTS -> adapter.setQuickFilter(OrdersAdapter.QuickFilter.DRAFTS)
            QuickFilter.SENT -> adapter.setQuickFilter(OrdersAdapter.QuickFilter.SENT)
        }
        adapter.filter(currentQuery)
        updateEmptyState()
    }

    private fun isSent(status: OrderStatus): Boolean =
        status == OrderStatus.SENT ||
                status == OrderStatus.SENT_WAREHOUSE ||
                status == OrderStatus.SENT_OFFICE ||
                status == OrderStatus.SENT_CLIENT_TEXT ||
                status == OrderStatus.SENT_CLIENT_PDF

    private fun setupSwipes() {
        val bgPaint = Paint().apply { isAntiAlias = true }
        val textPaint = Paint().apply {
            isAntiAlias = true
            textSize = 42f
            color = 0xFFFFFFFF.toInt()
        }

        val deleteIcon: Drawable? = ContextCompat.getDrawable(this, android.R.drawable.ic_menu_delete)
        val dupIcon: Drawable? = ContextCompat.getDrawable(this, android.R.drawable.ic_menu_add)

        val helper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            0,
            ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
        ) {
            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder) = false

            override fun getSwipeDirs(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
                val pos = vh.adapterPosition
                if (pos == RecyclerView.NO_POSITION) return 0
                val item = adapter.currentList.getOrNull(pos) ?: return 0

                return when {
                    item.status == OrderStatus.DRAFT -> ItemTouchHelper.LEFT
                    isSent(item.status) -> ItemTouchHelper.RIGHT
                    else -> 0
                }
            }

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
                val pos = vh.adapterPosition
                if (pos == RecyclerView.NO_POSITION) return
                val item = adapter.currentList.getOrNull(pos) ?: run {
                    adapter.notifyItemChanged(pos); return
                }

                if (direction == ItemTouchHelper.LEFT && item.status == OrderStatus.DRAFT) {
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) { dao.deleteOrderWithLines(item.orderNo) }
                    }
                    return
                }

                if (direction == ItemTouchHelper.RIGHT && isSent(item.status)) {
                    adapter.notifyItemChanged(pos)
                    startActivity(Intent(this@OrdersListActivity, OrderBuilderActivity::class.java).apply {
                        putExtra(OrderBuilderActivity.EXTRA_DUPLICATE_FROM_ORDER_NO, item.orderNo)
                    })
                    return
                }

                adapter.notifyItemChanged(pos)
            }

            override fun onChildDraw(
                c: Canvas, rv: RecyclerView, vh: RecyclerView.ViewHolder,
                dX: Float, dY: Float, actionState: Int, isCurrentlyActive: Boolean
            ) {
                if (actionState != ItemTouchHelper.ACTION_STATE_SWIPE) {
                    super.onChildDraw(c, rv, vh, dX, dY, actionState, isCurrentlyActive)
                    return
                }

                val pos = vh.adapterPosition
                val item: OrderEntity? =
                    if (pos != RecyclerView.NO_POSITION) adapter.currentList.getOrNull(pos) else null

                val itemView = vh.itemView
                val height = itemView.bottom - itemView.top
                val width = itemView.right - itemView.left

                val isRight = dX > 0
                val isLeft = dX < 0

                val (label, icon, color) = when {
                    isRight && item != null && isSent(item.status) -> Triple("DUPLICAR", dupIcon, COLOR_DUP)
                    isLeft && item?.status == OrderStatus.DRAFT -> Triple("ELIMINAR", deleteIcon, COLOR_DELETE)
                    else -> Triple("", null, 0x00000000)
                }

                if (label.isNotBlank()) {
                    bgPaint.color = color

                    if (isRight) {
                        c.drawRect(
                            itemView.left.toFloat(),
                            itemView.top.toFloat(),
                            itemView.left + dX,
                            itemView.bottom.toFloat(),
                            bgPaint
                        )

                        val margin = (height * 0.25f).toInt()
                        val iconSize = height - 2 * margin
                        val iconLeft = itemView.left + margin
                        val iconTop = itemView.top + margin

                        icon?.setBounds(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)
                        icon?.draw(c)

                        val textX = (iconLeft + iconSize + margin).toFloat()
                        val textY = itemView.top + height / 2f + (textPaint.textSize / 3f)
                        c.drawText(label, textX, textY, textPaint)
                    }

                    if (isLeft) {
                        c.drawRect(
                            itemView.right + dX,
                            itemView.top.toFloat(),
                            itemView.right.toFloat(),
                            itemView.bottom.toFloat(),
                            bgPaint
                        )

                        val margin = (height * 0.25f).toInt()
                        val iconSize = height - 2 * margin
                        val iconRight = itemView.right - margin
                        val iconLeft = iconRight - iconSize
                        val iconTop = itemView.top + margin

                        icon?.setBounds(iconLeft, iconTop, iconRight, iconTop + iconSize)
                        icon?.draw(c)

                        val textWidth = textPaint.measureText(label)
                        val textX = (iconLeft - margin - textWidth)
                        val textY = itemView.top + height / 2f + (textPaint.textSize / 3f)
                        c.drawText(label, textX, textY, textPaint)
                    }
                }

                val maxDx = (width * 0.65f)
                super.onChildDraw(c, rv, vh, dX.coerceIn(-maxDx, maxDx), dY, actionState, isCurrentlyActive)
            }
        })

        helper.attachToRecyclerView(binding.recyclerOrders)
    }

    private fun onOrderClick(order: OrderEntity) {
        if (order.status == OrderStatus.DRAFT) {
            startActivity(Intent(this, OrderBuilderActivity::class.java).apply {
                putExtra(OrderBuilderActivity.EXTRA_EDIT_ORDER_NO, order.orderNo)
            })
            return
        }

        if (isSent(order.status)) {
            startActivity(Intent(this, OrderDetailActivity::class.java).apply {
                putExtra(OrderDetailActivity.EXTRA_ORDER_NO, order.orderNo)
            })
        }
    }
}
package com.tecopeco.pedidoruta.features.orders.selectclient

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.widget.ArrayAdapter
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.tecopeco.pedidoruta.data.db.DbProvider
import com.tecopeco.pedidoruta.data.db.entities.ClientEntity
import com.tecopeco.pedidoruta.data.services.OrderNumberService
import com.tecopeco.pedidoruta.databinding.ActivitySelectClientBinding
import com.tecopeco.pedidoruta.databinding.BottomsheetNewClientBinding
import com.tecopeco.pedidoruta.features.orders.builder.OrderBuilderActivity
import com.tecopeco.pedidoruta.features.settings.SettingsActivity
import com.tecopeco.pedidoruta.security.SessionManager
import com.tecopeco.pedidoruta.ui.applyEdgeToEdgePadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class SelectClientActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySelectClientBinding
    private lateinit var clientsAdapter: ArrayAdapter<String>

    private var currentQuery: String = ""
    private var currentRoute: String = "Todas"

    private var filtered: List<ClientEntity> = emptyList()

    private val db by lazy { DbProvider.get(this) }
    private val clientsDao by lazy { db.clientsDao() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        binding = ActivitySelectClientBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.root.applyEdgeToEdgePadding()

        // ✅ Toolbar unificada con flecha estándar
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        // Adapter lista clientes (arranca vacío)
        clientsAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf())
        binding.listClients.adapter = clientsAdapter

        // Click cliente -> abrir OrderBuilder
        binding.listClients.setOnItemClickListener { _, _, position, _ ->
            val client = filtered.getOrNull(position) ?: return@setOnItemClickListener

            val commercialIni = SessionManager(this).getCommercialIni()
                ?.trim()
                .takeUnless { it.isNullOrBlank() }
                ?: run {
                    showMissingIniDialog()
                    return@setOnItemClickListener
                }

            val orderNo = OrderNumberService(this).nextOrderNo(commercialIni)

            val i = Intent(this, OrderBuilderActivity::class.java).apply {
                putExtra(OrderBuilderActivity.EXTRA_ORDER_NO, orderNo)
                putExtra(OrderBuilderActivity.EXTRA_CLIENT_NAME, client.name)
                putExtra(OrderBuilderActivity.EXTRA_ROUTE_NAME, client.route)
                putExtra(OrderBuilderActivity.EXTRA_COMMERCIAL_INI, commercialIni)
            }
            startActivity(i)
        }

        // Buscador (tiempo real)
        binding.edtSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun afterTextChanged(s: Editable?) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuery = s?.toString().orEmpty()
                refreshClients()
            }
        })

        // Cliente no en lista
        binding.btnNewClient.setOnClickListener { showNewClientBottomSheet() }

        // Carga inicial: rutas + lista
        loadRoutesAndInit()
    }

    private fun loadRoutesAndInit() {
        lifecycleScope.launch {
            val routes = withContext(Dispatchers.IO) {
                val r = clientsDao.getDistinctRoutes()
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                listOf("Todas") + r
            }

            val routeAdapter = ArrayAdapter(
                this@SelectClientActivity,
                android.R.layout.simple_spinner_dropdown_item,
                routes
            )
            binding.spnRoute.adapter = routeAdapter
            binding.spnRoute.setSelection(0)

            binding.spnRoute.onItemSelectedListener =
                object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: android.widget.AdapterView<*>?,
                        view: android.view.View?,
                        position: Int,
                        id: Long
                    ) {
                        currentRoute = routes[position]
                        refreshClients()
                    }

                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                }

            refreshClients()
        }
    }

    private fun refreshClients() {
        val q = currentQuery.trim().uppercase(Locale.getDefault())

        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) {
                if (q.isEmpty() && currentRoute == "Todas") {
                    clientsDao.getAll()
                } else {
                    clientsDao.search(q = q, route = currentRoute)
                }
            }

            filtered = list
            clientsAdapter.clear()
            clientsAdapter.addAll(filtered.map { "${it.name}  ·  ${it.route}" })
            clientsAdapter.notifyDataSetChanged()
        }
    }

    private fun showNewClientBottomSheet() {
        val dialog = BottomSheetDialog(this)
        val sheetBinding = BottomsheetNewClientBinding.inflate(LayoutInflater.from(this))
        dialog.setContentView(sheetBinding.root)

        // Rutas: las que haya en spinner (incluye "Todas")
        val routes = (0 until binding.spnRoute.count).map {
            binding.spnRoute.getItemAtPosition(it).toString()
        }
        val routeAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, routes)
        sheetBinding.spnClientRoute.adapter = routeAdapter
        sheetBinding.spnClientRoute.setSelection(0)

        sheetBinding.btnContinue.setOnClickListener {
            val name = sheetBinding.edtClientName.text?.toString()?.trim().orEmpty()
            if (name.isEmpty()) {
                sheetBinding.edtClientName.error = "Obligatorio"
                return@setOnClickListener
            }

            val selectedRoute = routes[sheetBinding.spnClientRoute.selectedItemPosition]
            val routeName = if (selectedRoute == "Todas") "SIN RUTA" else selectedRoute

            val commercialIni = SessionManager(this).getCommercialIni()
                ?.trim()
                .takeUnless { it.isNullOrBlank() }
                ?: run {
                    dialog.dismiss()
                    showMissingIniDialog()
                    return@setOnClickListener
                }

            val orderNo = OrderNumberService(this).nextOrderNo(commercialIni)

            val i = Intent(this, OrderBuilderActivity::class.java).apply {
                putExtra(OrderBuilderActivity.EXTRA_ORDER_NO, orderNo)
                putExtra(
                    OrderBuilderActivity.EXTRA_CLIENT_NAME,
                    name.uppercase(Locale.getDefault())
                )
                putExtra(
                    OrderBuilderActivity.EXTRA_ROUTE_NAME,
                    routeName.uppercase(Locale.getDefault())
                )
                putExtra(OrderBuilderActivity.EXTRA_COMMERCIAL_INI, commercialIni)
            }

            dialog.dismiss()
            startActivity(i)
        }

        dialog.show()
    }

    private fun showMissingIniDialog() {
        AlertDialog.Builder(this)
            .setTitle("Falta el INI del comercial")
            .setMessage("Ve a Ajustes y configura las iniciales para poder crear pedidos.")
            .setPositiveButton("Ir a Ajustes") { _, _ ->
                startActivity(Intent(this, SettingsActivity::class.java))
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
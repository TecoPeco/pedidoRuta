package com.tecopeco.pedidoruta.features.home

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.tecopeco.pedidoruta.data.db.DbProvider
import com.tecopeco.pedidoruta.data.db.OrderStatus
import com.tecopeco.pedidoruta.data.repositories.OrdersRepository
import com.tecopeco.pedidoruta.data.repositories.RangeStats
import com.tecopeco.pedidoruta.databinding.ActivityHomeBinding
import com.tecopeco.pedidoruta.features.orders.list.OrdersListActivity
import com.tecopeco.pedidoruta.features.orders.selectclient.SelectClientActivity
import com.tecopeco.pedidoruta.features.settings.SettingsActivity
import com.tecopeco.pedidoruta.security.LicenseManager
import com.tecopeco.pedidoruta.security.SessionManager
import com.tecopeco.pedidoruta.ui.applyEdgeToEdgePadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

class HomeActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHomeBinding
    private var licenseBlocked = false

    private var commercialIni: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Si está bloqueada no seguimos
        if (!enforceLicenseOrBlock()) return

        binding = ActivityHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applyEdgeToEdgePadding()

        binding.btnNewOrder.setOnClickListener {
            if (!enforceLicenseOrBlock()) return@setOnClickListener
            startActivity(Intent(this, SelectClientActivity::class.java))
        }

        binding.btnOrders.setOnClickListener {
            if (!enforceLicenseOrBlock()) return@setOnClickListener
            startActivity(Intent(this, OrdersListActivity::class.java))
        }

        binding.btnSummary.setOnClickListener {
            if (!enforceLicenseOrBlock()) return@setOnClickListener
            showSummaryDialog()
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()

        // 1) Intentar refrescar hora online SIN UI (si falla, seguimos)
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { LicenseManager(this@HomeActivity).refreshTrustedTimeOnline() }
        }

        // 2) Volver a validar licencia (ya con hora más fresca si hubo internet)
        if (!enforceLicenseOrBlock()) return

        commercialIni = SessionManager(this).getCommercialIni()?.trim().takeUnless { it.isNullOrBlank() }
        refreshDraftBadge()

        // 3) Pintar info de licencia en pantalla
        refreshLicenseInfo()
    }

    private fun refreshLicenseInfo() {
        lifecycleScope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                    LicenseManager(this@HomeActivity).getRemainingStatus(requireFreshTimeIfExpiredGrace = false)
                }

                val msg = buildString {
                    append("Licencia: caduca ").append(info.expUtcText())

                    info.daysLeft?.let { d ->
                        append(" · quedan ").append(d).append(" días")
                    }

                    info.ordersLeft?.let { left ->
                        append(" · pedidos ").append(left)
                        info.maxOrders?.let { max ->
                            append(" (").append(info.usedOrders).append("/").append(max).append(")")
                        }
                    }
                }

                binding.txtLicenseInfo.text = msg
            } catch (_: Exception) {
                // Si no hay licencia o no hay hora fiable aún, no molestamos
                binding.txtLicenseInfo.text = ""
            }
        }
    }

    private fun enforceLicenseOrBlock(): Boolean {
        if (licenseBlocked) return false

        return try {
            LicenseManager(this).enforceLicensedOrThrow()
            true
        } catch (e: LicenseManager.LicenseException) {
            licenseBlocked = true

            AlertDialog.Builder(this)
                .setTitle("Acceso bloqueado")
                .setMessage(
                    (e.message ?: "Licencia no válida") +
                            "\n\nSi eres SUPER: entra en Ajustes (pulsación larga en el estado) y revalida hora o importa un .prlic."
                )
                .setCancelable(false)
                .setPositiveButton("Ajustes") { _, _ ->
                    startActivity(Intent(this, SettingsActivity::class.java))
                    licenseBlocked = false
                }
                .setNegativeButton("Salir") { _, _ ->
                    finishAffinity()
                }
                .show()

            false
        }
    }

    private fun refreshDraftBadge() {
        lifecycleScope.launch {
            try {
                val countDraft = withContext(Dispatchers.IO) {
                    val db = DbProvider.get(applicationContext)
                    db.ordersDao().lastOrders().count { it.status == OrderStatus.DRAFT }
                }
                val base = "Pedidos (histórico)"
                binding.btnOrders.text = if (countDraft > 0) "$base · Borradores: $countDraft" else base
            } catch (_: Exception) {
                // silencioso
            }
        }
    }

    private fun showSummaryDialog() {
        lifecycleScope.launch {
            val ini = commercialIni?.trim().takeUnless { it.isNullOrBlank() }
            if (ini == null) {
                AlertDialog.Builder(this@HomeActivity)
                    .setTitle("Resumen")
                    .setMessage("Falta el INI del comercial.\nVe a Ajustes y pulsa en el estado para configurarlo.")
                    .setPositiveButton("Ir a Ajustes") { _, _ ->
                        startActivity(Intent(this@HomeActivity, SettingsActivity::class.java))
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
                return@launch
            }

            val loading = AlertDialog.Builder(this@HomeActivity)
                .setTitle("Resumen")
                .setMessage("Calculando…")
                .setCancelable(false)
                .create()

            loading.show()

            try {
                val stats = withContext(Dispatchers.IO) {
                    val dao = DbProvider.get(applicationContext).ordersDao()
                    val repo = OrdersRepository(dao)
                    val d = repo.statsDay(ini)
                    val w = repo.statsWeek(ini)
                    val m = repo.statsMonth(ini)
                    val y = repo.statsYear(ini)
                    arrayOf(d, w, m, y)
                }

                loading.dismiss()

                val msg = buildString {
                    append("Comercial: ").append(ini).append("\n\n")

                    append("HOY\n").append(formatStats(stats[0] as RangeStats)).append("\n\n")
                    append("SEMANA\n").append(formatStats(stats[1] as RangeStats)).append("\n\n")
                    append("MES\n").append(formatStats(stats[2] as RangeStats)).append("\n\n")
                    append("AÑO\n").append(formatStats(stats[3] as RangeStats)).append("\n\n")

                    append("Importes orientativos: calculados con PVP del catálogo y los pedidos guardados. ")
                    append("No equivalen a facturación real servida/facturada.")
                }

                AlertDialog.Builder(this@HomeActivity)
                    .setTitle("Resumen de importes")
                    .setMessage(msg)
                    .setPositiveButton("OK", null)
                    .show()

            } catch (_: Exception) {
                loading.dismiss()
                AlertDialog.Builder(this@HomeActivity)
                    .setTitle("Resumen")
                    .setMessage("Error calculando el resumen.")
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    private fun formatStats(s: RangeStats): String {
        return buildString {
            append("Total estimado: ").append(euros(s.cents)).append(" €\n")
            append("Pedidos enviados: ").append(s.orders).append("\n")
            if (s.unpricedLines > 0) append("⚠️ Líneas sin precio: ").append(s.unpricedLines)
            else append("Líneas sin precio: 0")
        }
    }

    private fun euros(cents: Long): String {
        val df = DecimalFormat("0.00", DecimalFormatSymbols(Locale("es", "ES")))
        return df.format(cents / 100.0)
    }
}
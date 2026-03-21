package com.tecopeco.pedidoruta.features.orders.finalize

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.Html
import android.text.TextWatcher
import android.util.Log
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.tecopeco.pedidoruta.data.db.DbProvider
import com.tecopeco.pedidoruta.data.db.OrderEntity
import com.tecopeco.pedidoruta.data.db.OrderLineEntity
import com.tecopeco.pedidoruta.data.db.OrderStatus
import com.tecopeco.pedidoruta.data.db.entities.ProductEntity
import com.tecopeco.pedidoruta.databinding.ActivityOrderFinalizeBinding
import com.tecopeco.pedidoruta.features.orders.detail.OrderDetailActivity
import com.tecopeco.pedidoruta.features.settings.SettingsActivity
import com.tecopeco.pedidoruta.security.LicenseManager
import com.tecopeco.pedidoruta.ui.applyEdgeToEdgePadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

class OrderFinalizeActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOrderFinalizeBinding

    private val warehousePhoneE164Default = "+34629050258"
    private var warehousePhoneE164: String = warehousePhoneE164Default

    private lateinit var orderNo: String
    private lateinit var client: String
    private lateinit var route: String
    private lateinit var commercialIni: String
    private lateinit var commercialName: String

    /**
     * Formato por línea:
     *  - "REF|NOMBRE|QTY"
     *  - o "REF|NOMBRE|QTY|isFreeLine" (0/1 o true/false)
     */
    private var linesRaw: ArrayList<String> = arrayListOf()

    // ✅ Cache catálogo (para no consultar DB en cada re-render)
    private var catalogCache: Map<String, ProductEntity> = emptyMap()
    private var pricingJob: Job? = null

    // ✅ Estado de cálculo (para preview)
    private data class PricePreview(
        val totalUds: Int,
        val totalCents: Int,
        val pricedLines: Int,
        val missingPriceLines: Int
    )

    @Suppress("unused")
    private var lastPreview: PricePreview = PricePreview(0, 0, 0, 0)

    private var viewOnly: Boolean = false

    // ✅ nuevo: modo “auto-finalizar” (viene del builder)
    private var autoFinalize: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        binding = ActivityOrderFinalizeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applyEdgeToEdgePadding()

        // -------------------------
        // Toolbar (Atrás dentro app)
        // -------------------------
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowHomeEnabled(true)
        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        orderNo = intent.getStringExtra(EXTRA_ORDER_NO) ?: "PR-???-????"
        client = intent.getStringExtra(EXTRA_CLIENT_NAME) ?: "CLIENTE"
        route = intent.getStringExtra(EXTRA_ROUTE_NAME) ?: "RUTA"
        commercialIni = intent.getStringExtra(EXTRA_COMMERCIAL_INI) ?: "INI"
        commercialName = intent.getStringExtra(EXTRA_COMMERCIAL_NAME) ?: commercialIni

        warehousePhoneE164 = intent.getStringExtra(EXTRA_WAREHOUSE_PHONE)
            .takeUnless { it.isNullOrBlank() } ?: warehousePhoneE164Default

        viewOnly = intent.getBooleanExtra(EXTRA_VIEW_ONLY, false)
        autoFinalize = intent.getBooleanExtra(EXTRA_AUTO_FINALIZE, false)

        // Títulos visibles
        binding.txtTitle.text = "Resumen $orderNo"
        supportActionBar?.title = "Resumen $orderNo"

        val intentLines = intent.getStringArrayListExtra(EXTRA_LINES)
        if (intentLines != null) {
            linesRaw = intentLines
            binding.edtObs.setText(intent.getStringExtra(EXTRA_OBS_INIT).orEmpty())
        } else {
            lifecycleScope.launch { loadFromDb() }
        }

        if (viewOnly) {
            binding.btnCopy.visibility = View.GONE
            binding.btnWhatsappWarehouse.visibility = View.GONE
            binding.edtObs.isEnabled = false
        }

        // ✅ Re-render al cambiar observaciones
        binding.edtObs.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun afterTextChanged(s: Editable?) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                schedulePricingAndRender()
            }
        })

        // ✅ COPY: marca como enviado + copia + navega a detalle
        binding.btnCopy.setOnClickListener {
            lifecycleScope.launch {
                if (!ensureLicensedOrShow()) return@launch
                if (!confirmIfAlreadySent()) return@launch

                val ok = saveAsSentWithLines()
                if (!ok) {
                    Toast.makeText(
                        this@OrderFinalizeActivity,
                        "Aviso: no se pudo guardar",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@launch
                }

                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("pedido", buildMsgWhatsapp()))
                Toast.makeText(this@OrderFinalizeActivity, "Copiado", Toast.LENGTH_SHORT).show()

                // ✅ Navega al detalle (y cierra esta pantalla)
                goToDetailAndFinish()
            }
        }

        // ✅ WHATSAPP: marca como enviado + abre WhatsApp + navega a detalle
        binding.btnWhatsappWarehouse.setOnClickListener {
            lifecycleScope.launch {
                if (!ensureLicensedOrShow()) return@launch
                if (!confirmIfAlreadySent()) return@launch

                val ok = saveAsSentWithLines()
                if (!ok) {
                    Toast.makeText(
                        this@OrderFinalizeActivity,
                        "Aviso: no se pudo guardar",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@launch
                }

                val started = openWhatsAppPicker(buildMsgWhatsapp())
                if (!started) return@launch

                // ✅ Importante: NO te quedas en “enviar/copiar”
                goToDetailAndFinish()
            }
        }

        schedulePricingAndRender()

        // ✅ Si vienes del builder pidiendo auto-finalizar:
        if (!viewOnly && autoFinalize) {
            lifecycleScope.launch {
                // Espera a que si venía de DB se cargue/renderice (si no, no pasa nada)
                showFinalizeConfirmAndSend()
            }
        }
    }

    private suspend fun showFinalizeConfirmAndSend() {
        if (!ensureLicensedOrShow()) return

        val okToProceed = suspendCancellableCoroutine<Boolean> { cont ->
            AlertDialog.Builder(this)
                .setTitle("Finalizar pedido")
                .setMessage("Vas a finalizar el pedido y guardarlo como ENVIADO.\n\n¿Continuar?")
                .setNegativeButton("Cancelar") { _, _ -> cont.resume(false) }
                .setPositiveButton("Finalizar") { _, _ -> cont.resume(true) }
                .setOnCancelListener { cont.resume(false) }
                .show()
        }

        if (!okToProceed) return

        // Si ya está enviado, pregunta (para no “pisar” sentAt/uso licencia sin querer)
        if (!confirmIfAlreadySent()) return

        val saved = saveAsSentWithLines()
        if (!saved) return

        goToDetailAndFinish()
    }

    private fun goToDetailAndFinish() {
        startActivity(
            Intent(this, OrderDetailActivity::class.java).apply {
                putExtra(OrderDetailActivity.EXTRA_ORDER_NO, orderNo)
            }
        )
        finish()
    }

    override fun onBackPressed() {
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

    private suspend fun ensureLicensedOrShow(): Boolean {
        return try {
            LicenseManager(this).enforceLicensedOrThrow()
            true
        } catch (e: LicenseManager.LicenseException) {
            AlertDialog.Builder(this)
                .setTitle("Acceso bloqueado")
                .setMessage(
                    (e.message ?: "Licencia no válida") +
                            "\n\nSi eres SUPER: entra en Ajustes (pulsación larga en el estado) y revalida hora o importa un .prlic."
                )
                .setPositiveButton("Ajustes") { _, _ ->
                    startActivity(Intent(this, SettingsActivity::class.java))
                }
                .setNegativeButton("Cerrar") { _, _ -> }
                .show()
            false
        }
    }

    private suspend fun loadFromDb() {
        try {
            val dao = DbProvider.get(applicationContext).ordersDao()
            val o = withContext(Dispatchers.IO) { dao.getOrder(orderNo) }
            val ls = withContext(Dispatchers.IO) { dao.linesFor(orderNo) }

            if (o != null) {
                client = o.clientName
                route = o.routeName
                commercialIni = o.commercialIni
                commercialName = o.commercialIni
                binding.edtObs.setText(o.observations.orEmpty())
            }

            linesRaw = ArrayList(ls.map { l ->
                val free = if (l.isFreeLine) "1" else "0"
                "${l.ref}|${l.name}|${l.qty}|$free"
            })

        } catch (e: Exception) {
            Log.e("OrderFinalizeActivity", "loadFromDb()", e)
        } finally {
            schedulePricingAndRender()
        }
    }

    // ✅ prepara catálogo para las refs del pedido y renderiza
    private fun schedulePricingAndRender() {
        pricingJob?.cancel()
        pricingJob = lifecycleScope.launch {
            val parsed = parseLinesBase(linesRaw)

            val codes = parsed
                .map { it.ref.trim() }
                .filter { it.isNotBlank() && !it.equals("LIBRE", true) && !it.equals("0", true) }
                .distinct()

            catalogCache = if (codes.isEmpty()) {
                emptyMap()
            } else {
                val db = DbProvider.get(applicationContext)
                val products = withContext(Dispatchers.IO) { db.productsDao().byCodes(codes) }
                products.associateBy { it.code.trim() }
            }

            lastPreview = computePreview(parsed, catalogCache)
            renderPreview()
        }
    }

    private fun parseLinesBase(raw: List<String>): List<OrderLineEntity> {
        val out = ArrayList<OrderLineEntity>(raw.size)

        raw.forEach { line ->
            val p = line.split("|")
            val ref = p.getOrNull(0).orEmpty().trim()
            val name = p.getOrNull(1).orEmpty().trim()
            val qty = p.getOrNull(2)?.trim()?.toIntOrNull() ?: 0

            val isFreeLine = run {
                val v = p.getOrNull(3)?.trim()?.lowercase()
                when (v) {
                    "1", "true", "yes", "si", "sí" -> true
                    else -> false
                }
            }

            if (qty <= 0) return@forEach
            if (name.isBlank() && ref.isBlank()) return@forEach

            out.add(
                OrderLineEntity(
                    orderNo = orderNo,
                    ref = ref.ifBlank { "LIBRE" },
                    name = name.ifBlank { ref },
                    qty = qty,
                    isFreeLine = isFreeLine
                )
            )
        }

        return out
    }

    private fun computePreview(
        lines: List<OrderLineEntity>,
        catalog: Map<String, ProductEntity>
    ): PricePreview {
        var totalUds = 0
        var totalCents = 0
        var priced = 0
        var missing = 0

        lines.forEach { l ->
            totalUds += l.qty

            if (l.isFreeLine || l.ref.equals("LIBRE", true)) {
                missing += 1
                return@forEach
            }

            val p = catalog[l.ref.trim()]
            val unit = computeUnitPriceCents(p)

            if (unit != null && unit > 0) {
                priced += 1
                totalCents += unit * l.qty
            } else {
                missing += 1
            }
        }

        return PricePreview(
            totalUds = totalUds,
            totalCents = totalCents,
            pricedLines = priced,
            missingPriceLines = missing
        )
    }

    /**
     * Prioridad:
     * 1) priceUnitCents
     * 2) pvpCents
     * 3) priceKgCents * weightKg (redondeado)
     */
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

    private fun renderPreview() {
        try {
            val html = buildMsgPlain().replace("\n", "<br>")
            binding.txtWarehouse.text = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY)
        } catch (_: Exception) {
            binding.txtWarehouse.text = buildMsgPlain()
        }
    }

    private suspend fun saveAsSentWithLines(): Boolean {
        return try {
            // ✅ Refuerzo: aunque se llame desde otro sitio, aquí también se bloquea si caducó / superó límite
            LicenseManager(this).enforceLicensedOrThrow()

            val db = DbProvider.get(applicationContext)
            val ordersDao = db.ordersDao()
            val productsDao = db.productsDao()

            val now = System.currentTimeMillis()
            val obs = binding.edtObs.text?.toString().orEmpty()

            val existing = withContext(Dispatchers.IO) { ordersDao.getOrder(orderNo) }
            val createdAtFixed = existing?.createdAt ?: now

            // ✅ Solo incrementa uso si pasa a SENT por primera vez
            val firstTimeSending = (existing?.status != OrderStatus.SENT)
            val sentAtFixed = existing?.sentAt ?: now

            val baseLines = parseLinesBase(linesRaw)

            // ✅ calcula y congela precios en líneas SENT (1 query por todos los códigos)
            val codes = baseLines
                .map { it.ref.trim() }
                .filter { it.isNotBlank() && !it.equals("LIBRE", true) }
                .distinct()

            val catalog = if (codes.isEmpty()) emptyMap() else withContext(Dispatchers.IO) {
                productsDao.byCodes(codes).associateBy { it.code.trim() }
            }

            val enrichedLines = baseLines.map { line ->
                if (line.isFreeLine || line.ref.equals("LIBRE", true)) return@map line

                val p = catalog[line.ref.trim()]
                val unitCents = computeUnitPriceCents(p)

                if (unitCents != null && unitCents > 0) {
                    line.copy(
                        unitPriceCentsUsed = unitCents,
                        lineTotalCents = unitCents * line.qty
                    )
                } else {
                    line
                }
            }

            val order = OrderEntity(
                orderNo = orderNo,
                createdAt = createdAtFixed,
                updatedAt = now,
                sentAt = if (firstTimeSending) now else sentAtFixed,

                clientName = client,
                routeName = route,
                commercialIni = commercialIni,
                status = OrderStatus.SENT,
                observations = obs,
                msgPlain = buildMsgPlain(),
                msgWhatsapp = buildMsgWhatsapp()
            )

            withContext(Dispatchers.IO) {
                ordersDao.saveOrderWithLines(order, enrichedLines)
            }

            if (firstTimeSending) {
                LicenseManager(this).incrementUsedOrdersOnSent()
            }

            true
        } catch (e: LicenseManager.LicenseException) {
            AlertDialog.Builder(this)
                .setTitle("Acceso bloqueado")
                .setMessage(
                    (e.message ?: "Licencia no válida") +
                            "\n\nSi eres SUPER: entra en Ajustes (pulsación larga en el estado) y revalida hora o importa un .prlic."
                )
                .setPositiveButton("Ajustes") { _, _ ->
                    startActivity(Intent(this, SettingsActivity::class.java))
                }
                .setNegativeButton("Cerrar", null)
                .show()
            false
        } catch (e: Exception) {
            Log.e("OrderFinalizeActivity", "saveAsSentWithLines()", e)
            Toast.makeText(this, "Error guardando pedido", Toast.LENGTH_LONG).show()
            false
        }
    }

    private suspend fun confirmIfAlreadySent(): Boolean {
        return try {
            val o = withContext(Dispatchers.IO) {
                DbProvider.get(applicationContext).ordersDao().getOrder(orderNo)
            }

            if (o?.status != OrderStatus.SENT) return true

            suspendCancellableCoroutine { cont ->
                AlertDialog.Builder(this)
                    .setTitle("Pedido ya enviado")
                    .setMessage("Este pedido ya está marcado como ENVIADO.\n¿Quieres volver a enviarlo/copiarlo?")
                    .setNegativeButton("Cancelar") { _, _ -> cont.resume(false) }
                    .setPositiveButton("Sí") { _, _ -> cont.resume(true) }
                    .setOnCancelListener { cont.resume(false) }
                    .show()
            }
        } catch (_: Exception) {
            true
        }
    }

    private fun buildMsgPlain(): String = buildMsg(commonBold = false)
    private fun buildMsgWhatsapp(): String = buildMsg(commonBold = true)

    private fun buildMsg(commonBold: Boolean): String {
        val sb = StringBuilder()
        sb.append("📦 PEDIDO $orderNo\n")
        sb.append("Cliente: $client\n")
        sb.append("Ruta: $route      Comercial: $commercialName\n\n")

        sb.append("LÍNEAS\n")

        val parsed = parseLinesBase(linesRaw)

        var totalUds = 0
        var totalCents = 0
        var priced = 0
        var missing = 0

        parsed.forEach { l ->
            totalUds += l.qty

            val ref = l.ref
            val name = l.name
            val qty = l.qty

            val unitCents =
                if (l.isFreeLine || ref.equals("LIBRE", true)) null
                else computeUnitPriceCents(catalogCache[ref.trim()])

            val priceText: String? =
                if (unitCents != null && unitCents > 0) {
                    priced += 1
                    val lineTotal = unitCents * qty
                    totalCents += lineTotal
                    "${euros(lineTotal)} €"
                } else {
                    missing += 1
                    null
                }

            val tail = buildString {
                append("$qty ud")
                if (priceText != null) {
                    append("  $priceText")
                }
            }.let { if (commonBold) "*$it*" else it }

            val refText = if (commonBold) "*$ref*" else ref

            sb.append("$refText  $name → $tail\n")
        }

        sb.append("Total unidades: ${if (commonBold) "*$totalUds*" else totalUds}\n")

        if (priced > 0) {
            sb.append("Total estimado: ${if (commonBold) "*${euros(totalCents)} €*" else "${euros(totalCents)} €"}\n")
        }

        if (missing > 0) {
            sb.append("⚠️ Sin precio en catálogo: $missing línea(s)\n")
        }

        val obs = binding.edtObs.text?.toString()?.trim().orEmpty()
        if (obs.isNotEmpty()) {
            sb.append("\nObservaciones:\n$obs")
        }

        return sb.toString().trimEnd()
    }

    /**
     * ✅ Abre WhatsApp en selector de chats con el texto precargado.
     * Devuelve true si se lanzó una Activity.
     */
    private fun openWhatsAppPicker(msg: String): Boolean {
        return try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, msg)
                setPackage("com.whatsapp")
            }

            if (send.resolveActivity(packageManager) != null) {
                startActivity(send)
                true
            } else {
                val chooser = Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, msg)
                    },
                    "Enviar pedido"
                )
                startActivity(chooser)
                true
            }
        } catch (_: Exception) {
            Toast.makeText(this, "No se pudo abrir WhatsApp", Toast.LENGTH_LONG).show()
            false
        }
    }

    companion object {
        const val EXTRA_ORDER_NO = "extra_order_no"
        const val EXTRA_CLIENT_NAME = "extra_client_name"
        const val EXTRA_ROUTE_NAME = "extra_route_name"
        const val EXTRA_COMMERCIAL_INI = "extra_commercial_ini"
        const val EXTRA_COMMERCIAL_NAME = "extra_commercial_name"
        const val EXTRA_LINES = "extra_lines"
        const val EXTRA_OBS_INIT = "extra_obs_init"
        const val EXTRA_WAREHOUSE_PHONE = "extra_warehouse_phone"
        const val EXTRA_VIEW_ONLY = "extra_view_only"

        // ✅ NUEVO (para el builder)
        const val EXTRA_AUTO_FINALIZE = "extra_auto_finalize"
    }
}
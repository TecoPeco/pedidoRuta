package com.tecopeco.pedidoruta.features.settings

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.MenuItem
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.tecopeco.pedidoruta.data.db.DbProvider
import com.tecopeco.pedidoruta.data.db.OrderEntity
import com.tecopeco.pedidoruta.data.db.OrderLineEntity
import com.tecopeco.pedidoruta.data.db.OrderStatus
import com.tecopeco.pedidoruta.data.services.CsvImportService
import com.tecopeco.pedidoruta.databinding.ActivitySettingsBinding
import com.tecopeco.pedidoruta.security.LicenseManager
import com.tecopeco.pedidoruta.security.SessionManager
import com.tecopeco.pedidoruta.ui.applyEdgeToEdgePadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private val importer by lazy { CsvImportService(this) }

    // ---------------- IMPORT CSV ----------------

    private val pickClientsCsv = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)

        lifecycleScope.launch {
            try {
                val r = importer.importClients(uri, replaceAll = true)
                binding.txtStatus.text = "Clientes importados: ${r.inserted} (saltados: ${r.skipped})"
                Toast.makeText(this@SettingsActivity, "Clientes importados", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                binding.txtStatus.text = "Error importando clientes: ${e.message}"
            }
        }
    }

    private val pickProductsCsv = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)

        lifecycleScope.launch {
            try {
                val r = importer.importProducts(uri, replaceAll = true)
                binding.txtStatus.text = "Artículos importados: ${r.inserted} (saltados: ${r.skipped})"
                Toast.makeText(this@SettingsActivity, "Artículos importados", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                binding.txtStatus.text = "Error importando artículos: ${e.message}"
            }
        }
    }

    // ---------------- IMPORT BACKUP JSON ----------------

    private val pickBackupJson = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)

        AlertDialog.Builder(this)
            .setTitle("Importar backup (JSON)")
            .setMessage("Esto sustituirá TODOS los pedidos actuales por los del backup.\n\n¿Continuar?")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Importar") { _, _ ->
                lifecycleScope.launch {
                    try {
                        val res = importBackupJson(uri)
                        binding.txtStatus.text = "Backup importado: ${res.orders} pedidos / ${res.lines} líneas"
                        Toast.makeText(this@SettingsActivity, "Backup importado", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        binding.txtStatus.text = "Error importando backup: ${e.message}"
                    }
                }
            }
            .show()
    }

    data class ImportResult(val orders: Int, val lines: Int)

    private suspend fun importBackupJson(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val jsonText = readAllText(uri)
        val root = JSONObject(jsonText)
        val ordersArr = root.getJSONArray("orders")

        val orders = ArrayList<OrderEntity>(ordersArr.length())
        val lines = ArrayList<OrderLineEntity>()

        for (i in 0 until ordersArr.length()) {
            val o = ordersArr.getJSONObject(i)

            val orderNo = o.getString("orderNo")
            val statusStr = o.optString("status", OrderStatus.DRAFT.name)
            val status = try { OrderStatus.valueOf(statusStr) } catch (_: Exception) { OrderStatus.DRAFT }

            val createdAt = o.optLong("createdAt", System.currentTimeMillis())
            val updatedAt = o.optLong("updatedAt", createdAt)
            val sentAt = o.optLong("sentAt", 0L).takeIf { it > 0L }

            orders.add(
                OrderEntity(
                    orderNo = orderNo,
                    createdAt = createdAt,
                    updatedAt = updatedAt,
                    sentAt = sentAt,
                    clientName = o.optString("clientName", ""),
                    routeName = o.optString("routeName", ""),
                    commercialIni = o.optString("commercialIni", ""),
                    status = status,
                    observations = o.optString("observations", ""),
                    msgPlain = o.optString("msgPlain", ""),
                    msgWhatsapp = o.optString("msgWhatsapp", "")
                )
            )

            val linesArr = o.optJSONArray("lines") ?: JSONArray()
            for (j in 0 until linesArr.length()) {
                val l = linesArr.getJSONObject(j)

                val ref = l.optString("ref", "")
                val name = l.optString("name", "")
                val qty = l.optInt("qty", 0)
                val isFree = l.optBoolean("isFreeLine", false)
                if (ref.isBlank() || name.isBlank() || qty <= 0) continue

                val unitPrice = l.optInt("unitPriceCentsUsed", 0).takeIf { it > 0 }
                val lineTotal = l.optInt("lineTotalCents", 0).takeIf { it > 0 }

                lines.add(
                    OrderLineEntity(
                        orderNo = orderNo,
                        ref = ref,
                        name = name,
                        qty = qty,
                        isFreeLine = isFree,
                        unitPriceCentsUsed = unitPrice,
                        lineTotalCents = lineTotal
                    )
                )
            }
        }

        val dao = DbProvider.get(applicationContext).ordersDao()
        dao.replaceAllOrders(orders, lines)

        ImportResult(orders.size, lines.size)
    }

    private fun readAllText(uri: Uri): String {
        contentResolver.openInputStream(uri)!!.use { input ->
            BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { br ->
                val sb = StringBuilder()
                while (true) {
                    val line = br.readLine() ?: break
                    sb.append(line).append('\n')
                }
                return sb.toString()
            }
        }
    }

    // ---------------- EXPORT ----------------

    private enum class ExportKind { ORDERS_CSV, LINES_CSV, BACKUP_JSON, LICENSE_PRLIC }
    private var pendingExport: ExportKind? = null

    // solo RAM
    private var pendingPrlicPassword: String? = null

    private val createDoc =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
            val kind = pendingExport
            pendingExport = null
            if (uri == null || kind == null) {
                if (kind == ExportKind.LICENSE_PRLIC) pendingPrlicPassword = null
                return@registerForActivityResult
            }

            lifecycleScope.launch {
                try {
                    when (kind) {
                        ExportKind.ORDERS_CSV -> exportOrdersCsvTo(uri)
                        ExportKind.LINES_CSV -> exportLinesCsvTo(uri)
                        ExportKind.BACKUP_JSON -> exportBackupJsonTo(uri)
                        ExportKind.LICENSE_PRLIC -> exportLicensePrlicTo(uri)
                    }
                    binding.txtStatus.text = "Exportación OK"
                    Toast.makeText(this@SettingsActivity, "Exportación completada", Toast.LENGTH_SHORT).show()
                    shareUri(uri, kind)
                } catch (e: Exception) {
                    binding.txtStatus.text = "Error exportando: ${e.message}"
                    Toast.makeText(this@SettingsActivity, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                } finally {
                    if (kind == ExportKind.LICENSE_PRLIC) pendingPrlicPassword = null
                }
            }
        }

    private fun suggestFileName(prefix: String, ext: String): String {
        val sdf = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault())
        return "${prefix}_${sdf.format(Date())}.$ext"
    }

    private suspend fun exportOrdersCsvTo(uri: Uri) {
        val orders = withContext(Dispatchers.IO) {
            DbProvider.get(applicationContext).ordersDao().allOrders()
        }

        contentResolver.openOutputStream(uri, "w")!!.use { os ->
            OutputStreamWriter(os, Charsets.UTF_8).use { w ->
                w.appendLine(
                    listOf(
                        "orderNo", "status", "createdAt", "updatedAt", "sentAt",
                        "clientName", "routeName", "commercialIni", "observations", "msgWhatsapp"
                    ).joinToString(",")
                )
                for (o in orders) {
                    w.appendLine(
                        listOf(
                            csv(o.orderNo),
                            csv(o.status.name),
                            csv(o.createdAt.toString()),
                            csv(o.updatedAt.toString()),
                            csv((o.sentAt ?: 0L).toString()),
                            csv(o.clientName),
                            csv(o.routeName),
                            csv(o.commercialIni),
                            csv(o.observations),
                            csv(o.msgWhatsapp)
                        ).joinToString(",")
                    )
                }
                w.flush()
            }
        }
    }

    private suspend fun exportLinesCsvTo(uri: Uri) {
        val dao = DbProvider.get(applicationContext).ordersDao()
        val (orders, lines) = withContext(Dispatchers.IO) {
            dao.allOrders() to dao.allLines()
        }
        val meta = orders.associateBy { it.orderNo }

        contentResolver.openOutputStream(uri, "w")!!.use { os ->
            OutputStreamWriter(os, Charsets.UTF_8).use { w ->
                w.appendLine(
                    listOf(
                        "orderNo", "status", "clientName", "routeName", "commercialIni",
                        "ref", "name", "qty", "isFreeLine",
                        "unitPriceCentsUsed", "lineTotalCents"
                    ).joinToString(",")
                )
                for (l in lines) {
                    val o = meta[l.orderNo]
                    w.appendLine(
                        listOf(
                            csv(l.orderNo),
                            csv(o?.status?.name ?: ""),
                            csv(o?.clientName ?: ""),
                            csv(o?.routeName ?: ""),
                            csv(o?.commercialIni ?: ""),
                            csv(l.ref),
                            csv(l.name),
                            csv(l.qty.toString()),
                            csv(if (l.isFreeLine) "1" else "0"),
                            csv((l.unitPriceCentsUsed ?: 0).toString()),
                            csv((l.lineTotalCents ?: 0).toString())
                        ).joinToString(",")
                    )
                }
                w.flush()
            }
        }
    }

    private suspend fun exportBackupJsonTo(uri: Uri) {
        val dao = DbProvider.get(applicationContext).ordersDao()
        val (orders, lines) = withContext(Dispatchers.IO) {
            dao.allOrders() to dao.allLines()
        }

        val linesByOrder = lines.groupBy { it.orderNo }

        val root = JSONObject()
        root.put("exportedAt", System.currentTimeMillis())

        val arr = JSONArray()
        for (o in orders) {
            val jo = JSONObject()
            jo.put("orderNo", o.orderNo)
            jo.put("status", o.status.name)
            jo.put("createdAt", o.createdAt)
            jo.put("updatedAt", o.updatedAt)
            jo.put("sentAt", o.sentAt ?: 0L)

            jo.put("clientName", o.clientName)
            jo.put("routeName", o.routeName)
            jo.put("commercialIni", o.commercialIni)
            jo.put("observations", o.observations)
            jo.put("msgPlain", o.msgPlain)
            jo.put("msgWhatsapp", o.msgWhatsapp)

            val jl = JSONArray()
            for (l in linesByOrder[o.orderNo].orEmpty()) {
                val jLine = JSONObject()
                jLine.put("ref", l.ref)
                jLine.put("name", l.name)
                jLine.put("qty", l.qty)
                jLine.put("isFreeLine", l.isFreeLine)
                jLine.put("unitPriceCentsUsed", l.unitPriceCentsUsed ?: 0)
                jLine.put("lineTotalCents", l.lineTotalCents ?: 0)
                jl.put(jLine)
            }
            jo.put("lines", jl)
            arr.put(jo)
        }
        root.put("orders", arr)

        contentResolver.openOutputStream(uri, "w")!!.use { os ->
            OutputStreamWriter(os, Charsets.UTF_8).use { w ->
                w.write(root.toString(2))
                w.flush()
            }
        }
    }

    private fun csv(v: String): String {
        val needs = v.contains(",") || v.contains("\n") || v.contains("\"") || v.contains("\r")
        if (!needs) return v
        return "\"" + v.replace("\"", "\"\"") + "\""
    }

    private fun shareUri(uri: Uri, kind: ExportKind) {
        val mime = when (kind) {
            ExportKind.ORDERS_CSV, ExportKind.LINES_CSV -> "text/csv"
            ExportKind.BACKUP_JSON -> "application/json"
            ExportKind.LICENSE_PRLIC -> "application/octet-stream"
        }
        val i = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(Intent.createChooser(i, "Compartir exportación")) }
    }

    // ---------------- LICENCIA .prlic (SUPER oculto) ----------------

    private val pickPrlic = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)

        askPassword(
            title = "Importar licencia (.prlic)",
            message = "Introduce la contraseña alfanumérica para descifrar la licencia."
        ) { pass ->
            lifecycleScope.launch {
                try {
                    LicenseManager(this@SettingsActivity).importPrlic(uri, pass)
                    binding.txtStatus.text = "Licencia importada OK"
                    Toast.makeText(this@SettingsActivity, "Licencia importada", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    binding.txtStatus.text = "Error licencia: ${e.message}"
                    Toast.makeText(this@SettingsActivity, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun writeBytesToUri(uri: Uri, bytes: ByteArray) {
        val pfd = contentResolver.openFileDescriptor(uri, "w")
            ?: throw IllegalStateException("No se pudo abrir destino")
        pfd.use { fd ->
            java.io.FileOutputStream(fd.fileDescriptor).use { fos ->
                fos.write(bytes)
                fos.flush()
                try { fos.fd.sync() } catch (_: Exception) {}
            }
        }
    }

    private suspend fun exportLicensePrlicTo(uri: Uri) {
        val pass = pendingPrlicPassword?.trim().orEmpty()
        if (pass.length < 6) throw IllegalStateException("Contraseña inválida para exportar licencia")

        val prlicText = withContext(Dispatchers.Default) {
            LicenseManager(this@SettingsActivity).exportPrlic(pass)
        }

        if (prlicText.isBlank()) throw IllegalStateException("Licencia vacía: no se guardó el archivo")

        writeBytesToUri(uri, prlicText.toByteArray(Charsets.UTF_8))
    }

    private fun startExportPrlic() {
        askPassword(
            title = "Exportar licencia (.prlic)",
            message = "Introduce la contraseña alfanumérica para cifrar el archivo."
        ) { pass ->
            pendingPrlicPassword = pass
            pendingExport = ExportKind.LICENSE_PRLIC
            createDoc.launch(suggestFileName("licencia", "prlic"))
        }
    }

    private fun validateOnlineTimeNow() {
        lifecycleScope.launch {
            try {
                val utcMs = withContext(Dispatchers.IO) { fetchUtcMsFromHttpsDateHeader() }
                LicenseManager(this@SettingsActivity).updateTrustedTimeUtcMs(utcMs)

                val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                binding.txtStatus.text = "Hora validada (UTC): ${sdf.format(Date(utcMs))}"
                Toast.makeText(this@SettingsActivity, "Hora validada", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                binding.txtStatus.text = "Error validando hora: ${e.message}"
                Toast.makeText(this@SettingsActivity, "Error: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun fetchUtcMsFromHttpsDateHeader(): Long {
        val url = URL("https://www.google.com/generate_204")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 8000
            readTimeout = 8000
            requestMethod = "HEAD"
        }
        conn.connect()
        val dateHeader = conn.getHeaderField("Date") ?: throw IllegalStateException("Sin header Date")
        conn.disconnect()

        val df = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("GMT")
        }
        val d = df.parse(dateHeader) ?: throw IllegalStateException("Fecha no parseable")
        return d.time
    }

    private fun askPassword(title: String, message: String, onOk: (String) -> Unit) {
        val edt = EditText(this).apply { hint = "Contraseña" }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setView(edt)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("OK") { _, _ ->
                val pass = edt.text?.toString()?.trim().orEmpty()
                if (pass.length < 6) {
                    Toast.makeText(this, "Contraseña demasiado corta", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                onOk(pass)
            }
            .show()
    }

    private fun showSuperMenu() {
        val items = arrayOf(
            "Validar hora online ahora",
            "Importar licencia (.prlic)",
            "Exportar licencia (.prlic)"
        )
        AlertDialog.Builder(this)
            .setTitle("SUPER · Licencia")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> validateOnlineTimeNow()
                    1 -> pickPrlic.launch(arrayOf("application/octet-stream", "*/*"))
                    2 -> startExportPrlic()
                }
            }
            .show()
    }

    // ---------------- COMERCIAL ACTIVO ----------------

    private fun showCommercialDialog() {
        val session = SessionManager(this)
        val iniCurrent = session.getCommercialIni().orEmpty()
        val nameCurrent = session.getCommercialName().orEmpty()

        val edtIni = EditText(this).apply {
            hint = "INI (ej: JD)"
            setText(iniCurrent)
        }
        val edtName = EditText(this).apply {
            hint = "Nombre (opcional)"
            setText(nameCurrent)
        }

        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
            addView(edtIni)
            addView(edtName)
        }

        AlertDialog.Builder(this)
            .setTitle("Comercial activo")
            .setMessage("Se usará para el resumen de importes y para marcar el comercial en pedidos.")
            .setView(wrap)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar") { _, _ ->
                val ini = edtIni.text?.toString()?.trim().orEmpty()
                val name = edtName.text?.toString()?.trim().orEmpty()

                if (ini.isBlank()) {
                    Toast.makeText(this, "INI obligatorio", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                session.saveCommercial(ini, name)
                binding.txtStatus.text = "Comercial activo: $ini" + if (name.isNotBlank()) " ($name)" else ""
                Toast.makeText(this, "Comercial guardado", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    // ---------------- UI ----------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        enableEdgeToEdge()
        setContentView(binding.root)
        binding.root.applyEdgeToEdgePadding()

        // ✅ Toolbar con back estándar
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowHomeEnabled(true)
        supportActionBar?.title = "Ajustes"
        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        // IMPORT
        binding.btnImportClients.setOnClickListener {
            pickClientsCsv.launch(arrayOf("text/*", "text/csv", "application/csv"))
        }
        binding.btnImportProducts.setOnClickListener {
            pickProductsCsv.launch(arrayOf("text/*", "text/csv", "application/csv"))
        }
        binding.btnImportBackupJson.setOnClickListener {
            pickBackupJson.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
        }

        // EXPORT
        binding.btnExportOrdersCsv.setOnClickListener {
            pendingExport = ExportKind.ORDERS_CSV
            createDoc.launch(suggestFileName("pedidos", "csv"))
        }
        binding.btnExportLinesCsv.setOnClickListener {
            pendingExport = ExportKind.LINES_CSV
            createDoc.launch(suggestFileName("pedido_lineas", "csv"))
        }
        binding.btnBackupOrdersJson.setOnClickListener {
            pendingExport = ExportKind.BACKUP_JSON
            createDoc.launch(suggestFileName("backup_pedidos", "json"))
        }

        // comercial
        binding.btnCommercial.setOnClickListener { showCommercialDialog() }

        // SUPER oculto: pulsación larga en el status
        binding.txtStatus.setOnLongClickListener {
            showSuperMenu()
            true
        }

        // Mostrar comercial actual al entrar
        runCatching {
            val s = SessionManager(this)
            val ini = s.getCommercialIni().orEmpty()
            val name = s.getCommercialName().orEmpty()
            if (ini.isNotBlank()) {
                binding.txtStatus.text = "Comercial activo: $ini" + if (name.isNotBlank()) " ($name)" else ""
            }
        }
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
}
package com.tecopeco.pedidoruta.data.services

import android.content.Context
import android.net.Uri
import com.tecopeco.pedidoruta.data.db.DbProvider
import com.tecopeco.pedidoruta.data.db.entities.ClientEntity
import com.tecopeco.pedidoruta.data.db.entities.ProductEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.util.Locale

class CsvImportService(private val context: Context) {

    data class ImportResult(val inserted: Int, val skipped: Int)

    suspend fun importClients(uri: Uri, replaceAll: Boolean = true): ImportResult =
        withContext(Dispatchers.IO) {
            val db = DbProvider.get(context)
            val rows = readCsv(uri)
            if (rows.isEmpty()) return@withContext ImportResult(0, 0)

            val header = rows.first().map { it.normalizeHeader() }

            val idxIid = firstIndex(header, listOf("iid_cliente", "id_cliente", "iid", "id"))
            val idxName = firstIndex(header, listOf("nombre_comercial", "nombre", "cliente"))
            val idxFiscalName = firstIndex(header, listOf("nombre_fiscal", "razon_social"))
            val idxAddr = firstIndex(header, listOf("direccion"))
            val idxCity = firstIndex(header, listOf("municipio", "ciudad"))
            val idxRoute = firstIndex(header, listOf("ruta"))
            val idxPhone = firstIndex(header, listOf("telefono", "tel", "tlf"))
            val idxCif = firstIndex(header, listOf("cif", "nif"))
            val idxPayCode = firstIndex(header, listOf("forma_pago"))
            val idxPayText = firstIndex(header, listOf("f.pago_txt", "fpago_txt", "f_pago_txt"))

            require(idxIid >= 0 && idxName >= 0 && idxRoute >= 0) {
                "CSV clientes: faltan columnas obligatorias ID_CLIENTE/IID_CLIENTE / NOMBRE_COMERCIAL / RUTA"
            }

            val out = mutableListOf<ClientEntity>()
            var skipped = 0

            for (i in 1 until rows.size) {
                val r = rows[i]

                val iid = r.getOrNull(idxIid)?.trim().orEmpty()
                val name = r.getOrNull(idxName)?.trim().orEmpty()
                if (iid.isEmpty() || name.isEmpty()) { skipped++; continue }
                val fiscalName = r.getOrNull(idxFiscalName)
                    ?.trim()
                    .orEmpty()
                    .takeIf { it.isNotBlank() }
                    ?.uppercase(Locale.getDefault())

                val address = r.getOrNull(idxAddr)?.trim().orEmpty()
                val municipio = r.getOrNull(idxCity)?.trim().orEmpty()
                val route = r.getOrNull(idxRoute)?.trim().orEmpty().ifBlank { "SIN RUTA" }
                val phone = r.getOrNull(idxPhone)?.trim().orEmpty()
                val cif = r.getOrNull(idxCif)?.trim().orEmpty()
                val payCode = r.getOrNull(idxPayCode)?.trim().orEmpty()
                val payText = r.getOrNull(idxPayText)?.trim().orEmpty()

                out.add(
                    ClientEntity(
                        iid = iid,
                        name = name.uppercase(Locale.getDefault()),
                        fiscalName = fiscalName,
                        address = address,
                        municipio = municipio.uppercase(Locale.getDefault()),
                        route = route.uppercase(Locale.getDefault()),
                        phone = phone,
                        cif = cif,
                        payCode = payCode,
                        payText = payText
                    )
                )
            }

            if (replaceAll) db.clientsDao().deleteAll()
            if (out.isNotEmpty()) db.clientsDao().insertAll(out)

            ImportResult(inserted = out.size, skipped = skipped)
        }

    suspend fun importProducts(uri: Uri, replaceAll: Boolean = true): ImportResult =
        withContext(Dispatchers.IO) {
            val db = DbProvider.get(context)
            val rows = readCsv(uri)
            if (rows.isEmpty()) return@withContext ImportResult(0, 0)

            val header = rows.first().map { it.normalizeHeader() }

            // Tu CSV actual (ejemplo real):
            // familia;ref;nombre_producto;descripcion;peso;uds_por_caja;PVP;precio_UD;precio_kg;observaciones

            val idxCode = firstIndex(header, listOf("ref", "codigo", "code"))
            val idxNameProd = firstIndex(header, listOf("nombre_producto", "nombre", "description", "descripcion"))
            val idxDescExtra = firstIndex(header, listOf("descripcion")) // opcional si quieres combinarlo

            val idxFamName = firstIndex(header, listOf("familia", "family", "familia_nombre"))
            val idxFamCode = firstIndex(header, listOf("cod_familia", "familia_codigo", "familycode")) // puede no existir

            val idxPeso = firstIndex(header, listOf("peso", "weight", "peso_kg"))
            val idxUdsCaja = firstIndex(header, listOf("uds_por_caja", "uds_caja", "unidades_caja", "unitsperbox"))

            val idxPvp = firstIndex(header, listOf("pvp", "pvp_general"))
            val idxPriceUd = firstIndex(header, listOf("precio_ud", "precio_unitario", "price_ud", "priceunit"))
            val idxPriceKg = firstIndex(header, listOf("precio_kg", "price_kg", "pricekg"))

            val idxObs = firstIndex(header, listOf("observaciones", "obs", "notas", "notes"))

            require(idxCode >= 0 && idxNameProd >= 0) {
                "CSV artículos: faltan columnas obligatorias REF/Codigo y NOMBRE_PRODUCTO/Descripcion"
            }

            val out = mutableListOf<ProductEntity>()
            var skipped = 0

            for (i in 1 until rows.size) {
                val r = rows[i]

                val code = r.getOrNull(idxCode)?.trim().orEmpty()
                if (code.isBlank()) { skipped++; continue }

                val baseName = r.getOrNull(idxNameProd)?.trim().orEmpty()
                if (baseName.isBlank()) { skipped++; continue }

                val extraDesc = r.getOrNull(idxDescExtra)?.trim().orEmpty()
                val finalDesc = if (extraDesc.isNotBlank() && extraDesc != baseName) {
                    // si quieres conservar “nombre_producto” + “descripcion”
                    "$baseName · $extraDesc"
                } else {
                    baseName
                }

                val famName = r.getOrNull(idxFamName)?.trim().orEmpty()
                val famCode = r.getOrNull(idxFamCode)?.trim().orEmpty()

                val pesoKg = r.getOrNull(idxPeso)?.parseDoubleOrNull()
                val udsCaja = r.getOrNull(idxUdsCaja)?.parseIntOrNull()

                val pvpCents = r.getOrNull(idxPvp)?.parseMoneyToCentsOrNull()
                val priceUdCents = r.getOrNull(idxPriceUd)?.parseMoneyToCentsOrNull()
                val priceKgCents = r.getOrNull(idxPriceKg)?.parseMoneyToCentsOrNull()

                val unitType = when {
                    priceUdCents != null && priceUdCents > 0 -> "UD"
                    priceKgCents != null && priceKgCents > 0 -> "KG"
                    else -> null
                }

                val notes = r.getOrNull(idxObs)?.trim().orEmpty().ifBlank { null }

                out.add(
                    ProductEntity(
                        code = code.uppercase(Locale.getDefault()),
                        description = finalDesc,
                        familyCode = famCode,
                        familyName = famName.uppercase(Locale.getDefault()),

                        pvpCents = pvpCents,
                        priceUnitCents = priceUdCents,
                        priceKgCents = priceKgCents,

                        unitType = unitType,
                        weightKg = pesoKg,
                        unitsPerBox = udsCaja,
                        notes = notes
                    )
                )
            }

            if (replaceAll) db.productsDao().deleteAll()
            if (out.isNotEmpty()) db.productsDao().insertAll(out)

            ImportResult(inserted = out.size, skipped = skipped)
        }

    private fun firstIndex(header: List<String>, candidates: List<String>): Int {
        for (c in candidates) {
            val idx = header.indexOf(c)
            if (idx >= 0) return idx
        }
        return -1
    }

    private fun String.normalizeHeader(): String =
        trim().lowercase(Locale.getDefault())
            .replace("á", "a").replace("é", "e").replace("í", "i").replace("ó", "o")
            .replace("ú", "u").replace("ñ", "n")
            .replace(" ", "_")

    /**
     * ✅ Lee CSV con fallback de charset para evitar "rombos con interrogante".
     * 1) intenta UTF-8
     * 2) si detecta el carácter de reemplazo "�", re-lee como Windows-1252
     */
    private fun readCsv(uri: Uri): List<List<String>> {
        val ins = context.contentResolver.openInputStream(uri) ?: return emptyList()

        fun readAllLines(charset: Charset): List<String> {
            ins.close() // por si acaso
            val ins2 = context.contentResolver.openInputStream(uri) ?: return emptyList()
            ins2.use {
                val reader = BufferedReader(InputStreamReader(it, charset))
                return reader.readLines().filter { line -> line.isNotBlank() }
            }
        }

        // 1) UTF-8
        val rawUtf8 = readAllLines(Charset.forName("UTF-8"))
        if (rawUtf8.isEmpty()) return emptyList()

        // Si hay "�" seguramente el archivo viene en ANSI / Windows-1252
        val rawLines = if (rawUtf8.any { it.contains('�') }) {
            readAllLines(Charset.forName("windows-1252"))
        } else rawUtf8

        if (rawLines.isEmpty()) return emptyList()

        val first = rawLines.first().removePrefix("\uFEFF") // BOM
        val sep = detectSeparator(first)

        val parsed = mutableListOf<List<String>>()
        parsed.add(parseCsvLine(first, sep))
        for (i in 1 until rawLines.size) parsed.add(parseCsvLine(rawLines[i], sep))
        return parsed
    }

    private fun detectSeparator(line: String): Char {
        val sc = line.count { it == ';' }
        val cc = line.count { it == ',' }
        return if (sc >= cc) ';' else ','
    }

    // Parser simple con comillas
    private fun parseCsvLine(line: String, sep: Char): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    // "" -> "
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == sep && !inQuotes -> {
                    out.add(sb.toString())
                    sb.setLength(0)
                }
                else -> sb.append(ch)
            }
            i++
        }
        out.add(sb.toString())
        return out
    }

    private fun String.parseIntOrNull(): Int? {
        val t = trim()
        if (t.isBlank()) return null
        return t.toIntOrNull()
    }

    private fun String.parseDoubleOrNull(): Double? {
        val t = trim()
        if (t.isBlank()) return null
        // soporta "8,50" y "8.50"
        val norm = t.replace(".", "").replace(",", ".") // ojo: si viniese "1.234,56"
        return norm.toDoubleOrNull()
    }

    /**
     * Convierte precios tipo "42,5" "8,50" "0" "" a céntimos Int.
     * - Soporta coma decimal
     * - Si viene "1.234,56" lo convierte bien a 123456
     */
    private fun String.parseMoneyToCentsOrNull(): Int? {
        val t = trim()
        if (t.isBlank()) return null

        // si es formato europeo con miles ".", quitamos miles y cambiamos coma por punto
        val norm = t.replace(".", "").replace(",", ".")
        val v = norm.toDoubleOrNull() ?: return null
        return (v * 100.0).toInt()
    }
}

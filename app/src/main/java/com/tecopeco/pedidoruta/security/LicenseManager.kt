package com.tecopeco.pedidoruta.security

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.max

/**
 * LICENCIA OFFLINE:
 * - Importa/exporta .prlic (JSON cifrado AES-GCM + PBKDF2)
 * - Dentro guarda un token firmado (ECDSA P-256)
 * - Aplica:
 *    - Caducidad por fecha (expUtcMs)
 *    - Caducidad por ventana desde 1er uso (maxDays)
 *    - Límite de pedidos SENT (maxOrders)
 * - Evita cambio de hora:
 *    - usa "hora confiable" guardada + elapsedRealtime
 *    - recomienda refresh online periódico (48h)
 */
class LicenseManager(private val ctx: Context) {

    private val prefs: SharedPreferences =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // =========================
    // API pública
    // =========================

    /** Importa un .prlic desde un Uri, descifra con password, valida token y guarda. */
    @Throws(LicenseException::class)
    fun importPrlic(uri: Uri, password: String) {
        val prlicJson = readAllTextFromUri(uri)
        val container = JSONObject(prlicJson)

        val v = container.optInt("v", -1)
        if (v != 1) throw LicenseException("Formato .prlic no soportado (v=$v)")

        val kdf = container.optString("kdf")
        if (kdf != "PBKDF2-HMAC-SHA256") throw LicenseException("KDF no soportado: $kdf")

        val it = container.optInt("it", 0)
        if (it < 50_000) throw LicenseException("Iteraciones KDF demasiado bajas")

        val salt = b64(container.getString("salt"))
        val nonce = b64(container.getString("nonce"))
        val ct = b64(container.getString("ct"))

        val plainBytes = aesGcmDecrypt(
            ciphertext = ct,
            password = password,
            salt = salt,
            iterations = it,
            nonce = nonce
        )

        val inner = JSONObject(String(plainBytes, StandardCharsets.UTF_8))
        val token = inner.optString("licenseToken").trim()
        if (token.isBlank()) throw LicenseException("El .prlic no contiene licenseToken")

        val parsed = SignedToken.parse(token)
        val payload = parsed.payloadJson

        // Validación token (firma + coherencia)
        verifyTokenSignature(parsed)
        validateTokenClaims(payload)

        // Anti-rollback: no aceptar token más viejo que el instalado
        val newIat = payload.getLong("iatUtcMs")
        val oldIat = prefs.getLong(KEY_TOKEN_IAT, 0L)
        if (oldIat > 0 && newIat < oldIat) {
            throw LicenseException("Token más antiguo que el actual. Se rechaza para evitar rollback.")
        }

        // Estado extra
        val usedOrders = inner.optInt("usedOrders", prefs.getInt(KEY_USED_ORDERS, 0))
        val lastTrustedUtcMs = inner.optLong("lastTrustedUtcMs", prefs.getLong(KEY_LAST_TRUST_UTC, 0L))
        val lastTrustedElapsedMs = inner.optLong("lastTrustedElapsedMs", prefs.getLong(KEY_LAST_TRUST_ELAPSED, 0L))
        val firstUseUtcMs = inner.optLong("firstUseUtcMs", prefs.getLong(KEY_FIRST_USE_UTC, 0L))

        prefs.edit()
            .putString(KEY_TOKEN, token)
            .putLong(KEY_TOKEN_IAT, newIat)
            .putInt(KEY_USED_ORDERS, max(0, usedOrders))
            .putLong(KEY_LAST_TRUST_UTC, max(0L, lastTrustedUtcMs))
            .putLong(KEY_LAST_TRUST_ELAPSED, max(0L, lastTrustedElapsedMs))
            .putLong(KEY_FIRST_USE_UTC, max(0L, firstUseUtcMs))
            .apply()
    }

    /** Exporta el estado actual a .prlic cifrado (devuelve JSON string). */
    @Throws(LicenseException::class)
    fun exportPrlic(password: String): String {
        val pass = password.trim()
        if (pass.length < 6) throw LicenseException("Password inválida")

        val token = prefs.getString(KEY_TOKEN, null)?.trim().orEmpty()
        if (token.isBlank()) throw LicenseException("No hay licencia instalada")

        // Inner JSON (lo que va cifrado)
        val inner = JSONObject()
            .put("licenseToken", token)
            .put("usedOrders", prefs.getInt(KEY_USED_ORDERS, 0))
            .put("lastTrustedUtcMs", prefs.getLong(KEY_LAST_TRUST_UTC, 0L))
            .put("lastTrustedElapsedMs", prefs.getLong(KEY_LAST_TRUST_ELAPSED, 0L))
            .put("firstUseUtcMs", prefs.getLong(KEY_FIRST_USE_UTC, 0L))

        val innerBytes = inner.toString().toByteArray(StandardCharsets.UTF_8)

        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) } // GCM 96-bit
        val iterations = PBKDF2_ITERS

        val ct = aesGcmEncrypt(
            plaintext = innerBytes,
            password = pass,
            salt = salt,
            iterations = iterations,
            nonce = nonce
        )

        val container = JSONObject()
            .put("v", 1)
            .put("kdf", "PBKDF2-HMAC-SHA256")
            .put("it", iterations)
            .put("salt", b64e(salt))
            .put("nonce", b64e(nonce))
            .put("ct", b64e(ct))

        val out = container.toString(2)
        if (out.isBlank() || !out.contains("\"ct\"")) {
            throw LicenseException("Export inválido (vacío o incompleto)")
        }
        return out
    }

    /**
     * ✅ Recomendado: refresca "hora confiable" desde internet sin UI.
     * Llamar en background (Dispatchers.IO) al entrar a Home.
     */
    @Throws(LicenseException::class)
    fun refreshTrustedTimeOnline(): Long {
        val utcMs = fetchUtcMsFromHttpsDateHeader()
        updateTrustedTimeUtcMs(utcMs)
        return utcMs
    }

    /** Llamar al arrancar y antes de “Enviar”. Lanza excepción si está bloqueada. */
    @Throws(LicenseException::class)
    fun enforceLicensedOrThrow(requireFreshTimeIfExpiredGrace: Boolean = true) {
        val token = prefs.getString(KEY_TOKEN, null)?.trim().orEmpty()
        if (token.isBlank()) throw LicenseException("App sin licencia")

        val parsed = SignedToken.parse(token)
        val payload = parsed.payloadJson

        verifyTokenSignature(parsed)
        validateTokenClaims(payload)

        val nowUtcMs = nowTrustedUtcMs(requireFreshTimeIfExpiredGrace)

        // Fijar primer uso (una sola vez) al primer enforce correcto
        ensureFirstUseUtc(nowUtcMs)

        // 1) Caducidad por fecha
        val exp = payload.getLong("expUtcMs")
        if (nowUtcMs >= exp) throw LicenseException("Licencia caducada")

        // 2) Caducidad por días desde primer uso (si viene en token)
        val maxDays = payload.optInt("maxDays", -1)
        if (maxDays > 0) {
            val firstUse = prefs.getLong(KEY_FIRST_USE_UTC, 0L)
            if (firstUse > 0L) {
                val end = firstUse + maxDays.toLong() * DAY_MS
                if (nowUtcMs >= end) throw LicenseException("Periodo de demo finalizado (${maxDays} días)")
            }
        }

        // 3) Límite de pedidos
        val maxOrders = payload.optInt("maxOrders", -1)
        if (maxOrders >= 0) {
            val used = prefs.getInt(KEY_USED_ORDERS, 0)
            if (used >= maxOrders) throw LicenseException("Límite de pedidos alcanzado ($used/$maxOrders)")
        }
    }

    /** Incrementa contador SOLO cuando un pedido pasa a SENT (tras enviar). */
    fun incrementUsedOrdersOnSent() {
        val cur = prefs.getInt(KEY_USED_ORDERS, 0)
        prefs.edit().putInt(KEY_USED_ORDERS, cur + 1).apply()
    }

    /** Guardar un “tiempo fiable” (si tú lo obtienes online). */
    fun updateTrustedTimeUtcMs(nowUtcMs: Long) {
        prefs.edit()
            .putLong(KEY_LAST_TRUST_UTC, nowUtcMs)
            .putLong(KEY_LAST_TRUST_ELAPSED, SystemClock.elapsedRealtime())
            .apply()
    }

    /**
     * ✅ Para pintar en Home: cuánto queda.
     * Devuelve valores "restantes" basados en token + prefs.
     * Si no hay firstUse aún, lo calcula como si empezara “hoy” (pero NO lo guarda).
     */
    @Throws(LicenseException::class)
    fun getRemainingStatus(requireFreshTimeIfExpiredGrace: Boolean = true): RemainingStatus {
        val token = prefs.getString(KEY_TOKEN, null)?.trim().orEmpty()
        if (token.isBlank()) throw LicenseException("App sin licencia")

        val parsed = SignedToken.parse(token)
        val payload = parsed.payloadJson

        verifyTokenSignature(parsed)
        validateTokenClaims(payload)

        val nowUtcMs = nowTrustedUtcMs(requireFreshTimeIfExpiredGrace)

        val expUtcMs = payload.getLong("expUtcMs")

        val used = prefs.getInt(KEY_USED_ORDERS, 0)
        val maxOrders = payload.optInt("maxOrders", -1)
        val ordersLeft = if (maxOrders >= 0) (maxOrders - used).coerceAtLeast(0) else null

        val maxDays = payload.optInt("maxDays", -1)
        val storedFirstUse = prefs.getLong(KEY_FIRST_USE_UTC, 0L)
        val effectiveFirstUse = if (storedFirstUse > 0L) storedFirstUse else nowUtcMs

        val daysLeft = if (maxDays > 0) {
            val end = effectiveFirstUse + maxDays.toLong() * DAY_MS
            ((end - nowUtcMs) / DAY_MS).toInt().coerceAtLeast(0)
        } else null

        val msLeftToExp = (expUtcMs - nowUtcMs).coerceAtLeast(0L)

        return RemainingStatus(
            nowUtcMs = nowUtcMs,
            expUtcMs = expUtcMs,
            msLeftToExp = msLeftToExp,
            maxDays = if (maxDays > 0) maxDays else null,
            daysLeft = daysLeft,
            maxOrders = if (maxOrders >= 0) maxOrders else null,
            usedOrders = used,
            ordersLeft = ordersLeft,
            firstUseUtcMs = storedFirstUse.takeIf { it > 0L }
        )
    }

    data class RemainingStatus(
        val nowUtcMs: Long,
        val expUtcMs: Long,
        val msLeftToExp: Long,
        val maxDays: Int?,
        val daysLeft: Int?,
        val maxOrders: Int?,
        val usedOrders: Int,
        val ordersLeft: Int?,
        val firstUseUtcMs: Long?
    ) {
        fun expUtcText(): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            return sdf.format(java.util.Date(expUtcMs)) + " UTC"
        }
    }

    // =========================
    // Hora “fiable” sin servidor
    // =========================

    @Throws(LicenseException::class)
    private fun nowTrustedUtcMs(requireFreshIfGraceExceeded: Boolean): Long {
        val lastUtc = prefs.getLong(KEY_LAST_TRUST_UTC, 0L)
        val lastElapsed = prefs.getLong(KEY_LAST_TRUST_ELAPSED, 0L)

        if (lastUtc <= 0L || lastElapsed <= 0L) {
            throw LicenseException("Necesita validación inicial de hora (conexión requerida al menos una vez).")
        }

        val delta = SystemClock.elapsedRealtime() - lastElapsed
        val now = lastUtc + max(0L, delta)

        val maxAllowed = lastUtc + OFFLINE_GRACE_MS
        if (requireFreshIfGraceExceeded && now > maxAllowed) {
            throw LicenseException("Necesita conexión para revalidar la hora (han pasado más de 48h).")
        }

        val maxSeen = prefs.getLong(KEY_MAX_SEEN_UTC, 0L)
        if (maxSeen > 0L && now + 5_000 < maxSeen) {
            throw LicenseException("Se detectó un retroceso de tiempo. Uso bloqueado.")
        }
        if (now > maxSeen) prefs.edit().putLong(KEY_MAX_SEEN_UTC, now).apply()

        return now
    }

    private fun ensureFirstUseUtc(nowUtcMs: Long) {
        val first = prefs.getLong(KEY_FIRST_USE_UTC, 0L)
        if (first <= 0L) {
            prefs.edit().putLong(KEY_FIRST_USE_UTC, nowUtcMs).apply()
        }
    }

    // ======================
    // Token firmado (ECDSA)
    // ======================

    private fun verifyTokenSignature(token: SignedToken) {
        val pubKey = decodeEcPublicKey(PUBLIC_KEY_EC_P256_X509_B64)

        // bytes del JSON (payload decodificado) + firma DER
        val payloadBytes = b64uDecode(token.payloadB64u)
        val sigBytes = b64uDecode(token.signatureB64u)

        val ok = verifyEcdsaSha256(pubKey, payloadBytes, sigBytes)
        if (!ok) throw LicenseException("Firma de licencia inválida")
    }

    private fun validateTokenClaims(payload: JSONObject) {
        val ver = payload.optInt("ver", 1)
        if (ver != 1) throw LicenseException("Licencia ver=$ver no soportada")

        val pkg = payload.optString("pkg", "")
        if (pkg.isNotBlank() && pkg != ctx.packageName) {
            throw LicenseException("Licencia no válida para este paquete")
        }

        val iat = payload.getLong("iatUtcMs")
        val exp = payload.getLong("expUtcMs")
        if (exp <= iat) throw LicenseException("Token inválido (exp<=iat)")
    }

    // ======================
    // Cripto .prlic (AES-GCM)
    // ======================

    private fun aesGcmEncrypt(
        plaintext: ByteArray,
        password: String,
        salt: ByteArray,
        iterations: Int,
        nonce: ByteArray
    ): ByteArray {
        val key = deriveAesKey(password, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        return cipher.doFinal(plaintext)
    }

    private fun aesGcmDecrypt(
        ciphertext: ByteArray,
        password: String,
        salt: ByteArray,
        iterations: Int,
        nonce: ByteArray
    ): ByteArray {
        val key = deriveAesKey(password, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce))
        return cipher.doFinal(ciphertext)
    }

    private fun deriveAesKey(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keyBytes = skf.generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }

    // ==========

    private fun readAllTextFromUri(uri: Uri): String {
        val cr = ctx.contentResolver
        cr.openInputStream(uri)?.use { ins ->
            BufferedReader(InputStreamReader(ins, StandardCharsets.UTF_8)).use { br ->
                val sb = StringBuilder()
                while (true) {
                    val line = br.readLine() ?: break
                    sb.append(line).append('\n')
                }
                return sb.toString().trim()
            }
        }
        throw LicenseException("No se pudo leer el archivo")
    }

    private fun decodeEcPublicKey(x509b64: String): PublicKey {
        val der = Base64.decode(x509b64, Base64.NO_WRAP)
        val spec = X509EncodedKeySpec(der)
        return KeyFactory.getInstance("EC").generatePublic(spec)
    }

    private fun verifyEcdsaSha256(pub: PublicKey, data: ByteArray, sigDer: ByteArray): Boolean {
        return try {
            val s = Signature.getInstance("SHA256withECDSA")
            s.initVerify(pub)
            s.update(data)
            s.verify(sigDer)
        } catch (_: Exception) {
            false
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
        val dateHeader = conn.getHeaderField("Date") ?: throw LicenseException("Sin header Date")
        conn.disconnect()

        val df = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("GMT")
        }
        val d = df.parse(dateHeader) ?: throw LicenseException("Fecha no parseable")
        return d.time
    }

    private fun b64(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP)
    private fun b64e(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)

    private fun b64uDecode(s: String): ByteArray {
        val padded = when (s.length % 4) {
            2 -> "$s=="
            3 -> "$s="
            else -> s
        }.replace('-', '+').replace('_', '/')
        return Base64.decode(padded, Base64.NO_WRAP)
    }

    // ==========

    data class SignedToken(
        val payloadB64u: String,
        val signatureB64u: String,
        val payloadJson: JSONObject
    ) {
        companion object {
            fun parse(token: String): SignedToken {
                val parts = token.split('.')
                if (parts.size != 2) throw LicenseException("Token inválido")
                val payloadB64u = parts[0]
                val sigB64u = parts[1]

                val payloadBytes = Base64.decode(
                    payloadB64u.replace('-', '+').replace('_', '/')
                        .let { p -> p + "===".substring(0, (4 - p.length % 4) % 4) },
                    Base64.NO_WRAP
                )
                val json = JSONObject(String(payloadBytes, StandardCharsets.UTF_8))
                return SignedToken(payloadB64u, sigB64u, json)
            }
        }
    }

    // ==========

    class LicenseException(msg: String) : Exception(msg)

    companion object {
        private const val PREFS_NAME = "license_prefs"

        private const val KEY_TOKEN = "token"
        private const val KEY_TOKEN_IAT = "token_iat"
        private const val KEY_USED_ORDERS = "used_orders"
        private const val KEY_LAST_TRUST_UTC = "last_trusted_utc"
        private const val KEY_LAST_TRUST_ELAPSED = "last_trusted_elapsed"
        private const val KEY_MAX_SEEN_UTC = "max_seen_utc"
        private const val KEY_FIRST_USE_UTC = "first_use_utc"

        private const val OFFLINE_GRACE_MS = 48L * 60L * 60L * 1000L // 48h
        private const val PBKDF2_ITERS = 150_000
        private const val DAY_MS = 24L * 60L * 60L * 1000L

        /**
         * Pega aquí TU CLAVE PÚBLICA EC P-256 en X.509 DER base64.
         * La privada NO va en la app.
         */
        private const val PUBLIC_KEY_EC_P256_X509_B64 =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEZ1of8VDiOnlRQs7D+5V0J2nT+rje/0P5GEaZPgdXsrjupBm/jv9gQWDR22cqXafUzayxqh3hNjZVIC/k9eKcxg=="
    }
}